use std::io::Write;

use zeroize::Zeroizing;

use chur_core::limits::{COMMITMENT_LEN, ID_LEN, NONCE_LEN, TAG_LEN, container as bounds};
use chur_core::status::ChurStatus;
use chur_core::{Error, Id, Result, bail, ensure};
use chur_crypto::aead::{self, Nonce};
use chur_crypto::commit::{self, Commitment, Committer};
use chur_crypto::kdf::{self, Context, Label};
use chur_crypto::secret::Key;
use chur_crypto::tuple::{Tuple, tag};

use crate::codec::{Reader, Writer};
use crate::constants::{
    CHUNK_RECORD_PROFILE_V1, COMMITMENT_PROFILE_V1, CONTAINER_VERSION_V1, CONTAINER_VERSION_V2,
    ContainerRecordType, ENCODING_PROFILE_V1, FLAGS_V1, MAGIC_OBJECT, MediaClass,
    RECORD_VERSION_V1, RESERVED_V1, SUITE_V1, StreamKind,
};

pub const NONCE_PREFIX_LEN: usize = 16;

const AFTER_PREAMBLE: u64 = bounds::PREAMBLE_LEN as u64;

fn corrupt(context: &'static str) -> Error {
    Error::new(ChurStatus::ObjectCorrupt, context)
}

