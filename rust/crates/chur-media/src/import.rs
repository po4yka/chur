use chur_catalog::journal::{self, ImportTransaction, Resume, Stage};
use chur_catalog::model::{MetadataRevision, Object, Stream};
use chur_catalog::store::{self, ObjectActivation};
use chur_catalog::vault::Session;
use chur_core::{
    Id, Result, bail, ensure,
    limits::{container as container_bounds, media as media_bounds},
};
use chur_crypto::{Key, Nonce, random};
use chur_format::constants::{IntegritySummary, MediaClass, ObjectState, SUITE_V1, StreamKind};
use chur_format::container::{
    CanonicalManifest, ContainerVersion, ContainerWriter, MediaProperties, ReadAt, StreamIdentity,
    StreamReader,
};
use zeroize::Zeroizing;

use crate::keys;
use crate::progress::{self, Progress};
use crate::store::TemporaryContainer;

pub const DEFAULT_CHUNK_SIZE: u32 = 262_144;

pub const VIDEO_CHUNK_SIZE: u32 = 1_048_576;

#[must_use]
pub const fn chunk_size_for(media_class: MediaClass) -> u32 {
    match media_class {
        MediaClass::Video | MediaClass::Audio | MediaClass::Opaque => VIDEO_CHUNK_SIZE,
        MediaClass::Image => DEFAULT_CHUNK_SIZE,
        _ => DEFAULT_CHUNK_SIZE,
    }
}

#[derive(Debug, Clone)]
pub struct SourceCapability {
    pub requested_object_id: Option<Id>,
    pub seekable: bool,
    pub known_length: Option<u64>,
    pub content_type_hint: String,
    pub original_filename: Option<String>,
    pub capture_time_ms: Option<u64>,
}

#[derive(Debug, Clone, Copy)]
pub struct CanonicalMedia {
    pub media_class: MediaClass,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
}

impl CanonicalMedia {
    #[must_use]
    pub const fn opaque() -> Self {
        Self {
            media_class: MediaClass::Opaque,
            width: 0,
            height: 0,
            duration_ms: 0,
        }
    }

    pub fn check(&self) -> Result<()> {
        match self.media_class {
            MediaClass::Image => {
                ensure!(
                    self.width <= media_bounds::IMAGE_EDGE_MAX
                        && self.height <= media_bounds::IMAGE_EDGE_MAX,
                    ResourceLimitExceeded,
                    "the image exceeds the §12 edge bound"
                );
                ensure!(
                    u64::from(self.width) * u64::from(self.height) <= media_bounds::IMAGE_AREA_MAX,
                    ResourceLimitExceeded,
                    "the image exceeds the §12 area bound"
                );
            }
            MediaClass::Video => {
                ensure!(
                    self.width.max(self.height) <= media_bounds::VIDEO_WIDTH_MAX
                        && self.width.min(self.height) <= media_bounds::VIDEO_HEIGHT_MAX,
                    ResourceLimitExceeded,
                    "the video exceeds the §12 track bound"
                );
            }
            _ => {}
        }
        ensure!(
            self.duration_ms <= media_bounds::DURATION_MS_MAX,
            ResourceLimitExceeded,
            "the duration exceeds the §12 four-hour bound"
        );
        Ok(())
    }
}

pub struct Import {
    transaction_id: Id,
    object_id: Id,
    stream_id: Id,
    collection_id: Id,
    object_key: Key,
    envelope: Vec<u8>,
    envelope_generation: u64,
    writer: ContainerWriter<TemporaryContainer>,
    identity: StreamIdentity,
    container_path_id: Id,
    chunk_size: u32,
    source: SourceCapability,
    media: CanonicalMedia,
    live_photo: Option<crate::live_photo::Validator>,
}

struct SealedTemporary {
    container: TemporaryContainer,
    length: u64,
}

impl ReadAt for SealedTemporary {
    fn length(&self) -> u64 {
        self.length
    }

    fn read_at(&mut self, offset: u64, buffer: &mut [u8]) -> Result<()> {
        let bytes = self.container.read_at(offset, buffer.len())?;
        buffer.copy_from_slice(&bytes);
        Ok(())
    }
}

