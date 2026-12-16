use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};

use chur_catalog::paths::{RegistryName, VaultRoot};
use chur_catalog::vault::{self, Session};
use chur_catalog::{schema, store};
use chur_core::{ChurStatus, Id, Result, bail, ensure, limits::backup as bounds};
use chur_crypto::{Key, Nonce, random};
use chur_format::backup::{
    BackupManifest, CatalogExportPosition, FinalBackupCommit, Framing, InventoryCommitter,
    PublicPreamble, RECORD_HEADER_LEN, RecordCommitter, RecordHeader, RecordSeal, RecordType,
    SlotInventoryEntry, StreamInventoryEntry, framing_of, manifest_key, open_catalog_export,
    seal_catalog_export,
};
use chur_format::catalog_export::ChunkSource;
use chur_format::constants::{
    BACKUP_VERSION_V1, BACKUP_VERSION_V2, CONTAINER_VERSION_V1, ObjectState, SlotType, VaultState,
};
use chur_format::container::{PublicPreamble as ContainerPreamble, StreamIdentity, StreamReader};
use chur_format::descriptor::VaultDescriptor;
use chur_sync_protocol::identity::DeviceIdentityEnvelope;
use zeroize::Zeroizing;

use crate::keys;
use crate::progress::{self, Progress};
use crate::store::ContainerFile;

const CONTAINER_HEAD_MAX: usize = 65_536;

