#![allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]

use std::io::Cursor;

use chur_catalog::paths::VaultRoot;
use chur_catalog::query::{ObjectQuery, page};
use chur_catalog::vault::{self, Session};
use chur_core::{ChurStatus, Id, Result};
use chur_crypto::{Key, Nonce, random, recovery};
use chur_format::constants::{MediaClass, StreamKind};
use chur_media::import::{CanonicalMedia, SourceCapability};
use chur_media::progress::Uninterrupted;
use chur_media::{backup, export, import};
use chur_sync_protocol::{identity::DeviceIdentity, membership::EnrollmentRecord};
use zeroize::Zeroizing;

const PASSWORD: &[u8] = b"correct horse battery staple";
const NOW: u64 = 1_700_000_000_000;

fn scratch_root() -> VaultRoot {
    let mut path = std::env::temp_dir();
    path.push(format!("chur-backup-{}", random::id().unwrap().to_hex()));
    std::fs::create_dir_all(&path).unwrap();
    VaultRoot::new(path)
}

fn new_vault() -> (VaultRoot, Session) {
    let root = scratch_root();
    let session = vault::create(&root, PASSWORD, NOW)
        .expect("create")
        .activate()
        .expect("activate");
    (root, session)
}

fn plaintext(length: usize, seed: u64) -> Zeroizing<Vec<u8>> {
    let mut bytes = vec![0u8; length];
    let mut state = seed | 1;
    for byte in &mut bytes {
        state ^= state << 13;
        state ^= state >> 7;
        state ^= state << 17;
        *byte = (state & 0xff) as u8;
    }
    Zeroizing::new(bytes)
}

fn import_one(session: &mut Session, length: usize, name: &str, seed: u64) -> (Id, Vec<u8>) {
    let bytes = plaintext(length, seed);
    let object_id = import::import_bytes(
        session,
        SourceCapability {
            requested_object_id: None,
            seekable: true,
            known_length: Some(length as u64),
            content_type_hint: String::from("image/jpeg"),
            original_filename: Some(String::from(name)),
            capture_time_ms: Some(NOW - 86_400_000),
        },
        CanonicalMedia {
            media_class: MediaClass::Image,
            width: 800,
            height: 600,
            duration_ms: 0,
        },
        "image/jpeg",
        &bytes,
        NOW,
    )
    .expect("import");
    (object_id, bytes.to_vec())
}

fn exported(session: &Session, object_id: &Id) -> Vec<u8> {
    let mut out = Vec::new();
    export::export_stream(
        session,
        object_id,
        StreamKind::Original,
        &mut out,
        &mut Uninterrupted,
    )
    .expect("export");
    out
}

fn rejection<T>(outcome: Result<T>) -> ChurStatus {
    let Err(error) = outcome else {
        panic!("the backup path accepted something the specification forbids");
    };
    error.status()
}

#[test]
fn a_package_restores_a_vault_whose_objects_export_the_original_bytes() {
    let (_root, mut session) = new_vault();
    let (first, first_bytes) = import_one(&mut session, 300_000, "a.jpg", 0x1111);
    let (second, second_bytes) = import_one(&mut session, 4_096, "b.jpg", 0x2222);
    let source_vault = session.vault_id();
    use chur_catalog::{note_attachments as files, note_workspace as workspace, notes};
    let n = notes::save(
        session.catalog().unwrap(),
        None,
        0,
        "Note backup",
        "# original source",
        false,
        notes::NoteFormat::Markdown,
        NOW,
    )
    .unwrap();
    let attachment = random::id().unwrap();
    let n = files::put(
        session.catalog().unwrap(),
        &n.id,
        n.revision,
        files::AttachmentData {
            attachment: files::Attachment {
                id: attachment,
                name: "historical.bin".into(),
                mime_type: "application/octet-stream".into(),
                size: b"HISTORICAL_BACKUP_SECRET".len() as u64,
            },
            data: Zeroizing::new(b"HISTORICAL_BACKUP_SECRET".to_vec()),
        },
        NOW,
    )
    .unwrap();
    let n = workspace::set_organization(
        session.catalog().unwrap(),
        &n.id,
        n.revision,
        "Backup folder",
        &["private"],
        NOW,
    )
    .unwrap();
    let original_revision = n.revision;
    let n = files::remove(
        session.catalog().unwrap(),
        &n.id,
        n.revision,
        &attachment,
        NOW,
    )
    .unwrap();

    let mut package = Cursor::new(Vec::new());
    let summary =
        backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    assert_eq!(summary.vault_id, source_vault);
    assert_eq!(summary.stream_count, 2);
    assert_eq!(summary.slot_count, 1);
    assert_eq!(summary.record_count, 6);
    assert_eq!(summary.package_length, package.get_ref().len() as u64);
    assert!(
        !package
            .get_ref()
            .windows(b"HISTORICAL_BACKUP_SECRET".len())
            .any(|w| w == b"HISTORICAL_BACKUP_SECRET")
    );
    session.lock().expect("lock");

    let destination = scratch_root();
    let restored =
        backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).expect("restore");
    assert_eq!(restored.vault_id, source_vault);
    assert_eq!(restored.backup_id, summary.backup_id);
    assert_eq!(restored.stream_count, 2);

    let mut opened =
        vault::unlock_with_password(&destination, PASSWORD, NOW + 2_000).expect("unlock");
    assert_eq!(opened.vault_id(), source_vault);
    let listed = page(opened.catalog_ref().unwrap(), &ObjectQuery::timeline()).expect("page");
    assert_eq!(listed.total_count, 2);
    assert_eq!(exported(&opened, &first), first_bytes);
    assert_eq!(exported(&opened, &second), second_bytes);
    assert_eq!(
        workspace::get_organization(opened.catalog_ref().unwrap(), &n.id)
            .unwrap()
            .folder,
        "Backup folder"
    );
    let current = notes::get(opened.catalog_ref().unwrap(), &n.id).unwrap();
    assert_eq!(current.attachment_count, 0);
    let recovered = workspace::restore(
        opened.catalog().unwrap(),
        &n.id,
        current.revision,
        original_revision,
        NOW + 2001,
    )
    .unwrap();
    assert_eq!(recovered.body, "# original source");
    assert_eq!(
        &*files::read(opened.catalog_ref().unwrap(), &n.id, &attachment).unwrap(),
        b"HISTORICAL_BACKUP_SECRET"
    );
}

#[test]
fn a_restored_vault_keeps_the_container_ceiling_of_its_padded_objects() {
    let (_root, mut session) = new_vault();
    let (object_id, bytes) = import_one(&mut session, 300_000, "a.jpg", 0x3333);
    assert_eq!(
        session.descriptor().object_store.container_version_ceiling,
        2
    );
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    session.lock().expect("lock");

    let destination = scratch_root();
    backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).expect("restore");
    let opened = vault::unlock_with_password(&destination, PASSWORD, NOW + 2_000).expect("unlock");
    assert_eq!(opened.descriptor().object_store.container_version_floor, 1);
    assert_eq!(
        opened.descriptor().object_store.container_version_ceiling,
        2
    );
    let stream =
        &chur_catalog::store::streams(opened.catalog_ref().unwrap(), &object_id).unwrap()[0];
    assert_eq!(stream.container_version, 2);
    assert_eq!(stream.plaintext_size, 300_000);
    assert_eq!(exported(&opened, &object_id), bytes);
}