pub fn begin(
    session: &mut Session,
    source: SourceCapability,
    media: CanonicalMedia,
    now_ms: u64,
) -> Result<Import> {
    media.check()?;
    let chunk_size = chunk_size_for(media.media_class);
    if let Some(length) = source.known_length {
        ensure!(
            length <= container_bounds::TOTAL_PLAINTEXT_MAX,
            ResourceLimitExceeded,
            "the source exceeds the 1 TiB object bound of container §16"
        );
        ensure!(
            chur_format::container::padded_chunk_count(length, chunk_size)
                <= container_bounds::CHUNK_COUNT_MAX,
            ResourceLimitExceeded,
            "the source needs more chunk records than container §16 admits"
        );
    }

    session.admit_container_version(ContainerVersion::CURRENT.value())?;
    let collection_id = keys::ensure_default_collection(session)?;
    let collection = store::collection(session.catalog_ref()?, &collection_id)?;
    let collection_key = keys::collection_key(session, &collection_id, collection.current_epoch)?;
    let object_id = match source.requested_object_id {
        Some(id) => {
            ensure!(
                !store::object_id_reserved(session.catalog_ref()?, &id)?,
                InvalidInput,
                "the requested import identity is already reserved"
            );
            id
        }
        None => random::id()?,
    };
    let stream_id = random::id()?;
    let (object_key, envelope) = keys::seal_object_key(
        &session.vault_id(),
        &collection_id,
        collection.current_epoch,
        &collection_key,
        &object_id,
        1,
    )?;

    let nonce_prefix = random::array::<16>()?;
    let identity = StreamIdentity {
        object_id,
        stream_id,
        stream_kind: StreamKind::Original,
        stream_revision: 1,
    };
    let properties = MediaProperties::new(
        media.media_class,
        media.width,
        media.height,
        media.duration_ms,
    )?;
    let manifest = CanonicalManifest::new(identity, None, chunk_size, nonce_prefix, 1, properties)?;
    let manifest_length = manifest.record_length();

    let temp_path_id = random::id()?;
    let container_path_id = temp_path_id;
    let store_id = session.object_store_id();
    let mut container = TemporaryContainer::open(session.root_dir(), &store_id, &temp_path_id)?;
    container.truncate_to(0)?;

    let mut writer = ContainerWriter::start(container, &object_key, manifest, Nonce::random()?)?;
    writer.sink_mut().sync()?;

    let record = ImportTransaction {
        transaction_id: random::id()?,
        temp_path_id,
        object_id,
        stream_id,
        stream_kind: StreamKind::Original,
        stream_revision: 1,
        envelope_generation: 1,
        envelope_body: Some(envelope.clone()),
        nonce_prefix,
        chunk_size,
        manifest_length,
        reserved_index: None,
        expected_length: source.known_length,
        source_seekable: source.seekable,
        stage: Stage::Opening,
        opened_ms: now_ms,
    };
    let transaction_id = record.transaction_id;
    journal::open(session.catalog()?, &record)?;
    journal::mark_manifest_durable(session.catalog()?, &transaction_id)?;

    Ok(Import {
        transaction_id,
        object_id,
        stream_id,
        collection_id,
        object_key,
        envelope,
        envelope_generation: 1,
        writer,
        identity,
        container_path_id,
        chunk_size,
        source,
        media,
        live_photo: (media.media_class == MediaClass::Image)
            .then(crate::live_photo::Validator::new),
    })
}

pub struct CopiedDisplay {
    pub caption: Option<String>,
    pub favorite: bool,
    pub capture_time: Option<(u64, bool)>,
}

impl Import {
    #[must_use]
    pub const fn object_id(&self) -> Id {
        self.object_id
    }

    pub(crate) const fn media(&self) -> CanonicalMedia {
        self.media
    }

    pub(crate) const fn object_key(&self) -> &Key {
        &self.object_key
    }

    #[must_use]
    pub const fn transaction_id(&self) -> Id {
        self.transaction_id
    }

    #[must_use]
    pub const fn chunk_size(&self) -> u32 {
        self.chunk_size
    }

    #[must_use]
    pub const fn written(&self) -> u64 {
        self.writer.total_plaintext_length()
    }