const COPY_BUFFER: usize = 262_144;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BackupSummary {
    pub backup_id: Id,
    pub vault_id: Id,
    pub record_count: u64,
    pub stream_count: u32,
    pub slot_count: u32,
    pub package_length: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RestoreSummary {
    pub backup_id: Id,
    pub vault_id: Id,
    pub stream_count: u32,
    pub created_time_ms: u64,
}

const fn is_portable(slot_type: SlotType) -> bool {
    match slot_type {
        SlotType::Password | SlotType::Recovery => true,
        SlotType::AndroidKeystore | SlotType::AppleKeychain | SlotType::PeerDevice => false,
        _ => false,
    }
}

fn portable_descriptor(live: &VaultDescriptor) -> Result<VaultDescriptor> {
    let key_slots: Vec<_> = live
        .key_slots
        .iter()
        .filter(|slot| is_portable(slot.slot_type))
        .cloned()
        .collect();
    ensure!(
        !key_slots.is_empty(),
        Conflict,
        "the vault has no portable slot, so a package of it could never be opened"
    );
    ensure!(
        key_slots.len() <= bounds::SLOT_ENTRIES_MAX,
        ResourceLimitExceeded,
        "the vault holds more portable slots than §13 admits"
    );
    Ok(VaultDescriptor {
        vault_id: live.vault_id,
        descriptor_generation: 1,
        state: VaultState::Active,
        catalog: live.catalog,
        object_store: live.object_store,
        key_slots,
        migration: None,
    })
}

fn slot_entries(descriptor: &VaultDescriptor) -> Vec<SlotInventoryEntry> {
    let mut entries: Vec<SlotInventoryEntry> = descriptor
        .key_slots
        .iter()
        .map(|slot| SlotInventoryEntry {
            slot_id: slot.slot_id,
            slot_type: slot.slot_type.value(),
            slot_generation: slot.slot_generation,
        })
        .collect();
    entries.sort_unstable_by_key(|entry| *entry.slot_id.as_bytes());
    entries
}

pub fn create(
    session: &mut Session,
    destination: &mut (impl Write + Seek),
    now_ms: u64,
    progress: &mut impl Progress,
) -> Result<BackupSummary> {
    session.checkpoint_catalog()?;

    let snapshot = CatalogSnapshot::create(session, progress)?;
    let catalog_path = snapshot.directory.join("catalog.db");
    let catalog_key =
        chur_catalog::db::CatalogKey::derive(session.root_secret()?, &session.vault_id())?;
    let mut catalog = chur_catalog::CatalogDb::open(
        &chur_catalog::db::CatalogLocation::File(&catalog_path),
        &catalog_key,
    )?;
    let identity_payload = match chur_catalog::sync_membership::load(&catalog)? {
        Some(membership) => Some(
            chur_catalog::sync_keys::prepare_backup_identity(
                &mut catalog,
                session.root_secret()?,
                &membership,
                now_ms,
            )?
            .ok_or_else(|| {
                chur_core::err!(
                    VaultIncomplete,
                    "the sync vault has no portable device identity"
                )
            })?
            .encode(),
        ),
        None => None,
    };
    let vault_id = session.vault_id();
    let store_id = session.object_store_id();
    let backup_id = random::id()?;
    let key = manifest_key(session.root_secret()?, &vault_id)?;

    let export_path = snapshot.directory.join("catalog.export");
    let export = write_catalog_export(
        &catalog,
        &key,
        &vault_id,
        &backup_id,
        &export_path,
        progress,
    )?;
    let catalog_generation = export.header.catalog_generation;
    catalog.close()?;

    let descriptor = portable_descriptor(session.descriptor())?;
    ensure!(
        export.header.catalog_format_version == descriptor.catalog.catalog_format_version,
        Conflict,
        "the catalog schema differs from the version the descriptor names"
    );
    let descriptor_bytes = session.seal_descriptor(&descriptor)?;
    let root_dir = session.root_dir().clone();

    let mut committer = InventoryCommitter::new();
    let mut content_length = 0u64;
    store::for_each_stream_ordered(session.catalog_ref()?, |object_id, stream| {
        if progress.cancelled() {
            return Err(progress::cancelled("the backup was cancelled"));
        }
        ensure!(
            store::object(session.catalog_ref()?, object_id)?.state != ObjectState::Corrupt,
            ObjectCorrupt,
            "a backup cannot include an object marked corrupt"
        );
        let object_key = keys::object_key(session, object_id)?;
        let file = ContainerFile::open(&root_dir, &store_id, &stream.container_path_id)?;
        let identity = StreamIdentity {
            object_id: *object_id,
            stream_id: stream.stream_id,
            stream_kind: stream.stream_kind,
            stream_revision: stream.stream_revision,
        };
        let mut reader = StreamReader::open(file, &object_key, &identity)?;
        reader.verify_complete_with(&|| progress.cancelled())?;
        ensure!(
            reader.read_final_commit()?.ordered_chunk_commitment() == &stream.final_commitment,
            ObjectCorrupt,
            "a container's final commit contradicts its catalog stream"
        );
        let entry = inventory_entry(&root_dir, &store_id, object_id, stream)?;
        content_length = content_length.saturating_add(entry.ciphertext_length);
        committer.add_stream(&entry)
    })?;
    for entry in slot_entries(&descriptor) {
        committer.add_slot(&entry)?;
    }
    let stream_count = committer.stream_count();
    let slot_count = committer.slot_count();
    let inventory_commitment = committer.finish();

    let record_count = 3
        + u64::from(export.record_count)
        + u64::from(stream_count)
        + u64::from(identity_payload.is_some());
    let preamble = PublicPreamble::new(BACKUP_VERSION_V2, record_count)?;

    let manifest = BackupManifest {
        backup_id,
        backup_version: BACKUP_VERSION_V2,
        vault_id,
        created_time_ms: now_ms,
        base_backup_id: None,
        catalog_generation,
        catalog_format_version: descriptor.catalog.catalog_format_version,
        stream_entry_count: stream_count,
        slot_entry_count: slot_count,
        inventory_commitment,
        free_space_required: content_length
            .saturating_add(export.length)
            .saturating_add(bounds::RESTORE_HEADROOM),
    };
    let manifest_payload = manifest.seal(&key, &Nonce::random()?)?;
    ensure!(
        manifest_payload.len() <= bounds::MANIFEST_PAYLOAD_MAX,
        ResourceLimitExceeded,
        "the manifest record exceeds the §13 payload bound"
    );

    let mut records = RecordCommitter::new();
    let mut written = write_all(destination, &preamble.encode())?;
    records.add(0, RecordType::Manifest, &manifest_payload);
    written += write_record(destination, RecordType::Manifest, &manifest_payload)?;
    records.add(1, RecordType::Descriptor, &descriptor_bytes);
    written += write_record(destination, RecordType::Descriptor, &descriptor_bytes)?;
    written += copy_export_records(destination, &export, &mut records, progress)?;

    let mut copied = 0u64;
    store::for_each_stream_ordered(session.catalog_ref()?, |object_id, stream| {
        if progress.cancelled() {
            return Err(progress::cancelled("the backup was cancelled"));
        }
        let entry = inventory_entry(&root_dir, &store_id, object_id, stream)?;
        let path = root_dir.container(&store_id, &stream.container_path_id);
        let entry_bytes = entry.encode();
        let payload_length = entry_bytes.len() as u64 + entry.ciphertext_length;
        let header = RecordHeader {
            record_type: RecordType::Container,
            payload_length,
        };
        copied += write_all(destination, &header.encode())?;
        copied += write_all(destination, &entry_bytes)?;
        copied += copy_file(destination, &path, entry.ciphertext_length, progress)?;
        progress.advance(copied);
        Ok(())
    })?;
    written += copied;

    if let Some(identity_payload) = identity_payload {
        let index = 2 + u64::from(export.record_count) + u64::from(stream_count);
        records.add(index, RecordType::Envelope, &identity_payload);
        written += write_record(destination, RecordType::Envelope, &identity_payload)?;
    }

    let commit = FinalBackupCommit {
        backup_id,
        record_count,
        stream_entry_count: stream_count,
        slot_entry_count: slot_count,
        inventory_commitment,
        records: Some(RecordSeal {
            catalog_export_record_count: export.record_count,
            record_commitment: records.finish(),
        }),
    };
    let commit_payload = commit.seal(&key, &vault_id, &Nonce::random()?)?;
    written += write_record(destination, RecordType::FinalCommit, &commit_payload)?;
    destination
        .flush()
        .map_err(|_| chur_core::err!(IoFailure, "the package destination could not be flushed"))?;

    Ok(BackupSummary {
        backup_id,
        vault_id,
        record_count,
        stream_count,
        slot_count,
        package_length: written,
    })
}

pub const SNAPSHOT_DIRECTORY: &str = "backup-snapshot";

pub fn clear_snapshot(session: &Session) -> Result<bool> {
    remove_snapshot(&snapshot_directory(session))
}

fn snapshot_directory(session: &Session) -> PathBuf {
    session
        .root_dir()
        .incoming(&session.object_store_id())
        .join(SNAPSHOT_DIRECTORY)
}

fn remove_snapshot(directory: &Path) -> Result<bool> {
    match std::fs::remove_dir_all(directory) {
        Ok(()) => Ok(true),
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => Ok(false),
        Err(_) => Err(chur_core::err!(
            IoFailure,
            "a stale backup snapshot could not be removed"
        )),
    }
}

struct CatalogSnapshot {
    directory: PathBuf,
}

impl CatalogSnapshot {
    fn create(session: &Session, progress: &impl Progress) -> Result<Self> {
        let directory = snapshot_directory(session);
        remove_snapshot(&directory)?;
        std::fs::create_dir(&directory).map_err(|_| {
            chur_core::err!(
                IoFailure,
                "the backup snapshot directory could not be created"
            )
        })?;
        let snapshot = Self { directory };
        let mut destination = std::fs::File::create(snapshot.directory.join("catalog.db"))
            .map_err(|_| {
                chur_core::err!(
                    IoFailure,
                    "the backup catalog snapshot could not be created"
                )
            })?;
        let source = session.catalog_path();
        copy_file(&mut destination, &source, file_length(&source)?, progress)?;
        Ok(snapshot)
    }
}

impl Drop for CatalogSnapshot {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.directory);
    }
}

fn inventory_entry(
    root_dir: &VaultRoot,
    store_id: &Id,
    object_id: &Id,
    stream: &chur_catalog::model::Stream,
) -> Result<StreamInventoryEntry> {
    let path = root_dir.container(store_id, &stream.container_path_id);
    let ciphertext_length = file_length(&path)?;
    Ok(StreamInventoryEntry {
        object_id: *object_id,
        stream_id: stream.stream_id,
        stream_kind: stream.stream_kind,
        stream_revision: stream.stream_revision,
        ciphertext_length,
        manifest_commitment: manifest_commitment_of(&path)?,
        ordered_chunk_commitment: stream.final_commitment,
    })
}