#[test]
fn backup_rejects_damaged_source_containers_before_writing_a_package() {
    for damage_final_commit in [false, true] {
        let (_root, mut session) = new_vault();
        let (object_id, _) = import_one(&mut session, 2_097_152, "damaged.jpg", 0x9911);
        let stream = chur_catalog::store::streams(session.catalog_ref().unwrap(), &object_id)
            .expect("streams")
            .remove(0);
        let path = session
            .root_dir()
            .container(&session.object_store_id(), &stream.container_path_id);
        let mut bytes = std::fs::read(&path).expect("container");
        let offset = if damage_final_commit {
            bytes.len() - 1
        } else {
            1_500
        };
        bytes[offset] ^= 1;
        std::fs::write(&path, bytes).expect("damage");
        let mut package = Cursor::new(Vec::new());
        assert_eq!(
            rejection(backup::create(
                &mut session,
                &mut package,
                NOW,
                &mut Uninterrupted
            )),
            ChurStatus::ObjectCorrupt
        );
        assert!(
            package.into_inner().is_empty(),
            "a rejected source must not produce a partial package"
        );
    }
}

fn thumbnail(session: &mut Session, object_id: &Id, seed: u64) -> std::path::PathBuf {
    chur_media::derived::put(
        session,
        object_id,
        StreamKind::ThumbnailSmall,
        320,
        240,
        &plaintext(2_048, seed),
        NOW,
    )
    .expect("thumbnail");
    let stream = chur_catalog::store::streams(session.catalog_ref().unwrap(), object_id)
        .expect("streams")
        .into_iter()
        .find(|stream| stream.stream_kind == StreamKind::ThumbnailSmall)
        .expect("thumbnail stream");
    session
        .root_dir()
        .container(&session.object_store_id(), &stream.container_path_id)
}

#[test]
fn a_damaged_or_missing_thumbnail_does_not_block_a_backup() {
    for missing in [false, true] {
        let (_root, mut session) = new_vault();
        let (object_id, original) = import_one(&mut session, 8_192, "a.jpg", 0x9933);
        let path = thumbnail(&mut session, &object_id, 0x9934);
        if missing {
            std::fs::remove_file(&path).expect("remove");
        } else {
            let mut bytes = std::fs::read(&path).expect("container");
            let last = bytes.len() - 1;
            bytes[last] ^= 1;
            std::fs::write(&path, bytes).expect("damage");
        }

        let mut package = Cursor::new(Vec::new());
        backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("backup");
        assert!(!path.exists());
        assert!(
            !chur_catalog::store::object(session.catalog_ref().unwrap(), &object_id)
                .unwrap()
                .thumbnail_ready
        );

        let destination = scratch_root();
        backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).expect("restore");
        let restored =
            vault::unlock_with_password(&destination, PASSWORD, NOW + 1).expect("unlock");
        assert_eq!(exported(&restored, &object_id), original);
    }
}

struct DropsThumbnail {
    package: Cursor<Vec<u8>>,
    thumbnail: std::path::PathBuf,
}

impl std::io::Write for DropsThumbnail {
    fn write(&mut self, bytes: &[u8]) -> std::io::Result<usize> {
        let _ = std::fs::remove_file(&self.thumbnail);
        self.package.write(bytes)
    }

    fn flush(&mut self) -> std::io::Result<()> {
        self.package.flush()
    }
}

impl std::io::Seek for DropsThumbnail {
    fn seek(&mut self, position: std::io::SeekFrom) -> std::io::Result<u64> {
        self.package.seek(position)
    }
}

#[test]
fn a_thumbnail_lost_after_the_package_started_fails_the_backup() {
    let (_root, mut session) = new_vault();
    let (object_id, _) = import_one(&mut session, 8_192, "a.jpg", 0x9937);
    let thumbnail = thumbnail(&mut session, &object_id, 0x9938);
    let mut destination = DropsThumbnail {
        package: Cursor::new(Vec::new()),
        thumbnail,
    };
    assert!(backup::create(&mut session, &mut destination, NOW, &mut Uninterrupted).is_err());
}

#[test]
fn an_integrity_scan_leaves_a_thumbnail_of_an_unknown_version() {
    let (_root, mut session) = new_vault();
    let (object_id, _) = import_one(&mut session, 8_192, "a.jpg", 0x9939);
    let path = thumbnail(&mut session, &object_id, 0x993a);
    let mut bytes = std::fs::read(&path).expect("container");
    let version = chur_format::constants::MAGIC_OBJECT.len();
    bytes[version..version + 2].fill(0xff);
    std::fs::write(&path, bytes).expect("rewrite");

    let outcome = chur_media::integrity::scan_object(&mut session, &object_id, NOW).expect("scan");
    assert_eq!(outcome.state, chur_format::constants::ObjectState::Active);
    assert!(path.exists());
}

#[test]
fn an_integrity_scan_drops_a_damaged_thumbnail_and_keeps_the_object() {
    let (_root, mut session) = new_vault();
    let (object_id, _) = import_one(&mut session, 8_192, "a.jpg", 0x9935);
    let path = thumbnail(&mut session, &object_id, 0x9936);
    let mut bytes = std::fs::read(&path).expect("container");
    let last = bytes.len() - 1;
    bytes[last] ^= 1;
    std::fs::write(&path, bytes).expect("damage");

    chur_media::integrity::scan_object(&mut session, &object_id, NOW).expect("scan");
    assert!(!path.exists());
    let object = chur_catalog::store::object(session.catalog_ref().unwrap(), &object_id).unwrap();
    assert!(!object.thumbnail_ready);
    assert_eq!(object.state, chur_format::constants::ObjectState::Active);
}

#[test]
fn backup_rejects_an_object_already_marked_corrupt() {
    let (_root, mut session) = new_vault();
    let (object_id, _) = import_one(&mut session, 8_192, "corrupt.jpg", 0x9922);
    chur_catalog::store::mark_corrupt(session.catalog().unwrap(), &object_id)
        .expect("mark corrupt");
    let mut package = Cursor::new(Vec::new());
    assert_eq!(
        rejection(backup::create(
            &mut session,
            &mut package,
            NOW,
            &mut Uninterrupted
        )),
        ChurStatus::ObjectCorrupt
    );
    assert!(package.into_inner().is_empty());
}

#[test]
fn an_empty_vault_makes_a_package_that_restores_to_an_empty_vault() {
    let (_root, mut session) = new_vault();
    let mut package = Cursor::new(Vec::new());
    let summary =
        backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    assert_eq!(summary.stream_count, 0);
    assert_eq!(summary.record_count, 4);
    session.lock().expect("lock");

    let destination = scratch_root();
    backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).expect("restore");
    let opened = vault::unlock_with_password(&destination, PASSWORD, NOW + 2_000).expect("unlock");
    let listed = page(opened.catalog_ref().unwrap(), &ObjectQuery::timeline()).expect("page");
    assert_eq!(listed.total_count, 0);
}

#[test]
fn a_sync_backup_requires_a_portable_identity() {
    let (_root, mut session) = new_vault();
    let identity = DeviceIdentity::from_seeds([1; 32], [2; 32]);
    let enrollment = EnrollmentRecord::initial(
        session.vault_id(),
        Id::new([3; 16]).expect("device"),
        identity.signing_public_key(),
        identity.hpke_public_key(),
    )
    .expect("enrollment")
    .sign(identity.signing_key());
    chur_catalog::sync_membership::provision(session.catalog().expect("catalog"), &enrollment)
        .expect("membership");

    let mut package = Cursor::new(Vec::new());
    assert_eq!(
        rejection(backup::create(
            &mut session,
            &mut package,
            NOW,
            &mut Uninterrupted,
        )),
        ChurStatus::VaultIncomplete
    );
}