    pub fn write(&mut self, session: &mut Session, plaintext: &[u8]) -> Result<()> {
        if let Some(validator) = &mut self.live_photo {
            validator.update(plaintext)?;
        }
        let index = self.writer.chunk_count();
        let offset = journal::reserve_chunk(session.catalog()?, &self.transaction_id, index)?;
        debug_assert_eq!(offset, self.writer.sink_mut().length()?);
        self.writer.write_chunk(plaintext)?;
        self.writer.sink_mut().sync()?;
        Ok(())
    }

    pub fn commit(self, session: &mut Session, content_type: &str, now_ms: u64) -> Result<Id> {
        self.commit_with_display(session, content_type, now_ms, None, false)
    }

    pub fn commit_with_display(
        self,
        session: &mut Session,
        content_type: &str,
        now_ms: u64,
        caption: Option<String>,
        favorite: bool,
    ) -> Result<Id> {
        self.commit_with_display_checked(
            session,
            content_type,
            now_ms,
            CopiedDisplay {
                caption,
                favorite,
                capture_time: None,
            },
            &|| false,
        )
    }

    pub fn commit_with_display_checked(
        self,
        session: &mut Session,
        content_type: &str,
        now_ms: u64,
        display: CopiedDisplay,
        cancelled: &dyn Fn() -> bool,
    ) -> Result<Id> {
        self.commit_inner(session, content_type, now_ms, display, cancelled)
    }

    fn commit_inner(
        mut self,
        session: &mut Session,
        content_type: &str,
        now_ms: u64,
        display: CopiedDisplay,
        cancelled: &dyn Fn() -> bool,
    ) -> Result<Id> {
        if let Err(error) = self.check_content(content_type) {
            self.abandon(session)?;
            return Err(error);
        }
        ensure!(
            self.writer.chunk_count() > 0 || self.media.media_class == MediaClass::Opaque,
            InvalidInput,
            "a media object carries at least one chunk"
        );
        while self.pad_step(session)? {}
        self.mark_committing(session)?;
        let sealed = self.seal(cancelled)?;
        ensure!(!cancelled(), Cancelled, "the copied original was cancelled");
        sealed.activate(session, content_type, now_ms, display, None)
    }

    pub fn check_content(&self, content_type: &str) -> Result<()> {
        if content_type != crate::live_photo::MIME
            && self
                .live_photo
                .as_ref()
                .is_some_and(crate::live_photo::Validator::has_bundle_magic)
        {
            bail!(
                InvalidInput,
                "a Live Photo image needs the Live Photo MIME type"
            );
        }
        if content_type == crate::live_photo::MIME
            && let Some(validator) = &self.live_photo
        {
            validator.finish()?;
        }
        Ok(())
    }

    pub fn pad_step(&mut self, session: &mut Session) -> Result<bool> {
        if !self.writer.padding_pending() {
            return Ok(false);
        }
        let index = self.writer.chunk_count();
        journal::reserve_chunk(session.catalog()?, &self.transaction_id, index)?;
        self.writer.write_padding_chunk()?;
        self.writer.sink_mut().sync()?;
        Ok(true)
    }

    pub fn mark_committing(&mut self, session: &mut Session) -> Result<()> {
        ensure!(
            !self.writer.padding_pending(),
            InvalidInput,
            "the padding of the stream is not complete"
        );
        journal::mark_committing(session.catalog()?, &self.transaction_id)
    }

    pub fn seal(self, cancelled: &dyn Fn() -> bool) -> Result<SealedImport> {
        let total_plaintext = self.writer.total_plaintext_length();
        let container_version = self.writer.version().value();
        let mut container = self.writer.finish(Nonce::random()?, 1)?;
        container.sync()?;
        let ciphertext_size = container.length()?;

        let mut view = SealedTemporary {
            length: ciphertext_size,
            container,
        };
        let mut reader = StreamReader::open(&mut view, &self.object_key, &self.identity)?;
        let verified = reader.verify_complete_with(cancelled)?;
        ensure!(
            verified == total_plaintext,
            ObjectCorrupt,
            "the written container does not authenticate to the plaintext that was fed"
        );
        let final_commit = reader.read_final_commit()?;
        drop(reader);
        Ok(SealedImport {
            transaction_id: self.transaction_id,
            object_id: self.object_id,
            stream_id: self.stream_id,
            collection_id: self.collection_id,
            envelope: self.envelope,
            envelope_generation: self.envelope_generation,
            container: view.container,
            container_path_id: self.container_path_id,
            chunk_size: self.chunk_size,
            source: self.source,
            media: self.media,
            total_plaintext,
            container_version,
            ciphertext_size,
            final_commitment: *final_commit.ordered_chunk_commitment(),
        })
    }

