#![allow(clippy::expect_used)]
#![expect(unsafe_code, reason = "the test drives the C ABI pointer contract")]

use chur_catalog::sync_receive;
use chur_ffi::api::{chur_runtime_close, chur_runtime_open, chur_session_close, chur_vault_unlock};
use chur_ffi::product::{chur_object_delete, chur_trash_restore_all};
use chur_ffi::records::{ChurObjectRefV1, ChurRuntimeConfigV1, ChurUnlockRequestV1};
use chur_ffi::sync::{
    ChurSyncReportV1, chur_sync_fork_acknowledge, chur_sync_fork_state, chur_sync_process,
    chur_sync_stage,
};
use chur_sync_protocol::KeyDomain;
use chur_sync_protocol::identity::DeviceIdentity;
use chur_sync_protocol::membership::EnrollmentRecord;
use chur_sync_protocol::operation::Operation;
use chur_sync_protocol::payload::{OperationPayload, PayloadBody};

const PASSWORD: &[u8] = b"correct horse battery staple";

#[test]
fn locked_stage_is_validated_and_removed_after_unlock() {
    let path = std::env::temp_dir().join(format!(
        "chur-ffi-sync-{}",
        chur_crypto::random::id().expect("random id").to_hex()
    ));
    let root = chur_catalog::paths::VaultRoot::new(&path);
    let mut session = chur_catalog::vault::create(&root, PASSWORD, 1)
        .expect("create")
        .activate()
        .expect("activate");
    let identity = DeviceIdentity::generate().expect("identity");
    let vault_id = session.vault_id();
    let device_id = chur_crypto::random::id().expect("device id");
    let enrollment = EnrollmentRecord::initial(
        vault_id,
        device_id,
        identity.signing_public_key(),
        identity.hpke_public_key(),
    )
    .expect("enrollment")
    .sign(identity.signing_key());
    let root_secret = chur_crypto::Key::new(*session.root_secret().expect("root").expose());
    let (_, _, operation) = sync_receive::provision_initial_membership(
        session.catalog().expect("catalog"),
        &root_secret,
        identity.signing_key(),
        &enrollment,
    )
    .expect("provision sync");
    drop(session);

    let path_bytes = path.to_str().expect("UTF-8 path").as_bytes();
    let config = ChurRuntimeConfigV1 {
        root_path: path_bytes.as_ptr(),
        root_path_length: path_bytes.len() as u32,
    };
    let mut runtime = 0;
    assert_eq!(unsafe { chur_runtime_open(&config, &mut runtime) }, 0);
    let bytes = operation.encode();
    assert_eq!(
        unsafe {
            chur_sync_stage(
                runtime,
                vault_id.as_bytes().as_ptr(),
                1,
                2,
                bytes.as_ptr(),
                bytes.len() as u32,
            )
        },
        0
    );
    let mut page = Vec::new();
    page.extend_from_slice(&(bytes.len() as u32).to_be_bytes());
    page.extend_from_slice(&bytes);
    page.extend_from_slice(&3u32.to_be_bytes());
    page.extend_from_slice(&[1, 2, 3]);
    let mut malformed = page.clone();
    malformed.pop();
    assert_eq!(
        unsafe {
            chur_sync_stage(
                runtime,
                vault_id.as_bytes().as_ptr(),
                3,
                2,
                malformed.as_ptr(),
                malformed.len() as u32,
            )
        },
        chur_core::ChurStatus::InvalidInput as i32
    );
    for _ in 0..2 {
        assert_eq!(
            unsafe {
                chur_sync_stage(
                    runtime,
                    vault_id.as_bytes().as_ptr(),
                    3,
                    2,
                    page.as_ptr(),
                    page.len() as u32,
                )
            },
            0
        );
    }
    let unlock = ChurUnlockRequestV1 {
        factor: 1,
        reserved: [0; 3],
        secret: PASSWORD.as_ptr(),
        secret_length: PASSWORD.len() as u32,
    };
    let mut session = 0;
    assert_eq!(
        unsafe { chur_vault_unlock(runtime, &unlock, &mut session) },
        0
    );
    let mut report = ChurSyncReportV1 {
        applied: 0,
        duplicates: 0,
        pending: 0,
        rejected: 0,
        first_rejection: 0,
        reserved: [9; 4],
    };

    assert_eq!(unsafe { chur_sync_process(session, 2, &mut report) }, 0);
    assert_eq!(report.duplicates, 1);
    assert_eq!(report.rejected, 1);
    assert_eq!(report.pending, 0);
    assert_eq!(report.reserved, [0; 4]);
    assert_eq!(unsafe { chur_session_close(session) }, 0);
    assert_eq!(unsafe { chur_runtime_close(runtime) }, 0);
    std::fs::remove_dir_all(path).expect("cleanup");
}