#[test]
fn a_sync_backup_authenticates_and_restores_its_recovery_identity() {
    let (_root, mut session) = new_vault();
    let root = session.root_secret().expect("root").duplicate();
    let vault_id = session.vault_id();
    let device_id = Id::new([11; 16]).expect("device");
    let identity = DeviceIdentity::from_seeds([12; 32], [13; 32]);
    let enrollment = EnrollmentRecord::initial(
        vault_id,
        device_id,
        identity.signing_public_key(),
        identity.hpke_public_key(),
    )
    .expect("enrollment")
    .sign(identity.signing_key());
    let membership =
        chur_catalog::sync_membership::provision(session.catalog().expect("catalog"), &enrollment)
            .expect("membership");
    let mut log =
        chur_catalog::sync_log::load(session.catalog_ref().expect("catalog"), &membership)
            .expect("log");
    let operation = log
        .author(
            Id::new([14; 16]).expect("operation"),
            vault_id,
            device_id,
            Id::new([15; 16]).expect("selector"),
            &Key::new([16; 32]),
            Nonce::new([17; 24]),
            b"checkpoint seed operation",
            identity.signing_key(),
            &membership,
        )
        .expect("operation");
    log.accept_with(
        session.catalog().expect("catalog"),
        &operation,
        &membership,
        |_| Ok(()),
    )
    .expect("accept");
    log.issue_own_checkpoint(
        session.catalog().expect("catalog"),
        &membership,
        &device_id,
        identity.signing_key(),
        NOW,
    )
    .expect("checkpoint");
    let envelope = chur_sync_protocol::identity::DeviceIdentityEnvelope::seal_for_recovery(
        &root,
        vault_id,
        device_id,
        1,
        Nonce::new([18; 24]),
        &identity,
    )
    .expect("envelope");
    chur_catalog::sync_keys::store_portable_identity_envelope(
        session.catalog().expect("catalog"),
        &root,
        &membership,
        &envelope,
    )
    .expect("store identity");

    let mut package = Cursor::new(Vec::new());
    let summary =
        backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("backup");
    assert_eq!(summary.record_count, 5);
    let whole = package.into_inner();
    session.lock().expect("lock");

    let destination = scratch_root();
    backup::restore(
        &destination,
        &mut Cursor::new(whole.clone()),
        PASSWORD,
        &mut Uninterrupted,
    )
    .expect("restore");
    let opened = vault::unlock_with_password(&destination, PASSWORD, NOW + 1).expect("unlock");
    let membership = chur_catalog::sync_membership::load(opened.catalog_ref().expect("catalog"))
        .expect("membership")
        .expect("sync membership");
    assert!(
        chur_catalog::sync_keys::portable_identity_envelope(
            opened.catalog_ref().expect("catalog"),
            opened.root_secret().expect("root"),
            &membership,
        )
        .expect("identity")
        .is_some()
    );

    let mut damaged = whole;
    let envelope_payload = record_payload_byte(&damaged, 0x05);
    damaged[envelope_payload] ^= 1;
    let destination = scratch_root();
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut Cursor::new(damaged),
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::VaultCorrupt
    );
    assert!(destination.registry_names().expect("registry").is_empty());
}

#[test]
fn a_damaged_package_installs_nothing() {
    let (_root, mut session) = new_vault();
    import_one(&mut session, 8_192, "a.jpg", 0x3333);
    import_one(&mut session, 8_192, "b.jpg", 0x4444);
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    session.lock().expect("lock");
    let whole = package.into_inner();

    let destination = scratch_root();
    let truncated = whole[..whole.len() - 64].to_vec();
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut Cursor::new(truncated),
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::VaultCorrupt
    );
    assert!(destination.registry_names().unwrap().is_empty());

    let destination = scratch_root();
    let mut flipped = whole.clone();
    let at = container_byte(&flipped);
    flipped[at] ^= 0x01;
    let status = rejection(backup::restore(
        &destination,
        &mut Cursor::new(flipped),
        PASSWORD,
        &mut Uninterrupted,
    ));
    assert_eq!(status, ChurStatus::VaultCorrupt);
    assert!(destination.registry_names().unwrap().is_empty());

    let destination = scratch_root();
    let mut final_commit = whole.clone();
    let at = container_final_commit_byte(&final_commit);
    final_commit[at] ^= 0x01;
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut Cursor::new(final_commit),
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::VaultCorrupt
    );
    assert!(destination.registry_names().unwrap().is_empty());

    let destination = scratch_root();
    let mut catalog = whole.clone();
    let at = catalog_header_byte(&catalog);
    catalog[at] ^= 0x01;
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut Cursor::new(catalog),
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::VaultCorrupt
    );
    assert!(destination.registry_names().unwrap().is_empty());

    let destination = scratch_root();
    let mut extended = whole.clone();
    extended.push(0);
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut Cursor::new(extended),
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::VaultCorrupt
    );
    assert!(destination.registry_names().unwrap().is_empty());
}

fn records(package: &[u8]) -> Vec<(u8, Vec<u8>)> {
    let mut out = Vec::new();
    let mut offset = 32usize;
    while offset < package.len() {
        let header = &package[offset..offset + 12];
        let length = usize::try_from(u64::from_be_bytes(header[4..12].try_into().unwrap()))
            .expect("a record length fits a usize");
        out.push((header[0], package[offset..offset + 12 + length].to_vec()));
        offset += 12 + length;
    }
    out
}

#[test]
fn a_catalog_export_spliced_from_an_older_package_installs_nothing() {
    let (_root, mut session) = new_vault();
    import_one(&mut session, 8_192, "a.jpg", 0x6161);
    let mut older = Cursor::new(Vec::new());
    backup::create(&mut session, &mut older, NOW, &mut Uninterrupted).expect("older");

    chur_catalog::notes::save(
        session.catalog().expect("catalog"),
        None,
        0,
        "later",
        "a note the older package does not hold",
        false,
        chur_catalog::notes::NoteFormat::PlainText,
        NOW + 1,
    )
    .expect("save a note");
    let mut newer = Cursor::new(Vec::new());
    backup::create(&mut session, &mut newer, NOW + 2, &mut Uninterrupted).expect("newer");
    session.lock().expect("lock");
    let older = older.into_inner();
    let newer = newer.into_inner();

    let older_catalog = records(&older)
        .into_iter()
        .find(|(record_type, _)| *record_type == 0x03)
        .expect("the older package has a catalog export")
        .1;
    let mut spliced = newer[..32].to_vec();
    for (record_type, bytes) in records(&newer) {
        if record_type == 0x03 {
            spliced.extend_from_slice(&older_catalog);
        } else {
            spliced.extend_from_slice(&bytes);
        }
    }

    let destination = scratch_root();
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut Cursor::new(spliced),
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::VaultCorrupt
    );
    assert!(destination.registry_names().unwrap().is_empty());

    let destination = scratch_root();
    backup::restore(
        &destination,
        &mut Cursor::new(newer),
        PASSWORD,
        &mut Uninterrupted,
    )
    .expect("restore the newer package");
}

fn container_byte(package: &[u8]) -> usize {
    let at = package
        .windows(8)
        .position(|window| window == b"CHUROBJ1")
        .expect("the package carries no container");
    at + 4_000
}

fn container_final_commit_byte(package: &[u8]) -> usize {
    let mut offset = 32usize;
    loop {
        let header = &package[offset..offset + 12];
        let length = usize::try_from(u64::from_be_bytes(header[4..12].try_into().unwrap()))
            .expect("a record length fits a usize");
        if header[0] == 0x04 {
            return offset + 12 + length - 1;
        }
        offset += 12 + length;
    }
}

