use chur_catalog::journal::{self, ImportTransaction, Stage};
use chur_catalog::model::{DerivedAsset, Stream};
use chur_catalog::store;
use chur_catalog::vault::Session;
use chur_core::{Id, Result, ensure, limits::media as media_bounds};
use chur_crypto::{Key, Nonce, random};
use chur_format::constants::{MediaClass, ObjectState, SUITE_V1, StreamKind};
use chur_format::container::{
    CanonicalManifest, ContainerVersion, ContainerWriter, MediaProperties, StreamIdentity,
    StreamReader,
};
use chur_format::waveform::Waveform;
use zeroize::Zeroizing;

use crate::import::DEFAULT_CHUNK_SIZE;
use crate::keys;
use crate::store::{ContainerFile, TemporaryContainer};

pub const GENERATOR_PROFILE_V1: u32 = 1;

pub const COMPATIBLE_VIDEO_PROFILE_V1: u32 = 2;

pub const VIDEO_STORYBOARD_PROFILE_V1: u32 = 3;

#[must_use]
pub const fn long_edge(kind: StreamKind) -> Option<u32> {
    match kind {
        StreamKind::ThumbnailSmall => Some(media_bounds::THUMBNAIL_SMALL_EDGE),
        StreamKind::GridPreview => Some(media_bounds::GRID_PREVIEW_EDGE),
        StreamKind::ScreenPreview => Some(media_bounds::SCREEN_PREVIEW_EDGE),
        StreamKind::VideoPoster => Some(media_bounds::VIDEO_POSTER_EDGE),
        StreamKind::VideoStoryboard => Some(640),
        StreamKind::AudioWaveform => None,
        _ => None,
    }
}

pub fn put(
    session: &mut Session,
    object_id: &Id,
    kind: StreamKind,
    width: u32,
    height: u32,
    bytes: &Zeroizing<Vec<u8>>,
    now_ms: u64,
) -> Result<Id> {
    check_asset(kind, width, height, bytes)?;
    let object = store::object(session.catalog_ref()?, object_id)?;
    ensure!(
        object.state == ObjectState::Active,
        NotFound,
        "the object is not listable"
    );
    check_video_asset(kind, object.media_kind, width, height, bytes)?;
    let source_content_revision = object.object_generation.try_into().map_err(|_| {
        chur_core::err!(
            ResourceLimitExceeded,
            "the object generation exceeds a content revision"
        )
    })?;
    let object_key = keys::object_key(session, object_id)?;

    let existing = store::streams(session.catalog_ref()?, object_id)?;
    let stream_revision = existing
        .iter()
        .filter(|stream| stream.stream_kind == kind)
        .map(|stream| stream.stream_revision)
        .max()
        .map_or(1, |current| current + 1);
    let sealed = seal(
        session,
        object_id,
        &object_key,
        source_content_revision,
        stream_revision,
        kind,
        width,
        height,
        object.duration_ms,
        bytes,
        now_ms,
    )?;
    let superseded = store::put_derived_asset(session.catalog()?, &sealed.asset, &sealed.stream)?;
    journal::close(session.catalog()?, &sealed.transaction_id)?;
    let store_id = session.object_store_id();
    for container in &superseded {
        crate::store::unlink_container(session.root_dir(), &store_id, container)?;
    }
    Ok(sealed.stream.stream_id)
}

pub struct SealedAsset {
    pub(crate) asset: DerivedAsset,
    pub(crate) stream: Stream,
    pub(crate) transaction_id: Id,
}

impl SealedAsset {
    #[must_use]
    pub const fn transaction_id(&self) -> Id {
        self.transaction_id
    }
}

pub fn seal_for_import(
    session: &mut Session,
    import: &crate::import::Import,
    kind: StreamKind,
    width: u32,
    height: u32,
    bytes: &Zeroizing<Vec<u8>>,
    now_ms: u64,
) -> Result<SealedAsset> {
    check_asset(kind, width, height, bytes)?;
    let media = import.media();
    check_video_asset(kind, media.media_class, width, height, bytes)?;
    seal(
        session,
        &import.object_id(),
        import.object_key(),
        1,
        1,
        kind,
        width,
        height,
        media.duration_ms,
        bytes,
        now_ms,
    )
}

