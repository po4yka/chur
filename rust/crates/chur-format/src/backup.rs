use chur_core::{Error, Id, Result, bail, ensure, limits::backup as bounds, status::ChurStatus};
use chur_crypto::commit::{Commitment, Committer};
use chur_crypto::kdf::{self, Context, Label};
use chur_crypto::tuple::{Tuple, tag};
use chur_crypto::{Key, Nonce, aead};
use zeroize::Zeroizing;

use crate::codec::Reader;
use crate::constants::{
    BACKUP_VERSION_V1, BACKUP_VERSION_V2, ENCODING_PROFILE_V1, MAGIC_BACKUP, SUITE_V1, StreamKind,
};

pub const PREAMBLE_LEN: usize = 32;

pub const RECORD_HEADER_LEN: usize = 12;

pub const RECORD_VERSION_V1: u8 = 0x01;

pub const STREAM_ENTRY_LEN: usize = 16 + 16 + 1 + 4 + 8 + 32 + 32;

pub const SLOT_ENTRY_LEN: usize = 16 + 1 + 8;

pub const MANIFEST_PLAINTEXT_LEN: usize = 16 + 2 + 16 + 8 + 1 + 16 + 8 + 2 + 4 + 4 + 32 + 8;

pub const FINAL_COMMIT_PLAINTEXT_LEN: usize = 16 + 8 + 4 + 4 + 32;

pub const FINAL_COMMIT_PLAINTEXT_LEN_V2: usize = FINAL_COMMIT_PLAINTEXT_LEN + 4 + 32;