fn catalog_header_byte(package: &[u8]) -> usize {
    let mut offset = 32usize;
    loop {
        let header = &package[offset..offset + 12];
        let length = usize::try_from(u64::from_be_bytes(header[4..12].try_into().unwrap()))
            .expect("a record length fits a usize");
        if header[0] == 0x03 {
            return offset + 12 + 4;
        }
        offset += 12 + length;
    }
}

fn record_payload_byte(package: &[u8], record_type: u8) -> usize {
    let mut offset = 32usize;
    loop {
        let header = &package[offset..offset + 12];
        let length = usize::try_from(u64::from_be_bytes(header[4..12].try_into().unwrap()))
            .expect("a record length fits a usize");
        if header[0] == record_type {
            return offset + 12 + length / 2;
        }
        offset += 12 + length;
    }
}

#[test]
fn a_wrong_credential_restores_nothing() {
    let (_root, mut session) = new_vault();
    import_one(&mut session, 4_096, "a.jpg", 0x5555);
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    session.lock().expect("lock");

    let destination = scratch_root();
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut package,
            b"not the password",
            &mut Uninterrupted,
        )),
        ChurStatus::AuthenticationFailed
    );
    assert!(destination.registry_names().unwrap().is_empty());
    assert!(!destination.base().join("vaults").exists());
}

#[test]
fn a_device_bound_slot_does_not_travel() {
    let (_root, mut session) = new_vault();
    session.add_recovery_slot().expect("recovery");
    session
        .add_apple_keychain_slot(random::id().unwrap())
        .expect("keychain");
    assert_eq!(session.slots().len(), 3);

    let mut package = Cursor::new(Vec::new());
    let summary =
        backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    assert_eq!(summary.slot_count, 2);
    session.lock().expect("lock");

    let destination = scratch_root();
    backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).expect("restore");
    let opened = vault::unlock_with_password(&destination, PASSWORD, NOW + 2_000).expect("unlock");
    assert_eq!(opened.slots().len(), 2);
    assert!(
        opened
            .slots()
            .iter()
            .all(|(_, kind, _)| *kind != chur_format::constants::SlotType::AppleKeychain),
        "a device-bound slot reached the restored vault"
    );
}

#[test]
fn recovery_phrase_restores_backups_with_and_without_a_password_slot() {
    let (_root, mut session) = new_vault();
    let (object_id, bytes) = import_one(&mut session, 4_096, "recover.jpg", 0x9090);
    let secret = session.add_recovery_slot().expect("recovery");
    let phrase = recovery::to_phrase(&secret);

    let mut both_slots = Cursor::new(Vec::new());
    backup::create(&mut session, &mut both_slots, NOW, &mut Uninterrupted).expect("backup");
    let (occupied, existing) = new_vault();
    let existing_id = existing.vault_id();
    drop(existing);
    assert_eq!(
        rejection(backup::restore(
            &occupied,
            &mut both_slots,
            phrase.as_bytes(),
            &mut Uninterrupted
        )),
        ChurStatus::Conflict
    );
    assert_eq!(occupied.registry_names().unwrap().len(), 1);
    assert_eq!(
        vault::unlock_with_password(&occupied, PASSWORD, NOW)
            .unwrap()
            .vault_id(),
        existing_id
    );
    let destination = scratch_root();
    backup::restore(
        &destination,
        &mut both_slots,
        phrase.as_bytes(),
        &mut Uninterrupted,
    )
    .expect("restore with recovery despite password slot");
    let opened = vault::unlock_with_recovery(&destination, &phrase, NOW + 1).expect("unlock");
    assert_eq!(exported(&opened, &object_id), bytes);

    let password_slot = session
        .slots()
        .into_iter()
        .find(|(_, kind, _)| *kind == chur_format::constants::SlotType::Password)
        .expect("password slot")
        .0;
    session
        .remove_slot(&password_slot)
        .expect("remove password");
    let mut recovery_only = Cursor::new(Vec::new());
    backup::create(&mut session, &mut recovery_only, NOW, &mut Uninterrupted).expect("backup");
    let wrong_phrase = recovery::to_phrase(&random::secret::<32>().expect("secret"));
    let destination = scratch_root();
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut Cursor::new(recovery_only.get_ref().clone()),
            wrong_phrase.as_bytes(),
            &mut Uninterrupted,
        )),
        ChurStatus::AuthenticationFailed
    );
    assert!(destination.registry_names().expect("registry").is_empty());
    let destination = scratch_root();
    backup::restore(
        &destination,
        &mut recovery_only,
        phrase.as_bytes(),
        &mut Uninterrupted,
    )
    .expect("restore with recovery only");
    let opened = vault::unlock_with_recovery(&destination, &phrase, NOW + 1).expect("unlock");
    assert_eq!(exported(&opened, &object_id), bytes);
}

#[test]
fn a_restore_into_a_full_registry_is_refused() {
    let (_root, mut session) = new_vault();
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    session.lock().expect("lock");

    let destination = scratch_root();
    vault::create(&destination, b"first identity here", NOW)
        .expect("first")
        .activate()
        .expect("activate")
        .lock()
        .expect("lock");
    vault::create(&destination, b"second identity here", NOW)
        .expect("second")
        .activate()
        .expect("activate")
        .lock()
        .expect("lock");

    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut package,
            b"not the package password",
            &mut Uninterrupted,
        )),
        ChurStatus::AuthenticationFailed
    );
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut package,
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::Conflict
    );
}

#[cfg(unix)]
#[test]
fn a_restore_that_cannot_write_the_registry_leaves_no_vault_directory() {
    use std::os::unix::fs::PermissionsExt;

    let (_root, mut session) = new_vault();
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");

    let destination = scratch_root();
    let registry = destination.registry();
    std::fs::create_dir_all(&registry).expect("registry");
    std::fs::set_permissions(&registry, std::fs::Permissions::from_mode(0o500)).expect("lock");
    let outcome = backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted);
    std::fs::set_permissions(&registry, std::fs::Permissions::from_mode(0o700)).expect("unlock");

    assert_eq!(rejection(outcome), ChurStatus::IoFailure);
    assert_eq!(
        std::fs::read_dir(destination.vaults())
            .expect("the restore reached the vault directory")
            .count(),
        0
    );
}

#[test]
fn an_age_wrapped_package_is_named_as_wrapped() {
    let destination = scratch_root();
    let mut wrapped = Cursor::new(b"age-encryption.org/v1\nnot really".to_vec());
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut wrapped,
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::UnsupportedVersion
    );

    let mut foreign = Cursor::new(b"PK\x03\x04not a backup at all".to_vec());
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut foreign,
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::VaultCorrupt
    );
}

#[test]
fn a_container_travels_as_its_own_ciphertext() {
    let (root, mut session) = new_vault();
    let (object_id, _) = import_one(&mut session, 20_000, "a.jpg", 0x6666);
    let store_id = session.object_store_id();
    let stream = chur_catalog::store::streams(session.catalog_ref().unwrap(), &object_id)
        .expect("streams")
        .into_iter()
        .find(|stream| stream.stream_kind == StreamKind::Original)
        .expect("original");
    let on_disk =
        std::fs::read(root.container(&store_id, &stream.container_path_id)).expect("container");

    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    let bytes = package.into_inner();

    let at = bytes
        .windows(on_disk.len())
        .position(|window| window == on_disk.as_slice());
    assert!(
        at.is_some(),
        "the package does not carry the container's own bytes"
    );
}

struct CancelAfterChecks {
    remaining: std::cell::Cell<u64>,
}

impl chur_media::progress::Progress for CancelAfterChecks {
    fn cancelled(&self) -> bool {
        let remaining = self.remaining.get();
        self.remaining.set(remaining.saturating_sub(1));
        remaining == 0
    }