fn record_id(bytes: [u8; ID_LEN]) -> Result<Id> {
    Id::new(bytes).map_err(|_| corrupt("a sealed record carries the reserved all-zero identifier"))
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ContainerVersion {
    V1,
    V2,
}

impl ContainerVersion {
    pub const CURRENT: Self = Self::V2;

    #[must_use]
    pub const fn value(self) -> u16 {
        match self {
            Self::V1 => CONTAINER_VERSION_V1,
            Self::V2 => CONTAINER_VERSION_V2,
        }
    }

    #[must_use]
    pub const fn from_value(value: u16) -> Option<Self> {
        match value {
            CONTAINER_VERSION_V1 => Some(Self::V1),
            CONTAINER_VERSION_V2 => Some(Self::V2),
            _ => None,
        }
    }

    #[must_use]
    pub const fn is_padded(self) -> bool {
        matches!(self, Self::V2)
    }
}

pub const PADDING_BUCKET_MIN: u64 = 4_096;

pub const PADDING_POWER_LIMIT: u64 = 1_048_576;

#[must_use]
pub const fn padded_length(plaintext_length: u64) -> u64 {
    if plaintext_length == 0 {
        return 0;
    }
    let exponent = u64::BITS - (plaintext_length - 1).leading_zeros();
    if exponent <= PADDING_POWER_LIMIT.trailing_zeros() {
        let power = 1u64 << exponent;
        return if power < PADDING_BUCKET_MIN {
            PADDING_BUCKET_MIN
        } else {
            power
        };
    }
    let mut step_exponent = exponent - 5;
    if step_exponent < PADDING_POWER_LIMIT.trailing_zeros() {
        step_exponent = PADDING_POWER_LIMIT.trailing_zeros();
    }
    let step = 1u64 << step_exponent;
    plaintext_length.div_ceil(step).saturating_mul(step)
}

#[must_use]
pub const fn padded_chunk_count(plaintext_length: u64, chunk_size: u32) -> u64 {
    padded_length(plaintext_length).div_ceil(chunk_size as u64)
}

fn check_padding(plaintext: &[u8], chunk_start: u64, object_length: u64) -> Result<usize> {
    let object_bytes = usize::try_from(object_length.saturating_sub(chunk_start))
        .map_or(plaintext.len(), |value| value.min(plaintext.len()));
    let padding = &plaintext[object_bytes..];
    ensure!(
        padding.iter().fold(0u8, |acc, byte| acc | byte) == 0,
        ObjectCorrupt,
        "the bucket padding is not the canonical zero bytes"
    );
    Ok(object_bytes)
}

fn stored_length(commit: &CanonicalFinalCommit, chunk_size: u32) -> Result<u64> {
    if commit.chunk_count == 0 {
        return Ok(0);
    }
    (commit.chunk_count - 1)
        .checked_mul(u64::from(chunk_size))
        .and_then(|full| full.checked_add(u64::from(commit.last_chunk_plaintext_length)))
        .ok_or_else(|| corrupt("stored stream length overflows u64"))
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PublicPreamble {
    container_version: ContainerVersion,
    manifest_record_length: u32,
}

impl PublicPreamble {
    pub const LEN: usize = bounds::PREAMBLE_LEN;

    pub fn new(container_version: ContainerVersion, manifest_record_length: u32) -> Result<Self> {
        ensure!(
            (bounds::MANIFEST_RECORD_MIN..=bounds::MANIFEST_RECORD_MAX)
                .contains(&manifest_record_length),
            ObjectCorrupt,
            "manifest record length is outside the v1 bound"
        );
        Ok(Self {
            container_version,
            manifest_record_length,
        })
    }

    #[must_use]
    pub const fn container_version(&self) -> ContainerVersion {
        self.container_version
    }

    #[must_use]
    pub const fn manifest_record_length(&self) -> u32 {
        self.manifest_record_length
    }

    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut writer = Writer::with_capacity(Self::LEN);
        writer
            .fixed(&MAGIC_OBJECT)
            .u16(self.container_version.value())
            .u16(ENCODING_PROFILE_V1)
            .u16(SUITE_V1)
            .u16(FLAGS_V1)
            .u32(Self::LEN as u32)
            .u32(self.manifest_record_length)
            .u16(CHUNK_RECORD_PROFILE_V1)
            .u16(RESERVED_V1);
        debug_assert_eq!(writer.len(), Self::LEN);
        writer.finish()
    }

    pub fn decode(bytes: &[u8]) -> Result<Self> {
        let mut reader = Reader::new(bytes, ChurStatus::ObjectCorrupt);
        reader.constant(
            &MAGIC_OBJECT,
            ChurStatus::ObjectCorrupt,
            "wrong container magic",
        )?;
        let container_version = ContainerVersion::from_value(reader.u16()?).ok_or_else(|| {
            Error::new(
                ChurStatus::UnsupportedVersion,
                "container version is not supported",
            )
        })?;
        ensure!(
            reader.u16()? == ENCODING_PROFILE_V1,
            UnsupportedVersion,
            "canonical encoding profile is not supported"
        );
        ensure!(
            reader.u16()? == SUITE_V1,
            UnsupportedSuite,
            "container suite is not supported"
        );
        ensure!(
            reader.u16()? == FLAGS_V1,
            ObjectCorrupt,
            "container flags are not the v1 value"
        );
        ensure!(
            reader.u32()? == Self::LEN as u32,
            ObjectCorrupt,
            "public header length is not 28"
        );
        let manifest_record_length = reader.u32()?;
        ensure!(
            reader.u16()? == CHUNK_RECORD_PROFILE_V1,
            UnsupportedVersion,
            "chunk record profile is not supported"
        );
        ensure!(
            reader.u16()? == RESERVED_V1,
            ObjectCorrupt,
            "container reserved field is not zero"
        );
        reader.finish()?;
        Self::new(container_version, manifest_record_length)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MediaProperties {
    media_class: MediaClass,
    pixel_width: u32,
    pixel_height: u32,
    duration_ms: u64,
}

impl MediaProperties {
    pub const LEN: usize = 17;

    pub fn new(
        media_class: MediaClass,
        pixel_width: u32,
        pixel_height: u32,
        duration_ms: u64,
    ) -> Result<Self> {
        if !media_class.has_pixels() {
            ensure!(
                pixel_width == 0 && pixel_height == 0,
                ObjectCorrupt,
                "media class carries no pixel dimensions but they are non-zero"
            );
        }
        if !media_class.has_duration() {
            ensure!(
                duration_ms == 0,
                ObjectCorrupt,
                "media class carries no duration but it is non-zero"
            );
        }
        Ok(Self {
            media_class,
            pixel_width,
            pixel_height,
            duration_ms,
        })
    }

    #[must_use]
    pub const fn opaque() -> Self {
        Self {
            media_class: MediaClass::Opaque,
            pixel_width: 0,
            pixel_height: 0,
            duration_ms: 0,
        }
    }

    #[must_use]
    pub const fn media_class(&self) -> MediaClass {
        self.media_class
    }

    #[must_use]
    pub const fn pixel_width(&self) -> u32 {
        self.pixel_width
    }

    #[must_use]
    pub const fn pixel_height(&self) -> u32 {
        self.pixel_height
    }

    #[must_use]
    pub const fn duration_ms(&self) -> u64 {
        self.duration_ms
    }

    fn write(&self, writer: &mut Writer) {
        writer
            .u8(self.media_class.value())
            .u32(self.pixel_width)
            .u32(self.pixel_height)
            .u64(self.duration_ms);
    }

    fn read(reader: &mut Reader<'_>) -> Result<Self> {
        let class = MediaClass::from_value(reader.u8()?)
            .ok_or_else(|| corrupt("manifest media class is unallocated"))?;
        let pixel_width = reader.u32()?;
        let pixel_height = reader.u32()?;
        let duration_ms = reader.u64()?;
        Self::new(class, pixel_width, pixel_height, duration_ms)
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CanonicalManifest {
    object_id: Id,
    stream_id: Id,
    stream_kind: StreamKind,
    stream_revision: u32,
    source_content_revision: Option<u32>,
    chunk_size: u32,
    nonce_prefix: [u8; NONCE_PREFIX_LEN],
    manifest_generation: u64,
    media_properties: MediaProperties,
}

impl CanonicalManifest {
    pub const LEN_ORIGINAL: usize = bounds::CANONICAL_MANIFEST_ORIGINAL_LEN;
    pub const LEN_DERIVED: usize = bounds::CANONICAL_MANIFEST_DERIVED_LEN;

    #[must_use]
    pub const fn record_length(&self) -> u32 {
        (NONCE_LEN + self.len() + TAG_LEN) as u32
    }

    pub fn new(
        identity: StreamIdentity,
        source_content_revision: Option<u32>,
        chunk_size: u32,
        nonce_prefix: [u8; NONCE_PREFIX_LEN],
        manifest_generation: u64,
        media_properties: MediaProperties,
    ) -> Result<Self> {
        ensure!(
            source_content_revision.is_some() == identity.stream_kind.is_derived(),
            ObjectCorrupt,
            "source content revision is not present exactly for a derived kind"
        );
        ensure!(
            identity.stream_revision >= 1,
            ObjectCorrupt,
            "stream revision starts at 1"
        );
        check_chunk_size(chunk_size)?;
        Ok(Self {
            object_id: identity.object_id,
            stream_id: identity.stream_id,
            stream_kind: identity.stream_kind,
            stream_revision: identity.stream_revision,
            source_content_revision,
            chunk_size,
            nonce_prefix,
            manifest_generation,
            media_properties,
        })
    }

    #[must_use]
    pub const fn len(&self) -> usize {
        if self.stream_kind.is_derived() {
            Self::LEN_DERIVED
        } else {
            Self::LEN_ORIGINAL
        }
    }

    #[must_use]
    pub const fn is_empty(&self) -> bool {
        false
    }

    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut writer = Writer::with_capacity(self.len());
        writer
            .id(&self.object_id)
            .id(&self.stream_id)
            .u8(self.stream_kind.value())
            .u32(self.stream_revision);
        match self.source_content_revision {
            Some(revision) => {
                writer.presence(true).u32(revision);
            }
            None => {
                writer.presence(false);
            }
        }
        writer
            .u32(self.chunk_size)
            .fixed(&self.nonce_prefix)
            .u64(self.manifest_generation);
        self.media_properties.write(&mut writer);
        writer.u16(COMMITMENT_PROFILE_V1);
        debug_assert_eq!(writer.len(), self.len());
        writer.finish()
    }

    pub fn decode(bytes: &[u8]) -> Result<Self> {
        let mut reader = Reader::new(bytes, ChurStatus::ObjectCorrupt);
        let object_id = record_id(reader.fixed()?)?;
        let stream_id = record_id(reader.fixed()?)?;
        let stream_kind = StreamKind::from_value(reader.u8()?)
            .ok_or_else(|| corrupt("manifest stream kind is unallocated"))?;
        let stream_revision = reader.u32()?;
        let source_content_revision = if reader.presence()? {
            Some(reader.u32()?)
        } else {
            None
        };
        let chunk_size = reader.u32()?;
        let nonce_prefix = reader.fixed::<NONCE_PREFIX_LEN>()?;
        let manifest_generation = reader.u64()?;
        let media_properties = MediaProperties::read(&mut reader)?;
        ensure!(
            reader.u16()? == COMMITMENT_PROFILE_V1,
            UnsupportedVersion,
            "manifest commitment profile is not supported"
        );
        reader.finish()?;
        Self::new(
            StreamIdentity {
                object_id,
                stream_id,
                stream_kind,
                stream_revision,
            },
            source_content_revision,
            chunk_size,
            nonce_prefix,
            manifest_generation,
            media_properties,
        )
    }

    #[must_use]
    pub const fn object_id(&self) -> &Id {
        &self.object_id
    }

    #[must_use]
    pub const fn stream_id(&self) -> &Id {
        &self.stream_id
    }

    #[must_use]
    pub const fn stream_kind(&self) -> StreamKind {
        self.stream_kind
    }

    #[must_use]
    pub const fn stream_revision(&self) -> u32 {
        self.stream_revision
    }

    #[must_use]
    pub const fn source_content_revision(&self) -> Option<u32> {
        self.source_content_revision
    }

    #[must_use]
    pub const fn chunk_size(&self) -> u32 {
        self.chunk_size
    }

    #[must_use]
    pub const fn nonce_prefix(&self) -> &[u8; NONCE_PREFIX_LEN] {
        &self.nonce_prefix
    }

    #[must_use]
    pub const fn manifest_generation(&self) -> u64 {
        self.manifest_generation
    }

    #[must_use]
    pub const fn media_properties(&self) -> &MediaProperties {
        &self.media_properties
    }

    #[must_use]
    pub fn aad(&self) -> Vec<u8> {
        Tuple::new(tag::OBJECT_MANIFEST_AAD)
            .id(&self.object_id)
            .id(&self.stream_id)
            .u8(self.stream_kind.value())
            .u32(self.stream_revision)
            .u16(SUITE_V1)
            .finish()
    }

    #[must_use]
    pub fn key_context(&self) -> Context {
        Context::container_stream(
            &self.object_id,
            &self.stream_id,
            self.stream_kind.value(),
            self.stream_revision,
        )
    }
}

fn check_chunk_size(chunk_size: u32) -> Result<()> {
    ensure!(
        (bounds::CHUNK_SIZE_MIN..=bounds::CHUNK_SIZE_MAX).contains(&chunk_size),
        ObjectCorrupt,
        "chunk size is outside the v1 range"
    );
    ensure!(
        chunk_size.is_multiple_of(bounds::CHUNK_SIZE_MULTIPLE),
        ObjectCorrupt,
        "chunk size is not a whole multiple of 4096"
    );
    Ok(())
}

#[must_use]
pub fn manifest_commitment(manifest_nonce: &Nonce, ciphertext_and_tag: &[u8]) -> Commitment {
    commit::commit(
        tag::OBJECT_MANIFEST_COMMITMENT,
        &[manifest_nonce.as_bytes(), ciphertext_and_tag],
    )
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ChunkHeader {
    chunk_index: u64,
    plaintext_length: u32,
    ciphertext_length: u32,
}

impl ChunkHeader {
    pub const LEN: usize = bounds::CHUNK_HEADER_LEN;

    pub fn new(chunk_index: u64, plaintext_length: u32) -> Result<Self> {
        let ciphertext_length = plaintext_length
            .checked_add(TAG_LEN as u32)
            .ok_or_else(|| corrupt("chunk ciphertext length overflows u32"))?;
        Ok(Self {
            chunk_index,
            plaintext_length,
            ciphertext_length,
        })
    }

    #[must_use]
    pub const fn chunk_index(&self) -> u64 {
        self.chunk_index
    }

    #[must_use]
    pub const fn plaintext_length(&self) -> u32 {
        self.plaintext_length
    }

    #[must_use]
    pub const fn ciphertext_length(&self) -> u32 {
        self.ciphertext_length
    }

    #[must_use]
    pub const fn record_length(&self) -> u64 {
        Self::LEN as u64 + self.ciphertext_length as u64
    }

    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut writer = Writer::with_capacity(Self::LEN);
        writer
            .u8(ContainerRecordType::Chunk.value())
            .u8(RECORD_VERSION_V1)
            .u16(RESERVED_V1)
            .u64(self.chunk_index)
            .u32(self.plaintext_length)
            .u32(self.ciphertext_length);
        debug_assert_eq!(writer.len(), Self::LEN);
        writer.finish()
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct FinalCommitHeader {
    commit_ciphertext_length: u32,
    commit_nonce: Nonce,
}

impl FinalCommitHeader {
    const LEN: usize = bounds::COMMIT_HEADER_LEN;

    fn encode(&self) -> Vec<u8> {
        let mut writer = Writer::with_capacity(Self::LEN);
        writer
            .u8(ContainerRecordType::FinalCommit.value())
            .u8(RECORD_VERSION_V1)
            .u16(RESERVED_V1)
            .u32(self.commit_ciphertext_length)
            .fixed(self.commit_nonce.as_bytes());
        debug_assert_eq!(writer.len(), Self::LEN);
        writer.finish()
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CanonicalFinalCommit {
    object_id: Id,
    stream_id: Id,
    stream_revision: u32,
    manifest_commitment: Commitment,
    chunk_count: u64,
    total_plaintext_length: u64,
    last_chunk_plaintext_length: u32,
    ordered_chunk_commitment: Commitment,
    commit_generation: u64,
}

impl CanonicalFinalCommit {
    pub const LEN: usize = bounds::CANONICAL_FINAL_COMMIT_LEN;

    #[must_use]
    pub const fn len(&self) -> usize {
        Self::LEN
    }

    #[must_use]
    pub const fn is_empty(&self) -> bool {
        false
    }

    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut writer = Writer::with_capacity(Self::LEN);
        writer
            .id(&self.object_id)
            .id(&self.stream_id)
            .u32(self.stream_revision)
            .fixed(&self.manifest_commitment)
            .u64(self.chunk_count)
            .u64(self.total_plaintext_length)
            .u32(self.last_chunk_plaintext_length)
            .fixed(&self.ordered_chunk_commitment)
            .u64(self.commit_generation);
        debug_assert_eq!(writer.len(), Self::LEN);
        writer.finish()
    }

    pub fn decode(bytes: &[u8]) -> Result<Self> {
        let mut reader = Reader::new(bytes, ChurStatus::ObjectCorrupt);
        let object_id = record_id(reader.fixed()?)?;
        let stream_id = record_id(reader.fixed()?)?;
        let stream_revision = reader.u32()?;
        let manifest_commitment = reader.fixed::<COMMITMENT_LEN>()?;
        let chunk_count = reader.u64()?;
        let total_plaintext_length = reader.u64()?;
        let last_chunk_plaintext_length = reader.u32()?;
        let ordered_chunk_commitment = reader.fixed::<COMMITMENT_LEN>()?;
        let commit_generation = reader.u64()?;
        reader.finish()?;
        ensure!(
            chunk_count <= bounds::CHUNK_COUNT_MAX,
            ObjectCorrupt,
            "chunk count exceeds the v1 maximum"
        );
        ensure!(
            total_plaintext_length <= bounds::TOTAL_PLAINTEXT_MAX,
            ObjectCorrupt,
            "total plaintext length exceeds the v1 maximum"
        );
        Ok(Self {
            object_id,
            stream_id,
            stream_revision,
            manifest_commitment,
            chunk_count,
            total_plaintext_length,
            last_chunk_plaintext_length,
            ordered_chunk_commitment,
            commit_generation,
        })
    }

    #[must_use]
    pub const fn chunk_count(&self) -> u64 {
        self.chunk_count
    }

    #[must_use]
    pub const fn total_plaintext_length(&self) -> u64 {
        self.total_plaintext_length
    }

    #[must_use]
    pub const fn last_chunk_plaintext_length(&self) -> u32 {
        self.last_chunk_plaintext_length
    }

    #[must_use]
    pub const fn manifest_commitment(&self) -> &Commitment {
        &self.manifest_commitment
    }

    #[must_use]
    pub const fn ordered_chunk_commitment(&self) -> &Commitment {
        &self.ordered_chunk_commitment
    }

    #[must_use]
    pub const fn commit_generation(&self) -> u64 {
        self.commit_generation
    }
}

fn final_commit_aad(
    object_id: &Id,
    stream_id: &Id,
    stream_kind: StreamKind,
    stream_revision: u32,
    manifest_commitment: &Commitment,
) -> Vec<u8> {
    Tuple::new(tag::OBJECT_FINAL_COMMIT_AAD)
        .id(object_id)
        .id(stream_id)
        .u8(stream_kind.value())
        .u32(stream_revision)
        .fixed(manifest_commitment)
        .u16(SUITE_V1)
        .finish()
}

fn chunk_aad(
    version: ContainerVersion,
    manifest: &CanonicalManifest,
    manifest_commitment: &Commitment,
    chunk_index: u64,
    plaintext_length: u32,
) -> Vec<u8> {
    Tuple::new(tag::OBJECT_CHUNK_AAD)
        .u16(version.value())
        .u16(SUITE_V1)
        .id(manifest.object_id())
        .id(manifest.stream_id())
        .u8(manifest.stream_kind().value())
        .u32(manifest.stream_revision())
        .fixed(manifest_commitment)
        .u64(chunk_index)
        .u32(plaintext_length)
        .finish()
}

pub struct StreamKeys {
    manifest: Key,
    content: Key,
    final_commit: Key,
}

impl StreamKeys {
    pub fn derive(object_key: &Key, manifest: &CanonicalManifest) -> Result<Self> {
        let context = manifest.key_context();
        Ok(Self {
            manifest: kdf::derive_from(object_key, Label::ObjectManifest, &context)?,
            content: kdf::derive_from(object_key, Label::ObjectContent, &context)?,
            final_commit: kdf::derive_from(object_key, Label::ObjectFinalCommit, &context)?,
        })
    }
}

pub struct ContainerWriter<W: Write> {
    sink: W,
    version: ContainerVersion,
    manifest: CanonicalManifest,
    manifest_commitment: Commitment,
    keys: StreamKeys,
    committer: Committer,
    chunk_count: u64,
    total_plaintext_length: u64,
    stored_length: u64,
    last_chunk_plaintext_length: u32,
    object_ended: bool,
    finished: bool,
}

impl<W: Write> ContainerWriter<W> {
    pub fn start(
        sink: W,
        object_key: &Key,
        manifest: CanonicalManifest,
        manifest_nonce: Nonce,
    ) -> Result<Self> {
        Self::start_with_version(
            sink,
            object_key,
            manifest,
            manifest_nonce,
            ContainerVersion::CURRENT,
        )
    }

    pub fn start_with_version(
        mut sink: W,
        object_key: &Key,
        manifest: CanonicalManifest,
        manifest_nonce: Nonce,
        version: ContainerVersion,
    ) -> Result<Self> {
        let keys = StreamKeys::derive(object_key, &manifest)?;
        let sealed = aead::seal(
            &keys.manifest,
            &manifest_nonce,
            &manifest.encode(),
            &manifest.aad(),
        )?;
        let manifest_record_length = u32::try_from(NONCE_LEN + sealed.len())
            .map_err(|_| corrupt("manifest record length overflows u32"))?;
        let preamble = PublicPreamble::new(version, manifest_record_length)?;
        write_all(&mut sink, &preamble.encode())?;
        write_all(&mut sink, manifest_nonce.as_bytes())?;
        write_all(&mut sink, &sealed)?;
        let manifest_commitment = manifest_commitment(&manifest_nonce, &sealed);
        Ok(Self {
            sink,
            version,
            manifest,
            manifest_commitment,
            keys,
            committer: Committer::new(tag::OBJECT_ORDERED_COMMITMENT),
            chunk_count: 0,
            total_plaintext_length: 0,
            stored_length: 0,
            last_chunk_plaintext_length: 0,
            object_ended: false,
            finished: false,
        })
    }

    pub fn into_sink(self) -> W {
        self.sink
    }

    pub fn sink_mut(&mut self) -> &mut W {
        &mut self.sink
    }

    #[must_use]
    pub const fn chunk_count(&self) -> u64 {
        self.chunk_count
    }

    #[must_use]
    pub const fn total_plaintext_length(&self) -> u64 {
        self.total_plaintext_length
    }

    #[must_use]
    pub const fn version(&self) -> ContainerVersion {
        self.version
    }

    #[must_use]
    pub const fn padding_pending(&self) -> bool {
        self.version.is_padded() && padded_length(self.total_plaintext_length) > self.stored_length
    }

    #[must_use]
    pub const fn last_chunk_plaintext_length(&self) -> u32 {
        self.last_chunk_plaintext_length
    }

    pub fn write_chunk(&mut self, plaintext: &[u8]) -> Result<()> {
        ensure!(
            !self.finished,
            InvalidInput,
            "container is already committed"
        );
        ensure!(
            !plaintext.is_empty(),
            InvalidInput,
            "a chunk carries at least one byte"
        );
        let chunk_size = self.manifest.chunk_size();
        let plaintext_length =
            u32::try_from(plaintext.len()).map_err(|_| corrupt("chunk exceeds u32"))?;
        ensure!(
            plaintext_length <= chunk_size,
            InvalidInput,
            "chunk plaintext exceeds the manifest chunk size"
        );
        ensure!(
            !self.object_ended,
            InvalidInput,
            "a short chunk must be the last chunk"
        );
        let total = self
            .total_plaintext_length
            .checked_add(u64::from(plaintext_length))
            .ok_or_else(|| corrupt("total plaintext length overflows u64"))?;
        ensure!(
            total <= bounds::TOTAL_PLAINTEXT_MAX,
            ResourceLimitExceeded,
            "total plaintext length would exceed the v1 maximum"
        );
        ensure!(
            !self.version.is_padded()
                || padded_chunk_count(total, chunk_size) <= bounds::CHUNK_COUNT_MAX,
            ResourceLimitExceeded,
            "the padded stream would exceed the v1 chunk count maximum"
        );
        let short = plaintext_length < chunk_size;
        if short && self.version.is_padded() {
            let stored = padded_length(total)
                .saturating_sub(self.stored_length)
                .min(u64::from(chunk_size));
            let stored = usize::try_from(stored).map_err(|_| corrupt("chunk exceeds a usize"))?;
            let mut padded = Zeroizing::new(Vec::with_capacity(stored));
            padded.extend_from_slice(plaintext);
            padded.resize(stored, 0);
            self.seal_chunk(&padded)?;
        } else {
            self.seal_chunk(plaintext)?;
        }
        self.total_plaintext_length = total;
        self.object_ended = short;
        Ok(())
    }

    pub fn write_padding_chunk(&mut self) -> Result<()> {
        ensure!(
            !self.finished,
            InvalidInput,
            "container is already committed"
        );
        ensure!(
            self.padding_pending(),
            InvalidInput,
            "the stream already fills its bucket"
        );
        let stored = (padded_length(self.total_plaintext_length) - self.stored_length)
            .min(u64::from(self.manifest.chunk_size()));
        let stored = usize::try_from(stored).map_err(|_| corrupt("chunk exceeds a usize"))?;
        self.object_ended = true;
        self.seal_chunk(&vec![0u8; stored])
    }

    fn seal_chunk(&mut self, plaintext: &[u8]) -> Result<()> {
        ensure!(
            self.chunk_count < bounds::CHUNK_COUNT_MAX,
            ResourceLimitExceeded,
            "chunk count would exceed the v1 maximum"
        );
        let plaintext_length =
            u32::try_from(plaintext.len()).map_err(|_| corrupt("chunk exceeds u32"))?;
        let stored_length = self
            .stored_length
            .checked_add(u64::from(plaintext_length))
            .ok_or_else(|| corrupt("stored stream length overflows u64"))?;
        ensure!(
            stored_length <= bounds::TOTAL_PLAINTEXT_MAX,
            ResourceLimitExceeded,
            "stored stream length would exceed the v1 maximum"
        );
        let index = self.chunk_count;
        let aad = chunk_aad(
            self.version,
            &self.manifest,
            &self.manifest_commitment,
            index,
            plaintext_length,
        );
        let nonce = Nonce::chunk(self.manifest.nonce_prefix(), index);
        let sealed = aead::seal(&self.keys.content, &nonce, plaintext, &aad)?;
        let header = ChunkHeader::new(index, plaintext_length)?;
        let encoded_header = header.encode();

        self.committer.update(&encoded_header);
        self.committer.update(&sealed);
        write_all(&mut self.sink, &encoded_header)?;
        write_all(&mut self.sink, &sealed)?;

        self.chunk_count = index + 1;
        self.stored_length = stored_length;
        self.last_chunk_plaintext_length = plaintext_length;
        Ok(())
    }

    pub fn finish(self, commit_nonce: Nonce, commit_generation: u64) -> Result<W> {
        ensure!(
            !self.padding_pending(),
            InvalidInput,
            "the bucket padding chunks are not written"
        );
        self.finish_unchecked(commit_nonce, commit_generation)
    }

    fn finish_unchecked(mut self, commit_nonce: Nonce, commit_generation: u64) -> Result<W> {
        ensure!(
            !self.finished,
            InvalidInput,
            "container is already committed"
        );
        let commit = CanonicalFinalCommit {
            object_id: *self.manifest.object_id(),
            stream_id: *self.manifest.stream_id(),
            stream_revision: self.manifest.stream_revision(),
            manifest_commitment: self.manifest_commitment,
            chunk_count: self.chunk_count,
            total_plaintext_length: self.total_plaintext_length,
            last_chunk_plaintext_length: self.last_chunk_plaintext_length,
            ordered_chunk_commitment: self.committer.finish(),
            commit_generation,
        };
        let aad = final_commit_aad(
            self.manifest.object_id(),
            self.manifest.stream_id(),
            self.manifest.stream_kind(),
            self.manifest.stream_revision(),
            &self.manifest_commitment,
        );
        let sealed = aead::seal(
            &self.keys.final_commit,
            &commit_nonce,
            &commit.encode(),
            &aad,
        )?;
        let header = FinalCommitHeader {
            commit_ciphertext_length: u32::try_from(sealed.len())
                .map_err(|_| corrupt("commit ciphertext length overflows u32"))?,
            commit_nonce,
        };
        write_all(&mut self.sink, &header.encode())?;
        write_all(&mut self.sink, &sealed)?;
        self.finished = true;
        Ok(self.sink)
    }

    #[must_use]
    pub const fn manifest_commitment(&self) -> &Commitment {
        &self.manifest_commitment
    }
}

fn write_all<W: Write>(sink: &mut W, bytes: &[u8]) -> Result<()> {
    sink.write_all(bytes)
        .map_err(|_| Error::new(ChurStatus::IoFailure, "container sink rejected a write"))
}

pub fn encode_container(
    object_key: &Key,
    manifest: CanonicalManifest,
    manifest_nonce: Nonce,
    plaintext: &[u8],
    commit_nonce: Nonce,
    commit_generation: u64,
) -> Result<Vec<u8>> {
    encode_container_with_version(
        object_key,
        manifest,
        manifest_nonce,
        plaintext,
        commit_nonce,
        commit_generation,
        ContainerVersion::CURRENT,
    )
}

pub fn encode_container_with_version(
    object_key: &Key,
    manifest: CanonicalManifest,
    manifest_nonce: Nonce,
    plaintext: &[u8],
    commit_nonce: Nonce,
    commit_generation: u64,
    version: ContainerVersion,
) -> Result<Vec<u8>> {
    let chunk_size = manifest.chunk_size() as usize;
    let mut writer = ContainerWriter::start_with_version(
        Vec::new(),
        object_key,
        manifest,
        manifest_nonce,
        version,
    )?;
    for chunk in plaintext.chunks(chunk_size) {
        writer.write_chunk(chunk)?;
    }
    while writer.padding_pending() {
        writer.write_padding_chunk()?;
    }
    writer.finish(commit_nonce, commit_generation)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PaddingDeviation {
    PaddingByte(u8),
    ShortOfBucket,
    PastBucket,
}

pub fn encode_deviant_container(
    object_key: &Key,
    manifest: CanonicalManifest,
    manifest_nonce: Nonce,
    plaintext: &[u8],
    commit_nonce: Nonce,
    deviation: PaddingDeviation,
) -> Result<Vec<u8>> {
    let length = plaintext.len() as u64;
    let bucket = padded_length(length);
    let stored = match deviation {
        PaddingDeviation::PaddingByte(_) | PaddingDeviation::ShortOfBucket if bucket <= length => {
            bail!(InvalidInput, "the object has no padding to depart from")
        }
        PaddingDeviation::PaddingByte(_) => bucket,
        PaddingDeviation::ShortOfBucket => bucket - 1,
        PaddingDeviation::PastBucket => bucket + 1,
    };
    let stored = usize::try_from(stored).map_err(|_| corrupt("stream exceeds a usize"))?;
    let mut stream = plaintext.to_vec();
    stream.resize(stored, 0);
    if let (PaddingDeviation::PaddingByte(value), Some(last)) = (deviation, stream.last_mut()) {
        *last = value;
    }
    let chunk_size = manifest.chunk_size() as usize;
    let mut writer = ContainerWriter::start_with_version(
        Vec::new(),
        object_key,
        manifest,
        manifest_nonce,
        ContainerVersion::V2,
    )?;
    for chunk in stream.chunks(chunk_size) {
        writer.seal_chunk(chunk)?;
    }
    writer.total_plaintext_length = length;
    writer.finish_unchecked(commit_nonce, 1)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct StreamIdentity {
    pub object_id: Id,
    pub stream_id: Id,
    pub stream_kind: StreamKind,
    pub stream_revision: u32,
}

impl StreamIdentity {
    #[must_use]
    pub fn of(manifest: &CanonicalManifest) -> Self {
        Self {
            object_id: *manifest.object_id(),
            stream_id: *manifest.stream_id(),
            stream_kind: manifest.stream_kind(),
            stream_revision: manifest.stream_revision(),
        }
    }

    fn key_context(&self) -> Context {
        Context::container_stream(
            &self.object_id,
            &self.stream_id,
            self.stream_kind.value(),
            self.stream_revision,
        )
    }

    fn manifest_aad(&self) -> Vec<u8> {
        Tuple::new(tag::OBJECT_MANIFEST_AAD)
            .id(&self.object_id)
            .id(&self.stream_id)
            .u8(self.stream_kind.value())
            .u32(self.stream_revision)
            .u16(SUITE_V1)
            .finish()
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Layout {
    container_version: ContainerVersion,
    manifest_record_length: u32,
    first_chunk_offset: u64,
    chunk_count: u64,
    declared_plaintext_length: u64,
    last_chunk_plaintext_length: u32,
    final_commit_offset: Option<u64>,
    final_commit_ciphertext_length: u32,
}

impl Layout {
    pub fn parse(bytes: &[u8]) -> Result<Self> {
        let preamble = PublicPreamble::decode(
            bytes
                .get(..PublicPreamble::LEN)
                .ok_or_else(|| corrupt("container is shorter than its preamble"))?,
        )?;
        let manifest_record_length = preamble.manifest_record_length();
        let container_version = preamble.container_version();
        let first_chunk_offset = AFTER_PREAMBLE + u64::from(manifest_record_length);
        ensure!(
            first_chunk_offset <= bytes.len() as u64,
            ObjectCorrupt,
            "container ends inside its manifest record"
        );

        let mut position = first_chunk_offset;
        let mut chunk_count = 0u64;
        let mut declared_plaintext_length = 0u64;
        let mut last_chunk_plaintext_length = 0u32;
        let mut final_commit_offset = None;
        let mut final_commit_ciphertext_length = 0u32;

        while position < bytes.len() as u64 {
            match ContainerRecordType::from_value(byte_at(bytes, position)?)
                .ok_or_else(|| corrupt("container record type is unallocated"))?
            {
                ContainerRecordType::Chunk => {
                    ensure!(
                        final_commit_offset.is_none(),
                        ObjectCorrupt,
                        "a chunk record follows the final commit record"
                    );
                    let header = read_chunk_header(bytes, position, chunk_count)?;
                    ensure!(
                        chunk_count < bounds::CHUNK_COUNT_MAX,
                        ObjectCorrupt,
                        "chunk count exceeds the v1 maximum"
                    );
                    declared_plaintext_length = declared_plaintext_length
                        .checked_add(u64::from(header.plaintext_length()))
                        .ok_or_else(|| corrupt("declared plaintext length overflows u64"))?;
                    last_chunk_plaintext_length = header.plaintext_length();
                    chunk_count += 1;
                    position += header.record_length();
                }
                ContainerRecordType::FinalCommit => {
                    let length = read_final_commit_length(bytes, position)?;
                    let end = position
                        .checked_add(FinalCommitHeader::LEN as u64 + u64::from(length))
                        .ok_or_else(|| corrupt("final commit end overflows u64"))?;
                    ensure!(
                        end == bytes.len() as u64,
                        ObjectCorrupt,
                        "bytes follow the final commit record"
                    );
                    final_commit_offset = Some(position);
                    final_commit_ciphertext_length = length;
                    position = end;
                }
            }
        }

        Ok(Self {
            container_version,
            manifest_record_length,
            first_chunk_offset,
            chunk_count,
            declared_plaintext_length,
            last_chunk_plaintext_length,
            final_commit_offset,
            final_commit_ciphertext_length,
        })
    }

    #[must_use]
    pub const fn manifest_record_length(&self) -> u32 {
        self.manifest_record_length
    }

    #[must_use]
    pub const fn container_version(&self) -> ContainerVersion {
        self.container_version
    }

    #[must_use]
    pub const fn first_chunk_offset(&self) -> u64 {
        self.first_chunk_offset
    }

    #[must_use]
    pub const fn chunk_count(&self) -> u64 {
        self.chunk_count
    }

    #[must_use]
    pub const fn declared_plaintext_length(&self) -> u64 {
        self.declared_plaintext_length
    }

    #[must_use]
    pub const fn last_chunk_plaintext_length(&self) -> u32 {
        self.last_chunk_plaintext_length
    }

    #[must_use]
    pub const fn has_final_commit(&self) -> bool {
        self.final_commit_offset.is_some()
    }

    pub fn ordered_chunk_commitment(&self, bytes: &[u8]) -> Result<Commitment> {
        let mut committer = Committer::new(tag::OBJECT_ORDERED_COMMITMENT);
        let mut position = self.first_chunk_offset;
        for index in 0..self.chunk_count {
            let header = read_chunk_header(bytes, position, index)?;
            let end = position + header.record_length();
            committer.update(slice_at(bytes, position, end)?);
            position = end;
        }
        Ok(committer.finish())
    }
}

/// ```compile_fail
/// fn chunk(reader: &chur_format::container::ContainerReader<'_>) {
///     let _ = reader.read_chunk(0);
/// }
/// ```
pub struct ContainerReader<'a> {
    bytes: &'a [u8],
    manifest: CanonicalManifest,
    manifest_commitment: Commitment,
    keys: StreamKeys,
    layout: Layout,
}

impl<'a> ContainerReader<'a> {
    pub fn open(bytes: &'a [u8], object_key: &Key, identity: &StreamIdentity) -> Result<Self> {
        let layout = Layout::parse(bytes)?;
        let manifest_record = slice_at(bytes, AFTER_PREAMBLE, layout.first_chunk_offset)?;
        let manifest_nonce = Nonce::from_slice(
            manifest_record
                .get(..NONCE_LEN)
                .ok_or_else(|| corrupt("manifest record is shorter than its nonce"))?,
        )?;
        let sealed = &manifest_record[NONCE_LEN..];
        let manifest_commitment = manifest_commitment(&manifest_nonce, sealed);

        let manifest_key =
            kdf::derive_from(object_key, Label::ObjectManifest, &identity.key_context())?;
        let plaintext = aead::open(
            &manifest_key,
            &manifest_nonce,
            sealed,
            &identity.manifest_aad(),
        )?;
        let manifest = CanonicalManifest::decode(&plaintext)?;
        ensure!(
            StreamIdentity::of(&manifest) == *identity,
            ObjectCorrupt,
            "sealed manifest contradicts the identity it was opened under"
        );
        let keys = StreamKeys::derive(object_key, &manifest)?;
        Ok(Self {
            bytes,
            manifest,
            manifest_commitment,
            keys,
            layout,
        })
    }

    #[must_use]
    pub const fn manifest(&self) -> &CanonicalManifest {
        &self.manifest
    }

    #[must_use]
    pub const fn manifest_commitment(&self) -> &Commitment {
        &self.manifest_commitment
    }

    #[must_use]
    pub const fn layout(&self) -> &Layout {
        &self.layout
    }

    pub fn record_offset(&self, chunk_index: u64) -> Result<u64> {
        let stride =
            u64::from(self.manifest.chunk_size()) + ChunkHeader::LEN as u64 + TAG_LEN as u64;
        chunk_index
            .checked_mul(stride)
            .and_then(|skip| self.layout.first_chunk_offset.checked_add(skip))
            .ok_or_else(|| corrupt("chunk record offset overflows u64"))
    }

    pub(crate) fn read_chunk(&self, chunk_index: u64) -> Result<Zeroizing<Vec<u8>>> {
        ensure!(
            chunk_index < self.layout.chunk_count,
            ObjectIncomplete,
            "chunk record is past the last record in the container"
        );
        let offset = self.record_offset(chunk_index)?;
        let header = read_chunk_header(self.bytes, offset, chunk_index)?;
        let body_start = offset + ChunkHeader::LEN as u64;
        let body = slice_at(
            self.bytes,
            body_start,
            body_start + u64::from(header.ciphertext_length()),
        )?;
        let aad = chunk_aad(
            self.layout.container_version,
            &self.manifest,
            &self.manifest_commitment,
            chunk_index,
            header.plaintext_length(),
        );
        let nonce = Nonce::chunk(self.manifest.nonce_prefix(), chunk_index);
        aead::open(&self.keys.content, &nonce, body, &aad)
    }

    pub fn read_final_commit(&self) -> Result<CanonicalFinalCommit> {
        let offset = self.layout.final_commit_offset.ok_or_else(|| {
            Error::new(
                ChurStatus::ObjectIncomplete,
                "container carries no final commit record",
            )
        })?;
        let nonce_start = offset + 8;
        let nonce = Nonce::from_slice(slice_at(
            self.bytes,
            nonce_start,
            nonce_start + NONCE_LEN as u64,
        )?)?;
        let body_start = offset + FinalCommitHeader::LEN as u64;
        let body = slice_at(
            self.bytes,
            body_start,
            body_start + u64::from(self.layout.final_commit_ciphertext_length),
        )?;
        let aad = final_commit_aad(
            self.manifest.object_id(),
            self.manifest.stream_id(),
            self.manifest.stream_kind(),
            self.manifest.stream_revision(),
            &self.manifest_commitment,
        );
        let plaintext = aead::open(&self.keys.final_commit, &nonce, body, &aad)?;
        let commit = CanonicalFinalCommit::decode(&plaintext)?;
        check_final_commit(
            &commit,
            &self.manifest,
            &self.manifest_commitment,
            self.layout.container_version,
        )?;
        Ok(commit)
    }

    pub fn verify_complete(&self) -> Result<u64> {
        let commit = self.read_final_commit()?;
        ensure!(
            self.layout.chunk_count == commit.chunk_count,
            ObjectCorrupt,
            "chunk record count disagrees with the final commit"
        );
        ensure!(
            self.layout.declared_plaintext_length
                == stored_length(&commit, self.manifest.chunk_size())?,
            ObjectCorrupt,
            "declared plaintext lengths disagree with the final commit"
        );
        ensure!(
            self.layout.ordered_chunk_commitment(self.bytes)? == commit.ordered_chunk_commitment,
            ObjectCorrupt,
            "ordered chunk commitment disagrees with the final commit"
        );
        let chunk_size = u64::from(self.manifest.chunk_size());
        for index in 0..commit.chunk_count {
            let header = read_chunk_header(self.bytes, self.record_offset(index)?, index)?;
            let expected = if index + 1 == commit.chunk_count {
                u64::from(commit.last_chunk_plaintext_length)
            } else {
                chunk_size
            };
            ensure!(
                u64::from(header.plaintext_length()) == expected,
                ObjectCorrupt,
                "a chunk record breaks the canonical chunking rule"
            );
            let plaintext = self.read_chunk(index)?;
            ensure!(
                plaintext.len() as u64 == expected,
                ObjectCorrupt,
                "an authenticated chunk is not the declared length"
            );
            check_padding(
                &plaintext,
                index * chunk_size,
                commit.total_plaintext_length,
            )?;
        }
        Ok(commit.total_plaintext_length)
    }

    pub fn read_range(&self, offset: u64, length: u64) -> Result<Zeroizing<Vec<u8>>> {
        let commit = self.read_final_commit()?;
        let end = offset
            .checked_add(length)
            .ok_or_else(|| Error::new(ChurStatus::InvalidInput, "range end overflows u64"))?;
        ensure!(
            end <= commit.total_plaintext_length,
            InvalidInput,
            "range extends past the authenticated object length"
        );
        let mut out = reserve_range(length)?;
        let capacity = usize::try_from(length)
            .map_err(|_| Error::new(ChurStatus::ResourceLimitExceeded, "range exceeds a usize"))?;
        if length == 0 {
            return Ok(out);
        }
        let chunk_size = u64::from(self.manifest.chunk_size());
        let first = offset / chunk_size;
        let last = (end - 1) / chunk_size;
        for index in first..=last {
            let plaintext = self.read_chunk(index)?;
            let chunk_start = index * chunk_size;
            check_padding(&plaintext, chunk_start, commit.total_plaintext_length)?;
            let from = usize::try_from(offset.saturating_sub(chunk_start))
                .map_err(|_| corrupt("range offset overflows the address space"))?;
            let to = usize::try_from((end - chunk_start).min(plaintext.len() as u64))
                .map_err(|_| corrupt("range end overflows the address space"))?;
            ensure!(
                from <= to && to <= plaintext.len(),
                ObjectCorrupt,
                "range slice is outside an authenticated chunk"
            );
            ensure!(
                out.len() + (to - from) <= capacity,
                ObjectCorrupt,
                "an authenticated chunk is longer than its range"
            );
            out.extend_from_slice(&plaintext[from..to]);
        }
        Ok(out)
    }
}

fn reserve_range(length: u64) -> Result<Zeroizing<Vec<u8>>> {
    let capacity = usize::try_from(length)
        .map_err(|_| Error::new(ChurStatus::ResourceLimitExceeded, "range exceeds a usize"))?;
    let mut out = Zeroizing::new(Vec::new());
    out.try_reserve_exact(capacity).map_err(|_| {
        Error::new(
            ChurStatus::ResourceLimitExceeded,
            "the range buffer could not be reserved",
        )
    })?;
    Ok(out)
}

fn byte_at(bytes: &[u8], offset: u64) -> Result<u8> {
    let index =
        usize::try_from(offset).map_err(|_| corrupt("offset overflows the address space"))?;
    bytes
        .get(index)
        .copied()
        .ok_or_else(|| corrupt("container ended inside a record"))
}

fn slice_at(bytes: &[u8], start: u64, end: u64) -> Result<&[u8]> {
    let start =
        usize::try_from(start).map_err(|_| corrupt("offset overflows the address space"))?;
    let end = usize::try_from(end).map_err(|_| corrupt("offset overflows the address space"))?;
    ensure!(start <= end, ObjectCorrupt, "record end precedes its start");
    bytes
        .get(start..end)
        .ok_or_else(|| corrupt("container ended inside a record"))
}

fn check_final_commit(
    commit: &CanonicalFinalCommit,
    manifest: &CanonicalManifest,
    manifest_commitment: &Commitment,
    version: ContainerVersion,
) -> Result<()> {
    ensure!(
        commit.object_id == *manifest.object_id()
            && commit.stream_id == *manifest.stream_id()
            && commit.stream_revision == manifest.stream_revision(),
        ObjectCorrupt,
        "final commit identity fields disagree with the manifest"
    );
    ensure!(
        commit.manifest_commitment == *manifest_commitment,
        ObjectCorrupt,
        "final commit names another manifest record"
    );
    if commit.chunk_count == 0 {
        ensure!(
            commit.total_plaintext_length == 0 && commit.last_chunk_plaintext_length == 0,
            ObjectCorrupt,
            "an empty object declares a non-zero length"
        );
    } else {
        ensure!(
            commit.last_chunk_plaintext_length >= 1
                && commit.last_chunk_plaintext_length <= manifest.chunk_size(),
            ObjectCorrupt,
            "last chunk plaintext length is outside the canonical chunking"
        );
        let stored = stored_length(commit, manifest.chunk_size())?;
        if version.is_padded() {
            ensure!(
                commit.total_plaintext_length >= 1
                    && padded_length(commit.total_plaintext_length) == stored,
                ObjectCorrupt,
                "stored stream length is not the bucket of the object length"
            );
        } else {
            ensure!(
                stored == commit.total_plaintext_length,
                ObjectCorrupt,
                "total plaintext length disagrees with the canonical chunking"
            );
        }
    }
    Ok(())
}

fn decode_chunk_header(bytes: &[u8], expected_index: u64) -> Result<ChunkHeader> {
    let mut reader = Reader::new(bytes, ChurStatus::ObjectCorrupt);
    ensure!(
        reader.u8()? == ContainerRecordType::Chunk.value(),
        ObjectCorrupt,
        "record type is not a chunk record"
    );
    ensure!(
        reader.u8()? == RECORD_VERSION_V1,
        ObjectCorrupt,
        "chunk record version is not the v1 value"
    );
    ensure!(
        reader.u16()? == RESERVED_V1,
        ObjectCorrupt,
        "chunk record reserved field is not zero"
    );
    let chunk_index = reader.u64()?;
    let plaintext_length = reader.u32()?;
    let ciphertext_length = reader.u32()?;
    ensure!(
        chunk_index == expected_index,
        ObjectCorrupt,
        "the chunk record carries another index"
    );
    ensure!(
        plaintext_length >= 1,
        ObjectCorrupt,
        "a chunk record carries at least one plaintext byte"
    );
    ensure!(
        u64::from(ciphertext_length) == u64::from(plaintext_length) + TAG_LEN as u64,
        ObjectCorrupt,
        "chunk ciphertext length is not the plaintext length plus one tag"
    );
    Ok(ChunkHeader {
        chunk_index,
        plaintext_length,
        ciphertext_length,
    })
}

fn decode_final_commit_header(bytes: &[u8]) -> Result<FinalCommitHeader> {
    let mut reader = Reader::new(bytes, ChurStatus::ObjectCorrupt);
    ensure!(
        reader.u8()? == ContainerRecordType::FinalCommit.value(),
        ObjectCorrupt,
        "record type is not a final commit record"
    );
    ensure!(
        reader.u8()? == RECORD_VERSION_V1,
        ObjectCorrupt,
        "final commit record version is not the v1 value"
    );
    ensure!(
        reader.u16()? == RESERVED_V1,
        ObjectCorrupt,
        "final commit reserved field is not zero"
    );
    let commit_ciphertext_length = reader.u32()?;
    ensure!(
        (bounds::COMMIT_CIPHERTEXT_MIN..=bounds::COMMIT_CIPHERTEXT_MAX)
            .contains(&commit_ciphertext_length),
        ObjectCorrupt,
        "final commit ciphertext length is outside the v1 bounds"
    );
    let commit_nonce = Nonce::new(reader.fixed::<NONCE_LEN>()?);
    Ok(FinalCommitHeader {
        commit_ciphertext_length,
        commit_nonce,
    })
}

fn read_chunk_header(bytes: &[u8], offset: u64, expected_index: u64) -> Result<ChunkHeader> {
    let header = slice_at(bytes, offset, offset + ChunkHeader::LEN as u64)?;
    let mut reader = Reader::new(header, ChurStatus::ObjectCorrupt);
    ensure!(
        reader.u8()? == ContainerRecordType::Chunk.value(),
        ObjectCorrupt,
        "record type is not a chunk record"
    );
    ensure!(
        reader.u8()? == RECORD_VERSION_V1,
        ObjectCorrupt,
        "chunk record version is not the v1 value"
    );
    ensure!(
        reader.u16()? == RESERVED_V1,
        ObjectCorrupt,
        "chunk record reserved field is not zero"
    );
    let chunk_index = reader.u64()?;
    let plaintext_length = reader.u32()?;
    let ciphertext_length = reader.u32()?;
    ensure!(
        chunk_index == expected_index,
        ObjectCorrupt,
        "chunk index does not equal the number of chunk records already read"
    );
    ensure!(
        plaintext_length >= 1,
        ObjectCorrupt,
        "a chunk record carries at least one plaintext byte"
    );
    ensure!(
        u64::from(ciphertext_length) == u64::from(plaintext_length) + TAG_LEN as u64,
        ObjectCorrupt,
        "chunk ciphertext length is not the plaintext length plus one tag"
    );
    let end = offset
        .checked_add(ChunkHeader::LEN as u64 + u64::from(ciphertext_length))
        .ok_or_else(|| corrupt("chunk record end overflows u64"))?;
    ensure!(
        end <= bytes.len() as u64,
        ObjectCorrupt,
        "chunk record does not fit in the remaining bytes"
    );
    Ok(ChunkHeader {
        chunk_index,
        plaintext_length,
        ciphertext_length,
    })
}

fn read_final_commit_length(bytes: &[u8], offset: u64) -> Result<u32> {
    let header = slice_at(bytes, offset, offset + FinalCommitHeader::LEN as u64)?;
    let mut reader = Reader::new(header, ChurStatus::ObjectCorrupt);
    ensure!(
        reader.u8()? == ContainerRecordType::FinalCommit.value(),
        ObjectCorrupt,
        "record type is not a final commit record"
    );
    ensure!(
        reader.u8()? == RECORD_VERSION_V1,
        ObjectCorrupt,
        "final commit record version is not the v1 value"
    );
    ensure!(
        reader.u16()? == RESERVED_V1,
        ObjectCorrupt,
        "final commit reserved field is not zero"
    );
    let length = reader.u32()?;
    ensure!(
        (bounds::COMMIT_CIPHERTEXT_MIN..=bounds::COMMIT_CIPHERTEXT_MAX).contains(&length),
        ObjectCorrupt,
        "final commit ciphertext length is outside the v1 bound"
    );
    Ok(length)
}

const _: () = assert!(PublicPreamble::LEN == 28);
const _: () = assert!(MediaProperties::LEN == 17);
const _: () = assert!(CanonicalManifest::LEN_ORIGINAL == 16 + 16 + 1 + 4 + 1 + 4 + 16 + 8 + 17 + 2);
const _: () = assert!(CanonicalManifest::LEN_DERIVED == CanonicalManifest::LEN_ORIGINAL + 4);
const _: () = assert!(ChunkHeader::LEN == 1 + 1 + 2 + 8 + 4 + 4);
const _: () = assert!(FinalCommitHeader::LEN == 1 + 1 + 2 + 4 + NONCE_LEN);
const _: () = assert!(CanonicalFinalCommit::LEN == 16 + 16 + 4 + 32 + 8 + 8 + 4 + 32 + 8);
const _: () = assert!(ID_LEN == 16);

pub trait ReadAt {
    fn length(&self) -> u64;

    fn read_at(&mut self, offset: u64, buffer: &mut [u8]) -> Result<()>;
}

impl<R: ReadAt + ?Sized> ReadAt for &mut R {
    fn length(&self) -> u64 {
        (**self).length()
    }

    fn read_at(&mut self, offset: u64, buffer: &mut [u8]) -> Result<()> {
        (**self).read_at(offset, buffer)
    }
}

pub const FINAL_COMMIT_RECORD_LEN: u64 =
    bounds::COMMIT_HEADER_LEN as u64 + bounds::CANONICAL_FINAL_COMMIT_LEN as u64 + TAG_LEN as u64;

const _: () = assert!(FINAL_COMMIT_RECORD_LEN == 176);
const _: () =
    assert!((bounds::CANONICAL_FINAL_COMMIT_LEN + TAG_LEN) as u32 >= bounds::COMMIT_CIPHERTEXT_MIN);
const _: () =
    assert!((bounds::CANONICAL_FINAL_COMMIT_LEN + TAG_LEN) as u32 <= bounds::COMMIT_CIPHERTEXT_MAX);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Geometry {
    first_chunk_offset: u64,
    chunk_size: u32,
    chunk_count: u64,
    last_chunk_plaintext_length: u32,
    stored_length: u64,
    final_commit_offset: u64,
}

impl Geometry {
    pub fn derive(file_length: u64, manifest_record_length: u32, chunk_size: u32) -> Result<Self> {
        check_chunk_size(chunk_size)?;
        let first_chunk_offset = AFTER_PREAMBLE + u64::from(manifest_record_length);
        let overhead = ChunkHeader::LEN as u64 + TAG_LEN as u64;
        let stride = u64::from(chunk_size) + overhead;
        let body = file_length
            .checked_sub(first_chunk_offset)
            .and_then(|value| value.checked_sub(FINAL_COMMIT_RECORD_LEN))
            .ok_or_else(|| {
                Error::new(
                    ChurStatus::ObjectIncomplete,
                    "the container is shorter than one record sequence",
                )
            })?;
        if body == 0 {
            return Ok(Self {
                first_chunk_offset,
                chunk_size,
                chunk_count: 0,
                last_chunk_plaintext_length: 0,
                stored_length: 0,
                final_commit_offset: file_length - FINAL_COMMIT_RECORD_LEN,
            });
        }
        ensure!(
            body > overhead,
            ObjectIncomplete,
            "the container holds no chunk record"
        );
        let chunk_count = (body - overhead - 1) / stride + 1;
        let last = body - (chunk_count - 1) * stride - overhead;
        ensure!(
            last >= 1 && last <= u64::from(chunk_size),
            ObjectCorrupt,
            "the container length is not a whole record sequence"
        );
        let last_chunk_plaintext_length =
            u32::try_from(last).map_err(|_| corrupt("the last chunk exceeds a u32"))?;
        let stored_length = (chunk_count - 1)
            .checked_mul(u64::from(chunk_size))
            .and_then(|value| value.checked_add(last))
            .ok_or_else(|| corrupt("the plaintext length overflows u64"))?;
        ensure!(
            chunk_count <= bounds::CHUNK_COUNT_MAX,
            ResourceLimitExceeded,
            "the chunk count exceeds the §16 bound"
        );
        ensure!(
            stored_length <= bounds::TOTAL_PLAINTEXT_MAX,
            ResourceLimitExceeded,
            "the plaintext length exceeds the §16 bound"
        );
        Ok(Self {
            first_chunk_offset,
            chunk_size,
            chunk_count,
            last_chunk_plaintext_length,
            stored_length,
            final_commit_offset: file_length - FINAL_COMMIT_RECORD_LEN,
        })
    }

    #[must_use]
    pub const fn chunk_count(&self) -> u64 {
        self.chunk_count
    }

    #[must_use]
    pub const fn stored_length(&self) -> u64 {
        self.stored_length
    }

    #[must_use]
    pub const fn last_chunk_plaintext_length(&self) -> u32 {
        self.last_chunk_plaintext_length
    }

    pub fn chunk_plaintext_length(&self, index: u64) -> Result<u32> {
        ensure!(
            index < self.chunk_count,
            InvalidInput,
            "the chunk index is past the container"
        );
        Ok(if index + 1 == self.chunk_count {
            self.last_chunk_plaintext_length
        } else {
            self.chunk_size
        })
    }

    pub fn chunk_record_offset(&self, index: u64) -> Result<u64> {
        ensure!(
            index < self.chunk_count,
            InvalidInput,
            "the chunk index is past the container"
        );
        index
            .checked_mul(u64::from(self.chunk_size) + ChunkHeader::LEN as u64 + TAG_LEN as u64)
            .and_then(|skip| self.first_chunk_offset.checked_add(skip))
            .ok_or_else(|| corrupt("the record offset overflows u64"))
    }

    pub fn chunk_record_length(&self, index: u64) -> Result<usize> {
        Ok(ChunkHeader::LEN + self.chunk_plaintext_length(index)? as usize + TAG_LEN)
    }
}

pub struct StreamReader<R: ReadAt> {
    source: R,
    version: ContainerVersion,
    manifest: CanonicalManifest,
    manifest_commitment: Commitment,
    keys: StreamKeys,
    identity: StreamIdentity,
    geometry: Geometry,
    size: u64,
}

impl<R: ReadAt> StreamReader<R> {
    pub fn open(mut source: R, object_key: &Key, identity: &StreamIdentity) -> Result<Self> {
        let mut preamble_bytes = [0u8; PublicPreamble::LEN];
        source.read_at(0, &mut preamble_bytes)?;
        let preamble = PublicPreamble::decode(&preamble_bytes)?;
        let manifest_record_length = preamble.manifest_record_length();

        let mut manifest_record = vec![0u8; manifest_record_length as usize];
        source.read_at(AFTER_PREAMBLE, &mut manifest_record)?;
        let manifest_nonce = Nonce::from_slice(
            manifest_record
                .get(..NONCE_LEN)
                .ok_or_else(|| corrupt("manifest record is shorter than its nonce"))?,
        )?;
        let sealed = &manifest_record[NONCE_LEN..];
        let manifest_commitment = manifest_commitment(&manifest_nonce, sealed);
        let manifest_key =
            kdf::derive_from(object_key, Label::ObjectManifest, &identity.key_context())?;
        let plaintext = aead::open(
            &manifest_key,
            &manifest_nonce,
            sealed,
            &identity.manifest_aad(),
        )?;
        let manifest = CanonicalManifest::decode(&plaintext)?;
        ensure!(
            StreamIdentity::of(&manifest) == *identity,
            ObjectCorrupt,
            "the sealed manifest contradicts the identity it was opened under"
        );
        let keys = StreamKeys::derive(object_key, &manifest)?;
        let geometry = Geometry::derive(
            source.length(),
            manifest_record_length,
            manifest.chunk_size(),
        )?;

        let mut reader = Self {
            source,
            version: preamble.container_version(),
            manifest,
            manifest_commitment,
            keys,
            identity: *identity,
            geometry,
            size: 0,
        };
        let commit = reader.read_final_commit()?;
        ensure!(
            commit.chunk_count == geometry.chunk_count
                && commit.last_chunk_plaintext_length == geometry.last_chunk_plaintext_length,
            ObjectCorrupt,
            "the final commit disagrees with the container layout"
        );
        reader.size = commit.total_plaintext_length;
        Ok(reader)
    }

    #[must_use]
    pub const fn size(&self) -> u64 {
        self.size
    }

    #[must_use]
    pub fn into_source(self) -> R {
        self.source
    }

    #[must_use]
    pub const fn version(&self) -> ContainerVersion {
        self.version
    }

    #[must_use]
    pub const fn geometry(&self) -> &Geometry {
        &self.geometry
    }

    #[must_use]
    pub const fn identity(&self) -> &StreamIdentity {
        &self.identity
    }

    #[must_use]
    pub const fn manifest(&self) -> &CanonicalManifest {
        &self.manifest
    }

    pub fn read_chunk(&mut self, index: u64) -> Result<Zeroizing<Vec<u8>>> {
        let offset = self.geometry.chunk_record_offset(index)?;
        let length = self.geometry.chunk_record_length(index)?;
        let mut record = vec![0u8; length];
        self.source.read_at(offset, &mut record)?;
        let mut plaintext = self.open_record(&record, index)?;
        let chunk_start = index
            .checked_mul(u64::from(self.manifest.chunk_size()))
            .ok_or_else(|| corrupt("a chunk offset overflows u64"))?;
        let object_bytes = check_padding(&plaintext, chunk_start, self.size)?;
        plaintext.truncate(object_bytes);
        Ok(plaintext)
    }

    pub fn read_final_commit(&mut self) -> Result<CanonicalFinalCommit> {
        let mut record = vec![0u8; FINAL_COMMIT_RECORD_LEN as usize];
        self.source
            .read_at(self.geometry.final_commit_offset, &mut record)?;
        let header = decode_final_commit_header(&record[..FinalCommitHeader::LEN])?;
        ensure!(
            u64::from(header.commit_ciphertext_length)
                == FINAL_COMMIT_RECORD_LEN - FinalCommitHeader::LEN as u64,
            ObjectCorrupt,
            "the final commit record declares another ciphertext length"
        );
        let aad = final_commit_aad(
            self.manifest.object_id(),
            self.manifest.stream_id(),
            self.manifest.stream_kind(),
            self.manifest.stream_revision(),
            &self.manifest_commitment,
        );
        let plaintext = aead::open(
            &self.keys.final_commit,
            &header.commit_nonce,
            &record[FinalCommitHeader::LEN..],
            &aad,
        )?;
        let commit = CanonicalFinalCommit::decode(&plaintext)?;
        check_final_commit(
            &commit,
            &self.manifest,
            &self.manifest_commitment,
            self.version,
        )?;
        Ok(commit)
    }

    pub fn read_range(&mut self, offset: u64, length: u64) -> Result<Zeroizing<Vec<u8>>> {
        ensure!(
            offset
                .checked_add(length)
                .is_some_and(|end| end <= self.size),
            InvalidInput,
            "the range is past the authenticated plaintext"
        );
        let mut out = reserve_range(length)?;
        let capacity = usize::try_from(length)
            .map_err(|_| Error::new(ChurStatus::ResourceLimitExceeded, "range exceeds a usize"))?;
        let chunk_size = u64::from(self.manifest.chunk_size());
        let mut position = offset;
        while out.len() < capacity {
            let index = position / chunk_size;
            let within = usize::try_from(position % chunk_size)
                .map_err(|_| corrupt("a chunk offset exceeds a usize"))?;
            let chunk = self.read_chunk(index)?;
            let take = (chunk.len() - within).min(capacity - out.len());
            out.extend_from_slice(&chunk[within..within + take]);
            position += take as u64;
        }
        Ok(out)
    }

    pub fn verify_complete(&mut self) -> Result<u64> {
        self.verify_complete_with(&|| false)
    }

    pub fn verify_complete_with(&mut self, cancelled: &dyn Fn() -> bool) -> Result<u64> {
        let mut committer = Committer::new(tag::OBJECT_ORDERED_COMMITMENT);
        for index in 0..self.geometry.chunk_count {
            if cancelled() {
                return Err(Error::new(
                    ChurStatus::Cancelled,
                    "the verification was cancelled",
                ));
            }
            let offset = self.geometry.chunk_record_offset(index)?;
            let length = self.geometry.chunk_record_length(index)?;
            let mut record = vec![0u8; length];
            self.source.read_at(offset, &mut record)?;
            let plaintext = self.open_record(&record, index)?;
            check_padding(
                &plaintext,
                index * u64::from(self.manifest.chunk_size()),
                self.size,
            )?;
            committer.update(&record);
        }
        let commit = self.read_final_commit()?;
        ensure!(
            chur_crypto::secret::constant_time_eq(
                &committer.finish(),
                &commit.ordered_chunk_commitment
            ),
            ObjectCorrupt,
            "the ordered chunk commitment does not match the final commit"
        );
        Ok(commit.total_plaintext_length)
    }

    fn open_record(&self, record: &[u8], index: u64) -> Result<Zeroizing<Vec<u8>>> {
        let header = decode_chunk_header(
            record
                .get(..ChunkHeader::LEN)
                .ok_or_else(|| corrupt("chunk record is shorter than its header"))?,
            index,
        )?;
        let expected = self.geometry.chunk_plaintext_length(index)?;
        ensure!(
            header.plaintext_length() == expected,
            ObjectCorrupt,
            "the chunk record contradicts the canonical chunking"
        );
        let aad = chunk_aad(
            self.version,
            &self.manifest,
            &self.manifest_commitment,
            index,
            header.plaintext_length(),
        );
        let nonce = Nonce::chunk(self.manifest.nonce_prefix(), index);
        aead::open(
            &self.keys.content,
            &nonce,
            &record[ChunkHeader::LEN..],
            &aad,
        )
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    const CHUNK: u32 = bounds::CHUNK_SIZE_MIN;

    fn id(byte: u8) -> Id {
        Id::new([byte; ID_LEN]).unwrap()
    }

    fn identity() -> StreamIdentity {
        StreamIdentity {
            object_id: id(0x11),
            stream_id: id(0x22),
            stream_kind: StreamKind::Original,
            stream_revision: 1,
        }
    }

    fn manifest() -> CanonicalManifest {
        CanonicalManifest::new(
            identity(),
            None,
            CHUNK,
            [0x33; NONCE_PREFIX_LEN],
            1,
            MediaProperties::new(MediaClass::Image, 4032, 3024, 0).unwrap(),
        )
        .unwrap()
    }

    fn object_key() -> Key {
        Key::new([0x44; 32])
    }

    fn build(plaintext: &[u8]) -> Vec<u8> {
        build_version(plaintext, ContainerVersion::V1)
    }

    fn build_version(plaintext: &[u8], version: ContainerVersion) -> Vec<u8> {
        encode_container_with_version(
            &object_key(),
            manifest(),
            Nonce::new([0x55; NONCE_LEN]),
            plaintext,
            Nonce::new([0x66; NONCE_LEN]),
            1,
            version,
        )
        .unwrap()
    }

    fn open(bytes: &[u8]) -> ContainerReader<'_> {
        ContainerReader::open(bytes, &object_key(), &identity()).unwrap()
    }

    fn pattern(length: usize) -> Vec<u8> {
        (0..length).map(|index| (index % 251) as u8).collect()
    }

    struct InMemory(Vec<u8>);

    impl ReadAt for InMemory {
        fn length(&self) -> u64 {
            self.0.len() as u64
        }

        fn read_at(&mut self, offset: u64, buffer: &mut [u8]) -> Result<()> {
            let start = usize::try_from(offset).map_err(|_| corrupt("the offset is negative"))?;
            let end = start
                .checked_add(buffer.len())
                .ok_or_else(|| corrupt("the range overflows usize"))?;
            let slice = self.0.get(start..end).ok_or_else(|| {
                Error::new(
                    ChurStatus::ObjectIncomplete,
                    "the range passes the container end",
                )
            })?;
            buffer.copy_from_slice(slice);
            Ok(())
        }
    }

    #[test]
    fn the_manifest_record_length_is_125_or_129() {
        assert_eq!(manifest().encode().len(), 85);
        let bytes = build(b"");
        assert_eq!(
            PublicPreamble::decode(&bytes[..28])
                .unwrap()
                .manifest_record_length(),
            125
        );

        let derived = CanonicalManifest::new(
            StreamIdentity {
                stream_kind: StreamKind::ThumbnailSmall,
                ..identity()
            },
            Some(1),
            CHUNK,
            [0x33; NONCE_PREFIX_LEN],
            1,
            MediaProperties::new(MediaClass::Image, 256, 256, 0).unwrap(),
        )
        .unwrap();
        assert_eq!(derived.encode().len(), 89);
        assert_eq!(NONCE_LEN + derived.encode().len() + TAG_LEN, 129);
    }

    #[test]
    fn the_final_commit_ciphertext_length_is_144() {
        let bytes = build(b"");
        let layout = Layout::parse(&bytes).unwrap();
        assert_eq!(layout.final_commit_ciphertext_length, 144);
        assert_eq!(CanonicalFinalCommit::LEN, 128);
    }

    #[test]
    fn the_three_aad_tuples_are_the_frozen_lengths() {
        let manifest = manifest();
        assert_eq!(manifest.aad().len(), 66);
        assert_eq!(
            chunk_aad(
                ContainerVersion::V2,
                &manifest,
                &[0u8; COMMITMENT_LEN],
                0,
                CHUNK
            )
            .len(),
            109
        );
        assert_eq!(
            final_commit_aad(
                manifest.object_id(),
                manifest.stream_id(),
                manifest.stream_kind(),
                manifest.stream_revision(),
                &[0u8; COMMITMENT_LEN],
            )
            .len(),
            102
        );
    }

    #[test]
    fn the_preamble_holds_the_documented_bytes() {
        let bytes = build(b"");
        assert_eq!(&bytes[0x00..0x08], b"CHUROBJ1");
        assert_eq!(&bytes[0x08..0x0a], &[0, 1]);
        assert_eq!(&bytes[0x0a..0x0c], &[0, 1]);
        assert_eq!(&bytes[0x0c..0x0e], &[0, 1]);
        assert_eq!(&bytes[0x0e..0x10], &[0, 0]);
        assert_eq!(&bytes[0x10..0x14], &28u32.to_be_bytes());
        assert_eq!(&bytes[0x14..0x18], &125u32.to_be_bytes());
        assert_eq!(&bytes[0x18..0x1a], &[0, 1]);
        assert_eq!(&bytes[0x1a..0x1c], &[0, 0]);
    }

    #[test]
    fn the_preamble_rejects_trailing_bytes() {
        let bytes = build(b"");
        assert!(PublicPreamble::decode(&bytes[..PublicPreamble::LEN]).is_ok());
        let mut padded = bytes[..PublicPreamble::LEN + 1].to_vec();
        padded[PublicPreamble::LEN] ^= 0xff;
        assert_eq!(
            PublicPreamble::decode(&padded).unwrap_err().status(),
            ChurStatus::NonCanonicalEncoding
        );
    }

    #[test]
    fn a_zero_byte_stream_has_no_chunk_records() {
        let bytes = build(b"");
        let layout = Layout::parse(&bytes).unwrap();
        assert_eq!(layout.chunk_count(), 0);
        assert!(layout.has_final_commit());
        assert_eq!(layout.first_chunk_offset(), 28 + 125);
        assert_eq!(bytes.len() as u64, 28 + 125 + 32 + 144);

        let reader = open(&bytes);
        let commit = reader.read_final_commit().unwrap();
        assert_eq!(commit.chunk_count(), 0);
        assert_eq!(commit.total_plaintext_length(), 0);
        assert_eq!(commit.last_chunk_plaintext_length(), 0);
        assert_eq!(
            commit.ordered_chunk_commitment(),
            &commit::commit(tag::OBJECT_ORDERED_COMMITMENT, &[])
        );
        assert_eq!(reader.verify_complete().unwrap(), 0);
        assert!(reader.read_range(0, 0).unwrap().is_empty());
    }

    #[test]
    fn the_derived_geometry_and_the_stream_reader_accept_a_zero_byte_stream() {
        let bytes = build(b"");
        let preamble = PublicPreamble::decode(&bytes[..PublicPreamble::LEN]).unwrap();
        let geometry =
            Geometry::derive(bytes.len() as u64, preamble.manifest_record_length(), CHUNK).unwrap();
        assert_eq!(geometry.chunk_count(), 0);
        assert_eq!(geometry.stored_length(), 0);
        assert!(geometry.chunk_plaintext_length(0).is_err());

        let mut source = InMemory(bytes);
        let mut reader = StreamReader::open(&mut source, &object_key(), &identity()).unwrap();
        assert_eq!(reader.verify_complete().unwrap(), 0);
    }

    #[test]
    fn one_partial_chunk_is_also_the_last_chunk() {
        let plaintext = pattern(1000);
        let bytes = build(&plaintext);
        let reader = open(&bytes);
        let commit = reader.read_final_commit().unwrap();
        assert_eq!(commit.chunk_count(), 1);
        assert_eq!(commit.total_plaintext_length(), 1000);
        assert_eq!(commit.last_chunk_plaintext_length(), 1000);
        assert_eq!(reader.verify_complete().unwrap(), 1000);
        assert_eq!(
            reader.read_range(0, 1000).unwrap().as_slice(),
            &plaintext[..]
        );
    }

    #[test]
    fn an_exact_multiple_writes_no_zero_length_trailing_record() {
        let plaintext = pattern(2 * CHUNK as usize);
        let bytes = build(&plaintext);
        let reader = open(&bytes);
        let commit = reader.read_final_commit().unwrap();
        assert_eq!(commit.chunk_count(), 2);
        assert_eq!(commit.last_chunk_plaintext_length(), CHUNK);
        assert_eq!(commit.total_plaintext_length(), u64::from(2 * CHUNK));
        assert_eq!(reader.verify_complete().unwrap(), u64::from(2 * CHUNK));
    }

    #[test]
    fn many_chunks_with_a_partial_final_chunk_round_trip() {
        let plaintext = pattern(3 * CHUNK as usize + 17);
        let bytes = build(&plaintext);
        let reader = open(&bytes);
        let commit = reader.read_final_commit().unwrap();
        assert_eq!(commit.chunk_count(), 4);
        assert_eq!(commit.last_chunk_plaintext_length(), 17);
        assert_eq!(reader.verify_complete().unwrap(), plaintext.len() as u64);
        assert_eq!(
            reader
                .read_range(0, plaintext.len() as u64)
                .unwrap()
                .as_slice(),
            &plaintext[..]
        );
    }

    #[test]
    fn the_seek_formula_matches_the_walked_record_offsets() {
        let bytes = build(&pattern(3 * CHUNK as usize + 5));
        let reader = open(&bytes);
        let mut walked = reader.layout().first_chunk_offset();
        for index in 0..reader.layout().chunk_count() {
            assert_eq!(
                reader.record_offset(index).unwrap(),
                walked,
                "index {index}"
            );
            let header = read_chunk_header(&bytes, walked, index).unwrap();
            walked += header.record_length();
        }
    }

    #[test]
    fn a_range_across_chunk_boundaries_returns_the_source_bytes() {
        let plaintext = pattern(2 * CHUNK as usize + 100);
        let bytes = build(&plaintext);
        let reader = open(&bytes);
        for (offset, length) in [
            (0u64, 1u64),
            (u64::from(CHUNK) - 1, 2),
            (u64::from(CHUNK), 10),
            (u64::from(CHUNK) - 5, 10),
            (u64::from(2 * CHUNK) - 3, 6),
            (0, plaintext.len() as u64),
            (plaintext.len() as u64, 0),
        ] {
            let read = reader.read_range(offset, length).unwrap();
            let from = usize::try_from(offset).unwrap();
            let to = from + usize::try_from(length).unwrap();
            assert_eq!(
                read.as_slice(),
                &plaintext[from..to],
                "range {offset}+{length}"
            );
            assert_eq!(read.capacity(), to - from, "range {offset}+{length}");
        }
    }

    #[test]
    fn a_range_the_allocator_refuses_is_a_resource_failure() {
        let error = reserve_range(u64::MAX).unwrap_err();
        assert_eq!(error.status(), ChurStatus::ResourceLimitExceeded);
    }

    #[test]
    fn a_range_past_the_authenticated_length_is_refused() {
        let bytes = build(&pattern(100));
        let reader = open(&bytes);
        assert_eq!(
            reader.read_range(0, 101).unwrap_err().status(),
            ChurStatus::InvalidInput
        );
        assert_eq!(
            reader.read_range(u64::MAX, 1).unwrap_err().status(),
            ChurStatus::InvalidInput
        );
    }

    #[test]
    fn a_wrong_magic_is_object_corrupt() {
        let mut bytes = build(b"");
        bytes[4] = b'X';
        assert_eq!(
            Layout::parse(&bytes).unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
    }

    #[test]
    fn non_zero_flags_or_reserved_and_a_wrong_header_length_are_object_corrupt() {
        for offset in [0x0e, 0x1a] {
            let mut bytes = build(b"");
            bytes[offset] = 0x01;
            assert_eq!(
                Layout::parse(&bytes).unwrap_err().status(),
                ChurStatus::ObjectCorrupt,
                "offset {offset:#x}"
            );
        }
        let mut bytes = build(b"");
        bytes[0x13] = 0x1d;
        assert_eq!(
            Layout::parse(&bytes).unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
    }

    #[test]
    fn an_unknown_version_profile_or_suite_is_unsupported() {
        for (offset, expected) in [
            (0x09, ChurStatus::UnsupportedVersion),
            (0x0b, ChurStatus::UnsupportedVersion),
            (0x0d, ChurStatus::UnsupportedSuite),
            (0x19, ChurStatus::UnsupportedVersion),
        ] {
            let mut bytes = build(b"");
            bytes[offset] = 0x03;
            assert_eq!(
                Layout::parse(&bytes).unwrap_err().status(),
                expected,
                "offset {offset:#x}"
            );
        }
    }

    #[test]
    fn a_manifest_record_length_outside_the_bound_is_rejected() {
        for value in [39u32, 65_537] {
            let mut bytes = build(b"");
            bytes[0x14..0x18].copy_from_slice(&value.to_be_bytes());
            assert_eq!(
                Layout::parse(&bytes).unwrap_err().status(),
                ChurStatus::ObjectCorrupt,
                "length {value}"
            );
        }
    }

    #[test]
    fn a_missing_final_commit_is_object_incomplete() {
        let bytes = build(&pattern(100));
        let truncated = &bytes[..bytes.len() - (32 + 144)];
        let layout = Layout::parse(truncated).unwrap();
        assert!(!layout.has_final_commit());
        let reader = ContainerReader::open(truncated, &object_key(), &identity()).unwrap();
        assert_eq!(
            reader.read_final_commit().unwrap_err().status(),
            ChurStatus::ObjectIncomplete
        );
        assert_eq!(
            reader.verify_complete().unwrap_err().status(),
            ChurStatus::ObjectIncomplete
        );
    }

    #[test]
    fn bytes_after_the_final_commit_are_rejected() {
        let mut bytes = build(&pattern(100));
        bytes.push(0x00);
        assert_eq!(
            Layout::parse(&bytes).unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
    }

    #[test]
    fn an_unallocated_record_type_is_object_corrupt() {
        let bytes = build(&pattern(100));
        let offset = usize::try_from(Layout::parse(&bytes).unwrap().first_chunk_offset()).unwrap();
        for value in [0x00u8, 0x03, 0xff] {
            let mut damaged = bytes.clone();
            damaged[offset] = value;
            assert_eq!(
                Layout::parse(&damaged).unwrap_err().status(),
                ChurStatus::ObjectCorrupt,
                "record type {value:#x}"
            );
        }
    }

    #[test]
    fn a_forged_chunk_header_is_rejected_without_a_key() {
        let bytes = build(&pattern(100));
        let offset = usize::try_from(Layout::parse(&bytes).unwrap().first_chunk_offset()).unwrap();
        let cases: [(usize, &[u8]); 4] = [
            (offset + 1, &[0x02]),
            (offset + 2, &[0x00, 0x01]),
            (offset + 4, &[0, 0, 0, 0, 0, 0, 0, 1]),
            (offset + 16, &[0, 0, 0, 99]),
        ];
        for (at, replacement) in cases {
            let mut damaged = bytes.clone();
            damaged[at..at + replacement.len()].copy_from_slice(replacement);
            assert_eq!(
                Layout::parse(&damaged).unwrap_err().status(),
                ChurStatus::ObjectCorrupt,
                "forged bytes at {at}"
            );
        }
    }

    #[test]
    fn a_final_commit_ciphertext_length_outside_the_bound_is_rejected() {
        let bytes = build(b"");
        let offset = usize::try_from(Layout::parse(&bytes).unwrap().first_chunk_offset()).unwrap();
        for value in [15u32, 4097] {
            let mut damaged = bytes.clone();
            damaged[offset + 4..offset + 8].copy_from_slice(&value.to_be_bytes());
            assert_eq!(
                Layout::parse(&damaged).unwrap_err().status(),
                ChurStatus::ObjectCorrupt,
                "length {value}"
            );
        }
    }

    #[test]
    fn opening_under_another_identity_fails() {
        let bytes = build(&pattern(100));
        for other in [
            StreamIdentity {
                object_id: id(0x12),
                ..identity()
            },
            StreamIdentity {
                stream_id: id(0x23),
                ..identity()
            },
            StreamIdentity {
                stream_kind: StreamKind::ThumbnailSmall,
                ..identity()
            },
            StreamIdentity {
                stream_revision: 2,
                ..identity()
            },
        ] {
            assert!(
                ContainerReader::open(&bytes, &object_key(), &other).is_err(),
                "a container opened under a foreign identity"
            );
        }
    }

    #[test]
    fn opening_under_another_object_key_fails() {
        let bytes = build(&pattern(100));
        assert!(ContainerReader::open(&bytes, &Key::new([0x45; 32]), &identity()).is_err());
    }

    #[test]
    fn a_substituted_chunk_from_another_index_fails_authentication() {
        let plaintext = pattern(2 * CHUNK as usize);
        let bytes = build(&plaintext);
        let stride = (CHUNK + 20 + 16) as usize;
        let first = usize::try_from(Layout::parse(&bytes).unwrap().first_chunk_offset()).unwrap();
        let mut damaged = bytes.clone();
        let (body0, body1) = (first + 20, first + stride + 20);
        let borrowed = bytes[body1..body1 + CHUNK as usize + 16].to_vec();
        damaged[body0..body0 + CHUNK as usize + 16].copy_from_slice(&borrowed);
        let reader = open(&damaged);
        assert_eq!(
            reader.read_chunk(0).unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
    }

    #[test]
    fn a_manifest_record_from_another_container_fails_to_open() {
        let mine = build(&pattern(100));
        let other = encode_container(
            &object_key(),
            manifest(),
            Nonce::new([0x77; NONCE_LEN]),
            &pattern(200),
            Nonce::new([0x88; NONCE_LEN]),
            1,
        )
        .unwrap();
        let mut spliced = mine.clone();
        spliced[28..28 + 125].copy_from_slice(&other[28..28 + 125]);
        let reader = open(&spliced);
        assert_ne!(
            reader.manifest_commitment(),
            open(&mine).manifest_commitment()
        );
        assert_eq!(
            reader.read_chunk(0).unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
        assert_eq!(
            reader.read_final_commit().unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
    }

    #[test]
    fn every_single_byte_change_in_a_small_container_is_caught() {
        let bytes = build(&pattern(64));
        for index in 0..bytes.len() {
            let mut damaged = bytes.clone();
            damaged[index] ^= 0x01;
            let caught = match ContainerReader::open(&damaged, &object_key(), &identity()) {
                Err(_) => true,
                Ok(reader) => reader.verify_complete().is_err(),
            };
            assert!(caught, "a flipped bit at byte {index} was not caught");
        }
    }

    #[test]
    fn a_short_chunk_must_be_the_last_chunk() {
        let mut writer = ContainerWriter::start(
            Vec::new(),
            &object_key(),
            manifest(),
            Nonce::new([1; NONCE_LEN]),
        )
        .unwrap();
        writer.write_chunk(&pattern(10)).unwrap();
        assert_eq!(
            writer.write_chunk(&pattern(10)).unwrap_err().status(),
            ChurStatus::InvalidInput
        );
    }

    #[test]
    fn an_empty_or_oversized_chunk_is_refused() {
        let mut writer = ContainerWriter::start(
            Vec::new(),
            &object_key(),
            manifest(),
            Nonce::new([1; NONCE_LEN]),
        )
        .unwrap();
        assert_eq!(
            writer.write_chunk(b"").unwrap_err().status(),
            ChurStatus::InvalidInput
        );
        assert_eq!(
            writer
                .write_chunk(&pattern(CHUNK as usize + 1))
                .unwrap_err()
                .status(),
            ChurStatus::InvalidInput
        );
    }

    #[test]
    fn a_chunk_size_outside_the_range_or_off_the_multiple_is_refused() {
        for size in [65_535u32, 8_388_609, 65_536 + 1] {
            assert!(
                CanonicalManifest::new(
                    identity(),
                    None,
                    size,
                    [0; NONCE_PREFIX_LEN],
                    1,
                    MediaProperties::opaque(),
                )
                .is_err(),
                "chunk size {size}"
            );
        }
        assert!(
            CanonicalManifest::new(
                identity(),
                None,
                8_388_608,
                [0; NONCE_PREFIX_LEN],
                1,
                MediaProperties::opaque(),
            )
            .is_ok()
        );
    }

    #[test]
    fn the_source_content_revision_is_present_exactly_for_a_derived_kind() {
        assert!(
            CanonicalManifest::new(
                identity(),
                Some(1),
                CHUNK,
                [0; NONCE_PREFIX_LEN],
                1,
                MediaProperties::opaque(),
            )
            .is_err()
        );
        assert!(
            CanonicalManifest::new(
                StreamIdentity {
                    stream_kind: StreamKind::GridPreview,
                    ..identity()
                },
                None,
                CHUNK,
                [0; NONCE_PREFIX_LEN],
                1,
                MediaProperties::opaque(),
            )
            .is_err()
        );
    }

    #[test]
    fn media_properties_reject_a_dimension_the_class_does_not_carry() {
        assert!(MediaProperties::new(MediaClass::Audio, 1, 0, 0).is_err());
        assert!(MediaProperties::new(MediaClass::Image, 1, 1, 1).is_err());
        assert!(MediaProperties::new(MediaClass::Opaque, 0, 0, 0).is_ok());
        assert!(MediaProperties::new(MediaClass::Video, 1920, 1080, 5000).is_ok());
    }

    fn final_commit() -> CanonicalFinalCommit {
        CanonicalFinalCommit {
            object_id: id(1),
            stream_id: id(2),
            stream_revision: 3,
            manifest_commitment: [4; COMMITMENT_LEN],
            chunk_count: 5,
            total_plaintext_length: 6,
            last_chunk_plaintext_length: 7,
            ordered_chunk_commitment: [8; COMMITMENT_LEN],
            commit_generation: 9,
        }
    }

    #[test]
    fn a_manifest_round_trips_through_encode_and_decode() {
        let manifest = manifest();
        assert_eq!(
            CanonicalManifest::decode(&manifest.encode()).unwrap(),
            manifest
        );
        let commit = final_commit();
        assert_eq!(
            CanonicalFinalCommit::decode(&commit.encode()).unwrap(),
            commit
        );
    }

    #[test]
    fn a_reserved_identifier_in_a_sealed_record_is_object_corrupt() {
        let manifest = manifest().encode();
        let commit = final_commit().encode();
        for field in [0..ID_LEN, ID_LEN..2 * ID_LEN] {
            let mut bytes = manifest.clone();
            bytes[field.clone()].fill(0);
            assert_eq!(
                CanonicalManifest::decode(&bytes).unwrap_err().status(),
                ChurStatus::ObjectCorrupt
            );
            let mut bytes = commit.clone();
            bytes[field].fill(0);
            assert_eq!(
                CanonicalFinalCommit::decode(&bytes).unwrap_err().status(),
                ChurStatus::ObjectCorrupt
            );
        }
    }

    #[test]
    fn a_manifest_with_trailing_bytes_is_non_canonical() {
        let mut encoded = manifest().encode();
        encoded.push(0);
        assert_eq!(
            CanonicalManifest::decode(&encoded).unwrap_err().status(),
            ChurStatus::NonCanonicalEncoding
        );
    }

    #[test]
    fn a_presence_byte_other_than_zero_or_one_is_non_canonical() {
        let mut encoded = manifest().encode();
        encoded[37] = 0x02;
        assert_eq!(
            CanonicalManifest::decode(&encoded).unwrap_err().status(),
            ChurStatus::NonCanonicalEncoding
        );
    }

    fn build_v2(plaintext: &[u8]) -> Vec<u8> {
        build_version(plaintext, ContainerVersion::V2)
    }

    fn deviant(plaintext: &[u8], deviation: PaddingDeviation) -> Vec<u8> {
        encode_deviant_container(
            &object_key(),
            manifest(),
            Nonce::new([0x55; NONCE_LEN]),
            plaintext,
            Nonce::new([0x66; NONCE_LEN]),
            deviation,
        )
        .unwrap()
    }

    fn stream_open(bytes: Vec<u8>) -> Result<StreamReader<InMemory>> {
        StreamReader::open(InMemory(bytes), &object_key(), &identity())
    }

    #[test]
    fn the_bucket_rule_holds_at_its_edges() {
        const MIB: u64 = 1 << 20;
        let cases = [
            (0, 0),
            (1, 4_096),
            (4_096, 4_096),
            (4_097, 8_192),
            (65_536, 65_536),
            (65_537, 131_072),
            (MIB - 1, MIB),
            (MIB, MIB),
            (MIB + 1, 2 * MIB),
            (3 * MIB + 1, 4 * MIB),
            (32 * MIB, 32 * MIB),
            (32 * MIB + 1, 34 * MIB),
            (64 * MIB + 1, 68 * MIB),
            (bounds::TOTAL_PLAINTEXT_MAX - 1, bounds::TOTAL_PLAINTEXT_MAX),
            (bounds::TOTAL_PLAINTEXT_MAX, bounds::TOTAL_PLAINTEXT_MAX),
        ];
        for (length, bucket) in cases {
            assert_eq!(padded_length(length), bucket, "length {length}");
        }
        for length in [MIB + 1, 5 * MIB + 3, 33 * MIB, 100 * MIB + 7, 3 << 30] {
            let padding = padded_length(length) - length;
            assert!(padding < MIB || padding < length / 16, "length {length}");
        }
    }

    #[test]
    fn the_padded_chunk_count_can_pass_the_bound_the_object_meets() {
        let chunk_size = 33 * 4_096;
        let capacity = u64::from(chunk_size) * bounds::CHUNK_COUNT_MAX;
        let object = capacity - 1;
        assert_eq!(
            object.div_ceil(u64::from(chunk_size)),
            bounds::CHUNK_COUNT_MAX
        );
        assert!(padded_chunk_count(object, chunk_size) > bounds::CHUNK_COUNT_MAX);
        assert_eq!(
            padded_chunk_count(32 << 32, chunk_size),
            (32u64 << 32).div_ceil(u64::from(chunk_size))
        );
        assert_eq!(padded_chunk_count(0, chunk_size), 0);
        assert_eq!(padded_chunk_count(1, CHUNK), 1);
    }

    #[test]
    fn a_v2_container_round_trips_at_the_bucket_edges() {
        for length in [
            1usize,
            1000,
            4_096,
            4_097,
            CHUNK as usize,
            CHUNK as usize + 1,
        ] {
            let plaintext = pattern(length);
            let bytes = build_v2(&plaintext);
            assert_eq!(&bytes[0x08..0x0a], &[0, 2]);
            let reader = open(&bytes);
            let commit = reader.read_final_commit().unwrap();
            assert_eq!(commit.total_plaintext_length(), length as u64);
            assert_eq!(
                stored_length(&commit, CHUNK).unwrap(),
                padded_length(length as u64)
            );
            assert_eq!(reader.verify_complete().unwrap(), length as u64);
            assert_eq!(
                reader.read_range(0, length as u64).unwrap().as_slice(),
                &plaintext[..]
            );
            assert_eq!(
                reader.read_range(length as u64, 1).unwrap_err().status(),
                ChurStatus::InvalidInput
            );

            let mut stream = stream_open(bytes).unwrap();
            assert_eq!(stream.size(), length as u64);
            assert_eq!(stream.verify_complete().unwrap(), length as u64);
            assert_eq!(
                stream.read_range(0, length as u64).unwrap().as_slice(),
                &plaintext[..]
            );
            let mut joined = Vec::new();
            for index in 0..stream.geometry().chunk_count() {
                joined.extend_from_slice(&stream.read_chunk(index).unwrap());
            }
            assert_eq!(joined, plaintext, "length {length}");
        }
    }

    #[test]
    fn a_v2_zero_byte_stream_has_no_chunk_records() {
        let bytes = build_v2(b"");
        let reader = open(&bytes);
        assert_eq!(reader.verify_complete().unwrap(), 0);
        assert_eq!(stream_open(bytes).unwrap().size(), 0);
    }

    #[test]
    fn objects_in_one_bucket_have_equal_container_lengths() {
        let lengths = [
            CHUNK as usize + 1,
            CHUNK as usize + 2_000,
            2 * CHUNK as usize,
        ];
        let sizes: Vec<usize> = lengths
            .iter()
            .map(|length| build_v2(&pattern(*length)).len())
            .collect();
        assert!(sizes.windows(2).all(|pair| pair[0] == pair[1]), "{sizes:?}");
        let small: Vec<usize> = [1usize, 100, 4_096]
            .iter()
            .map(|length| build_v2(&pattern(*length)).len())
            .collect();
        assert!(small.windows(2).all(|pair| pair[0] == pair[1]), "{small:?}");
        assert_ne!(build_v2(&pattern(4_097)).len(), small[0]);
    }

    #[test]
    fn a_v1_container_still_reads_beside_v2() {
        let plaintext = pattern(2 * CHUNK as usize + 17);
        let bytes = build(&plaintext);
        assert_eq!(&bytes[0x08..0x0a], &[0, 1]);
        let mut stream = stream_open(bytes).unwrap();
        assert_eq!(stream.version(), ContainerVersion::V1);
        assert_eq!(stream.size(), plaintext.len() as u64);
        assert_eq!(stream.verify_complete().unwrap(), plaintext.len() as u64);
        assert_eq!(
            stream
                .read_range(0, plaintext.len() as u64)
                .unwrap()
                .as_slice(),
            &plaintext[..]
        );
    }

    #[test]
    fn a_non_zero_padding_byte_is_refused() {
        let plaintext = pattern(1000);
        let bytes = deviant(&plaintext, PaddingDeviation::PaddingByte(0x01));
        let reader = open(&bytes);
        assert_eq!(
            reader.verify_complete().unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
        assert_eq!(
            reader.read_range(0, 10).unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
        let mut stream = stream_open(bytes).unwrap();
        assert_eq!(
            stream.verify_complete().unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
        assert_eq!(
            stream.read_chunk(0).unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
    }

    #[test]
    fn a_padding_only_chunk_with_a_non_zero_byte_is_refused() {
        let bytes = deviant(
            &pattern(CHUNK as usize + 1),
            PaddingDeviation::PaddingByte(0x80),
        );
        let reader = open(&bytes);
        assert!(reader.read_range(0, 10).is_ok());
        assert_eq!(
            reader.verify_complete().unwrap_err().status(),
            ChurStatus::ObjectCorrupt
        );
    }

    #[test]
    fn a_stream_short_of_or_past_its_bucket_is_refused() {
        for deviation in [
            PaddingDeviation::ShortOfBucket,
            PaddingDeviation::PastBucket,
        ] {
            let bytes = deviant(&pattern(1000), deviation);
            assert_eq!(
                ContainerReader::open(&bytes, &object_key(), &identity())
                    .unwrap()
                    .verify_complete()
                    .unwrap_err()
                    .status(),
                ChurStatus::ObjectCorrupt,
                "{deviation:?}"
            );
            assert_eq!(
                stream_open(bytes).err().map(|error| error.status()),
                Some(ChurStatus::ObjectCorrupt),
                "{deviation:?}"
            );
        }
    }

    #[test]
    fn a_truncated_or_extended_v2_container_is_refused() {
        let bytes = build_v2(&pattern(CHUNK as usize + 1));
        let cut = Layout::parse(&bytes).unwrap().first_chunk_offset() as usize
            + ChunkHeader::LEN
            + CHUNK as usize
            + TAG_LEN;
        assert!(stream_open(bytes[..cut].to_vec()).is_err());
        assert!(
            ContainerReader::open(&bytes[..cut], &object_key(), &identity())
                .unwrap()
                .verify_complete()
                .is_err()
        );
        let mut longer = bytes.clone();
        longer.push(0);
        assert!(stream_open(longer.clone()).is_err());
        assert!(ContainerReader::open(&longer, &object_key(), &identity()).is_err());
    }

    #[test]
    fn a_version_relabel_fails_authentication() {
        for (bytes, version) in [
            (build_v2(&pattern(4_096)), 1u8),
            (build(&pattern(4_096)), 2u8),
        ] {
            let mut relabelled = bytes;
            relabelled[0x09] = version;
            let reader = open(&relabelled);
            assert_eq!(
                reader.verify_complete().unwrap_err().status(),
                ChurStatus::ObjectCorrupt
            );
        }
    }

    #[test]
    fn a_v2_writer_refuses_to_finish_before_its_padding() {
        let mut writer = ContainerWriter::start(
            Vec::new(),
            &object_key(),
            manifest(),
            Nonce::new([1; NONCE_LEN]),
        )
        .unwrap();
        for _ in 0..3 {
            writer.write_chunk(&pattern(CHUNK as usize)).unwrap();
        }
        assert!(writer.padding_pending());
        writer.write_padding_chunk().unwrap();
        assert!(!writer.padding_pending());
        assert_eq!(
            writer.write_padding_chunk().unwrap_err().status(),
            ChurStatus::InvalidInput
        );
        assert_eq!(
            writer.write_chunk(&pattern(1)).unwrap_err().status(),
            ChurStatus::InvalidInput
        );
        assert_eq!(writer.total_plaintext_length(), 3 * u64::from(CHUNK));
        assert_eq!(writer.chunk_count(), 4);
        assert!(writer.finish(Nonce::new([2; NONCE_LEN]), 1).is_ok());

        let mut pending = ContainerWriter::start(
            Vec::new(),
            &object_key(),
            manifest(),
            Nonce::new([1; NONCE_LEN]),
        )
        .unwrap();
        for _ in 0..3 {
            pending.write_chunk(&pattern(CHUNK as usize)).unwrap();
        }
        assert_eq!(
            pending
                .finish(Nonce::new([2; NONCE_LEN]), 1)
                .err()
                .map(|error| error.status()),
            Some(ChurStatus::InvalidInput)
        );
    }
}