fn manifest_commitment_of(path: &Path) -> Result<[u8; 32]> {
    let mut file = std::fs::File::open(path)
        .map_err(|_| chur_core::err!(NotFound, "a container named by the catalog is absent"))?;
    let mut preamble = vec![0u8; ContainerPreamble::LEN];
    file.read_exact(&mut preamble).map_err(|_| {
        chur_core::err!(ObjectIncomplete, "a container is shorter than its preamble")
    })?;
    let head = ContainerPreamble::decode(&preamble)?;
    let length = usize::try_from(head.manifest_record_length())
        .map_err(|_| chur_core::err!(ObjectCorrupt, "a manifest record length exceeds a usize"))?;
    ensure!(
        length <= CONTAINER_HEAD_MAX,
        ResourceLimitExceeded,
        "a manifest record exceeds the head this reader admits"
    );
    let mut record = vec![0u8; length];
    file.read_exact(&mut record)
        .map_err(|_| chur_core::err!(ObjectIncomplete, "a container has no manifest record"))?;
    let nonce_len = chur_core::limits::NONCE_LEN;
    ensure!(
        record.len() > nonce_len,
        ObjectCorrupt,
        "a manifest record is shorter than its nonce"
    );
    let nonce = Nonce::from_slice(&record[..nonce_len])?;
    Ok(chur_format::container::manifest_commitment(
        &nonce,
        &record[nonce_len..],
    ))
}

fn file_length(path: &Path) -> Result<u64> {
    std::fs::metadata(path)
        .map(|metadata| metadata.len())
        .map_err(|_| chur_core::err!(NotFound, "a file the package needs is absent"))
}

fn write_all(destination: &mut impl Write, bytes: &[u8]) -> Result<u64> {
    destination
        .write_all(bytes)
        .map_err(|_| chur_core::err!(IoFailure, "the package destination rejected a write"))?;
    Ok(bytes.len() as u64)
}

fn write_record(
    destination: &mut impl Write,
    record_type: RecordType,
    payload: &[u8],
) -> Result<u64> {
    let header = RecordHeader {
        record_type,
        payload_length: payload.len() as u64,
    };
    let mut written = write_all(destination, &header.encode())?;
    written += write_all(destination, payload)?;
    Ok(written)
}

struct SealedExport {
    path: PathBuf,
    header: chur_format::catalog_export::ExportHeader,
    record_count: u32,
    length: u64,
}

fn write_catalog_export(
    catalog: &chur_catalog::CatalogDb,
    key: &Key,
    vault_id: &Id,
    backup_id: &Id,
    path: &Path,
    progress: &impl Progress,
) -> Result<SealedExport> {
    let mut file = std::fs::File::create(path).map_err(|_| {
        chur_core::err!(IoFailure, "the backup catalog export could not be created")
    })?;
    let mut record_count = 0u32;
    let mut length = 0u64;
    let header = chur_catalog::catalog_export::export(
        catalog,
        |chunk, is_final| {
            ensure!(
                u64::from(record_count) < bounds::CATALOG_EXPORT_RECORDS_MAX,
                ResourceLimitExceeded,
                "the catalog export exceeds the record bound of a package"
            );
            let position = CatalogExportPosition {
                vault_id: *vault_id,
                backup_id: *backup_id,
                record_index: 2 + u64::from(record_count),
                chunk_index: record_count,
                is_final,
            };
            let payload = seal_catalog_export(key, &Nonce::random()?, &position, chunk)?;
            length += write_record(&mut file, RecordType::CatalogExport, &payload)?;
            record_count += 1;
            Ok(())
        },
        &|| progress.cancelled(),
    )?;
    file.flush().map_err(|_| {
        chur_core::err!(IoFailure, "the backup catalog export could not be written")
    })?;
    Ok(SealedExport {
        path: path.to_path_buf(),
        header,
        record_count,
        length,
    })
}

fn copy_export_records(
    destination: &mut impl Write,
    export: &SealedExport,
    records: &mut RecordCommitter,
    progress: &impl Progress,
) -> Result<u64> {
    let mut file = std::fs::File::open(&export.path)
        .map_err(|_| chur_core::err!(NotFound, "the backup catalog export is absent"))?;
    let mut written = 0u64;
    let mut buffer = vec![0u8; COPY_BUFFER];
    for index in 0..u64::from(export.record_count) {
        let mut head = [0u8; RECORD_HEADER_LEN];
        file.read_exact(&mut head)
            .map_err(|_| chur_core::err!(VaultIncomplete, "the backup catalog export is short"))?;
        let header = RecordHeader::decode(&head)?;
        records.begin(2 + index, &header);
        written += write_all(destination, &head)?;
        let mut remaining = header.payload_length;
        while remaining > 0 {
            if progress.cancelled() {
                return Err(progress::cancelled("the backup was cancelled"));
            }
            let take = usize::try_from(remaining.min(COPY_BUFFER as u64))
                .map_err(|_| chur_core::err!(InternalFailure, "a copy step exceeds a usize"))?;
            file.read_exact(&mut buffer[..take]).map_err(|_| {
                chur_core::err!(VaultIncomplete, "the backup catalog export is short")
            })?;
            records.update(&buffer[..take]);
            written += write_all(destination, &buffer[..take])?;
            remaining -= take as u64;
        }
    }
    ensure!(
        written == export.length,
        InternalFailure,
        "the backup catalog export changed while it was copied"
    );
    Ok(written)
}

fn copy_file(
    destination: &mut impl Write,
    path: &Path,
    length: u64,
    progress: &impl Progress,
) -> Result<u64> {
    let mut file = std::fs::File::open(path)
        .map_err(|_| chur_core::err!(NotFound, "a file the package needs is absent"))?;
    let mut buffer = vec![0u8; COPY_BUFFER];
    let mut remaining = length;
    while remaining > 0 {
        if progress.cancelled() {
            return Err(progress::cancelled("the backup was cancelled"));
        }
        let take = usize::try_from(remaining.min(COPY_BUFFER as u64))
            .map_err(|_| chur_core::err!(InternalFailure, "a copy step exceeds a usize"))?;
        file.read_exact(&mut buffer[..take]).map_err(|_| {
            chur_core::err!(
                VaultIncomplete,
                "a file shrank while the package was being written"
            )
        })?;
        destination
            .write_all(&buffer[..take])
            .map_err(|_| chur_core::err!(IoFailure, "the package destination rejected a write"))?;
        remaining -= take as u64;
    }
    Ok(length)
}

struct RecordSlot {
    record_type: RecordType,
    offset: u64,
    payload_length: u64,
}