    fn advance(&mut self, _processed: u64) {}
}

#[test]
fn a_backup_stops_inside_a_container_rather_than_between_files() {
    let (_root, mut session) = new_vault();
    import_one(&mut session, 262_144 * 4, "big.jpg", 0x7777);

    let mut package = Cursor::new(Vec::new());
    let mut progress = CancelAfterChecks {
        remaining: std::cell::Cell::new(1),
    };
    assert_eq!(
        rejection(backup::create(
            &mut session,
            &mut package,
            NOW,
            &mut progress
        )),
        ChurStatus::Cancelled
    );
    assert!(
        (package.into_inner().len() as u64) < 262_144 * 4,
        "a cancelled backup wrote the whole object"
    );
}

#[test]
fn a_restore_can_cancel_during_the_header_scan_before_authenticating() {
    let (_root, mut session) = new_vault();
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).unwrap();

    let destination = scratch_root();
    let mut progress = CancelAfterChecks {
        remaining: std::cell::Cell::new(1),
    };
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut package,
            b"wrong password",
            &mut progress,
        )),
        ChurStatus::Cancelled
    );
    assert!(destination.registry_names().unwrap().is_empty());
}

#[test]
fn a_restore_stops_inside_a_container_rather_than_between_files() {
    let (_root, mut session) = new_vault();
    import_one(&mut session, 262_144 * 4, "big.jpg", 0x8888);
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    session.lock().expect("lock");

    let destination = scratch_root();
    let count = chur_format::backup::PublicPreamble::decode(
        &package.get_ref()[..chur_format::backup::PREAMBLE_LEN],
    )
    .unwrap()
    .record_count();
    let mut progress = CancelAfterChecks {
        remaining: std::cell::Cell::new(count + 1),
    };
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut package,
            PASSWORD,
            &mut progress,
        )),
        ChurStatus::Cancelled
    );
    assert!(destination.registry_names().unwrap().is_empty());
}

#[test]
fn restore_cannot_publish_while_creation_holds_the_same_registry() {
    let (_source, mut session) = new_vault();
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).unwrap();

    let destination = scratch_root();
    let pending = vault::create(&destination, b"a distinct vault password", NOW).unwrap();
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut package,
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::Conflict
    );
    assert!(destination.registry_names().unwrap().is_empty());
    drop(pending.activate().unwrap());
    backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).unwrap();
    assert_eq!(destination.registry_names().unwrap().len(), 2);
}

#[test]
fn a_restore_beside_its_source_is_refused_and_leaves_the_source_alone() {
    let (root, mut session) = new_vault();
    let (object_id, bytes) = import_one(&mut session, 40_000, "a.jpg", 0x9999);
    let source_store = session.object_store_id();
    let source_vault_id = session.vault_id();
    let phrase = recovery::to_phrase(&session.add_recovery_slot().expect("recovery"));

    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    session.lock().expect("lock");

    assert_eq!(
        rejection(backup::restore(
            &root,
            &mut package,
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::Conflict
    );
    assert_eq!(root.registry_names().unwrap().len(), 1);
    assert_eq!(
        rejection(backup::restore(
            &root,
            &mut package,
            phrase.as_bytes(),
            &mut Uninterrupted,
        )),
        ChurStatus::Conflict
    );
    assert_eq!(root.registry_names().unwrap().len(), 1);

    assert!(
        root.vault(&source_store).exists(),
        "the restore removed the vault it was taken from"
    );
    let reopened = vault::unlock_with_password(&root, PASSWORD, NOW + 2_000).expect("unlock");
    assert_eq!(reopened.vault_id(), source_vault_id);
    assert_eq!(exported(&reopened, &object_id), bytes);
}

#[test]
fn the_slot_inventory_order_does_not_depend_on_enrolment_order() {
    for _ in 0..8 {
        let (_root, mut session) = new_vault();
        session.add_recovery_slot().expect("recovery");
        session
            .add_apple_keychain_slot(random::id().unwrap())
            .expect("keychain");
        let mut package = Cursor::new(Vec::new());
        let summary =
            backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
        assert_eq!(summary.slot_count, 2);
        session.lock().expect("lock");

        let destination = scratch_root();
        backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).expect("restore");
    }
}

#[test]
fn encrypted_backup_restores_content_only_cyrillic_search_and_its_source_identity() {
    use chur_catalog::{content_index, query::Scope, store};
    let (root, mut source) = new_vault();
    let (object_id, original_bytes) = import_one(&mut source, 4096, "scan.jpg", 0x7342);
    let stream_id = store::object(source.catalog_ref().unwrap(), &object_id)
        .unwrap()
        .primary_stream_id;
    let vault_id = source.vault_id();
    let text = "Конфиденциальная расшифровка OCR_BACKUP_CANARY_934817";
    content_index::put(
        source.catalog().unwrap(),
        &object_id,
        &stream_id,
        1,
        1,
        text,
    )
    .expect("encrypted content index");
    let query = ObjectQuery {
        scope: Scope::Search,
        terms: Some("конфиденциальная расшифровка".into()),
        ..ObjectQuery::timeline()
    };
    assert_eq!(
        page(source.catalog_ref().unwrap(), &query).unwrap().objects[0].object_id,
        object_id
    );
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut source, &mut package, NOW, &mut Uninterrupted).expect("backup");
    for canary in [text.as_bytes(), b"OCR_BACKUP_CANARY_934817".as_slice()] {
        assert!(
            !package
                .get_ref()
                .windows(canary.len())
                .any(|bytes| bytes == canary)
        );
    }
    source.lock().unwrap();
    let destination = scratch_root();
    backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).expect("restore");
    let opened = vault::unlock_with_password(&destination, PASSWORD, NOW + 2000).expect("unlock");
    assert_eq!(opened.vault_id(), vault_id);
    assert_eq!(
        store::object(opened.catalog_ref().unwrap(), &object_id)
            .unwrap()
            .primary_stream_id,
        stream_id
    );
    let restored_hits =
        page(opened.catalog_ref().unwrap(), &query).expect("restored content search");
    assert_eq!(restored_hits.objects.len(), 1);
    assert_eq!(restored_hits.objects[0].object_id, object_id);
    assert!(
        content_index::candidates(opened.catalog_ref().unwrap(), None, 100, false)
            .unwrap()
            .is_empty()
    );
    let indexed =
        content_index::candidates(opened.catalog_ref().unwrap(), None, 100, true).unwrap();
    assert_eq!(indexed.len(), 1);
    assert_eq!(indexed[0].object_id, object_id);
    assert_eq!(indexed[0].primary_stream_id, stream_id);
    assert_eq!(exported(&opened, &object_id), original_bytes);
    drop(opened);
    drop(source);
    std::fs::remove_dir_all(root.base()).unwrap();
    std::fs::remove_dir_all(destination.base()).unwrap();
}

fn assert_content_absent(session: &mut Session, object: &Id, term: &str) {
    session
        .catalog()
        .unwrap()
        .transaction(|tx| {
            let rows: i64 = tx
                .query_row(
                    "SELECT count(*) FROM content_index WHERE object_id = ?1",
                    [object.as_bytes().as_slice()],
                    |row| row.get(0),
                )
                .unwrap();
            assert_eq!(rows, 0);
            tx.execute_batch(
                "CREATE VIRTUAL TABLE temp.ocr_vocab USING fts5vocab(main, object_search, row)",
            )
            .unwrap();
            let terms: i64 = tx
                .query_row(
                    "SELECT count(*) FROM temp.ocr_vocab WHERE term = ?1",
                    [term],
                    |row| row.get(0),
                )
                .unwrap();
            assert_eq!(
                terms, 0,
                "deleted OCR must not remain in the FTS vocabulary"
            );
            tx.execute_batch("DROP TABLE temp.ocr_vocab").unwrap();
            Ok(())
        })
        .unwrap();
}