fn check_video_asset(
    kind: StreamKind,
    media_class: MediaClass,
    width: u32,
    height: u32,
    bytes: &[u8],
) -> Result<()> {
    if kind == StreamKind::CompatibleVideo {
        ensure!(
            media_class == MediaClass::Video,
            InvalidInput,
            "a viewing copy requires a video original"
        );
        ensure!(
            width > 0
                && height > 0
                && width.max(height) <= 1280
                && width.min(height) <= 720
                && bytes.len() <= 32 * 1024 * 1024,
            ResourceLimitExceeded,
            "the viewing copy exceeds its dimensions or byte bound"
        );
    }
    if kind == StreamKind::VideoStoryboard {
        ensure!(
            media_class == MediaClass::Video,
            InvalidInput,
            "a timeline requires a video original"
        );
        ensure!(
            width == 640 && height == 270 && bytes.len() <= 2 * 1024 * 1024,
            ResourceLimitExceeded,
            "the timeline exceeds its fixed atlas bounds"
        );
    }
    Ok(())
}

fn check_asset(kind: StreamKind, width: u32, height: u32, bytes: &[u8]) -> Result<()> {
    ensure!(
        kind != StreamKind::Original,
        InvalidInput,
        "an original is a stream, not a derived asset"
    );
    ensure!(
        !bytes.is_empty(),
        InvalidInput,
        "a derived asset carries at least one byte"
    );
    if let Some(edge) = long_edge(kind) {
        ensure!(
            width.max(height) <= edge,
            ResourceLimitExceeded,
            "the derivative exceeds the §12 long-edge target for its kind"
        );
    }
    if kind == StreamKind::AudioWaveform {
        Waveform::decode(bytes)?;
    }
    Ok(())
}