#[test]
fn a_fork_state_survives_a_restart_and_acknowledging_it_keeps_the_chain_frozen() {
    let path = std::env::temp_dir().join(format!(
        "chur-ffi-sync-fork-{}",
        chur_crypto::random::id().expect("random id").to_hex()
    ));
    let root = chur_catalog::paths::VaultRoot::new(&path);
    let mut session = chur_catalog::vault::create(&root, PASSWORD, 1)
        .expect("create")
        .activate()
        .expect("activate");
    let identity = DeviceIdentity::generate().expect("identity");
    let vault_id = session.vault_id();
    let device_id = chur_crypto::random::id().expect("device id");
    let enrollment = EnrollmentRecord::initial(
        vault_id,
        device_id,
        identity.signing_public_key(),
        identity.hpke_public_key(),
    )
    .expect("enrollment")
    .sign(identity.signing_key());
    let root_secret = chur_crypto::Key::new(*session.root_secret().expect("root").expose());
    let catalog = session.catalog().expect("catalog");
    let (_, _, accepted) = sync_receive::provision_initial_membership(
        catalog,
        &root_secret,
        identity.signing_key(),
        &enrollment,
    )
    .expect("provision sync");
    let collection_id = chur_crypto::random::id().expect("collection id");
    let collection_key = chur_crypto::Key::new([31; 32]);
    let envelope = chur_format::envelope::CollectionKeyEnvelope::seal(
        &root_secret,
        vault_id,
        collection_id,
        1,
        1,
        chur_crypto::Nonce::new([32; 24]),
        &collection_key,
    )
    .expect("envelope");
    chur_catalog::store::put_collection_with_envelope(
        catalog,
        &chur_catalog::model::Collection {
            collection_id,
            current_epoch: 1,
            policy_type: chur_catalog::model::COLLECTION_POLICY_VAULT_DEFAULT,
            created_revision: 1,
            status: chur_catalog::model::COLLECTION_STATUS_ACTIVE,
        },
        1,
        &envelope.encode(),
    )
    .expect("collection");
    let domain = KeyDomain::collection(&collection_key, &collection_id, 1).expect("domain");
    let payload = OperationPayload::new(
        collection_id,
        1,
        PayloadBody::CreateAlbum {
            album_id: chur_crypto::random::id().expect("album id"),
            name: "fork".to_owned(),
        },
    )
    .expect("payload")
    .encode();
    let fork = Operation::seal(
        chur_crypto::random::id().expect("operation id"),
        vault_id,
        device_id,
        1,
        [0; 32],
        Vec::new(),
        *domain.selector(),
        domain.operation_key(),
        chur_crypto::Nonce::new([21; 24]),
        &payload,
    )
    .expect("fork")
    .sign(identity.signing_key());
    drop(session);

    let path_bytes = path.to_str().expect("UTF-8 path").as_bytes();
    let config = ChurRuntimeConfigV1 {
        root_path: path_bytes.as_ptr(),
        root_path_length: path_bytes.len() as u32,
    };
    let unlock = ChurUnlockRequestV1 {
        factor: 1,
        reserved: [0; 3],
        secret: PASSWORD.as_ptr(),
        secret_length: PASSWORD.len() as u32,
    };
    let open = || {
        let mut runtime = 0;
        assert_eq!(unsafe { chur_runtime_open(&config, &mut runtime) }, 0);
        let mut session = 0;
        assert_eq!(
            unsafe { chur_vault_unlock(runtime, &unlock, &mut session) },
            0
        );
        (runtime, session)
    };
    let close = |(runtime, session): (u64, u64)| {
        assert_eq!(unsafe { chur_session_close(session) }, 0);
        assert_eq!(unsafe { chur_runtime_close(runtime) }, 0);
    };
    let pass = |runtime: u64, session: u64, record: &[u8]| {
        let staged = unsafe {
            chur_sync_stage(
                runtime,
                vault_id.as_bytes().as_ptr(),
                1,
                2,
                record.as_ptr(),
                record.len() as u32,
            )
        };
        assert_eq!(staged, 0);
        let mut report = ChurSyncReportV1 {
            applied: 0,
            duplicates: 0,
            pending: 0,
            rejected: 0,
            first_rejection: 0,
            reserved: [0; 4],
        };
        assert_eq!(unsafe { chur_sync_process(session, 2, &mut report) }, 0);
        report.first_rejection
    };
    let state = |session: u64| {
        let (mut detected, mut acknowledged) = (9, 9);
        assert_eq!(
            unsafe { chur_sync_fork_state(session, &mut detected, &mut acknowledged) },
            0
        );
        (detected, acknowledged)
    };
    let fork_status = chur_core::ChurStatus::SyncChainFork.as_i32();

    let (runtime, session) = open();
    assert_eq!(state(session), (0, 0));
    assert_eq!(pass(runtime, session, &fork.encode()), fork_status);
    assert_eq!(state(session), (1, 0));
    close((runtime, session));

    let (runtime, session) = open();
    assert_eq!(state(session), (1, 0));
    assert_eq!(chur_sync_fork_acknowledge(session), 0);
    assert_eq!(state(session), (0, 1));
    assert_eq!(pass(runtime, session, &accepted.encode()), fork_status);
    assert_eq!(state(session), (0, 1));
    close((runtime, session));
    std::fs::remove_dir_all(path).expect("cleanup");
}