pub fn restore(
    root_dir: &VaultRoot,
    source: &mut (impl Read + Seek),
    credential: &[u8],
    progress: &mut impl Progress,
) -> Result<RestoreSummary> {
    restore_inner(root_dir, source, credential, progress, None)
}

pub fn restore_limited(
    root_dir: &VaultRoot,
    source: &mut (impl Read + Seek),
    credential: &[u8],
    progress: &mut impl Progress,
    catalog_limit: u64,
) -> Result<RestoreSummary> {
    restore_inner(root_dir, source, credential, progress, Some(catalog_limit))
}

fn restore_inner(
    root_dir: &VaultRoot,
    source: &mut (impl Read + Seek),
    credential: &[u8],
    progress: &mut impl Progress,
    catalog_limit: Option<u64>,
) -> Result<RestoreSummary> {
    let package_length = source
        .seek(SeekFrom::End(0))
        .map_err(|_| chur_core::err!(IoFailure, "the package length could not be read"))?;
    let (backup_version, slots) = scan(source, package_length, progress)?;
    let export_records = if backup_version == BACKUP_VERSION_V1 {
        let slot = find(&slots, RecordType::CatalogExport)?;
        let index = slots
            .iter()
            .position(|candidate| std::ptr::eq(candidate, slot))
            .unwrap_or(0);
        index..index + 1
    } else {
        version_two_layout(&slots)?
    };
    if let Some(limit) = catalog_limit {
        let total = slots[export_records.clone()]
            .iter()
            .try_fold(0u64, |sum, slot| sum.checked_add(slot.payload_length))
            .ok_or_else(|| chur_core::err!(VaultCorrupt, "the catalog export length overflows"))?;
        ensure!(
            total <= limit,
            ResourceLimitExceeded,
            "the archive catalog exceeds its verification bound"
        );
    }

    let descriptor_bytes = read_payload_bounded(
        source,
        find(&slots, RecordType::Descriptor)?,
        chur_core::limits::descriptor::LENGTH_MAX as u64,
    )?;
    let (descriptor, root_secret, password) =
        open_portable_descriptor(&descriptor_bytes, credential)?;
    vault::ensure_restorable(root_dir, &descriptor, password)?;
    let key = manifest_key(&root_secret, &descriptor.vault_id)?;

    let manifest_payload = read_payload_bounded(
        source,
        find(&slots, RecordType::Manifest)?,
        bounds::MANIFEST_PAYLOAD_MAX as u64,
    )?;
    let manifest = BackupManifest::open(
        &manifest_payload,
        &key,
        &descriptor.vault_id,
        backup_version,
    )?;
    ensure!(
        manifest.vault_id == descriptor.vault_id
            && manifest.catalog_format_version == descriptor.catalog.catalog_format_version,
        VaultCorrupt,
        "the backup manifest contradicts its descriptor"
    );

    let commit_payload =
        read_payload_bounded(source, find(&slots, RecordType::FinalCommit)?, 4_096)?;
    let commit = FinalBackupCommit::open(
        &commit_payload,
        &key,
        &descriptor.vault_id,
        &manifest.backup_id,
        backup_version,
    )?;

    ensure!(
        commit.record_count == slots.len() as u64
            && commit.stream_entry_count == manifest.stream_entry_count
            && commit.slot_entry_count == manifest.slot_entry_count
            && commit.inventory_commitment == manifest.inventory_commitment,
        VaultCorrupt,
        "the final backup commit contradicts the package it closes"
    );
    let identity_payload = match find_optional(&slots, RecordType::Envelope)? {
        Some(slot) => {
            ensure!(
                slot.payload_length == DeviceIdentityEnvelope::LEN as u64,
                VaultCorrupt,
                "the backup identity envelope has the wrong length"
            );
            Some(read_payload_bounded(
                source,
                slot,
                DeviceIdentityEnvelope::LEN as u64,
            )?)
        }
        None => None,
    };
    let mut records = match &commit.records {
        Some(seal) => {
            ensure!(
                export_records.len() == seal.catalog_export_record_count as usize,
                VaultCorrupt,
                "the package carries another number of catalog export records than its commit seals"
            );
            let mut records = RecordCommitter::new();
            records.add(0, RecordType::Manifest, &manifest_payload);
            records.add(1, RecordType::Descriptor, &descriptor_bytes);
            Some(records)
        }
        None => None,
    };
    let envelope_index = slots
        .iter()
        .position(|slot| slot.record_type == RecordType::Envelope);

    let mut committer = InventoryCommitter::new();
    let mut entries = Vec::with_capacity(slots.len());
    let mut highest_version = CONTAINER_VERSION_V1;
    for slot in slots
        .iter()
        .filter(|s| s.record_type == RecordType::Container)
    {
        if progress.cancelled() {
            return Err(progress::cancelled("the restore was cancelled"));
        }
        let entry = read_container_entry(source, slot)?;
        let version = verify_container(source, slot, &entry, progress)?;
        highest_version = highest_version.max(version);
        committer.add_stream(&entry)?;
        entries.push((entry, slot.offset, version));
    }
    ensure!(
        highest_version <= descriptor.object_store.container_version_ceiling,
        VaultCorrupt,
        "a container in the package is newer than its descriptor admits"
    );
    for entry in slot_entries(&descriptor) {
        committer.add_slot(&entry)?;
    }
    ensure!(
        committer.stream_count() == commit.stream_entry_count
            && committer.slot_count() == commit.slot_entry_count
            && committer.finish() == commit.inventory_commitment,
        VaultCorrupt,
        "the package's contents do not match the inventory its final commit seals"
    );

    let store_id = random::id()?;
    let catalog_path_id = random::id()?;
    let mut local = VaultDescriptor {
        catalog: chur_format::descriptor::CatalogDescriptor {
            catalog_format_version: descriptor.catalog.catalog_format_version,
            opaque_catalog_path_id: catalog_path_id,
            ..descriptor.catalog
        },
        object_store: chur_format::descriptor::ObjectStoreDescriptor {
            opaque_root_path_id: store_id,
            ..descriptor.object_store
        },
        ..descriptor.clone()
    };
    let _claim = root_dir.prepare(&store_id)?;
    let catalog_path = root_dir.catalog(&store_id, &catalog_path_id);
    let installed = (|| -> Result<()> {
        let mut catalog = if backup_version == BACKUP_VERSION_V1 {
            install_page_copy(
                source,
                &slots[export_records.start],
                &catalog_path,
                &local,
                &root_secret,
                progress,
            )?
        } else {
            let records = records.as_mut().ok_or_else(|| {
                chur_core::err!(
                    InternalFailure,
                    "a version 2 restore has no record commitment"
                )
            })?;
            let catalog = import_catalog_export(
                source,
                &ExportRecords {
                    slots: &slots[export_records.clone()],
                    first_index: export_records.start as u64,
                    key: &key,
                    vault_id: descriptor.vault_id,
                    backup_id: manifest.backup_id,
                    catalog_format_version: manifest.catalog_format_version,
                },
                records,
                &catalog_path,
                &root_secret,
                progress,
            )?;
            if let (Some(index), Some(payload)) = (envelope_index, identity_payload.as_deref()) {
                records.add(index as u64, RecordType::Envelope, payload);
            }
            let sealed = commit
                .records
                .map(|seal| seal.record_commitment)
                .unwrap_or_default();
            ensure!(
                chur_crypto::secret::constant_time_eq(&records.finish(), &sealed),
                VaultCorrupt,
                "the package's records do not match the record commitment its final commit seals"
            );
            local.catalog.catalog_header_commitment =
                vault::catalog_header_commitment(&catalog_path)?;
            catalog
        };
        let restored_generation = schema::generation(&catalog)
            .map_err(|_| chur_core::err!(VaultCorrupt, "the backup catalog has no generation"))?;
        ensure!(
            restored_generation == manifest.catalog_generation
                && restored_generation >= descriptor.catalog.catalog_generation,
            VaultCorrupt,
            "the package's catalog is not the one its manifest describes"
        );
        if vault::prepare_restored_catalog(&mut catalog, &local)? {
            let target = chur_format::constants::CATALOG_FORMAT_VERSION_V19;
            let migration_steps = target - local.catalog.catalog_format_version;
            local.descriptor_generation = local
                .descriptor_generation
                .checked_add(u64::from(migration_steps) * 2)
                .ok_or_else(|| {
                    chur_core::err!(
                        VaultCorrupt,
                        "the restored descriptor generation overflowed"
                    )
                })?;
            local.catalog.catalog_format_version = target;
            local.catalog.catalog_header_commitment =
                vault::catalog_header_commitment(&catalog_path)?;
        }
        match chur_catalog::sync_membership::load(&catalog)
            .map_err(|_| chur_core::err!(VaultCorrupt, "the backup sync membership is invalid"))?
        {
            Some(membership) => {
                let package_identity = identity_payload.as_deref().ok_or_else(|| {
                    chur_core::err!(
                        VaultCorrupt,
                        "the sync backup has no portable device identity"
                    )
                })?;
                let catalog_identity = chur_catalog::sync_keys::portable_identity_envelope(
                    &catalog,
                    &root_secret,
                    &membership,
                )
                .map_err(|_| {
                    chur_core::err!(VaultCorrupt, "the backup device identity is invalid")
                })?
                .ok_or_else(|| {
                    chur_core::err!(
                        VaultCorrupt,
                        "the backup catalog has no portable device identity"
                    )
                })?;
                ensure!(
                    package_identity == catalog_identity.encode(),
                    VaultCorrupt,
                    "the backup device identities do not match"
                );
                let log = chur_catalog::sync_log::load(&catalog, &membership).map_err(|_| {
                    chur_core::err!(VaultCorrupt, "the backup operation log is invalid")
                })?;
                ensure!(
                    log.own_checkpoint_covers_current_heads(&catalog, &membership)
                        .map_err(|_| {
                            chur_core::err!(VaultCorrupt, "the backup checkpoint is invalid")
                        })?,
                    VaultCorrupt,
                    "the backup has no checkpoint for its current heads"
                );
            }
            None => ensure!(
                identity_payload.is_none(),
                VaultCorrupt,
                "a local-only backup carries a device identity"
            ),
        }
        let mut index = 0usize;
        let mut done = 0u64;
        store::for_each_stream_ordered(&catalog, |object_id, stream| {
            if progress.cancelled() {
                return Err(progress::cancelled("the restore was cancelled"));
            }
            let Some((entry, offset, version)) = entries.get(index) else {
                bail!(
                    VaultCorrupt,
                    "the restored catalog names more streams than the package carries"
                );
            };
            ensure!(
                entry.object_id == *object_id
                    && entry.stream_id == stream.stream_id
                    && entry.stream_revision == stream.stream_revision
                    && entry.ordered_chunk_commitment == stream.final_commitment
                    && *version == stream.container_version,
                VaultCorrupt,
                "a container entry does not describe the stream the catalog holds"
            );
            let head = RECORD_HEADER_LEN as u64 + chur_format::backup::STREAM_ENTRY_LEN as u64;
            let path = root_dir.container(&store_id, &stream.container_path_id);
            extract_range(
                source,
                offset + head,
                entry.ciphertext_length,
                &path,
                progress,
            )?;
            ensure!(
                file_length(&path)? == entry.ciphertext_length
                    && manifest_commitment_of(&path)? == entry.manifest_commitment,
                VaultCorrupt,
                "a restored container differs from the inventory entry that describes it"
            );
            let object_key = keys::object_key_from_catalog(&catalog, &root_secret, object_id)
                .map_err(|_| chur_core::err!(VaultCorrupt, "a restored object key is invalid"))?;
            let file = ContainerFile::open(root_dir, &store_id, &stream.container_path_id)?;
            let identity = StreamIdentity {
                object_id: *object_id,
                stream_id: stream.stream_id,
                stream_kind: stream.stream_kind,
                stream_revision: stream.stream_revision,
            };
            let mut reader = StreamReader::open(file, &object_key, &identity)
                .map_err(|_| chur_core::err!(VaultCorrupt, "a restored container is invalid"))?;
            reader
                .verify_complete_with(&|| progress.cancelled())
                .map_err(|error| match error.status() {
                    ChurStatus::Cancelled => error,
                    _ => chur_core::err!(VaultCorrupt, "a restored container does not verify"),
                })?;
            ensure!(
                reader.read_final_commit()?.ordered_chunk_commitment()
                    == &entry.ordered_chunk_commitment,
                VaultCorrupt,
                "a container's final commit contradicts the backup inventory"
            );
            index += 1;
            done += entry.ciphertext_length;
            progress.advance(done);
            Ok(())
        })?;
        ensure!(
            index == entries.len(),
            VaultCorrupt,
            "the package carries containers the restored catalog does not name"
        );
        catalog.close()?;
        sync_restored_tree(root_dir, &store_id)
    })();
    if let Err(error) = installed {
        let _ = std::fs::remove_dir_all(root_dir.vault(&store_id));
        return Err(error);
    }

    let entry_name = RegistryName::random()?;
    let local_bytes = local.encode(&root_secret)?;
    root_dir.finish_preparation(&store_id)?;
    if let Err(error) =
        vault::install_descriptor(root_dir, &entry_name, &local_bytes, &local, password)
    {
        if error.status() == ChurStatus::Conflict {
            let _ = std::fs::remove_dir_all(root_dir.vault(&store_id));
        }
        return Err(error);
    }
    let confirmed = (|| -> Result<()> {
        let written = std::fs::read(root_dir.registry_entry(&entry_name))
            .map_err(|_| chur_core::err!(IoFailure, "the descriptor could not be read back"))?;
        let parsed = VaultDescriptor::authenticate(&written, Some(&root_secret))?;
        ensure!(
            parsed.vault_id == descriptor.vault_id
                && parsed.object_store.opaque_root_path_id == store_id,
            VaultCorrupt,
            "the installed descriptor is not the one this restore wrote"
        );
        Ok(())
    })();
    if let Err(error) = confirmed {
        let _ = std::fs::remove_file(root_dir.registry_entry(&entry_name));
        let _ = std::fs::remove_dir_all(root_dir.vault(&store_id));
        return Err(error);
    }

    Ok(RestoreSummary {
        backup_id: manifest.backup_id,
        vault_id: manifest.vault_id,
        stream_count: commit.stream_entry_count,
        created_time_ms: manifest.created_time_ms,
    })
}