    pub fn abandon(self, session: &mut Session) -> Result<()> {
        journal::mark_dead(session.catalog()?, &self.transaction_id)?;
        journal::destroy_envelope(session.catalog()?, &self.transaction_id)?;
        let container = self.writer.into_sink();
        container.discard()?;
        journal::close(session.catalog()?, &self.transaction_id)
    }
}

pub struct SealedImport {
    transaction_id: Id,
    object_id: Id,
    stream_id: Id,
    collection_id: Id,
    envelope: Vec<u8>,
    envelope_generation: u64,
    container: TemporaryContainer,
    container_path_id: Id,
    chunk_size: u32,
    source: SourceCapability,
    media: CanonicalMedia,
    total_plaintext: u64,
    container_version: u16,
    ciphertext_size: u64,
    final_commitment: [u8; 32],
}

impl SealedImport {
    #[must_use]
    pub const fn transaction_id(&self) -> Id {
        self.transaction_id
    }

    pub fn activate(
        self,
        session: &mut Session,
        content_type: &str,
        now_ms: u64,
        display: CopiedDisplay,
        retired: Option<(Id, Vec<crate::derived::SealedAsset>)>,
    ) -> Result<Id> {
        let CopiedDisplay {
            caption,
            favorite,
            capture_time,
        } = display;
        let store_id = session.object_store_id();
        self.container
            .commit(session.root_dir(), &store_id, &self.container_path_id)?;

        let capture = self.source.capture_time_ms;
        let activation = ObjectActivation {
            object: Object {
                object_id: self.object_id,
                object_generation: 1,
                collection_id: self.collection_id,
                primary_stream_id: self.stream_id,
                media_kind: self.media.media_class,
                capture_time_ms: capture_time
                    .map(|v| v.0)
                    .unwrap_or(capture.unwrap_or(now_ms)),
                import_time_ms: now_ms,
                capture_time_substituted: capture_time.map(|v| v.1).unwrap_or(capture.is_none()),
                plaintext_size: self.total_plaintext,
                width: self.media.width,
                height: self.media.height,
                duration_ms: self.media.duration_ms,
                favorite,
                state: ObjectState::Active,
                integrity_summary: IntegritySummary::CompleteVerified,
                thumbnail_ready: false,
                active_metadata_revision: 1,
            },
            stream: Stream {
                stream_id: self.stream_id,
                object_id: self.object_id,
                stream_kind: StreamKind::Original,
                stream_revision: 1,
                source_content_revision: 0,
                container_path_id: self.container_path_id,
                container_version: self.container_version,
                suite_id: SUITE_V1,
                ciphertext_size: self.ciphertext_size,
                plaintext_size: self.total_plaintext,
                chunk_size: self.chunk_size,
                complete_verified_ms: Some(now_ms),
                final_commitment: self.final_commitment,
            },
            envelope: self.envelope,
            envelope_generation: self.envelope_generation,
            metadata: MetadataRevision {
                object_id: self.object_id,
                revision: 1,
                active: true,
                record: Vec::new(),
                original_filename: self.source.original_filename,
                caption,
                content_type: content_type.to_owned(),
                capture_time_ms: capture,
                width: self.media.width,
                height: self.media.height,
                duration_ms: self.media.duration_ms,
            },
        };
        match retired {
            Some((retired, assets)) => {
                let rows: Vec<_> = assets
                    .iter()
                    .map(|sealed| (sealed.asset, sealed.stream.clone()))
                    .collect();
                store::activate_replacement(
                    session.catalog()?,
                    &activation,
                    &rows,
                    &retired,
                    now_ms,
                )?;
                for sealed in &assets {
                    journal::close(session.catalog()?, &sealed.transaction_id)?;
                }
            }
            None => store::activate_object(session.catalog()?, &activation)?,
        }
        journal::close(session.catalog()?, &self.transaction_id)?;
        Ok(self.object_id)
    }
}