fn supported_version(backup_version: u16) -> bool {
    matches!(backup_version, BACKUP_VERSION_V1 | BACKUP_VERSION_V2)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum RecordType {
    Manifest = 0x01,
    Descriptor = 0x02,
    CatalogExport = 0x03,
    Container = 0x04,
    Envelope = 0x05,
    IncrementalSegment = 0x06,
    FinalCommit = 0x07,
}

impl RecordType {
    pub fn from_byte(value: u8) -> Result<Self> {
        match value {
            0x01 => Ok(Self::Manifest),
            0x02 => Ok(Self::Descriptor),
            0x03 => Ok(Self::CatalogExport),
            0x04 => Ok(Self::Container),
            0x05 => Ok(Self::Envelope),
            0x06 => Ok(Self::IncrementalSegment),
            0x07 => Ok(Self::FinalCommit),
            _ => bail!(
                VaultCorrupt,
                "the package carries an unallocated record type"
            ),
        }
    }
}

fn package_id(bytes: [u8; 16]) -> Result<Id> {
    Id::new(bytes).map_err(|_| {
        Error::new(
            ChurStatus::VaultCorrupt,
            "the package carries the reserved all-zero identifier",
        )
    })
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Framing {
    Native,
    AgeBinary,
    AgeArmored,
}

pub fn framing_of(head: &[u8]) -> Result<Framing> {
    ensure!(
        head.len() >= 8,
        VaultCorrupt,
        "the file is shorter than an eight-byte magic"
    );
    match &head[..8] {
        b if b == MAGIC_BACKUP => Ok(Framing::Native),
        b"age-encr" => Ok(Framing::AgeBinary),
        b"-----BEG" => Ok(Framing::AgeArmored),
        _ => bail!(VaultCorrupt, "the file is not a Chur backup package"),
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PublicPreamble {
    backup_version: u16,
    record_count: u64,
}

impl PublicPreamble {
    pub fn new(backup_version: u16, record_count: u64) -> Result<Self> {
        ensure!(
            supported_version(backup_version),
            UnsupportedVersion,
            "the package declares an unsupported backup version"
        );
        let maximum = if backup_version == BACKUP_VERSION_V1 {
            bounds::RECORD_COUNT_MAX
        } else {
            bounds::RECORD_COUNT_MAX_V2
        };
        ensure!(
            (bounds::RECORD_COUNT_MIN..=maximum).contains(&record_count),
            ResourceLimitExceeded,
            "the record count is outside the §13 bound"
        );
        Ok(Self {
            backup_version,
            record_count,
        })
    }

    #[must_use]
    pub const fn backup_version(&self) -> u16 {
        self.backup_version
    }

    #[must_use]
    pub const fn record_count(&self) -> u64 {
        self.record_count
    }

    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(PREAMBLE_LEN);
        out.extend_from_slice(&MAGIC_BACKUP);
        out.extend_from_slice(&self.backup_version.to_be_bytes());
        out.extend_from_slice(&ENCODING_PROFILE_V1.to_be_bytes());
        out.extend_from_slice(&SUITE_V1.to_be_bytes());
        out.extend_from_slice(&0u16.to_be_bytes());
        #[expect(
            clippy::cast_possible_truncation,
            reason = "PREAMBLE_LEN is 32 and the field is the constant 32"
        )]
        out.extend_from_slice(&(PREAMBLE_LEN as u32).to_be_bytes());
        out.extend_from_slice(&0u32.to_be_bytes());
        out.extend_from_slice(&self.record_count.to_be_bytes());
        debug_assert_eq!(out.len(), PREAMBLE_LEN);
        out
    }

    pub fn decode(bytes: &[u8]) -> Result<Self> {
        ensure!(
            bytes.len() >= PREAMBLE_LEN,
            VaultCorrupt,
            "the package is shorter than its preamble"
        );
        ensure!(
            bytes[..8] == MAGIC_BACKUP,
            VaultCorrupt,
            "the package magic is not CHURBAK1"
        );
        let mut reader = Reader::new(&bytes[8..PREAMBLE_LEN], ChurStatus::VaultCorrupt);
        let backup_version = reader.u16()?;
        let profile = reader.u16()?;
        let suite = reader.u16()?;
        let flags = reader.u16()?;
        let header_length = reader.u32()?;
        let reserved = reader.u32()?;
        let record_count = reader.u64()?;

        ensure!(
            supported_version(backup_version),
            UnsupportedVersion,
            "the package declares an unsupported backup version"
        );
        ensure!(
            profile == ENCODING_PROFILE_V1,
            UnsupportedVersion,
            "the package declares an unsupported encoding profile"
        );
        ensure!(
            suite == SUITE_V1,
            UnsupportedSuite,
            "the package declares an unsupported suite"
        );
        ensure!(flags == 0, VaultCorrupt, "the package flags are not zero");
        #[expect(
            clippy::cast_possible_truncation,
            reason = "PREAMBLE_LEN is the constant 32"
        )]
        let expected_header = PREAMBLE_LEN as u32;
        ensure!(
            header_length == expected_header,
            VaultCorrupt,
            "the package header length is not the v1 value"
        );
        ensure!(
            reserved == 0,
            VaultCorrupt,
            "the package reserved field is not zero"
        );
        Self::new(backup_version, record_count)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RecordHeader {
    pub record_type: RecordType,
    pub payload_length: u64,
}

impl RecordHeader {
    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(RECORD_HEADER_LEN);
        out.push(self.record_type as u8);
        out.push(RECORD_VERSION_V1);
        out.extend_from_slice(&0u16.to_be_bytes());
        out.extend_from_slice(&self.payload_length.to_be_bytes());
        out
    }

    pub fn decode(bytes: &[u8]) -> Result<Self> {
        ensure!(
            bytes.len() >= RECORD_HEADER_LEN,
            VaultCorrupt,
            "the record header is short"
        );
        let record_type = RecordType::from_byte(bytes[0])?;
        ensure!(
            bytes[1] == RECORD_VERSION_V1,
            VaultCorrupt,
            "the record declares an unsupported record version"
        );
        ensure!(
            u16::from_be_bytes([bytes[2], bytes[3]]) == 0,
            VaultCorrupt,
            "the record reserved field is not zero"
        );
        let payload_length = u64::from_be_bytes([
            bytes[4], bytes[5], bytes[6], bytes[7], bytes[8], bytes[9], bytes[10], bytes[11],
        ]);
        Ok(Self {
            record_type,
            payload_length,
        })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct StreamInventoryEntry {
    pub object_id: Id,
    pub stream_id: Id,
    pub stream_kind: StreamKind,
    pub stream_revision: u32,
    pub ciphertext_length: u64,
    pub manifest_commitment: [u8; 32],
    pub ordered_chunk_commitment: [u8; 32],
}

impl StreamInventoryEntry {
    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(STREAM_ENTRY_LEN);
        out.extend_from_slice(self.object_id.as_bytes());
        out.extend_from_slice(self.stream_id.as_bytes());
        out.push(self.stream_kind.value());
        out.extend_from_slice(&self.stream_revision.to_be_bytes());
        out.extend_from_slice(&self.ciphertext_length.to_be_bytes());
        out.extend_from_slice(&self.manifest_commitment);
        out.extend_from_slice(&self.ordered_chunk_commitment);
        debug_assert_eq!(out.len(), STREAM_ENTRY_LEN);
        out
    }

    pub fn decode(bytes: &[u8]) -> Result<Self> {
        ensure!(
            bytes.len() == STREAM_ENTRY_LEN,
            VaultCorrupt,
            "the stream inventory entry is not its canonical length"
        );
        let mut reader = Reader::new(bytes, ChurStatus::VaultCorrupt);
        let object_id = package_id(reader.fixed()?)?;
        let stream_id = package_id(reader.fixed()?)?;
        let stream_kind = StreamKind::from_value(reader.u8()?)
            .ok_or_else(|| Error::new(ChurStatus::VaultCorrupt, "an unallocated stream kind"))?;
        let stream_revision = reader.u32()?;
        let ciphertext_length = reader.u64()?;
        let manifest_commitment = reader.fixed::<32>()?;
        let ordered_chunk_commitment = reader.fixed::<32>()?;
        Ok(Self {
            object_id,
            stream_id,
            stream_kind,
            stream_revision,
            ciphertext_length,
            manifest_commitment,
            ordered_chunk_commitment,
        })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SlotInventoryEntry {
    pub slot_id: Id,
    pub slot_type: u8,
    pub slot_generation: u64,
}

impl SlotInventoryEntry {
    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(SLOT_ENTRY_LEN);
        out.extend_from_slice(self.slot_id.as_bytes());
        out.push(self.slot_type);
        out.extend_from_slice(&self.slot_generation.to_be_bytes());
        debug_assert_eq!(out.len(), SLOT_ENTRY_LEN);
        out
    }
}

pub struct InventoryCommitter {
    inner: Committer,
    streams: u32,
    slots: u32,
}

impl Default for InventoryCommitter {
    fn default() -> Self {
        Self::new()
    }
}

impl InventoryCommitter {
    #[must_use]
    pub fn new() -> Self {
        Self {
            inner: Committer::new(tag::BACKUP_INVENTORY_COMMITMENT),
            streams: 0,
            slots: 0,
        }
    }

    pub fn add_stream(&mut self, entry: &StreamInventoryEntry) -> Result<()> {
        ensure!(
            self.slots == 0,
            Conflict,
            "§7.1 orders every stream entry before every slot entry"
        );
        ensure!(
            (self.streams as usize) < bounds::STREAM_ENTRIES_MAX,
            ResourceLimitExceeded,
            "the inventory exceeds the §13 stream-entry bound"
        );
        self.inner.update(&entry.encode());
        self.streams += 1;
        Ok(())
    }

    pub fn add_slot(&mut self, entry: &SlotInventoryEntry) -> Result<()> {
        ensure!(
            (self.slots as usize) < bounds::SLOT_ENTRIES_MAX,
            ResourceLimitExceeded,
            "the inventory exceeds the §13 slot-entry bound"
        );
        self.inner.update(&entry.encode());
        self.slots += 1;
        Ok(())
    }

    #[must_use]
    pub const fn stream_count(&self) -> u32 {
        self.streams
    }

    #[must_use]
    pub const fn slot_count(&self) -> u32 {
        self.slots
    }

    #[must_use]
    pub fn finish(&self) -> Commitment {
        self.inner.finish()
    }
}

pub fn manifest_key(root: &Key, vault_id: &Id) -> Result<Key> {
    kdf::derive_from(root, Label::RootBackupManifest, &Context::vault(vault_id))
}

fn manifest_aad(backup_version: u16, vault_id: &Id) -> Vec<u8> {
    Tuple::new(tag::BACKUP_MANIFEST_AAD)
        .u16(backup_version)
        .u16(SUITE_V1)
        .id(vault_id)
        .finish()
}

fn final_commit_aad(backup_version: u16, vault_id: &Id) -> Vec<u8> {
    Tuple::new(tag::BACKUP_FINAL_COMMIT_AAD)
        .u16(backup_version)
        .u16(SUITE_V1)
        .id(vault_id)
        .finish()
}

fn open_sealed(
    payload: &[u8],
    key: &Key,
    aad: &[u8],
    what: &'static str,
) -> Result<Zeroizing<Vec<u8>>> {
    let nonce_len = chur_core::limits::NONCE_LEN;
    ensure!(
        payload.len() > nonce_len,
        VaultCorrupt,
        "the package record is shorter than its nonce"
    );
    let nonce = Nonce::from_slice(&payload[..nonce_len])?;
    aead::open(key, &nonce, &payload[nonce_len..], aad)
        .map_err(|_| Error::new(ChurStatus::VaultCorrupt, what))
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BackupManifest {
    pub backup_id: Id,
    pub backup_version: u16,
    pub vault_id: Id,
    pub created_time_ms: u64,
    pub base_backup_id: Option<Id>,
    pub catalog_generation: u64,
    pub catalog_format_version: u16,
    pub stream_entry_count: u32,
    pub slot_entry_count: u32,
    pub inventory_commitment: [u8; 32],
    pub free_space_required: u64,
}

impl BackupManifest {
    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(MANIFEST_PLAINTEXT_LEN);
        out.extend_from_slice(self.backup_id.as_bytes());
        out.extend_from_slice(&self.backup_version.to_be_bytes());
        out.extend_from_slice(self.vault_id.as_bytes());
        out.extend_from_slice(&self.created_time_ms.to_be_bytes());
        match self.base_backup_id {
            Some(base) => {
                out.push(1);
                out.extend_from_slice(base.as_bytes());
            }
            None => {
                out.push(0);
                out.extend_from_slice(&[0u8; 16]);
            }
        }
        out.extend_from_slice(&self.catalog_generation.to_be_bytes());
        out.extend_from_slice(&self.catalog_format_version.to_be_bytes());
        out.extend_from_slice(&self.stream_entry_count.to_be_bytes());
        out.extend_from_slice(&self.slot_entry_count.to_be_bytes());
        out.extend_from_slice(&self.inventory_commitment);
        out.extend_from_slice(&self.free_space_required.to_be_bytes());
        debug_assert_eq!(out.len(), MANIFEST_PLAINTEXT_LEN);
        out
    }

    pub fn decode(bytes: &[u8]) -> Result<Self> {
        ensure!(
            bytes.len() == MANIFEST_PLAINTEXT_LEN,
            VaultCorrupt,
            "the backup manifest is not its canonical length"
        );
        let mut reader = Reader::new(bytes, ChurStatus::VaultCorrupt);
        let backup_id = package_id(reader.fixed()?)?;
        let backup_version = reader.u16()?;
        let vault_id = package_id(reader.fixed()?)?;
        let created_time_ms = reader.u64()?;
        let base_present = reader.u8()?;
        let base_bytes = reader.fixed::<16>()?;
        let catalog_generation = reader.u64()?;
        let catalog_format_version = reader.u16()?;
        let stream_entry_count = reader.u32()?;
        let slot_entry_count = reader.u32()?;
        let inventory_commitment = reader.fixed::<32>()?;
        let free_space_required = reader.u64()?;

        ensure!(
            supported_version(backup_version),
            VaultCorrupt,
            "the manifest contradicts the preamble's backup version"
        );
        let base_backup_id = match base_present {
            0 => {
                ensure!(
                    base_bytes == [0u8; 16],
                    VaultCorrupt,
                    "the manifest carries a base identifier it declares absent"
                );
                None
            }
            1 => Some(package_id(base_bytes)?),
            _ => bail!(
                VaultCorrupt,
                "the manifest's base discriminant is neither zero nor one"
            ),
        };
        ensure!(
            (stream_entry_count as usize) <= bounds::STREAM_ENTRIES_MAX,
            ResourceLimitExceeded,
            "the manifest declares more stream entries than §13 admits"
        );
        ensure!(
            (slot_entry_count as usize) <= bounds::SLOT_ENTRIES_MAX,
            ResourceLimitExceeded,
            "the manifest declares more slot entries than §13 admits"
        );
        Ok(Self {
            backup_id,
            backup_version,
            vault_id,
            created_time_ms,
            base_backup_id,
            catalog_generation,
            catalog_format_version,
            stream_entry_count,
            slot_entry_count,
            inventory_commitment,
            free_space_required,
        })
    }

    pub fn seal(&self, key: &Key, nonce: &Nonce) -> Result<Vec<u8>> {
        let aad = manifest_aad(self.backup_version, &self.vault_id);
        let sealed = aead::seal(key, nonce, &self.encode(), &aad)?;
        let mut out = Vec::with_capacity(nonce.as_bytes().len() + sealed.len());
        out.extend_from_slice(nonce.as_bytes());
        out.extend_from_slice(&sealed);
        Ok(out)
    }

    pub fn open(payload: &[u8], key: &Key, vault_id: &Id, backup_version: u16) -> Result<Self> {
        let aad = manifest_aad(backup_version, vault_id);
        let plaintext = open_sealed(
            payload,
            key,
            &aad,
            "the backup manifest did not authenticate for this vault and backup",
        )?;
        let manifest = Self::decode_in_package(&plaintext, backup_version)?;
        ensure!(
            manifest.vault_id == *vault_id,
            VaultCorrupt,
            "the manifest names an identity other than the one it authenticated under"
        );
        Ok(manifest)
    }

    pub fn decode_in_package(bytes: &[u8], backup_version: u16) -> Result<Self> {
        let manifest = Self::decode(bytes)?;
        ensure!(
            manifest.backup_version == backup_version,
            VaultCorrupt,
            "the manifest contradicts the preamble's backup version"
        );
        Ok(manifest)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct FinalBackupCommit {
    pub backup_id: Id,
    pub record_count: u64,
    pub stream_entry_count: u32,
    pub slot_entry_count: u32,
    pub inventory_commitment: [u8; 32],
    pub records: Option<RecordSeal>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RecordSeal {
    pub catalog_export_record_count: u32,
    pub record_commitment: [u8; 32],
}

impl FinalBackupCommit {
    #[must_use]
    pub const fn backup_version(&self) -> u16 {
        if self.records.is_some() {
            BACKUP_VERSION_V2
        } else {
            BACKUP_VERSION_V1
        }
    }

    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(FINAL_COMMIT_PLAINTEXT_LEN_V2);
        out.extend_from_slice(self.backup_id.as_bytes());
        out.extend_from_slice(&self.record_count.to_be_bytes());
        out.extend_from_slice(&self.stream_entry_count.to_be_bytes());
        out.extend_from_slice(&self.slot_entry_count.to_be_bytes());
        out.extend_from_slice(&self.inventory_commitment);
        if let Some(records) = &self.records {
            out.extend_from_slice(&records.catalog_export_record_count.to_be_bytes());
            out.extend_from_slice(&records.record_commitment);
        }
        out
    }

    pub fn decode(bytes: &[u8], backup_version: u16) -> Result<Self> {
        let expected = if backup_version == BACKUP_VERSION_V2 {
            FINAL_COMMIT_PLAINTEXT_LEN_V2
        } else {
            FINAL_COMMIT_PLAINTEXT_LEN
        };
        ensure!(
            bytes.len() == expected,
            VaultCorrupt,
            "the final backup commit is not its canonical length"
        );
        let mut reader = Reader::new(bytes, ChurStatus::VaultCorrupt);
        let backup_id = package_id(reader.fixed()?)?;
        let record_count = reader.u64()?;
        let stream_entry_count = reader.u32()?;
        let slot_entry_count = reader.u32()?;
        let inventory_commitment = reader.fixed::<32>()?;
        let records = if backup_version == BACKUP_VERSION_V2 {
            let catalog_export_record_count = reader.u32()?;
            ensure!(
                (1..=bounds::CATALOG_EXPORT_RECORDS_MAX)
                    .contains(&u64::from(catalog_export_record_count)),
                VaultCorrupt,
                "the final backup commit declares a catalog export outside its bound"
            );
            Some(RecordSeal {
                catalog_export_record_count,
                record_commitment: reader.fixed::<32>()?,
            })
        } else {
            None
        };
        Ok(Self {
            backup_id,
            record_count,
            stream_entry_count,
            slot_entry_count,
            inventory_commitment,
            records,
        })
    }

    pub fn seal(&self, key: &Key, vault_id: &Id, nonce: &Nonce) -> Result<Vec<u8>> {
        let aad = final_commit_aad(self.backup_version(), vault_id);
        let sealed = aead::seal(key, nonce, &self.encode(), &aad)?;
        let mut out = Vec::with_capacity(nonce.as_bytes().len() + sealed.len());
        out.extend_from_slice(nonce.as_bytes());
        out.extend_from_slice(&sealed);
        Ok(out)
    }

    pub fn open(
        payload: &[u8],
        key: &Key,
        vault_id: &Id,
        backup_id: &Id,
        backup_version: u16,
    ) -> Result<Self> {
        let aad = final_commit_aad(backup_version, vault_id);
        let plaintext = open_sealed(
            payload,
            key,
            &aad,
            "the final backup commit did not authenticate for this vault and backup",
        )?;
        let commit = Self::decode(&plaintext, backup_version)?;
        ensure!(
            commit.backup_id == *backup_id,
            VaultCorrupt,
            "the final commit names another backup"
        );
        Ok(commit)
    }
}

pub struct RecordCommitter {
    inner: Committer,
}

impl Default for RecordCommitter {
    fn default() -> Self {
        Self::new()
    }
}

impl RecordCommitter {
    #[must_use]
    pub fn new() -> Self {
        Self {
            inner: Committer::new(tag::BACKUP_RECORD_COMMITMENT),
        }
    }

    pub fn begin(&mut self, record_index: u64, header: &RecordHeader) {
        self.inner.update(&record_index.to_be_bytes());
        self.inner.update(&header.encode());
    }

    pub fn update(&mut self, payload: &[u8]) {
        self.inner.update(payload);
    }

    pub fn add(&mut self, record_index: u64, record_type: RecordType, payload: &[u8]) {
        self.begin(
            record_index,
            &RecordHeader {
                record_type,
                payload_length: payload.len() as u64,
            },
        );
        self.update(payload);
    }

    #[must_use]
    pub fn finish(&self) -> Commitment {
        self.inner.finish()
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CatalogExportPosition {
    pub vault_id: Id,
    pub backup_id: Id,
    pub record_index: u64,
    pub chunk_index: u32,
    pub is_final: bool,
}

impl CatalogExportPosition {
    #[must_use]
    pub fn aad(&self) -> Vec<u8> {
        Tuple::new(tag::BACKUP_CATALOG_EXPORT_AAD)
            .u16(BACKUP_VERSION_V2)
            .u16(SUITE_V1)
            .id(&self.vault_id)
            .id(&self.backup_id)
            .u64(self.record_index)
            .u8(RecordType::CatalogExport as u8)
            .u32(self.chunk_index)
            .bool(self.is_final)
            .finish()
    }
}

pub fn seal_catalog_export(
    key: &Key,
    nonce: &Nonce,
    position: &CatalogExportPosition,
    chunk: &[u8],
) -> Result<Vec<u8>> {
    ensure!(
        chunk_length_valid(chunk.len(), position.is_final),
        InvalidInput,
        "a catalog export chunk has a length its position forbids"
    );
    let sealed = aead::seal(key, nonce, chunk, &position.aad())?;
    let mut out = Vec::with_capacity(nonce.as_bytes().len() + sealed.len());
    out.extend_from_slice(nonce.as_bytes());
    out.extend_from_slice(&sealed);
    Ok(out)
}

pub fn open_catalog_export(
    payload: &[u8],
    key: &Key,
    position: &CatalogExportPosition,
) -> Result<Zeroizing<Vec<u8>>> {
    ensure!(
        payload.len() as u64 <= bounds::CATALOG_EXPORT_PAYLOAD_MAX,
        VaultCorrupt,
        "a catalog export record exceeds its bound"
    );
    let chunk = open_sealed(
        payload,
        key,
        &position.aad(),
        "a catalog export record did not authenticate at its place in this backup",
    )?;
    ensure!(
        chunk_length_valid(chunk.len(), position.is_final),
        VaultCorrupt,
        "a catalog export chunk has a length its position forbids"
    );
    Ok(chunk)
}

const fn chunk_length_valid(length: usize, is_final: bool) -> bool {
    if is_final {
        length >= 1 && length <= bounds::CATALOG_EXPORT_CHUNK_LEN
    } else {
        length == bounds::CATALOG_EXPORT_CHUNK_LEN
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]

    use super::*;

    const ROOT: Key = Key::new([0x61; 32]);

    fn ids() -> (Id, Id) {
        (
            Id::new([0x11; 16]).expect("vault"),
            Id::new([0x22; 16]).expect("backup"),
        )
    }

    fn manifest(vault_id: Id, backup_id: Id) -> BackupManifest {
        BackupManifest {
            backup_id,
            backup_version: BACKUP_VERSION_V1,
            vault_id,
            created_time_ms: 1_700_000_000_000,
            base_backup_id: None,
            catalog_generation: 7,
            catalog_format_version: 1,
            stream_entry_count: 3,
            slot_entry_count: 2,
            inventory_commitment: [0x5a; 32],
            free_space_required: 4_096,
        }
    }

    fn status<T>(outcome: Result<T>) -> ChurStatus {
        let Err(error) = outcome else {
            panic!("the parser accepted something the specification forbids");
        };
        error.status()
    }

    #[test]
    fn the_preamble_round_trips_and_every_fixed_field_is_checked() {
        let bytes = PublicPreamble::new(BACKUP_VERSION_V1, 4)
            .expect("build")
            .encode();
        assert_eq!(bytes.len(), PREAMBLE_LEN);
        assert_eq!(
            PublicPreamble::decode(&bytes)
                .expect("decode")
                .record_count(),
            4
        );

        let mut wrong_magic = bytes.clone();
        wrong_magic[7] = b'2';
        assert_eq!(
            status(PublicPreamble::decode(&wrong_magic)),
            ChurStatus::VaultCorrupt
        );

        let mut version = bytes.clone();
        version[9] = 0x03;
        assert_eq!(
            status(PublicPreamble::decode(&version)),
            ChurStatus::UnsupportedVersion
        );

        let mut suite = bytes.clone();
        suite[13] = 0x02;
        assert_eq!(
            status(PublicPreamble::decode(&suite)),
            ChurStatus::UnsupportedSuite
        );

        let mut flags = bytes.clone();
        flags[15] = 0x01;
        assert_eq!(
            status(PublicPreamble::decode(&flags)),
            ChurStatus::VaultCorrupt
        );

        let mut reserved = bytes.clone();
        reserved[23] = 0x01;
        assert_eq!(
            status(PublicPreamble::decode(&reserved)),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn a_package_holds_at_least_the_manifest_and_the_final_commit() {
        assert_eq!(
            status(PublicPreamble::new(BACKUP_VERSION_V1, 1)),
            ChurStatus::ResourceLimitExceeded
        );
        assert!(PublicPreamble::new(BACKUP_VERSION_V1, 2).is_ok());
        assert!(PublicPreamble::new(BACKUP_VERSION_V1, bounds::RECORD_COUNT_MAX).is_ok());
        assert_eq!(
            status(PublicPreamble::new(
                BACKUP_VERSION_V1,
                bounds::RECORD_COUNT_MAX + 1
            )),
            ChurStatus::ResourceLimitExceeded
        );
    }

    #[test]
    fn an_unallocated_record_type_is_a_parse_failure_rather_than_an_ignorable_record() {
        for value in [0x00u8, 0x08, 0x7f, 0xff] {
            assert_eq!(
                status(RecordType::from_byte(value)),
                ChurStatus::VaultCorrupt
            );
        }
        for value in 0x01u8..=0x07 {
            assert!(RecordType::from_byte(value).is_ok());
        }
    }

    #[test]
    fn a_record_header_round_trips_and_refuses_a_changed_fixed_field() {
        let header = RecordHeader {
            record_type: RecordType::Container,
            payload_length: 262_144,
        };
        let bytes = header.encode();
        assert_eq!(bytes.len(), RECORD_HEADER_LEN);
        assert_eq!(RecordHeader::decode(&bytes).expect("decode"), header);

        let mut version = bytes.clone();
        version[1] = 0x02;
        assert_eq!(
            status(RecordHeader::decode(&version)),
            ChurStatus::VaultCorrupt
        );

        let mut reserved = bytes.clone();
        reserved[3] = 0x01;
        assert_eq!(
            status(RecordHeader::decode(&reserved)),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn the_outer_framing_names_an_age_wrapper_rather_than_calling_it_not_a_backup() {
        assert_eq!(framing_of(&MAGIC_BACKUP).expect("native"), Framing::Native);
        assert_eq!(
            framing_of(b"age-encryption.org/v1\n").expect("binary"),
            Framing::AgeBinary
        );
        assert_eq!(
            framing_of(b"-----BEGIN AGE ENCRYPTED FILE-----").expect("armored"),
            Framing::AgeArmored
        );
        assert_eq!(
            status(framing_of(b"PK\x03\x04zzzz")),
            ChurStatus::VaultCorrupt
        );
        assert_eq!(status(framing_of(b"CHUR")), ChurStatus::VaultCorrupt);
    }

    #[test]
    fn a_manifest_round_trips_through_its_sealed_record() {
        let (vault_id, backup_id) = ids();
        let key = manifest_key(&ROOT, &vault_id).expect("derive");
        let record = manifest(vault_id, backup_id);
        let payload = record.seal(&key, &Nonce::new([0x31; 24])).expect("seal");
        let opened =
            BackupManifest::open(&payload, &key, &vault_id, BACKUP_VERSION_V1).expect("open");
        assert_eq!(opened, record);
    }

    #[test]
    fn a_manifest_does_not_open_under_another_identity() {
        let (vault_id, backup_id) = ids();
        let key = manifest_key(&ROOT, &vault_id).expect("derive");
        let payload = manifest(vault_id, backup_id)
            .seal(&key, &Nonce::new([0x31; 24]))
            .expect("seal");

        let other_vault = Id::new([0x12; 16]).expect("id");
        let other_key = manifest_key(&ROOT, &other_vault).expect("derive");
        assert_eq!(
            status(BackupManifest::open(
                &payload,
                &other_key,
                &other_vault,
                BACKUP_VERSION_V1
            )),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn a_final_commit_does_not_open_as_a_manifest() {
        let (vault_id, backup_id) = ids();
        let key = manifest_key(&ROOT, &vault_id).expect("derive");
        let commit = FinalBackupCommit {
            backup_id,
            record_count: 5,
            stream_entry_count: 3,
            slot_entry_count: 2,
            inventory_commitment: [0x5a; 32],
            records: None,
        };
        let sealed = commit
            .seal(&key, &vault_id, &Nonce::new([0x32; 24]))
            .expect("seal");
        assert_eq!(
            FinalBackupCommit::open(&sealed, &key, &vault_id, &backup_id, BACKUP_VERSION_V1)
                .expect("open"),
            commit
        );
        assert_eq!(
            status(BackupManifest::open(
                &sealed,
                &key,
                &vault_id,
                BACKUP_VERSION_V1
            )),
            ChurStatus::VaultCorrupt
        );

        let manifest_payload = manifest(vault_id, backup_id)
            .seal(&key, &Nonce::new([0x33; 24]))
            .expect("seal");
        assert_eq!(
            status(FinalBackupCommit::open(
                &manifest_payload,
                &key,
                &vault_id,
                &backup_id,
                BACKUP_VERSION_V1
            )),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn an_empty_inventory_commits_to_the_domain_tag_alone() {
        let empty = InventoryCommitter::new();
        assert_eq!(empty.stream_count(), 0);
        assert_eq!(
            empty.finish(),
            chur_crypto::commit::commit(tag::BACKUP_INVENTORY_COMMITMENT, &[])
        );
    }

    #[test]
    fn the_inventory_order_is_enforced_and_reordering_changes_the_commitment() {
        let first = StreamInventoryEntry {
            object_id: Id::new([0x01; 16]).expect("id"),
            stream_id: Id::new([0x02; 16]).expect("id"),
            stream_kind: StreamKind::Original,
            stream_revision: 1,
            ciphertext_length: 1_024,
            manifest_commitment: [0x03; 32],
            ordered_chunk_commitment: [0x04; 32],
        };
        let second = StreamInventoryEntry {
            object_id: Id::new([0x05; 16]).expect("id"),
            ..first
        };
        let slot = SlotInventoryEntry {
            slot_id: Id::new([0x06; 16]).expect("id"),
            slot_type: 0x01,
            slot_generation: 1,
        };

        let mut forward = InventoryCommitter::new();
        forward.add_stream(&first).expect("first");
        forward.add_stream(&second).expect("second");
        forward.add_slot(&slot).expect("slot");

        let mut reversed = InventoryCommitter::new();
        reversed.add_stream(&second).expect("second");
        reversed.add_stream(&first).expect("first");
        reversed.add_slot(&slot).expect("slot");

        assert_ne!(
            forward.finish(),
            reversed.finish(),
            "reordering two entries left the commitment unchanged"
        );
        assert_eq!(forward.stream_count(), 2);
        assert_eq!(forward.slot_count(), 1);

        let mut interleaved = InventoryCommitter::new();
        interleaved.add_slot(&slot).expect("slot");
        assert_eq!(status(interleaved.add_stream(&first)), ChurStatus::Conflict);
    }

    #[test]
    fn a_stream_entry_round_trips_at_its_canonical_length() {
        let entry = StreamInventoryEntry {
            object_id: Id::new([0x41; 16]).expect("id"),
            stream_id: Id::new([0x42; 16]).expect("id"),
            stream_kind: StreamKind::AudioWaveform,
            stream_revision: 9,
            ciphertext_length: 262_144,
            manifest_commitment: [0x43; 32],
            ordered_chunk_commitment: [0x44; 32],
        };
        let bytes = entry.encode();
        assert_eq!(bytes.len(), STREAM_ENTRY_LEN);
        assert_eq!(StreamInventoryEntry::decode(&bytes).expect("decode"), entry);
        assert_eq!(
            status(StreamInventoryEntry::decode(&bytes[..STREAM_ENTRY_LEN - 1])),
            ChurStatus::VaultCorrupt
        );

        let mut unallocated = bytes.clone();
        unallocated[32] = 0x7f;
        assert_eq!(
            status(StreamInventoryEntry::decode(&unallocated)),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn a_reserved_identifier_in_a_package_record_is_vault_corrupt() {
        assert_eq!(
            status(StreamInventoryEntry::decode(&[0u8; STREAM_ENTRY_LEN])),
            ChurStatus::VaultCorrupt
        );
        let mut entry = vec![0x41; STREAM_ENTRY_LEN];
        entry[16..32].fill(0);
        assert_eq!(
            status(StreamInventoryEntry::decode(&entry)),
            ChurStatus::VaultCorrupt
        );

        let (vault_id, backup_id) = ids();
        let bytes = manifest(vault_id, backup_id).encode();
        let mut zero_backup = bytes.clone();
        zero_backup[..16].fill(0);
        assert_eq!(
            status(BackupManifest::decode(&zero_backup)),
            ChurStatus::VaultCorrupt
        );
        let mut zero_vault = bytes.clone();
        zero_vault[18..34].fill(0);
        assert_eq!(
            status(BackupManifest::decode(&zero_vault)),
            ChurStatus::VaultCorrupt
        );
        let mut zero_base = bytes;
        zero_base[42] = 0x01;
        assert_eq!(
            status(BackupManifest::decode(&zero_base)),
            ChurStatus::VaultCorrupt
        );

        assert_eq!(
            status(FinalBackupCommit::decode(
                &[0u8; FINAL_COMMIT_PLAINTEXT_LEN],
                BACKUP_VERSION_V1
            )),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn a_manifest_that_contradicts_itself_is_refused() {
        let (vault_id, backup_id) = ids();
        let bytes = manifest(vault_id, backup_id).encode();

        let mut ghost_base = bytes.clone();
        ghost_base[43] = 0x01;
        assert_eq!(
            status(BackupManifest::decode(&ghost_base)),
            ChurStatus::VaultCorrupt
        );

        let mut discriminant = bytes.clone();
        discriminant[42] = 0x02;
        assert_eq!(
            status(BackupManifest::decode(&discriminant)),
            ChurStatus::VaultCorrupt
        );

        let mut version = bytes.clone();
        version[17] = 0x03;
        assert_eq!(
            status(BackupManifest::decode(&version)),
            ChurStatus::VaultCorrupt
        );

        assert_eq!(
            status(BackupManifest::decode(&bytes[..bytes.len() - 1])),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn an_incremental_manifest_keeps_its_base() {
        let (vault_id, backup_id) = ids();
        let base = Id::new([0x77; 16]).expect("id");
        let record = BackupManifest {
            base_backup_id: Some(base),
            ..manifest(vault_id, backup_id)
        };
        let decoded = BackupManifest::decode(&record.encode()).expect("decode");
        assert_eq!(decoded.base_backup_id, Some(base));
    }

    fn position(
        vault_id: Id,
        backup_id: Id,
        record_index: u64,
        chunk_index: u32,
        is_final: bool,
    ) -> CatalogExportPosition {
        CatalogExportPosition {
            vault_id,
            backup_id,
            record_index,
            chunk_index,
            is_final,
        }
    }

    #[test]
    fn a_version_two_preamble_admits_the_catalog_export_records() {
        let bytes = PublicPreamble::new(BACKUP_VERSION_V2, bounds::RECORD_COUNT_MAX_V2)
            .expect("build")
            .encode();
        assert_eq!(bytes[9], 0x02);
        let parsed = PublicPreamble::decode(&bytes).expect("decode");
        assert_eq!(parsed.backup_version(), BACKUP_VERSION_V2);
        assert_eq!(
            status(PublicPreamble::new(
                BACKUP_VERSION_V1,
                bounds::RECORD_COUNT_MAX_V2
            )),
            ChurStatus::ResourceLimitExceeded
        );
        assert_eq!(
            status(PublicPreamble::new(0x0003, 4)),
            ChurStatus::UnsupportedVersion
        );
    }

    #[test]
    fn a_manifest_opens_only_under_its_own_version() {
        let (vault_id, backup_id) = ids();
        let key = manifest_key(&ROOT, &vault_id).expect("derive");
        let record = BackupManifest {
            backup_version: BACKUP_VERSION_V2,
            ..manifest(vault_id, backup_id)
        };
        let payload = record.seal(&key, &Nonce::new([0x31; 24])).expect("seal");
        assert_eq!(
            BackupManifest::open(&payload, &key, &vault_id, BACKUP_VERSION_V2).expect("open"),
            record
        );
        assert_eq!(
            status(BackupManifest::open(
                &payload,
                &key,
                &vault_id,
                BACKUP_VERSION_V1
            )),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn a_version_two_final_commit_seals_the_record_commitment() {
        let (vault_id, backup_id) = ids();
        let key = manifest_key(&ROOT, &vault_id).expect("derive");
        let commit = FinalBackupCommit {
            backup_id,
            record_count: 7,
            stream_entry_count: 3,
            slot_entry_count: 1,
            inventory_commitment: [0x5a; 32],
            records: Some(RecordSeal {
                catalog_export_record_count: 2,
                record_commitment: [0x6b; 32],
            }),
        };
        assert_eq!(commit.encode().len(), FINAL_COMMIT_PLAINTEXT_LEN_V2);
        let sealed = commit
            .seal(&key, &vault_id, &Nonce::new([0x32; 24]))
            .expect("seal");
        assert_eq!(
            FinalBackupCommit::open(&sealed, &key, &vault_id, &backup_id, BACKUP_VERSION_V2)
                .expect("open"),
            commit
        );
        assert_eq!(
            status(FinalBackupCommit::open(
                &sealed,
                &key,
                &vault_id,
                &backup_id,
                BACKUP_VERSION_V1
            )),
            ChurStatus::VaultCorrupt
        );
        let mut empty_export = commit.encode();
        empty_export[64..68].fill(0);
        assert_eq!(
            status(FinalBackupCommit::decode(&empty_export, BACKUP_VERSION_V2)),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn the_record_commitment_binds_the_index_and_every_payload_byte() {
        let mut forward = RecordCommitter::new();
        forward.add(1, RecordType::Descriptor, b"descriptor");
        forward.add(2, RecordType::CatalogExport, b"export");

        let mut moved = RecordCommitter::new();
        moved.add(2, RecordType::Descriptor, b"descriptor");
        moved.add(1, RecordType::CatalogExport, b"export");
        assert_ne!(forward.finish(), moved.finish());

        let mut altered = RecordCommitter::new();
        altered.add(1, RecordType::Descriptor, b"descriptoR");
        altered.add(2, RecordType::CatalogExport, b"export");
        assert_ne!(forward.finish(), altered.finish());

        let mut streamed = RecordCommitter::new();
        streamed.begin(
            1,
            &RecordHeader {
                record_type: RecordType::Descriptor,
                payload_length: 10,
            },
        );
        streamed.update(b"descr");
        streamed.update(b"iptor");
        streamed.add(2, RecordType::CatalogExport, b"export");
        assert_eq!(forward.finish(), streamed.finish());
    }

    #[test]
    fn a_catalog_export_record_opens_only_at_its_own_place() {
        let (vault_id, backup_id) = ids();
        let key = manifest_key(&ROOT, &vault_id).expect("derive");
        let at = position(vault_id, backup_id, 2, 0, true);
        let payload =
            seal_catalog_export(&key, &Nonce::new([0x34; 24]), &at, b"rows").expect("seal");
        assert_eq!(
            &*open_catalog_export(&payload, &key, &at).expect("open"),
            b"rows"
        );
        let other_backup = Id::new([0x23; 16]).expect("id");
        for elsewhere in [
            position(vault_id, other_backup, 2, 0, true),
            position(vault_id, backup_id, 3, 0, true),
            position(vault_id, backup_id, 2, 1, true),
            position(vault_id, backup_id, 2, 0, false),
        ] {
            assert_eq!(
                status(open_catalog_export(&payload, &key, &elsewhere)),
                ChurStatus::VaultCorrupt
            );
        }
        assert_eq!(
            status(seal_catalog_export(
                &key,
                &Nonce::new([0x34; 24]),
                &position(vault_id, backup_id, 2, 0, false),
                b"rows"
            )),
            ChurStatus::InvalidInput
        );
    }
}