fn scan(
    source: &mut (impl Read + Seek),
    package_length: u64,
    progress: &impl Progress,
) -> Result<(u16, Vec<RecordSlot>)> {
    let mut head = vec![0u8; chur_format::backup::PREAMBLE_LEN];
    source
        .seek(SeekFrom::Start(0))
        .map_err(|_| chur_core::err!(IoFailure, "the package could not be positioned"))?;
    source
        .read_exact(&mut head)
        .map_err(|_| chur_core::err!(VaultCorrupt, "the package is shorter than its preamble"))?;
    match framing_of(&head)? {
        Framing::Native => {}
        Framing::AgeBinary | Framing::AgeArmored => bail!(
            UnsupportedVersion,
            "the package is age-wrapped; unwrap it with the age tool and restore the result"
        ),
    }
    let preamble = PublicPreamble::decode(&head)?;

    let mut slots = Vec::new();
    let mut offset = chur_format::backup::PREAMBLE_LEN as u64;
    for _ in 0..preamble.record_count() {
        if progress.cancelled() {
            return Err(progress::cancelled("the restore was cancelled"));
        }
        let mut header = [0u8; RECORD_HEADER_LEN];
        source.read_exact(&mut header).map_err(|_| {
            chur_core::err!(VaultCorrupt, "the package ends inside a record header")
        })?;
        let parsed = RecordHeader::decode(&header)?;
        let next = offset
            .checked_add(RECORD_HEADER_LEN as u64)
            .and_then(|value| value.checked_add(parsed.payload_length))
            .filter(|value| *value <= package_length)
            .ok_or_else(|| {
                chur_core::err!(VaultCorrupt, "a record claims to end past the package")
            })?;
        slots.push(RecordSlot {
            record_type: parsed.record_type,
            offset,
            payload_length: parsed.payload_length,
        });
        offset = next;
        source
            .seek(SeekFrom::Start(offset))
            .map_err(|_| chur_core::err!(IoFailure, "the package could not be positioned"))?;
    }
    ensure!(
        offset == package_length,
        VaultCorrupt,
        "the package carries bytes outside its declared records"
    );
    ensure!(
        slots.first().map(|slot| slot.record_type) == Some(RecordType::Manifest)
            && slots.last().map(|slot| slot.record_type) == Some(RecordType::FinalCommit),
        VaultCorrupt,
        "the manifest is not first or the final commit is not last"
    );
    Ok((preamble.backup_version(), slots))
}