#[expect(
    clippy::too_many_arguments,
    reason = "the stream identity, its key, and the asset fields are all inputs"
)]
fn seal(
    session: &mut Session,
    object_id: &Id,
    object_key: &Key,
    source_content_revision: u32,
    stream_revision: u32,
    kind: StreamKind,
    width: u32,
    height: u32,
    duration_ms: u64,
    bytes: &Zeroizing<Vec<u8>>,
    now_ms: u64,
) -> Result<SealedAsset> {
    let stream_id = random::id()?;
    let identity = StreamIdentity {
        object_id: *object_id,
        stream_id,
        stream_kind: kind,
        stream_revision,
    };
    let properties = if kind == StreamKind::CompatibleVideo {
        MediaProperties::new(MediaClass::Video, width, height, duration_ms)?
    } else if width == 0 && height == 0 {
        MediaProperties::opaque()
    } else {
        MediaProperties::new(MediaClass::Image, width, height, 0)?
    };
    let nonce_prefix = random::array::<16>()?;
    let manifest = CanonicalManifest::new(
        identity,
        Some(source_content_revision),
        DEFAULT_CHUNK_SIZE,
        nonce_prefix,
        1,
        properties,
    )?;

    let temp_path_id = random::id()?;
    let container_path_id = temp_path_id;
    let transaction_id = random::id()?;
    journal::open(
        session.catalog()?,
        &ImportTransaction {
            transaction_id,
            temp_path_id,
            object_id: *object_id,
            stream_id,
            stream_kind: kind,
            stream_revision,
            envelope_generation: 1,
            envelope_body: None,
            nonce_prefix,
            chunk_size: DEFAULT_CHUNK_SIZE,
            manifest_length: manifest.record_length(),
            reserved_index: None,
            expected_length: Some(bytes.len() as u64),
            source_seekable: false,
            stage: Stage::Opening,
            opened_ms: now_ms,
        },
    )?;
    let written = (|| {
        session.admit_container_version(ContainerVersion::CURRENT.value())?;
        let store_id = session.object_store_id();
        let mut temporary = TemporaryContainer::open(session.root_dir(), &store_id, &temp_path_id)?;
        temporary.truncate_to(0)?;
        let mut writer = ContainerWriter::start(temporary, object_key, manifest, Nonce::random()?)?;
        writer.sink_mut().sync()?;
        journal::mark_manifest_durable(session.catalog()?, &transaction_id)?;
        let chunk = usize::try_from(DEFAULT_CHUNK_SIZE)
            .map_err(|_| chur_core::err!(InternalFailure, "the chunk size exceeds a usize"))?;
        for piece in bytes.chunks(chunk) {
            journal::reserve_chunk(session.catalog()?, &transaction_id, writer.chunk_count())?;
            writer.write_chunk(piece)?;
            writer.sink_mut().sync()?;
        }
        while writer.padding_pending() {
            journal::reserve_chunk(session.catalog()?, &transaction_id, writer.chunk_count())?;
            writer.write_padding_chunk()?;
            writer.sink_mut().sync()?;
        }
        journal::mark_committing(session.catalog()?, &transaction_id)?;
        let plaintext_size = writer.total_plaintext_length();
        let container_version = writer.version().value();
        let mut container = writer.finish(Nonce::random()?, 1)?;
        container.sync()?;
        let ciphertext_size = container.length()?;
        container.commit(session.root_dir(), &store_id, &container_path_id)?;

        let file = ContainerFile::open(session.root_dir(), &store_id, &container_path_id)?;
        let mut reader = StreamReader::open(file, object_key, &identity)?;
        let verified = reader.verify_complete()?;
        ensure!(
            verified == plaintext_size,
            ObjectCorrupt,
            "the written derivative does not authenticate to the bytes that were fed"
        );
        let commitment = *reader.read_final_commit()?.ordered_chunk_commitment();
        drop(reader);

        Ok((
            commitment,
            plaintext_size,
            container_version,
            ciphertext_size,
        ))
    })();
    let (commitment, plaintext_size, container_version, ciphertext_size) = match written {
        Ok(written) => written,
        Err(error) => {
            let _ = crate::import::reconcile_one(session, &transaction_id);
            return Err(error);
        }
    };
    let chunk_size = DEFAULT_CHUNK_SIZE;

    Ok(SealedAsset {
        asset: DerivedAsset {
            object_id: *object_id,
            kind,
            source_content_revision,
            asset_revision: stream_revision,
            generator_profile: if kind == StreamKind::CompatibleVideo {
                COMPATIBLE_VIDEO_PROFILE_V1
            } else if kind == StreamKind::VideoStoryboard {
                VIDEO_STORYBOARD_PROFILE_V1
            } else {
                GENERATOR_PROFILE_V1
            },
            stream_id,
        },
        stream: Stream {
            stream_id,
            object_id: *object_id,
            stream_kind: kind,
            stream_revision,
            source_content_revision,
            container_path_id,
            container_version,
            suite_id: SUITE_V1,
            ciphertext_size,
            plaintext_size,
            chunk_size,
            complete_verified_ms: Some(now_ms),
            final_commitment: commitment,
        },
        transaction_id,
    })
}

pub fn read(session: &Session, object_id: &Id, kind: StreamKind) -> Result<Zeroizing<Vec<u8>>> {
    ensure!(
        kind != StreamKind::Original,
        InvalidInput,
        "an original is read through the range reader"
    );
    let mut reader = crate::reader::open(session, object_id, kind)?;
    let size = reader.size();
    reader.read_range(0, size)
}

#[must_use]
pub fn needs(kind: StreamKind, media_class: MediaClass, width: u32, height: u32) -> bool {
    match kind {
        StreamKind::VideoPoster => media_class == MediaClass::Video,
        StreamKind::AudioWaveform => media_class == MediaClass::Audio,
        StreamKind::ThumbnailSmall => matches!(
            media_class,
            MediaClass::Image | MediaClass::Video | MediaClass::Audio
        ),
        StreamKind::GridPreview | StreamKind::ScreenPreview if media_class == MediaClass::Audio => {
            true
        }
        _ => match long_edge(kind) {
            None => false,
            Some(edge) => media_class == MediaClass::Image && width.max(height) > edge,
        },
    }
}