pub fn sweep_orphan_temporaries(session: &Session) -> Result<usize> {
    let directory = session.root_dir().incoming(&session.object_store_id());
    let listing = match std::fs::read_dir(&directory) {
        Ok(listing) => listing,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(0),
        Err(_) => bail!(
            IoFailure,
            "the temporary container namespace could not be read"
        ),
    };
    let mut removed = 0;
    for entry in listing {
        let entry = entry.map_err(|_| {
            chur_core::err!(IoFailure, "a temporary container entry could not be read")
        })?;
        let Some(temp_path_id) = entry.file_name().to_str().and_then(parse_path_id) else {
            continue;
        };
        let is_file = entry
            .file_type()
            .map_err(|_| {
                chur_core::err!(IoFailure, "a temporary container entry could not be read")
            })?
            .is_file();
        if is_file
            && chur_catalog::deletion::is_orphan_temporary(session.catalog_ref()?, &temp_path_id)?
        {
            std::fs::remove_file(entry.path()).map_err(|_| {
                chur_core::err!(IoFailure, "a dead temporary container could not be deleted")
            })?;
            removed += 1;
        }
    }
    if removed > 0 {
        chur_catalog::paths::sync_directory(&directory)?;
    }
    Ok(removed)
}

fn parse_path_id(name: &str) -> Option<Id> {
    let digits = name.as_bytes();
    if digits.len() != 32 {
        return None;
    }
    let value = |digit: u8| match digit {
        b'0'..=b'9' => Some(digit - b'0'),
        b'a'..=b'f' => Some(digit - b'a' + 10),
        _ => None,
    };
    let mut bytes = [0u8; 16];
    for (byte, [high, low]) in bytes.iter_mut().zip(digits.as_chunks::<2>().0) {
        *byte = (value(*high)? << 4) | value(*low)?;
    }
    Id::from_slice(&bytes).ok()
}

pub fn reconcile(session: &mut Session) -> Result<usize> {
    let store_id = session.object_store_id();
    let root_dir = session.root_dir().clone();
    let mut killed = 0;

    for record in journal::dead(session.catalog_ref()?)? {
        finish_abandonment(session, &root_dir, &store_id, &record)?;
        killed += 1;
    }
    for record in journal::live(session.catalog_ref()?)? {
        if store::streams(session.catalog_ref()?, &record.object_id)?
            .iter()
            .any(|stream| {
                stream.stream_id == record.stream_id
                    && stream.container_path_id == record.temp_path_id
            })
        {
            journal::close(session.catalog()?, &record.transaction_id)?;
            continue;
        }
        journal::mark_dead(session.catalog()?, &record.transaction_id)?;
        finish_abandonment(session, &root_dir, &store_id, &record)?;
        killed += 1;
    }
    Ok(killed)
}

pub fn reconcile_one(session: &mut Session, id: &Id) -> Result<bool> {
    let record = journal::read(session.catalog_ref()?, id)?;
    if store::streams(session.catalog_ref()?, &record.object_id)?
        .iter()
        .any(|stream| {
            stream.stream_id == record.stream_id && stream.container_path_id == record.temp_path_id
        })
    {
        journal::close(session.catalog()?, id)?;
        return Ok(true);
    }
    journal::mark_dead(session.catalog()?, id)?;
    let root = session.root_dir().clone();
    let store = session.object_store_id();
    finish_abandonment(session, &root, &store, &record)?;
    Ok(false)
}

pub(crate) fn discard_retired_stream(session: &mut Session, stream_id: &Id) -> Result<()> {
    let record = journal::read(session.catalog_ref()?, stream_id)?;
    let root = session.root_dir().clone();
    let store = session.object_store_id();
    finish_abandonment(session, &root, &store, &record)
}

fn finish_abandonment(
    session: &mut Session,
    root_dir: &chur_catalog::paths::VaultRoot,
    store_id: &Id,
    record: &ImportTransaction,
) -> Result<()> {
    if record.envelope_body.is_some() {
        journal::destroy_envelope(session.catalog()?, &record.transaction_id)?;
    }
    let path = root_dir.temporary_container(store_id, &record.temp_path_id);
    if path.exists() {
        std::fs::remove_file(&path)
            .map_err(|_| chur_core::err!(IoFailure, "a dead container could not be deleted"))?;
    }
    let committed = root_dir.container(store_id, &record.temp_path_id);
    if committed.exists() {
        std::fs::remove_file(&committed)
            .map_err(|_| chur_core::err!(IoFailure, "a dead container could not be deleted"))?;
    }
    journal::close(session.catalog()?, &record.transaction_id)
}