fn version_two_layout(slots: &[RecordSlot]) -> Result<std::ops::Range<usize>> {
    let kind = |index: usize| slots.get(index).map(|slot| slot.record_type);
    ensure!(
        kind(1) == Some(RecordType::Descriptor),
        VaultCorrupt,
        "the descriptor is not the second record of the package"
    );
    let mut index = 2;
    while kind(index) == Some(RecordType::CatalogExport) {
        index += 1;
    }
    let export = 2..index;
    ensure!(
        !export.is_empty(),
        VaultCorrupt,
        "the package carries no catalog export"
    );
    while kind(index) == Some(RecordType::Container) {
        index += 1;
    }
    if kind(index) == Some(RecordType::Envelope) {
        index += 1;
    }
    ensure!(
        index + 1 == slots.len(),
        VaultCorrupt,
        "the package records are not in the order of its package model"
    );
    Ok(export)
}

fn install_page_copy(
    source: &mut (impl Read + Seek),
    slot: &RecordSlot,
    catalog_path: &Path,
    local: &VaultDescriptor,
    root_secret: &Key,
    progress: &impl Progress,
) -> Result<chur_catalog::CatalogDb> {
    extract(source, slot, catalog_path, progress)?;
    ensure!(
        chur_crypto::secret::constant_time_eq(
            &vault::catalog_header_commitment(catalog_path)?,
            &local.catalog.catalog_header_commitment
        ),
        VaultCorrupt,
        "the package's catalog is not the one its descriptor commits to"
    );
    let catalog_key = chur_catalog::db::CatalogKey::derive(root_secret, &local.vault_id)?;
    let catalog = chur_catalog::db::CatalogDb::open(
        &chur_catalog::db::CatalogLocation::File(catalog_path),
        &catalog_key,
    )?;
    if progress.cancelled() {
        return Err(progress::cancelled(
            "the archive verification was cancelled",
        ));
    }
    catalog.verify_cipher_pages()?;
    if progress.cancelled() {
        return Err(progress::cancelled(
            "the archive verification was cancelled",
        ));
    }
    Ok(catalog)
}

struct ExportRecords<'a> {
    slots: &'a [RecordSlot],
    first_index: u64,
    key: &'a Key,
    vault_id: Id,
    backup_id: Id,
    catalog_format_version: u16,
}