#[test]
fn permanently_deleted_ocr_stays_absent_after_restart_and_full_backup_restore() {
    use chur_catalog::{content_index, deletion, query::Scope, store};
    let (root, mut source) = new_vault();
    let (removed, _) = import_one(&mut source, 4096, "removed.jpg", 512);
    let (neighbor, original) = import_one(&mut source, 4096, "neighbor.jpg", 513);
    let stream = store::object(source.catalog_ref().unwrap(), &removed)
        .unwrap()
        .primary_stream_id;
    let neighbor_stream = store::object(source.catalog_ref().unwrap(), &neighbor)
        .unwrap()
        .primary_stream_id;
    content_index::put(
        source.catalog().unwrap(),
        &removed,
        &stream,
        1,
        1,
        "erasedocrsecretcanary",
    )
    .unwrap();
    content_index::put(
        source.catalog().unwrap(),
        &neighbor,
        &neighbor_stream,
        1,
        1,
        "healthyocrneighbor",
    )
    .unwrap();
    deletion::begin(source.catalog().unwrap(), &removed).unwrap();
    deletion::erase(source.catalog().unwrap(), &removed, NOW + 1).unwrap();
    assert_content_absent(&mut source, &removed, "erasedocrsecretcanary");
    let store_id = source.object_store_id();
    for pending in deletion::sweep(source.catalog_ref().unwrap()).unwrap() {
        for container in pending.containers {
            chur_media::store::unlink_container(source.root_dir(), &store_id, &container).unwrap();
        }
        deletion::finish(source.catalog().unwrap(), &pending.object_id).unwrap();
    }
    source.lock().unwrap();
    let mut source = vault::unlock_with_password(&root, PASSWORD, NOW + 2).unwrap();
    assert_content_absent(&mut source, &removed, "erasedocrsecretcanary");
    assert_eq!(
        rejection(content_index::put(
            source.catalog().unwrap(),
            &removed,
            &stream,
            1,
            1,
            "erasedocrsecretcanary"
        )),
        ChurStatus::NotFound
    );
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut source, &mut package, NOW + 3, &mut Uninterrupted).unwrap();
    let destination = scratch_root();
    backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).unwrap();
    let mut restored = vault::unlock_with_password(&destination, PASSWORD, NOW + 4).unwrap();
    assert_content_absent(&mut restored, &removed, "erasedocrsecretcanary");
    assert_eq!(
        rejection(content_index::put(
            restored.catalog().unwrap(),
            &removed,
            &stream,
            1,
            1,
            "erasedocrsecretcanary"
        )),
        ChurStatus::NotFound
    );
    let query = ObjectQuery {
        scope: Scope::Search,
        terms: Some("healthyocrneighbor".into()),
        ..ObjectQuery::timeline()
    };
    let hits = page(restored.catalog_ref().unwrap(), &query)
        .unwrap()
        .objects;
    assert_eq!(hits.len(), 1);
    assert_eq!(hits[0].object_id, neighbor);
    assert_eq!(exported(&restored, &neighbor), original);
    drop(restored);
    drop(source);
    std::fs::remove_dir_all(root.base()).unwrap();
    std::fs::remove_dir_all(destination.base()).unwrap();
}

#[test]
fn clearing_ocr_while_trashed_does_not_resurrect_text_on_restore_or_backup() {
    use chur_catalog::{content_index, query::Scope, store, trash};
    let (root, mut source) = new_vault();
    let (object, original) = import_one(&mut source, 4096, "retainedmetadata.jpg", 514);
    let stream = store::object(source.catalog_ref().unwrap(), &object)
        .unwrap()
        .primary_stream_id;
    content_index::put(
        source.catalog().unwrap(),
        &object,
        &stream,
        1,
        1,
        "clearedtrashcanary",
    )
    .unwrap();
    trash::set(source.catalog().unwrap(), &[object], false, NOW + 1).unwrap();
    content_index::clear(source.catalog().unwrap()).unwrap();
    assert_content_absent(&mut source, &object, "clearedtrashcanary");
    trash::set(source.catalog().unwrap(), &[object], true, NOW + 2).unwrap();
    assert_content_absent(&mut source, &object, "clearedtrashcanary");
    source.lock().unwrap();
    let mut source = vault::unlock_with_password(&root, PASSWORD, NOW + 3).unwrap();
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut source, &mut package, NOW + 4, &mut Uninterrupted).unwrap();
    let destination = scratch_root();
    backup::restore(&destination, &mut package, PASSWORD, &mut Uninterrupted).unwrap();
    let mut restored = vault::unlock_with_password(&destination, PASSWORD, NOW + 5).unwrap();
    assert_content_absent(&mut restored, &object, "clearedtrashcanary");
    let query = ObjectQuery {
        scope: Scope::Search,
        terms: Some("retainedmetadata".into()),
        ..ObjectQuery::timeline()
    };
    let hits = page(restored.catalog_ref().unwrap(), &query)
        .unwrap()
        .objects;
    assert_eq!(hits.len(), 1);
    assert_eq!(hits[0].object_id, object);
    assert_eq!(exported(&restored, &object), original);
    let candidates =
        content_index::candidates(restored.catalog_ref().unwrap(), None, 100, false).unwrap();
    assert_eq!(candidates.len(), 1);
    assert_eq!(candidates[0].object_id, object);
    drop(restored);
    drop(source);
    std::fs::remove_dir_all(root.base()).unwrap();
    std::fs::remove_dir_all(destination.base()).unwrap();
}

#[test]
fn a_backup_replaces_and_removes_a_stale_catalog_snapshot() {
    let (root, mut session) = new_vault();
    let snapshot = root
        .incoming(&session.object_store_id())
        .join(backup::SNAPSHOT_DIRECTORY);
    std::fs::create_dir_all(&snapshot).unwrap();
    std::fs::write(snapshot.join("catalog.db"), b"an abandoned catalog copy").unwrap();

    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    assert!(!snapshot.exists());

    std::fs::create_dir_all(&snapshot).unwrap();
    assert!(backup::clear_snapshot(&session).expect("clear"));
    assert!(!snapshot.exists());
    assert!(!backup::clear_snapshot(&session).expect("clear again"));
    session.lock().expect("lock");
}

fn logical_catalog(db: &chur_catalog::CatalogDb) -> Vec<u8> {
    let mut out = Vec::new();
    chur_catalog::catalog_export::export(
        db,
        |chunk, _| {
            out.extend_from_slice(chunk);
            Ok(())
        },
        &|| false,
    )
    .expect("export the catalog");
    out
}

fn reassemble(package: &[u8], records: &[Vec<u8>]) -> Vec<u8> {
    let mut out = package[..32].to_vec();
    out[24..32].copy_from_slice(&(records.len() as u64).to_be_bytes());
    for record in records {
        out.extend_from_slice(record);
    }
    out
}

fn positions_of(package: &[u8], record_type: u8) -> Vec<usize> {
    records(package)
        .iter()
        .enumerate()
        .filter(|(_, (kind, _))| *kind == record_type)
        .map(|(index, _)| index)
        .collect()
}