pub fn resume_offset(
    session: &Session,
    transaction_id: &Id,
    reserved_record_valid: bool,
) -> Result<Option<u64>> {
    let record = journal::read(session.catalog_ref()?, transaction_id)?;
    Ok(
        match journal::resume_decision(&record, reserved_record_valid) {
            Resume::RestartFromManifest => Some(0),
            Resume::ContinueAfter(index) => {
                let next = (index + 1)
                    .checked_mul(u64::from(record.chunk_size))
                    .ok_or_else(|| chur_core::err!(ObjectCorrupt, "the resume offset overflows"))?;
                match record.expected_length {
                    Some(length) if next <= length => Some(next),
                    _ => None,
                }
            }
            Resume::Dead => None,
        },
    )
}

pub fn import_bytes(
    session: &mut Session,
    source: SourceCapability,
    media: CanonicalMedia,
    content_type: &str,
    plaintext: &Zeroizing<Vec<u8>>,
    now_ms: u64,
) -> Result<Id> {
    let mut import = begin(session, source, media, now_ms)?;
    let chunk = usize::try_from(import.chunk_size())
        .map_err(|_| chur_core::err!(InternalFailure, "the chunk size exceeds a usize"))?;
    if plaintext.is_empty() && media.media_class != MediaClass::Opaque {
        import.abandon(session)?;
        bail!(InvalidInput, "an object carries at least one byte");
    }
    for piece in plaintext.chunks(chunk) {
        if let Err(error) = import.write(session, piece) {
            import.abandon(session)?;
            return Err(error);
        }
    }
    import.commit(session, content_type, now_ms)
}

pub fn stream_into(
    mut import: Import,
    session: &mut Session,
    source: &mut impl std::io::Read,
    content_type: &str,
    now_ms: u64,
    progress: &mut impl Progress,
) -> Result<Id> {
    let chunk = usize::try_from(import.chunk_size())
        .map_err(|_| chur_core::err!(InternalFailure, "the chunk size exceeds a usize"))?;
    let mut buffer = Zeroizing::new(vec![0u8; chunk]);
    let mut processed = 0u64;
    loop {
        if progress.cancelled() {
            import.abandon(session)?;
            return Err(progress::cancelled("the import was cancelled"));
        }
        let mut filled = 0usize;
        while filled < chunk {
            let read = match source.read(&mut buffer[filled..]) {
                Ok(read) => read,
                Err(_) => {
                    import.abandon(session)?;
                    if progress.cancelled() {
                        return Err(progress::cancelled("the import was cancelled"));
                    }
                    return Err(chur_core::err!(
                        IoFailure,
                        "the import source could not be read"
                    ));
                }
            };
            if read == 0 {
                break;
            }
            filled += read;
        }
        if progress.cancelled() {
            import.abandon(session)?;
            return Err(progress::cancelled("the import was cancelled"));
        }
        if filled == 0 {
            break;
        }
        if let Err(error) = import.write(session, &buffer[..filled]) {
            import.abandon(session)?;
            return Err(error);
        }
        processed += filled as u64;
        progress.advance(processed);
        if filled < chunk {
            break;
        }
    }
    if import
        .source
        .known_length
        .is_some_and(|length| processed < length)
    {
        import.abandon(session)?;
        bail!(
            IoFailure,
            "the import source ended before its reported length"
        );
    }
    if progress.cancelled() {
        import.abandon(session)?;
        return Err(progress::cancelled("the import was cancelled"));
    }
    if processed == 0 && import.media.media_class != MediaClass::Opaque {
        import.abandon(session)?;
        bail!(InvalidInput, "an object carries at least one byte");
    }
    import.commit_with_display_checked(
        session,
        content_type,
        now_ms,
        CopiedDisplay {
            caption: None,
            favorite: false,
            capture_time: None,
        },
        &|| progress.cancelled(),
    )
}