struct PackageChunks<'a, R: Read + Seek> {
    source: &'a mut R,
    records: &'a ExportRecords<'a>,
    commitment: &'a mut RecordCommitter,
    next: usize,
}

impl<R: Read + Seek> ChunkSource for PackageChunks<'_, R> {
    fn next_chunk(&mut self) -> Result<Option<Zeroizing<Vec<u8>>>> {
        let Some(slot) = self.records.slots.get(self.next) else {
            return Ok(None);
        };
        let chunk_index = u32::try_from(self.next).map_err(|_| {
            chur_core::err!(VaultCorrupt, "the catalog export has too many records")
        })?;
        let payload = Zeroizing::new(read_payload_bounded(
            self.source,
            slot,
            bounds::CATALOG_EXPORT_PAYLOAD_MAX,
        )?);
        let record_index = self.records.first_index + u64::from(chunk_index);
        self.commitment
            .add(record_index, RecordType::CatalogExport, &payload);
        let position = CatalogExportPosition {
            vault_id: self.records.vault_id,
            backup_id: self.records.backup_id,
            record_index,
            chunk_index,
            is_final: self.next + 1 == self.records.slots.len(),
        };
        let chunk = open_catalog_export(&payload, self.records.key, &position)?;
        self.next += 1;
        Ok(Some(chunk))
    }
}

fn import_catalog_export(
    source: &mut (impl Read + Seek),
    records: &ExportRecords<'_>,
    commitment: &mut RecordCommitter,
    catalog_path: &Path,
    root_secret: &Key,
    progress: &impl Progress,
) -> Result<chur_catalog::CatalogDb> {
    if let Some(parent) = catalog_path.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|_| chur_core::err!(IoFailure, "a restore directory could not be created"))?;
    }
    let catalog_key = chur_catalog::db::CatalogKey::derive(root_secret, &records.vault_id)?;
    let mut catalog = chur_catalog::db::CatalogDb::open(
        &chur_catalog::db::CatalogLocation::File(catalog_path),
        &catalog_key,
    )?;
    let chunks = PackageChunks {
        source,
        records,
        commitment,
        next: 0,
    };
    chur_catalog::catalog_export::import(
        &mut catalog,
        chunks,
        records.catalog_format_version,
        &|| progress.cancelled(),
    )?;
    Ok(catalog)
}

fn find(slots: &[RecordSlot], record_type: RecordType) -> Result<&RecordSlot> {
    let mut found = slots.iter().filter(|slot| slot.record_type == record_type);
    let Some(slot) = found.next() else {
        bail!(VaultCorrupt, "the package is missing a required record");
    };
    ensure!(
        found.next().is_none(),
        VaultCorrupt,
        "the package carries two of a record it may carry once"
    );
    Ok(slot)
}

fn find_optional(slots: &[RecordSlot], record_type: RecordType) -> Result<Option<&RecordSlot>> {
    let mut found = slots.iter().filter(|slot| slot.record_type == record_type);
    let slot = found.next();
    ensure!(
        found.next().is_none(),
        VaultCorrupt,
        "the package carries two of a record it may carry once"
    );
    Ok(slot)
}

fn read_payload_bounded(
    source: &mut (impl Read + Seek),
    slot: &RecordSlot,
    maximum: u64,
) -> Result<Vec<u8>> {
    ensure!(
        slot.payload_length <= maximum,
        ResourceLimitExceeded,
        "a package record exceeds the bound its type carries"
    );
    let length = usize::try_from(slot.payload_length)
        .map_err(|_| chur_core::err!(ResourceLimitExceeded, "a record exceeds a usize"))?;
    source
        .seek(SeekFrom::Start(slot.offset + RECORD_HEADER_LEN as u64))
        .map_err(|_| chur_core::err!(IoFailure, "the package could not be positioned"))?;
    let mut payload = vec![0u8; length];
    source
        .read_exact(&mut payload)
        .map_err(|_| chur_core::err!(VaultCorrupt, "the package ends inside a record"))?;
    Ok(payload)
}

fn read_container_entry(
    source: &mut (impl Read + Seek),
    slot: &RecordSlot,
) -> Result<StreamInventoryEntry> {
    let entry_len = chur_format::backup::STREAM_ENTRY_LEN as u64;
    ensure!(
        slot.payload_length >= entry_len,
        VaultCorrupt,
        "a container record is shorter than its inventory entry"
    );
    source
        .seek(SeekFrom::Start(slot.offset + RECORD_HEADER_LEN as u64))
        .map_err(|_| chur_core::err!(IoFailure, "the package could not be positioned"))?;
    let mut bytes = vec![0u8; chur_format::backup::STREAM_ENTRY_LEN];
    source
        .read_exact(&mut bytes)
        .map_err(|_| chur_core::err!(VaultCorrupt, "the package ends inside a container entry"))?;
    let entry = StreamInventoryEntry::decode(&bytes)?;
    ensure!(
        slot.payload_length == entry_len + entry.ciphertext_length,
        VaultCorrupt,
        "a container record's length contradicts its inventory entry"
    );
    Ok(entry)
}

fn verify_container(
    source: &mut (impl Read + Seek),
    slot: &RecordSlot,
    entry: &StreamInventoryEntry,
    progress: &impl Progress,
) -> Result<u16> {
    let content =
        slot.offset + RECORD_HEADER_LEN as u64 + chur_format::backup::STREAM_ENTRY_LEN as u64;
    let mut preamble = vec![0u8; ContainerPreamble::LEN];
    read_exact_at(source, content, &mut preamble)?;
    let head = ContainerPreamble::decode(&preamble)?;
    let manifest_length = u64::from(head.manifest_record_length());
    let first_chunk = ContainerPreamble::LEN as u64 + manifest_length;
    ensure!(
        entry.ciphertext_length >= first_chunk + chur_format::container::FINAL_COMMIT_RECORD_LEN,
        VaultCorrupt,
        "a container in the package is shorter than its own records"
    );
    ensure!(
        manifest_length <= CONTAINER_HEAD_MAX as u64,
        ResourceLimitExceeded,
        "a manifest record exceeds the head this reader admits"
    );

    let mut record = vec![0u8; usize::try_from(manifest_length).unwrap_or(CONTAINER_HEAD_MAX)];
    read_exact_at(source, content + ContainerPreamble::LEN as u64, &mut record)?;
    let nonce_len = chur_core::limits::NONCE_LEN;
    ensure!(
        record.len() > nonce_len,
        VaultCorrupt,
        "a manifest record is shorter than its nonce"
    );
    let nonce = Nonce::from_slice(&record[..nonce_len])?;
    ensure!(
        chur_format::container::manifest_commitment(&nonce, &record[nonce_len..])
            == entry.manifest_commitment,
        VaultCorrupt,
        "a container's manifest does not match the inventory entry that describes it"
    );

    let chunks_end = entry.ciphertext_length - chur_format::container::FINAL_COMMIT_RECORD_LEN;
    let mut committer =
        chur_crypto::commit::Committer::new(chur_crypto::tuple::tag::OBJECT_ORDERED_COMMITMENT);
    hash_range(
        source,
        content + first_chunk,
        chunks_end - first_chunk,
        &mut |bytes| committer.update(bytes),
        progress,
    )?;
    ensure!(
        committer.finish() == entry.ordered_chunk_commitment,
        VaultCorrupt,
        "a container's chunks do not match the inventory entry that describes them"
    );
    Ok(head.container_version().value())
}