fn populated_vault() -> (VaultRoot, Session, Vec<(Id, Vec<u8>)>, Id) {
    use chur_catalog::{note_attachments as files, notes};
    let (root, mut session) = new_vault();
    let first = import_one(&mut session, 300_000, "first.jpg", 0x7171);
    let second = import_one(&mut session, 4_096, "second.jpg", 0x7272);
    let trashed = import_one(&mut session, 4_096, "trashed.jpg", 0x7373);
    let album = Id::new([0x0b; 16]).unwrap();
    chur_catalog::store::put_album(
        session.catalog().unwrap(),
        &chur_catalog::model::Album {
            album_id: album,
            name: "Holiday".into(),
            created_ms: NOW,
            revision: 1,
        },
    )
    .unwrap();
    chur_catalog::store::set_album_membership(
        session.catalog().unwrap(),
        &album,
        &first.0,
        true,
        NOW,
    )
    .unwrap();
    chur_catalog::store::set_favorite(session.catalog().unwrap(), &second.0, true, NOW).unwrap();
    let stream = chur_catalog::store::streams(session.catalog_ref().unwrap(), &first.0).unwrap()[0]
        .stream_id;
    chur_catalog::content_index::put(
        session.catalog().unwrap(),
        &first.0,
        &stream,
        1,
        1,
        "lighthouse harbour",
    )
    .unwrap();
    chur_catalog::trash::set(session.catalog().unwrap(), &[trashed.0], false, NOW).unwrap();
    let note = notes::save(
        session.catalog().unwrap(),
        None,
        0,
        "Portable",
        "rows, not pages",
        false,
        notes::NoteFormat::PlainText,
        NOW,
    )
    .unwrap();
    let data = plaintext(2_500_000, 0x7474);
    files::put(
        session.catalog().unwrap(),
        &note.id,
        note.revision,
        files::AttachmentData {
            attachment: files::Attachment {
                id: random::id().unwrap(),
                name: "scan.bin".into(),
                mime_type: "application/octet-stream".into(),
                size: data.len() as u64,
            },
            data,
        },
        NOW,
    )
    .unwrap();
    (root, session, vec![first, second, trashed], note.id)
}

#[test]
fn a_version_two_package_restores_every_catalog_row() {
    let (_root, mut session, objects, note) = populated_vault();
    let mut package = Cursor::new(Vec::new());
    let summary =
        backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    let source_rows = logical_catalog(session.catalog_ref().unwrap());
    session.lock().expect("lock");
    let package = package.into_inner();

    assert_eq!(&package[8..10], &[0x00, 0x02], "the package is version 2");
    let exports = positions_of(&package, 0x03);
    assert!(
        exports.len() >= 3,
        "the attachment spans several export records"
    );
    assert_eq!(exports, (2..2 + exports.len()).collect::<Vec<_>>());
    assert_eq!(summary.record_count, 3 + exports.len() as u64 + 3);

    let destination = scratch_root();
    backup::restore(
        &destination,
        &mut Cursor::new(package),
        PASSWORD,
        &mut Uninterrupted,
    )
    .expect("restore");
    let mut opened =
        vault::unlock_with_password(&destination, PASSWORD, NOW + 2_000).expect("unlock");
    assert_eq!(logical_catalog(opened.catalog_ref().unwrap()), source_rows);
    for (object_id, bytes) in &objects {
        assert_eq!(&exported(&opened, object_id), bytes);
    }
    let listed = page(opened.catalog_ref().unwrap(), &ObjectQuery::timeline()).expect("page");
    assert_eq!(listed.total_count, 2, "the trashed object stays in trash");
    let mut query = ObjectQuery::timeline();
    query.terms = Some("lighthouse".into());
    assert_eq!(
        page(opened.catalog_ref().unwrap(), &query)
            .unwrap()
            .total_count,
        1,
        "the content text is searchable after the index rebuild"
    );
    assert_eq!(
        chur_catalog::notes::get(opened.catalog_ref().unwrap(), &note)
            .unwrap()
            .attachment_count,
        1
    );
    opened.lock().expect("lock");
}

#[test]
fn a_version_two_package_preserves_video_resume_and_derived_streams() {
    let (_root, mut session) = new_vault();
    let cases = [
        (
            include_bytes!("../../../../tests/media/hevc-main10/sdr10-hvc1.mp4").as_slice(),
            192,
            96,
            1250,
            500,
            StreamKind::CompatibleVideo,
            include_bytes!("../../../../tests/media/video-compatibility/reference-sdr.mp4")
                .as_slice(),
            192,
            96,
            "video/mp4",
        ),
        (
            include_bytes!("../../../../tests/media/video-acceptance/main10-long-gop-vfr.mp4")
                .as_slice(),
            320,
            180,
            64_000,
            31_000,
            StreamKind::VideoStoryboard,
            include_bytes!("../../../../tests/media/video-timeline/reference-storyboard.jpg")
                .as_slice(),
            640,
            270,
            "image/jpeg",
        ),
    ];
    let mut objects = Vec::new();
    for (
        original,
        width,
        height,
        duration,
        position,
        kind,
        derived,
        derived_width,
        derived_height,
        _,
    ) in &cases
    {
        let object_id = import::import_bytes(
            &mut session,
            SourceCapability {
                requested_object_id: None,
                seekable: true,
                known_length: Some(original.len() as u64),
                content_type_hint: "video/mp4".into(),
                original_filename: Some("video.mp4".into()),
                capture_time_ms: None,
            },
            CanonicalMedia {
                media_class: MediaClass::Video,
                width: *width,
                height: *height,
                duration_ms: *duration,
            },
            "video/mp4",
            &Zeroizing::new(original.to_vec()),
            NOW,
        )
        .expect("import actual video");
        chur_media::derived::put(
            &mut session,
            &object_id,
            *kind,
            *derived_width,
            *derived_height,
            &Zeroizing::new(derived.to_vec()),
            NOW,
        )
        .expect("store actual derived stream");
        chur_catalog::playback::put(session.catalog().unwrap(), &object_id, *position, *duration)
            .expect("save resume position");
        objects.push(object_id);
    }
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    let source_rows = logical_catalog(session.catalog_ref().unwrap());
    session.lock().expect("lock source");
    let destination = scratch_root();
    backup::restore(
        &destination,
        &mut Cursor::new(package.into_inner()),
        PASSWORD,
        &mut Uninterrupted,
    )
    .expect("restore video catalog");
    let mut opened =
        vault::unlock_with_password(&destination, PASSWORD, NOW + 2000).expect("unlock");
    assert_eq!(logical_catalog(opened.catalog_ref().unwrap()), source_rows);
    for (object_id, (original, _, _, _, position, kind, derived, width, height, content_type)) in
        objects.iter().zip(&cases)
    {
        assert_eq!(
            chur_catalog::playback::get(opened.catalog_ref().unwrap(), object_id).unwrap(),
            *position
        );
        assert_eq!(exported(&opened, object_id), *original);
        let mut reader = chur_media::reader::open(&opened, object_id, *kind)
            .expect("open restored derived stream");
        let info = reader.content_info().unwrap();
        assert_eq!(info.content_type, *content_type);
        assert_eq!(
            info.media_kind,
            u16::from(match kind {
                StreamKind::VideoStoryboard => MediaClass::Image.value(),
                StreamKind::CompatibleVideo => MediaClass::Video.value(),
                _ => panic!("unexpected derived fixture"),
            })
        );
        assert_eq!(reader.dimensions(), (*width, *height));
        assert_eq!(
            reader
                .read_range(0, info.plaintext_size)
                .unwrap()
                .as_slice(),
            *derived
        );
    }
    opened.lock().expect("lock restored vault");
}