#[test]
fn a_deletion_that_cannot_be_signed_does_not_block_unlock_or_other_deletions() {
    use chur_catalog::vault::{self, Session};
    use chur_catalog::{deletion, own_sync, paths::VaultRoot, sharing_publication, store, trash};
    use chur_core::{ChurStatus, Id};
    use chur_format::constants::ObjectState;
    use chur_media::{backup, import, progress::Uninterrupted};

    const LONG_AGO: u64 = 1_700_000_000_000;

    fn directory() -> std::path::PathBuf {
        let path = std::env::temp_dir().join(format!(
            "chur-ffi-unsigned-deletion-{}",
            chur_crypto::random::id().expect("random id").to_hex()
        ));
        std::fs::create_dir_all(&path).expect("directory");
        path
    }
    fn original(session: &mut Session, bytes: &[u8]) -> Id {
        import::import_bytes(
            session,
            import::SourceCapability {
                requested_object_id: None,
                seekable: true,
                known_length: Some(bytes.len() as u64),
                content_type_hint: "application/octet-stream".into(),
                original_filename: Some("private.bin".into()),
                capture_time_ms: None,
            },
            import::CanonicalMedia::opaque(),
            "application/octet-stream",
            &zeroize::Zeroizing::new(bytes.to_vec()),
            LONG_AGO,
        )
        .expect("import")
    }

    let source_path = directory();
    let mut source = vault::create(&VaultRoot::new(&source_path), PASSWORD, LONG_AGO)
        .expect("create")
        .activate()
        .expect("activate");
    let secret = source.root_secret().expect("root").duplicate();
    let vault_id = source.vault_id();
    sync_receive::provision_local_identity(source.catalog().expect("catalog"), &secret, vault_id)
        .expect("identity");
    let [stuck, expired, requested, recent] =
        [b"stuck", b"expir", b"asked", b"fresh"].map(|bytes| original(&mut source, bytes));
    let collection = store::object(source.catalog_ref().expect("catalog"), &stuck)
        .expect("object")
        .collection_id;
    for object in [stuck, expired, requested, recent] {
        let candidate = sharing_publication::candidate(
            source.catalog_ref().expect("catalog"),
            &collection,
            &object,
        )
        .expect("candidate");
        own_sync::publish(
            source.catalog().expect("catalog"),
            &secret,
            vault_id,
            collection,
            &[candidate],
        )
        .expect("publish");
    }
    let mut package = std::io::Cursor::new(Vec::new());
    backup::create(&mut source, &mut package, LONG_AGO, &mut Uninterrupted).expect("backup");
    drop(source);

    let path = directory();
    let root = VaultRoot::new(&path);
    backup::restore(&root, &mut package, PASSWORD, &mut Uninterrupted).expect("restore");
    let mut restored = vault::unlock_with_password(&root, PASSWORD, LONG_AGO).expect("unlock");
    let unpublished = original(&mut restored, b"local");
    let catalog = restored.catalog().expect("catalog");
    trash::set(catalog, &[expired, unpublished], false, LONG_AGO).expect("trash");
    let now = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .expect("clock")
        .as_millis() as u64;
    trash::set(catalog, &[recent], false, now).expect("trash");
    deletion::begin(catalog, &stuck).expect("begin");
    drop(restored);

    let path_bytes = path.to_str().expect("UTF-8 path").as_bytes();
    let config = ChurRuntimeConfigV1 {
        root_path: path_bytes.as_ptr(),
        root_path_length: path_bytes.len() as u32,
    };
    let unlock = ChurUnlockRequestV1 {
        factor: 1,
        reserved: [0; 3],
        secret: PASSWORD.as_ptr(),
        secret_length: PASSWORD.len() as u32,
    };
    for _ in 0..2 {
        let (mut runtime, mut session) = (0, 0);
        assert_eq!(unsafe { chur_runtime_open(&config, &mut runtime) }, 0);
        assert_eq!(
            unsafe { chur_vault_unlock(runtime, &unlock, &mut session) },
            0
        );
        let object = ChurObjectRefV1 {
            object_id: *requested.as_bytes(),
        };
        assert_eq!(
            ChurStatus::from_i32(unsafe { chur_object_delete(session, &object) }),
            ChurStatus::RecoveryRequired
        );
        assert_eq!(chur_trash_restore_all(session), 0);
        assert_eq!(unsafe { chur_session_close(session) }, 0);
        assert_eq!(unsafe { chur_runtime_close(runtime) }, 0);
    }

    let restored = vault::unlock_with_password(&root, PASSWORD, LONG_AGO).expect("unlock");
    let state = |object: &Id| {
        store::object(restored.catalog_ref().expect("catalog"), object).map(|found| found.state)
    };
    assert_eq!(state(&stuck).expect("stuck"), ObjectState::Deleting);
    assert_eq!(state(&expired).expect("expired"), ObjectState::Trashed);
    assert_eq!(state(&requested).expect("requested"), ObjectState::Active);
    assert_eq!(state(&recent).expect("recent"), ObjectState::Active);
    assert_eq!(
        state(&unpublished).expect_err("erased").status(),
        ChurStatus::NotFound
    );
    drop(restored);
    std::fs::remove_dir_all(source_path).expect("cleanup");
    std::fs::remove_dir_all(path).expect("cleanup");
}