fn read_exact_at(source: &mut (impl Read + Seek), offset: u64, buffer: &mut [u8]) -> Result<()> {
    source
        .seek(SeekFrom::Start(offset))
        .map_err(|_| chur_core::err!(IoFailure, "the package could not be positioned"))?;
    source
        .read_exact(buffer)
        .map_err(|_| chur_core::err!(VaultCorrupt, "the package ends inside a record"))
}

fn hash_range(
    source: &mut (impl Read + Seek),
    offset: u64,
    length: u64,
    feed: &mut impl FnMut(&[u8]),
    progress: &impl Progress,
) -> Result<()> {
    source
        .seek(SeekFrom::Start(offset))
        .map_err(|_| chur_core::err!(IoFailure, "the package could not be positioned"))?;
    let mut buffer = vec![0u8; COPY_BUFFER];
    let mut remaining = length;
    while remaining > 0 {
        if progress.cancelled() {
            return Err(progress::cancelled("the restore was cancelled"));
        }
        let take = usize::try_from(remaining.min(COPY_BUFFER as u64))
            .map_err(|_| chur_core::err!(InternalFailure, "a hash step exceeds a usize"))?;
        source
            .read_exact(&mut buffer[..take])
            .map_err(|_| chur_core::err!(VaultCorrupt, "the package ends inside a record"))?;
        feed(&buffer[..take]);
        remaining -= take as u64;
    }
    Ok(())
}

fn sync_restored_tree(root_dir: &VaultRoot, store_id: &Id) -> Result<()> {
    let objects = root_dir.objects(store_id);
    match std::fs::read_dir(&objects) {
        Ok(listing) => {
            for entry in listing {
                let entry = entry.map_err(|_| {
                    chur_core::err!(IoFailure, "a restored directory could not be listed")
                })?;
                let is_directory = entry.file_type().map_err(|_| {
                    chur_core::err!(IoFailure, "a restored directory could not be listed")
                })?;
                if is_directory.is_dir() {
                    chur_catalog::paths::sync_directory(&entry.path())?;
                }
            }
            chur_catalog::paths::sync_directory(&objects)?;
        }
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
        Err(_) => bail!(IoFailure, "a restored directory could not be listed"),
    }
    chur_catalog::paths::sync_directory(&root_dir.vault(store_id))?;
    chur_catalog::paths::sync_directory(&root_dir.vaults())
}

fn extract(
    source: &mut (impl Read + Seek),
    slot: &RecordSlot,
    path: &Path,
    progress: &impl Progress,
) -> Result<()> {
    extract_range(
        source,
        slot.offset + RECORD_HEADER_LEN as u64,
        slot.payload_length,
        path,
        progress,
    )
}

fn extract_range(
    source: &mut (impl Read + Seek),
    offset: u64,
    length: u64,
    path: &Path,
    progress: &impl Progress,
) -> Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|_| chur_core::err!(IoFailure, "a restore directory could not be created"))?;
    }
    source
        .seek(SeekFrom::Start(offset))
        .map_err(|_| chur_core::err!(IoFailure, "the package could not be positioned"))?;
    let mut file = std::fs::File::create(path)
        .map_err(|_| chur_core::err!(IoFailure, "a restored file could not be created"))?;
    let mut buffer = vec![0u8; COPY_BUFFER];
    let mut remaining = length;
    while remaining > 0 {
        if progress.cancelled() {
            return Err(progress::cancelled("the restore was cancelled"));
        }
        let take = usize::try_from(remaining.min(COPY_BUFFER as u64))
            .map_err(|_| chur_core::err!(InternalFailure, "a copy step exceeds a usize"))?;
        source
            .read_exact(&mut buffer[..take])
            .map_err(|_| chur_core::err!(VaultCorrupt, "the package ends inside a record"))?;
        file.write_all(&buffer[..take]).map_err(|_| {
            chur_core::err!(StorageUnavailable, "a restored file could not be written")
        })?;
        remaining -= take as u64;
    }
    file.sync_all()
        .map_err(|_| chur_core::err!(IoFailure, "a restored file could not be made durable"))?;
    Ok(())
}

fn open_portable_descriptor<'a>(
    bytes: &[u8],
    credential: &'a [u8],
) -> Result<(VaultDescriptor, Key, Option<&'a [u8]>)> {
    let parsed = VaultDescriptor::parse(bytes)?;
    for slot in &parsed.key_slots {
        ensure!(
            is_portable(slot.slot_type),
            VaultCorrupt,
            "the package carries a device-bound slot §3 excludes"
        );
    }
    let (root, password) = match vault::open_password_slot_of(&parsed, credential) {
        Ok(root) => (root, Some(credential)),
        Err(error)
            if matches!(
                error.status(),
                ChurStatus::AuthenticationFailed | ChurStatus::VaultIncomplete
            ) && parsed
                .key_slots
                .iter()
                .any(|slot| slot.slot_type == SlotType::Recovery) =>
        {
            (vault::open_recovery_slot_of(&parsed, credential)?, None)
        }
        Err(error) => return Err(error),
    };
    let authenticated = VaultDescriptor::authenticate(bytes, Some(&root))?;
    ensure!(
        authenticated.state == VaultState::Active,
        VaultIncomplete,
        "the package's descriptor is not in the only ordinarily openable state"
    );
    Ok((authenticated, root, password))
}