#[test]
fn a_moved_cut_or_foreign_catalog_export_record_installs_nothing() {
    let (_root, mut session, _, _) = populated_vault();
    let mut first = Cursor::new(Vec::new());
    backup::create(&mut session, &mut first, NOW, &mut Uninterrupted).expect("first");
    let mut second = Cursor::new(Vec::new());
    backup::create(&mut session, &mut second, NOW + 1, &mut Uninterrupted).expect("second");
    session.lock().expect("lock");
    let package = first.into_inner();
    let other = second.into_inner();
    let parts: Vec<Vec<u8>> = records(&package)
        .into_iter()
        .map(|(_, bytes)| bytes)
        .collect();
    let exports = positions_of(&package, 0x03);

    let mut reordered = parts.clone();
    reordered.swap(exports[0], exports[1]);

    let mut truncated = parts.clone();
    truncated.remove(*exports.last().unwrap());

    let mut spliced = parts.clone();
    spliced[exports[1]] = records(&other)[exports[1]].1.clone();

    let mut altered = parts.clone();
    let descriptor = &mut altered[1];
    let last = descriptor.len() - 1;
    descriptor[last] ^= 0x01;

    for (case, damaged, expected) in [
        (
            "reordered",
            reassemble(&package, &reordered),
            ChurStatus::VaultCorrupt,
        ),
        (
            "truncated",
            reassemble(&package, &truncated),
            ChurStatus::VaultCorrupt,
        ),
        (
            "spliced",
            reassemble(&package, &spliced),
            ChurStatus::VaultCorrupt,
        ),
        (
            "altered descriptor",
            reassemble(&package, &altered),
            ChurStatus::AuthenticationFailed,
        ),
    ] {
        let destination = scratch_root();
        assert_eq!(
            rejection(backup::restore(
                &destination,
                &mut Cursor::new(damaged),
                PASSWORD,
                &mut Uninterrupted,
            )),
            expected,
            "{case}"
        );
        assert!(destination.registry_names().unwrap().is_empty(), "{case}");
        assert_eq!(
            std::fs::read_dir(destination.vaults())
                .map(|entries| entries.count())
                .unwrap_or(0),
            0,
            "{case}: no partial vault directory survives"
        );
    }

    backup::restore(
        &scratch_root(),
        &mut Cursor::new(package),
        PASSWORD,
        &mut Uninterrupted,
    )
    .expect("restore the undamaged package");
}

const LEGACY_OBJECT: &str = "06476c2ab576645cad147b2b45a839d7";

#[test]
fn a_version_one_package_still_restores_and_moves_on_to_version_two() {
    let fixture = std::fs::read(concat!(
        env!("CARGO_MANIFEST_DIR"),
        "/tests/fixtures/backup-v1-raw-catalog.churbak"
    ))
    .expect("the version 1 fixture");
    assert_eq!(&fixture[8..10], &[0x00, 0x01], "the fixture is version 1");
    let legacy = Id::new(
        (0..16)
            .map(|i| u8::from_str_radix(&LEGACY_OBJECT[2 * i..2 * i + 2], 16).unwrap())
            .collect::<Vec<u8>>()
            .try_into()
            .unwrap(),
    )
    .expect("fixture object");

    let first = scratch_root();
    backup::restore(
        &first,
        &mut Cursor::new(fixture),
        PASSWORD,
        &mut Uninterrupted,
    )
    .expect("restore the version 1 package");
    let mut session = vault::unlock_with_password(&first, PASSWORD, NOW + 1_000).expect("unlock");
    let legacy_bytes = plaintext(4_096, 0x5151).to_vec();
    assert_eq!(exported(&session, &legacy), legacy_bytes);
    assert_eq!(
        chur_catalog::store::streams(session.catalog_ref().unwrap(), &legacy).unwrap()[0]
            .container_version,
        1
    );
    let album = Id::new([0x0a; 16]).unwrap();
    assert_eq!(
        chur_catalog::store::album_name(session.catalog_ref().unwrap(), &album).unwrap(),
        Some(String::from("Legacy album"))
    );

    let (fresh, fresh_bytes) = import_one(&mut session, 70_000, "fresh.jpg", 0x5252);
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW + 2_000, &mut Uninterrupted).expect("create");
    let source_rows = logical_catalog(session.catalog_ref().unwrap());
    session.lock().expect("lock");
    assert_eq!(&package.get_ref()[8..10], &[0x00, 0x02]);

    let second = scratch_root();
    backup::restore(&second, &mut package, PASSWORD, &mut Uninterrupted).expect("restore v2");
    let opened = vault::unlock_with_password(&second, PASSWORD, NOW + 3_000).expect("unlock");
    assert_eq!(logical_catalog(opened.catalog_ref().unwrap()), source_rows);
    assert_eq!(exported(&opened, &legacy), legacy_bytes);
    assert_eq!(exported(&opened, &fresh), fresh_bytes);
    let versions: Vec<u16> = [legacy, fresh]
        .iter()
        .map(|id| {
            chur_catalog::store::streams(opened.catalog_ref().unwrap(), id).unwrap()[0]
                .container_version
        })
        .collect();
    assert_eq!(versions, vec![1, 2]);
    assert_eq!(
        chur_catalog::store::album_name(opened.catalog_ref().unwrap(), &album).unwrap(),
        Some(String::from("Legacy album"))
    );
}

struct ChangesAfterFirstRead {
    data: Vec<u8>,
    position: u64,
    target: usize,
    seen: bool,
}

impl std::io::Read for ChangesAfterFirstRead {
    fn read(&mut self, buffer: &mut [u8]) -> std::io::Result<usize> {
        let start = usize::try_from(self.position).unwrap().min(self.data.len());
        let count = buffer.len().min(self.data.len() - start);
        buffer[..count].copy_from_slice(&self.data[start..start + count]);
        if (start..start + count).contains(&self.target) {
            if self.seen {
                buffer[self.target - start] ^= 0x01;
            }
            self.seen = true;
        }
        self.position += count as u64;
        Ok(count)
    }
}

impl std::io::Seek for ChangesAfterFirstRead {
    fn seek(&mut self, to: std::io::SeekFrom) -> std::io::Result<u64> {
        let mut cursor = Cursor::new(&self.data);
        cursor.set_position(self.position);
        self.position = cursor.seek(to)?;
        Ok(self.position)
    }
}

#[test]
fn a_container_changed_after_its_check_installs_nothing() {
    let (_root, mut session) = new_vault();
    import_one(&mut session, 300_000, "a.jpg", 0x7575);
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    session.lock().expect("lock");
    let data = package.into_inner();
    let target = container_byte(&data);

    let destination = scratch_root();
    let mut source = ChangesAfterFirstRead {
        data,
        position: 0,
        target,
        seen: false,
    };
    assert_eq!(
        rejection(backup::restore(
            &destination,
            &mut source,
            PASSWORD,
            &mut Uninterrupted
        )),
        ChurStatus::VaultCorrupt
    );
    assert!(source.seen, "the changed byte was read");
    assert!(destination.registry_names().unwrap().is_empty());
}

#[test]
fn a_restore_under_a_password_an_installed_identity_opens_is_refused() {
    let (_other, mut session) = new_vault();
    let mut package = Cursor::new(Vec::new());
    backup::create(&mut session, &mut package, NOW, &mut Uninterrupted).expect("create");
    session.lock().expect("lock");

    let (root, mut installed) = new_vault();
    let installed_id = installed.vault_id();
    installed.lock().expect("lock");

    assert_eq!(
        rejection(backup::restore(
            &root,
            &mut package,
            PASSWORD,
            &mut Uninterrupted,
        )),
        ChurStatus::Conflict
    );
    assert_eq!(root.registry_names().unwrap().len(), 1);
    let reopened = vault::unlock_with_password(&root, PASSWORD, NOW + 1).expect("unlock");
    assert_eq!(reopened.vault_id(), installed_id);
}
