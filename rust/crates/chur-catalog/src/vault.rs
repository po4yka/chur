use chur_core::limits::{GCM_NONCE_LEN, WRAPPED_KEY_LEN};
use chur_core::{ChurStatus, Error, Id, Result, bail, ensure};
use chur_crypto::{
    Key, Nonce, commit,
    password::{self, Argon2Params},
    random, recovery,
};
use chur_format::constants::{
    CATALOG_FORMAT_VERSION_V1, CATALOG_FORMAT_VERSION_V2, CATALOG_FORMAT_VERSION_V3,
    CATALOG_FORMAT_VERSION_V4, CATALOG_FORMAT_VERSION_V5, CATALOG_FORMAT_VERSION_V6,
    CATALOG_FORMAT_VERSION_V7, CATALOG_FORMAT_VERSION_V8, CATALOG_FORMAT_VERSION_V9,
    CATALOG_FORMAT_VERSION_V10, CATALOG_FORMAT_VERSION_V11, CATALOG_FORMAT_VERSION_V12,
    CATALOG_FORMAT_VERSION_V13, CATALOG_FORMAT_VERSION_V14, CATALOG_FORMAT_VERSION_V15,
    CATALOG_FORMAT_VERSION_V16, CATALOG_FORMAT_VERSION_V17, CATALOG_FORMAT_VERSION_V18,
    CATALOG_FORMAT_VERSION_V19, DESCRIPTOR_VERSION_V1, SlotType, VaultState,
};
use chur_format::descriptor::{
    CatalogDescriptor, KeySlotDescriptor, MigrationDescriptor, ObjectStoreDescriptor,
    VaultDescriptor,
};
use chur_format::slot::{
    AndroidKeystoreSlotBody, AppleKeychainSlotBody, PasswordSlotBody, RecoverySlotBody, SlotBinding,
};

use crate::db::{CatalogDb, CatalogKey, CatalogLocation};
use crate::paths::{DirectoryClaim, RegistryName, VaultRoot};
use crate::schema;

const SALT_LEN: usize = 16;

const KEYSTORE_ALIAS_LEN: usize = 32;

const PASSWORD_DERIVATIONS: usize = 2;

pub struct VaultCreation {
    root_dir: VaultRoot,
    root_secret: Key,
    descriptor: VaultDescriptor,
    entry_name: RegistryName,
    catalog: CatalogDb,
    claim: DirectoryClaim,
    registry_claim: DirectoryClaim,
}

struct DescriptorLock(std::fs::File);

impl DescriptorLock {
    fn acquire(path: &std::path::Path) -> Result<Self> {
        let file = std::fs::OpenOptions::new()
            .read(true)
            .write(true)
            .open(path)
            .map_err(|_| chur_core::err!(IoFailure, "the descriptor file could not be opened"))?;
        Self::lock_opened(file, path)
    }

    fn lock_opened(file: std::fs::File, path: &std::path::Path) -> Result<Self> {
        #[cfg(not(unix))]
        {
            let _ = (file, path);
            Err(chur_core::err!(
                IoFailure,
                "descriptor file identity cannot be verified on this platform"
            ))
        }
        #[cfg(unix)]
        {
            use std::os::unix::fs::MetadataExt as _;
            file.try_lock().map_err(|error| match error {
                std::fs::TryLockError::WouldBlock => {
                    chur_core::err!(Conflict, "the vault is open in another process")
                }
                std::fs::TryLockError::Error(_) => {
                    chur_core::err!(IoFailure, "the descriptor file could not be locked")
                }
            })?;
            let held = file.metadata().map_err(|_| {
                chur_core::err!(IoFailure, "the locked descriptor could not be inspected")
            })?;
            let current = std::fs::metadata(path).map_err(|_| {
                chur_core::err!(Conflict, "the descriptor changed while it was opened")
            })?;
            ensure!(
                held.dev() == current.dev() && held.ino() == current.ino(),
                Conflict,
                "the opened descriptor was replaced before it was locked"
            );
            Ok(Self(file))
        }
    }

    fn acquire_snapshot(path: &std::path::Path, expected: &[u8]) -> Result<Self> {
        use std::io::Read as _;
        let lock = Self::acquire(path)?;
        let length = lock
            .0
            .metadata()
            .map_err(|_| {
                chur_core::err!(IoFailure, "the locked descriptor could not be inspected")
            })?
            .len();
        ensure!(
            length == expected.len() as u64,
            Conflict,
            "the descriptor changed before it was locked"
        );
        let mut bytes = vec![0; expected.len()];
        (&lock.0)
            .read_exact(&mut bytes)
            .map_err(|_| chur_core::err!(IoFailure, "the locked descriptor could not be read"))?;
        ensure!(
            bytes == expected,
            Conflict,
            "the descriptor changed before it was locked"
        );
        Ok(lock)
    }
}

pub struct Session {
    root_dir: VaultRoot,
    root_secret: Option<Key>,
    descriptor: VaultDescriptor,
    entry_name: RegistryName,
    catalog: Option<CatalogDb>,
    pending_keystore: Option<PendingKeystore>,
    pending_recovery: Option<KeySlotDescriptor>,
    descriptor_lock: Option<DescriptorLock>,
}

struct PendingKeystore {
    slot_id: Id,
    generation: u64,
    alias: Vec<u8>,
}

pub struct KeystoreEnrollment {
    pub alias: Vec<u8>,
    pub aad: Vec<u8>,
    pub root_secret: Key,
}

pub struct KeystoreUnlockMaterial {
    pub alias: Vec<u8>,
    pub aad: Vec<u8>,
    pub gcm_nonce: [u8; GCM_NONCE_LEN],
    pub wrapped_root_secret: [u8; WRAPPED_KEY_LEN],
}

pub fn create(root_dir: &VaultRoot, password: &[u8], now_ms: u64) -> Result<VaultCreation> {
    create_with_params(root_dir, password, Argon2Params::v1_default(), now_ms)
}

pub fn create_with_params(
    root_dir: &VaultRoot,
    password: &[u8],
    params: Argon2Params,
    now_ms: u64,
) -> Result<VaultCreation> {
    password::check_memory_available(params)?;
    let canonical = password::canonical_bytes(password)?;
    check_new_password(&canonical)?;

    let registry_claim = claim_registry(root_dir)?;
    let existing = root_dir.registry_names()?;
    ensure!(
        existing.len() < crate::paths::REGISTRY_MAX,
        ResourceLimitExceeded,
        "the registry already holds the two identities §11 admits"
    );

    for name in &existing {
        let bytes = read_entry(root_dir, name)?;
        ensure_distinct_password(&VaultDescriptor::parse(&bytes)?, &canonical)?;
    }

    let vault_id = random::id()?;
    let root_secret: Key = random::secret::<32>()?;
    let object_store_id = random::id()?;
    let catalog_path_id = random::id()?;
    let claim = root_dir.prepare(&object_store_id)?;

    let catalog_key = CatalogKey::derive(&root_secret, &vault_id)?;
    let catalog_path = root_dir.catalog(&object_store_id, &catalog_path_id);
    let mut catalog = CatalogDb::open(&CatalogLocation::File(&catalog_path), &catalog_key)?;
    schema::open_at_current_version(&mut catalog, now_ms)?;
    let catalog_generation = schema::generation(&catalog)?;
    let header_commitment = catalog_header_commitment(&catalog_path)?;

    let slot = seal_password_slot(&vault_id, &canonical, params, &root_secret, 1)?;

    let mut descriptor = VaultDescriptor {
        vault_id,
        descriptor_generation: 0,
        state: VaultState::Initializing,
        catalog: CatalogDescriptor {
            catalog_format_version: CATALOG_FORMAT_VERSION_V19,
            opaque_catalog_path_id: catalog_path_id,
            catalog_generation,
            catalog_header_commitment: header_commitment,
        },
        object_store: ObjectStoreDescriptor::current(object_store_id),
        key_slots: vec![slot],
        migration: None,
    };
    let entry_name = RegistryName::random()?;
    write_temporary(root_dir, &entry_name, &descriptor, &root_secret)?;

    let written = std::fs::read(root_dir.registry_temporary(&entry_name))
        .map_err(|_| chur_core::err!(IoFailure, "the descriptor could not be read back"))?;
    let parsed = VaultDescriptor::authenticate(&written, Some(&root_secret))?;
    let verified = open_password_slot(&parsed, &canonical)?;
    ensure!(
        verified.expose() == root_secret.expose(),
        VaultIncomplete,
        "the written password slot did not return the committed root"
    );

    descriptor.descriptor_generation = 1;
    Ok(VaultCreation {
        root_dir: root_dir.clone(),
        root_secret,
        descriptor,
        entry_name,
        catalog,
        claim,
        registry_claim,
    })
}

impl VaultCreation {
    #[must_use]
    pub fn vault_id(&self) -> Id {
        self.descriptor.vault_id
    }

    pub fn add_recovery_slot(&mut self) -> Result<Key> {
        let secret: Key = random::secret::<32>()?;
        let slot = seal_recovery_slot(&self.descriptor.vault_id, &secret, &self.root_secret, 1)?;
        self.descriptor.key_slots.push(slot);
        Ok(secret)
    }

    pub fn activate(mut self) -> Result<Session> {
        self.descriptor.state = VaultState::Active;
        let bytes = self.descriptor.encode(&self.root_secret)?;
        let temporary = self.root_dir.registry_temporary(&self.entry_name);
        let installed = self.root_dir.registry_entry(&self.entry_name);
        write_durably(&temporary, &bytes)?;
        let descriptor_lock = DescriptorLock::acquire(&temporary)?;
        self.root_dir
            .finish_preparation(&self.descriptor.object_store.opaque_root_path_id)?;
        std::fs::rename(&temporary, &installed)
            .map_err(|_| chur_core::err!(IoFailure, "the descriptor could not be installed"))?;
        sync_directory(&self.root_dir.registry())?;
        drop(self.claim);
        drop(self.registry_claim);
        Ok(Session {
            root_dir: self.root_dir,
            root_secret: Some(self.root_secret),
            descriptor: self.descriptor,
            entry_name: self.entry_name,
            catalog: Some(self.catalog),
            pending_keystore: None,
            pending_recovery: None,
            descriptor_lock: Some(descriptor_lock),
        })
    }

    pub fn abandon(self) -> Result<()> {
        let store = self.descriptor.object_store.opaque_root_path_id;
        let temporary = self.root_dir.registry_temporary(&self.entry_name);
        let directory = self.root_dir.vault(&store);
        drop(self.catalog);
        let _ = std::fs::remove_file(temporary);
        std::fs::remove_dir_all(&directory)
            .map_err(|_| chur_core::err!(IoFailure, "the abandoned vault could not be removed"))?;
        Ok(())
    }
}

pub fn sweep_orphaned_directories(root_dir: &VaultRoot) {
    let Some(named) = named_directories(root_dir) else {
        return;
    };
    let Ok(listing) = std::fs::read_dir(root_dir.vaults()) else {
        return;
    };
    for entry in listing.flatten() {
        let path = entry.path();
        if named.contains(&path) || !entry.file_type().is_ok_and(|kind| kind.is_dir()) {
            continue;
        }
        let Ok(_claim) = DirectoryClaim::take(&path) else {
            continue;
        };
        if !path
            .join(".preparing")
            .symlink_metadata()
            .is_ok_and(|m| m.is_file() && m.len() == 0)
        {
            continue;
        }
        match named_directories(root_dir) {
            None => return,
            Some(named) if named.contains(&path) => continue,
            Some(_) => {}
        }
        let removing = path.with_extension("removing");
        if std::fs::rename(&path, &removing).is_ok() {
            let _ = std::fs::remove_dir_all(&removing);
        }
    }
}

fn named_directories(root_dir: &VaultRoot) -> Option<Vec<std::path::PathBuf>> {
    let names = root_dir.registry_names().ok()?;
    names
        .iter()
        .map(|name| {
            let bytes = read_entry(root_dir, name).ok()?;
            let descriptor = VaultDescriptor::parse(&bytes).ok()?;
            Some(root_dir.vault(&descriptor.object_store.opaque_root_path_id))
        })
        .collect()
}

pub fn unlock_with_password(root_dir: &VaultRoot, password: &[u8], now_ms: u64) -> Result<Session> {
    let canonical = password::canonical_bytes(password)?;
    let candidates = password_candidates(root_dir)?;

    let profile = candidates
        .first()
        .map_or_else(Argon2Params::v1_default, |candidate| candidate.params);
    password::check_memory_available(profile)?;

    let mut locks: Vec<Option<DescriptorLock>> = Vec::with_capacity(candidates.len());
    let mut conflict = false;
    for candidate in &candidates {
        match DescriptorLock::acquire_snapshot(
            &root_dir.registry_entry(&candidate.entry_name),
            &candidate.bytes,
        ) {
            Ok(lock) => locks.push(Some(lock)),
            Err(error) if error.status() == ChurStatus::Conflict => {
                locks.push(None);
                conflict = true;
            }
            Err(error) => return Err(error),
        }
    }

    let mut opened: Option<(usize, Key)> = None;
    for index in 0..PASSWORD_DERIVATIONS {
        match candidates.get(index) {
            Some(candidate) => {
                if let Ok(root) = candidate.body.open(&candidate.binding, &canonical) {
                    ensure!(
                        opened.is_none(),
                        Conflict,
                        "the password matches multiple identities"
                    );
                    opened = Some((index, root));
                }
            }
            _ => {
                let salt = random::array::<SALT_LEN>()?;
                let _ = password::derive_kek(&canonical, &salt, profile);
            }
        }
    }

    match opened {
        Some((index, root)) => {
            let candidate = &candidates[index];
            let lock = locks[index].take().ok_or_else(|| {
                chur_core::err!(Conflict, "the matching identity is already open")
            })?;
            finish_unlock(
                root_dir,
                &candidate.entry_name,
                &candidate.bytes,
                root,
                now_ms,
                lock,
            )
        }
        None if conflict => bail!(Conflict, "the vault is open in another process"),
        None => {
            let bytes = candidates
                .first()
                .map(|candidate| candidate.bytes.clone())
                .unwrap_or_default();
            let _ = VaultDescriptor::authenticate(&bytes, None);
            bail!(
                AuthenticationFailed,
                "no candidate slot returned a root that authenticated a descriptor"
            )
        }
    }
}

pub fn unlock_with_recovery(root_dir: &VaultRoot, phrase: &str, now_ms: u64) -> Result<Session> {
    let secret = recovery::decode(phrase)?;
    unlock_with_slot(root_dir, SlotType::Recovery, &secret, now_ms)
}

pub fn unlock_with_apple_keychain(
    root_dir: &VaultRoot,
    device_unlock_secret: &Key,
    now_ms: u64,
) -> Result<Session> {
    unlock_with_slot(
        root_dir,
        SlotType::AppleKeychain,
        device_unlock_secret,
        now_ms,
    )
}

pub fn unlock_with_android_keystore(
    root_dir: &VaultRoot,
    root_secret: &Key,
    now_ms: u64,
) -> Result<Session> {
    let mut conflict = false;
    for name in root_dir.registry_names()? {
        let bytes = read_entry(root_dir, &name)?;
        let Ok(descriptor) = VaultDescriptor::parse(&bytes) else {
            continue;
        };
        let enrolled = descriptor
            .key_slots
            .iter()
            .any(|entry| entry.slot_type == SlotType::AndroidKeystore);
        if !enrolled {
            continue;
        }
        let lock = match DescriptorLock::acquire_snapshot(&root_dir.registry_entry(&name), &bytes) {
            Ok(lock) => lock,
            Err(error) if error.status() == ChurStatus::Conflict => {
                conflict = true;
                continue;
            }
            Err(error) => return Err(error),
        };
        let candidate = root_secret.duplicate();
        match finish_unlock(root_dir, &name, &bytes, candidate, now_ms, lock) {
            Err(error) if error.status() == ChurStatus::AuthenticationFailed => {}
            outcome => return outcome,
        }
    }
    if conflict {
        bail!(Conflict, "the vault is open in another process");
    }
    bail!(
        AuthenticationFailed,
        "no candidate slot returned a root that authenticated a descriptor"
    )
}

pub fn android_keystore_material(root_dir: &VaultRoot) -> Result<Vec<KeystoreUnlockMaterial>> {
    let mut material = Vec::new();
    for name in root_dir.registry_names()? {
        let bytes = read_entry(root_dir, &name)?;
        let Ok(descriptor) = VaultDescriptor::parse(&bytes) else {
            continue;
        };
        for entry in descriptor
            .key_slots
            .iter()
            .filter(|entry| entry.slot_type == SlotType::AndroidKeystore)
        {
            let Ok(body) = AndroidKeystoreSlotBody::decode(&entry.slot_body) else {
                continue;
            };
            let binding = entry.binding(descriptor.vault_id);
            let Ok(aad) = AndroidKeystoreSlotBody::aad(&binding, body.alias()) else {
                continue;
            };
            material.push(KeystoreUnlockMaterial {
                aad,
                alias: body.alias().to_vec(),
                gcm_nonce: *body.gcm_nonce(),
                wrapped_root_secret: *body.wrapped_root_secret(),
            });
        }
    }
    Ok(material)
}

fn unlock_with_slot(
    root_dir: &VaultRoot,
    slot_type: SlotType,
    secret: &Key,
    now_ms: u64,
) -> Result<Session> {
    let mut conflict = false;
    for name in root_dir.registry_names()? {
        let bytes = read_entry(root_dir, &name)?;
        let Ok(descriptor) = VaultDescriptor::parse(&bytes) else {
            continue;
        };
        let lock = match DescriptorLock::acquire_snapshot(&root_dir.registry_entry(&name), &bytes) {
            Ok(lock) => lock,
            Err(error) if error.status() == ChurStatus::Conflict => {
                conflict = true;
                continue;
            }
            Err(error) => return Err(error),
        };
        for entry in descriptor
            .key_slots
            .iter()
            .filter(|entry| entry.slot_type == slot_type)
        {
            let binding = entry.binding(descriptor.vault_id);
            let opened = match slot_type {
                SlotType::Recovery => RecoverySlotBody::decode(&entry.slot_body)
                    .and_then(|body| body.open(&binding, secret)),
                SlotType::AppleKeychain => AppleKeychainSlotBody::decode(&entry.slot_body)
                    .and_then(|body| body.open(&binding, secret)),
                _ => Err(Error::new(
                    ChurStatus::UnsupportedSuite,
                    "that slot family is not an unlock method in v1",
                )),
            };
            if let Ok(root) = opened {
                return finish_unlock(root_dir, &name, &bytes, root, now_ms, lock);
            }
        }
        drop(lock);
    }
    if conflict {
        bail!(Conflict, "the vault is open in another process");
    }
    bail!(
        AuthenticationFailed,
        "no candidate slot returned a root that authenticated a descriptor"
    )
}

fn finish_unlock(
    root_dir: &VaultRoot,
    entry_name: &RegistryName,
    bytes: &[u8],
    root_secret: Key,
    now_ms: u64,
    mut descriptor_lock: DescriptorLock,
) -> Result<Session> {
    let mut descriptor = VaultDescriptor::authenticate(bytes, Some(&root_secret))?;
    ensure!(
        matches!(descriptor.state, VaultState::Active | VaultState::Migrating),
        VaultIncomplete,
        "the descriptor is neither active nor a resumable migration"
    );
    let catalog_key = CatalogKey::derive(&root_secret, &descriptor.vault_id)?;
    let path = root_dir.catalog(
        &descriptor.object_store.opaque_root_path_id,
        &descriptor.catalog.opaque_catalog_path_id,
    );
    let commitment = catalog_header_commitment(&path)?;
    ensure!(
        chur_crypto::secret::constant_time_eq(
            &commitment,
            &descriptor.catalog.catalog_header_commitment
        ),
        VaultCorrupt,
        "the catalog file is not the one this descriptor commits to"
    );
    let mut catalog = CatalogDb::open(&CatalogLocation::File(&path), &catalog_key)?;
    loop {
        let version = schema::recorded_version(catalog.connection())?
            .ok_or_else(|| chur_core::err!(CatalogCorrupt, "the catalog schema is absent"))?;
        if descriptor.state == VaultState::Active {
            let (to, migration_generation) =
                match (descriptor.catalog.catalog_format_version, version) {
                    (CATALOG_FORMAT_VERSION_V19, CATALOG_FORMAT_VERSION_V19) => break,
                    (CATALOG_FORMAT_VERSION_V18, CATALOG_FORMAT_VERSION_V18) => {
                        (CATALOG_FORMAT_VERSION_V19, 18)
                    }
                    (CATALOG_FORMAT_VERSION_V17, CATALOG_FORMAT_VERSION_V17) => {
                        (CATALOG_FORMAT_VERSION_V18, 17)
                    }
                    (CATALOG_FORMAT_VERSION_V16, CATALOG_FORMAT_VERSION_V16) => {
                        (CATALOG_FORMAT_VERSION_V17, 16)
                    }
                    (CATALOG_FORMAT_VERSION_V15, CATALOG_FORMAT_VERSION_V15) => {
                        (CATALOG_FORMAT_VERSION_V16, 15)
                    }
                    (CATALOG_FORMAT_VERSION_V14, CATALOG_FORMAT_VERSION_V14) => {
                        (CATALOG_FORMAT_VERSION_V15, 14)
                    }
                    (CATALOG_FORMAT_VERSION_V13, CATALOG_FORMAT_VERSION_V13) => {
                        (CATALOG_FORMAT_VERSION_V14, 13)
                    }
                    (CATALOG_FORMAT_VERSION_V12, CATALOG_FORMAT_VERSION_V12) => {
                        (CATALOG_FORMAT_VERSION_V13, 12)
                    }
                    (CATALOG_FORMAT_VERSION_V11, CATALOG_FORMAT_VERSION_V11) => {
                        (CATALOG_FORMAT_VERSION_V12, 11)
                    }
                    (CATALOG_FORMAT_VERSION_V10, CATALOG_FORMAT_VERSION_V10) => {
                        (CATALOG_FORMAT_VERSION_V11, 10)
                    }
                    (CATALOG_FORMAT_VERSION_V9, CATALOG_FORMAT_VERSION_V9) => {
                        (CATALOG_FORMAT_VERSION_V10, 9)
                    }
                    (CATALOG_FORMAT_VERSION_V8, CATALOG_FORMAT_VERSION_V8) => {
                        (CATALOG_FORMAT_VERSION_V9, 8)
                    }
                    (CATALOG_FORMAT_VERSION_V7, CATALOG_FORMAT_VERSION_V7) => {
                        (CATALOG_FORMAT_VERSION_V8, 7)
                    }
                    (CATALOG_FORMAT_VERSION_V6, CATALOG_FORMAT_VERSION_V6) => {
                        (CATALOG_FORMAT_VERSION_V7, 6)
                    }
                    (CATALOG_FORMAT_VERSION_V5, CATALOG_FORMAT_VERSION_V5) => {
                        (CATALOG_FORMAT_VERSION_V6, 5)
                    }
                    (CATALOG_FORMAT_VERSION_V4, CATALOG_FORMAT_VERSION_V4) => {
                        (CATALOG_FORMAT_VERSION_V5, 4)
                    }
                    (CATALOG_FORMAT_VERSION_V1, CATALOG_FORMAT_VERSION_V1) => {
                        (CATALOG_FORMAT_VERSION_V2, 1)
                    }
                    (CATALOG_FORMAT_VERSION_V2, CATALOG_FORMAT_VERSION_V2) => {
                        (CATALOG_FORMAT_VERSION_V3, 2)
                    }
                    (CATALOG_FORMAT_VERSION_V3, CATALOG_FORMAT_VERSION_V3) => {
                        (CATALOG_FORMAT_VERSION_V4, 3)
                    }
                    _ => bail!(
                        MigrationRequired,
                        "the active descriptor and catalog versions are unsupported"
                    ),
                };
            descriptor = begin_catalog_migration(
                root_dir,
                entry_name,
                &descriptor,
                &root_secret,
                to,
                migration_generation,
                &mut descriptor_lock,
            )?;
        }

        let migration = validate_catalog_migration(&descriptor)?;
        ensure!(
            version == migration.from_catalog_format_version
                || version == migration.to_catalog_format_version,
            MigrationRequired,
            "the migrating descriptor and catalog versions are unsupported"
        );
        if version == migration.from_catalog_format_version {
            match (
                migration.from_catalog_format_version,
                migration.to_catalog_format_version,
            ) {
                (CATALOG_FORMAT_VERSION_V1, CATALOG_FORMAT_VERSION_V2) => {
                    schema::migrate_v1_to_v2(&mut catalog, &descriptor.vault_id)?;
                }
                (CATALOG_FORMAT_VERSION_V2, CATALOG_FORMAT_VERSION_V3) => {
                    schema::migrate_v2_to_v3(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V3, CATALOG_FORMAT_VERSION_V4) => {
                    schema::migrate_v3_to_v4(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V4, CATALOG_FORMAT_VERSION_V5) => {
                    schema::migrate_v4_to_v5(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V5, CATALOG_FORMAT_VERSION_V6) => {
                    schema::migrate_v5_to_v6(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V6, CATALOG_FORMAT_VERSION_V7) => {
                    schema::migrate_v6_to_v7(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V9, CATALOG_FORMAT_VERSION_V10) => {
                    schema::migrate_v9_to_v10(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V10, CATALOG_FORMAT_VERSION_V11) => {
                    schema::migrate_v10_to_v11(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V11, CATALOG_FORMAT_VERSION_V12) => {
                    schema::migrate_v11_to_v12(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V17, CATALOG_FORMAT_VERSION_V18) => {
                    schema::migrate_v17_to_v18(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V18, CATALOG_FORMAT_VERSION_V19) => {
                    schema::migrate_v18_to_v19(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V16, CATALOG_FORMAT_VERSION_V17) => {
                    schema::migrate_v16_to_v17(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V15, CATALOG_FORMAT_VERSION_V16) => {
                    schema::migrate_v15_to_v16(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V14, CATALOG_FORMAT_VERSION_V15) => {
                    schema::migrate_v14_to_v15(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V13, CATALOG_FORMAT_VERSION_V14) => {
                    schema::migrate_v13_to_v14(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V12, CATALOG_FORMAT_VERSION_V13) => {
                    schema::migrate_v12_to_v13(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V8, CATALOG_FORMAT_VERSION_V9) => {
                    schema::migrate_v8_to_v9(&mut catalog)?;
                }
                (CATALOG_FORMAT_VERSION_V7, CATALOG_FORMAT_VERSION_V8) => {
                    schema::migrate_v7_to_v8(&mut catalog)?;
                }
                _ => unreachable!("validated migration"),
            }
        }
        catalog.checkpoint()?;
        let commitment = catalog_header_commitment(&path)?;
        descriptor = finish_catalog_migration(
            root_dir,
            entry_name,
            &descriptor,
            &root_secret,
            commitment,
            migration.to_catalog_format_version,
            &mut descriptor_lock,
        )?;
    }

    let version = schema::open_at_current_version(&mut catalog, now_ms)?;
    ensure!(
        descriptor.state == VaultState::Active
            && descriptor.catalog.catalog_format_version == CATALOG_FORMAT_VERSION_V19
            && version == CATALOG_FORMAT_VERSION_V19,
        CatalogCorrupt,
        "the catalog format version disagrees with the descriptor"
    );
    let catalog_generation = schema::generation(&catalog)?;
    ensure!(
        catalog_generation >= descriptor.catalog.catalog_generation,
        VaultCorrupt,
        "the catalog is older than the generation the descriptor records"
    );
    if catalog_generation != descriptor.catalog.catalog_generation {
        let mut candidate = descriptor.clone();
        candidate.descriptor_generation = next_descriptor_generation(&descriptor)?;
        candidate.catalog.catalog_generation = catalog_generation;
        descriptor_lock =
            install_locked_descriptor(root_dir, entry_name, &candidate, &root_secret)?;
        descriptor = candidate;
        sync_directory(&root_dir.registry())?;
    }
    Ok(Session {
        root_dir: root_dir.clone(),
        root_secret: Some(root_secret),
        descriptor,
        entry_name: entry_name.clone(),
        catalog: Some(catalog),
        pending_keystore: None,
        pending_recovery: None,
        descriptor_lock: Some(descriptor_lock),
    })
}

fn begin_catalog_migration(
    root_dir: &VaultRoot,
    entry_name: &RegistryName,
    descriptor: &VaultDescriptor,
    root: &Key,
    to_catalog_format_version: u16,
    migration_generation: u64,
    descriptor_lock: &mut DescriptorLock,
) -> Result<VaultDescriptor> {
    let mut candidate = descriptor.clone();
    candidate.descriptor_generation = next_descriptor_generation(descriptor)?;
    candidate.state = VaultState::Migrating;
    candidate.migration = Some(MigrationDescriptor {
        from_descriptor_version: DESCRIPTOR_VERSION_V1,
        to_descriptor_version: DESCRIPTOR_VERSION_V1,
        from_catalog_format_version: descriptor.catalog.catalog_format_version,
        to_catalog_format_version,
        migration_generation,
        checkpoint_id: random::id()?,
    });
    *descriptor_lock = install_locked_descriptor(root_dir, entry_name, &candidate, root)?;
    sync_directory(&root_dir.registry())?;
    Ok(candidate)
}

fn validate_catalog_migration(descriptor: &VaultDescriptor) -> Result<MigrationDescriptor> {
    let migration = descriptor
        .migration
        .ok_or_else(|| chur_core::err!(VaultCorrupt, "the migration descriptor is absent"))?;
    ensure!(
        descriptor.catalog.catalog_format_version == migration.from_catalog_format_version
            && migration.from_descriptor_version == DESCRIPTOR_VERSION_V1
            && migration.to_descriptor_version == DESCRIPTOR_VERSION_V1
            && matches!(
                (
                    migration.from_catalog_format_version,
                    migration.to_catalog_format_version,
                    migration.migration_generation,
                ),
                (CATALOG_FORMAT_VERSION_V1, CATALOG_FORMAT_VERSION_V2, 1)
                    | (CATALOG_FORMAT_VERSION_V2, CATALOG_FORMAT_VERSION_V3, 2)
                    | (CATALOG_FORMAT_VERSION_V3, CATALOG_FORMAT_VERSION_V4, 3)
                    | (CATALOG_FORMAT_VERSION_V4, CATALOG_FORMAT_VERSION_V5, 4)
                    | (CATALOG_FORMAT_VERSION_V5, CATALOG_FORMAT_VERSION_V6, 5)
                    | (CATALOG_FORMAT_VERSION_V6, CATALOG_FORMAT_VERSION_V7, 6)
                    | (CATALOG_FORMAT_VERSION_V7, CATALOG_FORMAT_VERSION_V8, 7)
                    | (CATALOG_FORMAT_VERSION_V8, CATALOG_FORMAT_VERSION_V9, 8)
                    | (CATALOG_FORMAT_VERSION_V9, CATALOG_FORMAT_VERSION_V10, 9)
                    | (CATALOG_FORMAT_VERSION_V10, CATALOG_FORMAT_VERSION_V11, 10)
                    | (CATALOG_FORMAT_VERSION_V11, CATALOG_FORMAT_VERSION_V12, 11)
                    | (CATALOG_FORMAT_VERSION_V12, CATALOG_FORMAT_VERSION_V13, 12)
                    | (CATALOG_FORMAT_VERSION_V13, CATALOG_FORMAT_VERSION_V14, 13)
                    | (CATALOG_FORMAT_VERSION_V14, CATALOG_FORMAT_VERSION_V15, 14)
                    | (CATALOG_FORMAT_VERSION_V15, CATALOG_FORMAT_VERSION_V16, 15)
                    | (CATALOG_FORMAT_VERSION_V16, CATALOG_FORMAT_VERSION_V17, 16)
                    | (CATALOG_FORMAT_VERSION_V17, CATALOG_FORMAT_VERSION_V18, 17)
                    | (CATALOG_FORMAT_VERSION_V18, CATALOG_FORMAT_VERSION_V19, 18)
            ),
        MigrationRequired,
        "the descriptor names an unsupported migration"
    );
    Ok(migration)
}

fn finish_catalog_migration(
    root_dir: &VaultRoot,
    entry_name: &RegistryName,
    descriptor: &VaultDescriptor,
    root: &Key,
    catalog_header_commitment: commit::Commitment,
    catalog_format_version: u16,
    descriptor_lock: &mut DescriptorLock,
) -> Result<VaultDescriptor> {
    let mut candidate = descriptor.clone();
    candidate.descriptor_generation = next_descriptor_generation(descriptor)?;
    candidate.state = VaultState::Active;
    candidate.catalog.catalog_format_version = catalog_format_version;
    candidate.catalog.catalog_header_commitment = catalog_header_commitment;
    candidate.migration = None;
    *descriptor_lock = install_locked_descriptor(root_dir, entry_name, &candidate, root)?;
    sync_directory(&root_dir.registry())?;
    Ok(candidate)
}

fn next_descriptor_generation(descriptor: &VaultDescriptor) -> Result<u64> {
    descriptor
        .descriptor_generation
        .checked_add(1)
        .ok_or_else(|| chur_core::err!(VaultCorrupt, "the descriptor generation has no successor"))
}

impl Session {
    pub fn catalog(&mut self) -> Result<&mut CatalogDb> {
        self.catalog
            .as_mut()
            .ok_or_else(|| chur_core::err!(VaultLocked, "the session is locked"))
    }

    pub fn catalog_ref(&self) -> Result<&CatalogDb> {
        self.catalog
            .as_ref()
            .ok_or_else(|| chur_core::err!(VaultLocked, "the session is locked"))
    }

    #[must_use]
    pub fn vault_id(&self) -> Id {
        self.descriptor.vault_id
    }

    #[must_use]
    pub fn object_store_id(&self) -> Id {
        self.descriptor.object_store.opaque_root_path_id
    }

    #[must_use]
    pub fn root_dir(&self) -> &VaultRoot {
        &self.root_dir
    }

    pub fn root_secret(&self) -> Result<&Key> {
        self.root_secret
            .as_ref()
            .ok_or_else(|| chur_core::err!(VaultLocked, "the session is locked"))
    }

    #[must_use]
    pub const fn descriptor(&self) -> &VaultDescriptor {
        &self.descriptor
    }

    #[must_use]
    pub fn catalog_path(&self) -> std::path::PathBuf {
        self.root_dir.catalog(
            &self.descriptor.object_store.opaque_root_path_id,
            &self.descriptor.catalog.opaque_catalog_path_id,
        )
    }

    pub fn seal_descriptor(&self, descriptor: &VaultDescriptor) -> Result<Vec<u8>> {
        descriptor.encode(self.root_secret()?)
    }

    pub fn checkpoint_catalog(&mut self) -> Result<()> {
        self.catalog()?.checkpoint()
    }

    pub fn add_recovery_slot(&mut self) -> Result<Key> {
        let (secret, slot) = self.seal_new_recovery_slot()?;
        self.commit_slots(|slots| slots.push(slot))?;
        Ok(secret)
    }

    pub fn begin_recovery_slot(&mut self) -> Result<Key> {
        let (secret, slot) = self.seal_new_recovery_slot()?;
        self.pending_recovery = Some(slot);
        Ok(secret)
    }

    pub fn finish_recovery_slot(&mut self) -> Result<()> {
        self.root_secret()?;
        let slot = self.pending_recovery.take().ok_or_else(|| {
            Error::new(
                ChurStatus::Conflict,
                "no recovery slot is waiting for confirmation",
            )
        })?;
        self.commit_slots(|slots| {
            slots.retain(|entry| entry.slot_type != SlotType::Recovery);
            slots.push(slot);
        })
    }

    fn seal_new_recovery_slot(&self) -> Result<(Key, KeySlotDescriptor)> {
        let secret: Key = random::secret::<32>()?;
        let generation = self.next_slot_generation(SlotType::Recovery);
        let slot = seal_recovery_slot(
            &self.descriptor.vault_id,
            &secret,
            self.root_secret()?,
            generation,
        )?;
        Ok((secret, slot))
    }

    pub fn add_apple_keychain_slot(&mut self, keychain_item_id: Id) -> Result<Key> {
        self.root_secret()?;
        let _registry_claim = claim_registry(&self.root_dir)?;
        self.refuse_device_slot_of_another_identity()?;
        let secret: Key = random::secret::<32>()?;
        let generation = self.next_slot_generation(SlotType::AppleKeychain);
        let slot_id = random::id()?;
        let binding = SlotBinding::v1(
            self.descriptor.vault_id,
            slot_id,
            SlotType::AppleKeychain,
            generation,
        );
        let body = AppleKeychainSlotBody::seal(
            &binding,
            &secret,
            keychain_item_id,
            Nonce::random()?,
            self.root_secret()?,
        )?;
        let slot =
            KeySlotDescriptor::v1(slot_id, SlotType::AppleKeychain, generation, body.encode())?;
        self.commit_slots(|slots| slots.push(slot))?;
        Ok(secret)
    }

    pub fn begin_android_keystore_slot(&mut self) -> Result<KeystoreEnrollment> {
        let root_secret = self.root_secret()?.duplicate();
        self.refuse_device_slot_of_another_identity()?;
        let slot_id = random::id()?;
        let generation = self.next_slot_generation(SlotType::AndroidKeystore);
        let alias = random::array::<KEYSTORE_ALIAS_LEN>()?.to_vec();
        let binding = SlotBinding::v1(
            self.descriptor.vault_id,
            slot_id,
            SlotType::AndroidKeystore,
            generation,
        );
        let aad = AndroidKeystoreSlotBody::aad(&binding, &alias)?;
        self.pending_keystore = Some(PendingKeystore {
            slot_id,
            generation,
            alias: alias.clone(),
        });
        Ok(KeystoreEnrollment {
            alias,
            aad,
            root_secret,
        })
    }

    pub fn finish_android_keystore_slot(
        &mut self,
        gcm_nonce: [u8; GCM_NONCE_LEN],
        wrapped_root_secret: [u8; WRAPPED_KEY_LEN],
    ) -> Result<()> {
        let pending = self.pending_keystore.take().ok_or_else(|| {
            Error::new(
                ChurStatus::Conflict,
                "no Keystore enrollment is waiting for a wrap",
            )
        })?;
        let _registry_claim = claim_registry(&self.root_dir)?;
        self.refuse_device_slot_of_another_identity()?;
        let binding = SlotBinding::v1(
            self.descriptor.vault_id,
            pending.slot_id,
            SlotType::AndroidKeystore,
            pending.generation,
        );
        let body =
            AndroidKeystoreSlotBody::new(&binding, pending.alias, gcm_nonce, wrapped_root_secret)?;
        let slot = KeySlotDescriptor::v1(
            pending.slot_id,
            SlotType::AndroidKeystore,
            pending.generation,
            body.encode(),
        )?;
        self.commit_slots(|slots| slots.push(slot))
    }

    pub fn remove_slot(&mut self, slot_id: &Id) -> Result<()> {
        let remaining: Vec<&KeySlotDescriptor> = self
            .descriptor
            .key_slots
            .iter()
            .filter(|entry| entry.slot_id != *slot_id)
            .collect();
        ensure!(
            remaining.len() < self.descriptor.key_slots.len(),
            NotFound,
            "no slot carries that id"
        );
        let portable = remaining
            .iter()
            .any(|entry| matches!(entry.slot_type, SlotType::Password | SlotType::Recovery));
        ensure!(
            portable,
            Conflict,
            "removing the last portable slot would leave no verified recovery path"
        );
        let slot_id = *slot_id;
        self.commit_slots(|slots| slots.retain(|entry| entry.slot_id != slot_id))
    }

    pub fn replace_password(&mut self, password: &[u8], params: Argon2Params) -> Result<()> {
        let root = self.root_secret()?;
        password::check_memory_available(params)?;
        let canonical = password::canonical_bytes(password)?;
        check_new_password(&canonical)?;
        let _registry_claim = claim_registry(&self.root_dir)?;
        for name in self.root_dir.registry_names()? {
            if name != self.entry_name {
                let bytes = read_entry(&self.root_dir, &name)?;
                ensure_distinct_password(&VaultDescriptor::parse(&bytes)?, &canonical)?;
            }
        }
        let generation = self.next_slot_generation(SlotType::Password);
        let slot = seal_password_slot(
            &self.descriptor.vault_id,
            &canonical,
            params,
            root,
            generation,
        )?;
        let binding = slot.binding(self.descriptor.vault_id);
        let verified = PasswordSlotBody::decode(&slot.slot_body)?.open(&binding, &canonical)?;
        ensure!(
            verified.expose() == root.expose(),
            VaultIncomplete,
            "the replacement password slot did not return the committed root"
        );
        self.commit_slots(|slots| {
            slots.retain(|entry| entry.slot_type != SlotType::Password);
            slots.push(slot);
        })
    }

    pub fn lock(&mut self) -> Result<()> {
        let recorded = match self.catalog.as_ref().map(schema::generation).transpose() {
            Ok(Some(generation)) if generation > self.descriptor.catalog.catalog_generation => {
                self.record_catalog_generation(generation).map(|_| ())
            }
            Ok(_) => Ok(()),
            Err(error) => Err(error),
        };
        let closed = match self.catalog.take() {
            Some(catalog) => catalog.close(),
            None => Ok(()),
        };
        drop(self.root_secret.take());
        drop(self.descriptor_lock.take());
        let scratch = self.root_dir.scratch(&self.object_store_id());
        let cleaned = (|| {
            if scratch.exists() {
                std::fs::remove_dir_all(&scratch).map_err(|_| {
                    chur_core::err!(IoFailure, "the scratch directory could not be cleared")
                })?;
                std::fs::create_dir_all(&scratch).map_err(|_| {
                    chur_core::err!(IoFailure, "the scratch directory could not be recreated")
                })?;
            }
            Ok(())
        })();
        closed?;
        recorded?;
        cleaned
    }

    #[must_use]
    pub fn slots(&self) -> Vec<(Id, SlotType, u64)> {
        self.descriptor
            .key_slots
            .iter()
            .map(|entry| (entry.slot_id, entry.slot_type, entry.slot_generation))
            .collect()
    }

    pub fn platform_slot_identifier(&self, slot_id: &Id) -> Result<Vec<u8>> {
        self.root_secret()?;
        let target = self
            .descriptor
            .key_slots
            .iter()
            .find(|entry| &entry.slot_id == slot_id)
            .ok_or_else(|| chur_core::err!(NotFound, "no slot carries that id"))?;
        let identifier = match target.slot_type {
            SlotType::AndroidKeystore => AndroidKeystoreSlotBody::decode(&target.slot_body)?
                .alias()
                .to_vec(),
            SlotType::AppleKeychain => AppleKeychainSlotBody::decode(&target.slot_body)?
                .keychain_item_id()
                .as_bytes()
                .to_vec(),
            _ => return Err(chur_core::err!(InvalidInput, "slot has no platform key")),
        };
        for other in &self.descriptor.key_slots {
            if other.slot_id == *slot_id || other.slot_type != target.slot_type {
                continue;
            }
            let other_identifier = match other.slot_type {
                SlotType::AndroidKeystore => AndroidKeystoreSlotBody::decode(&other.slot_body)?
                    .alias()
                    .to_vec(),
                SlotType::AppleKeychain => AppleKeychainSlotBody::decode(&other.slot_body)?
                    .keychain_item_id()
                    .as_bytes()
                    .to_vec(),
                _ => continue,
            };
            ensure!(
                other_identifier != identifier,
                Conflict,
                "platform key is shared by another slot"
            );
        }
        Ok(identifier)
    }

    #[must_use]
    pub fn is_unlocked(&self) -> bool {
        self.catalog.is_some()
    }

    fn next_slot_generation(&self, slot_type: SlotType) -> u64 {
        self.descriptor
            .key_slots
            .iter()
            .filter(|entry| entry.slot_type == slot_type)
            .map(|entry| entry.slot_generation)
            .max()
            .map_or(1, |current| current + 1)
    }

    fn refuse_device_slot_of_another_identity(&self) -> Result<()> {
        if self.descriptor.key_slots.iter().any(is_device_slot) {
            return Ok(());
        }
        for name in self.root_dir.registry_names()? {
            if name == self.entry_name {
                continue;
            }
            let other =
                read_entry(&self.root_dir, &name).and_then(|bytes| VaultDescriptor::parse(&bytes));
            if !other.is_ok_and(|descriptor| !descriptor.key_slots.iter().any(is_device_slot)) {
                bail!(
                    PlatformKeyUnavailable,
                    "device unlock is not available for this vault"
                );
            }
        }
        Ok(())
    }

    fn commit_slots(&mut self, change: impl FnOnce(&mut Vec<KeySlotDescriptor>)) -> Result<()> {
        self.root_secret()?;
        let mut candidate = self.descriptor.clone();
        change(&mut candidate.key_slots);
        candidate.descriptor_generation = next_descriptor_generation(&self.descriptor)?;
        self.commit_descriptor(candidate, sync_directory)
    }

    fn record_catalog_generation(&mut self, generation: u64) -> Result<()> {
        self.root_secret()?;
        let mut candidate = self.descriptor.clone();
        candidate.descriptor_generation = next_descriptor_generation(&self.descriptor)?;
        candidate.catalog.catalog_generation = generation;
        self.commit_descriptor(candidate, sync_directory)
    }

    pub fn admit_container_version(&mut self, version: u16) -> Result<()> {
        if self.descriptor.object_store.container_version_ceiling >= version {
            return Ok(());
        }
        self.root_secret()?;
        let mut candidate = self.descriptor.clone();
        candidate.descriptor_generation = next_descriptor_generation(&self.descriptor)?;
        candidate.object_store.container_version_ceiling = version;
        self.commit_descriptor(candidate, sync_directory)
    }

    fn commit_descriptor(
        &mut self,
        candidate: VaultDescriptor,
        sync: impl FnOnce(&std::path::Path) -> Result<()>,
    ) -> Result<()> {
        let lock = install_locked_descriptor(
            &self.root_dir,
            &self.entry_name,
            &candidate,
            self.root_secret()?,
        )?;
        self.descriptor = candidate;
        self.descriptor_lock = Some(lock);
        sync(&self.root_dir.registry())
    }
}

struct PasswordCandidate {
    entry_name: RegistryName,
    bytes: Vec<u8>,
    binding: SlotBinding,
    body: PasswordSlotBody,
    params: Argon2Params,
}

fn password_candidates(root_dir: &VaultRoot) -> Result<Vec<PasswordCandidate>> {
    let mut candidates = Vec::new();
    for name in root_dir.registry_names()? {
        let bytes = read_entry(root_dir, &name)?;
        let Ok(descriptor) = VaultDescriptor::parse(&bytes) else {
            continue;
        };
        let Some(entry) = descriptor.password_slot() else {
            continue;
        };
        let Ok(body) = PasswordSlotBody::decode(&entry.slot_body) else {
            continue;
        };
        candidates.push(PasswordCandidate {
            entry_name: name,
            binding: entry.binding(descriptor.vault_id),
            params: body.params(),
            body,
            bytes,
        });
    }
    Ok(candidates)
}

fn is_device_slot(entry: &KeySlotDescriptor) -> bool {
    matches!(
        entry.slot_type,
        SlotType::AndroidKeystore | SlotType::AppleKeychain
    )
}

fn check_new_password(canonical: &[u8]) -> Result<()> {
    let characters = core::str::from_utf8(canonical)
        .map_err(|_| {
            Error::new(
                ChurStatus::InvalidInput,
                "password bytes are not valid UTF-8",
            )
        })?
        .chars()
        .count();
    if characters < chur_core::limits::password::NEW_MIN_CHARS {
        bail!(InvalidInput, "a new password needs at least 12 characters");
    }
    Ok(())
}

fn read_entry(root_dir: &VaultRoot, name: &RegistryName) -> Result<Vec<u8>> {
    std::fs::read(root_dir.registry_entry(name))
        .map_err(|_| chur_core::err!(IoFailure, "a registry entry could not be read"))
}

fn seal_password_slot(
    vault_id: &Id,
    canonical: &[u8],
    params: Argon2Params,
    root: &Key,
    generation: u64,
) -> Result<KeySlotDescriptor> {
    let slot_id = random::id()?;
    let binding = SlotBinding::v1(*vault_id, slot_id, SlotType::Password, generation);
    let salt = random::array::<SALT_LEN>()?.to_vec();
    let body = PasswordSlotBody::seal(&binding, canonical, salt, params, Nonce::random()?, root)?;
    KeySlotDescriptor::v1(slot_id, SlotType::Password, generation, body.encode())
}

fn seal_recovery_slot(
    vault_id: &Id,
    secret: &Key,
    root: &Key,
    generation: u64,
) -> Result<KeySlotDescriptor> {
    let slot_id = random::id()?;
    let binding = SlotBinding::v1(*vault_id, slot_id, SlotType::Recovery, generation);
    let body = RecoverySlotBody::seal(&binding, secret, Nonce::random()?, root)?;
    KeySlotDescriptor::v1(slot_id, SlotType::Recovery, generation, body.encode())
}

pub fn open_password_slot_of(descriptor: &VaultDescriptor, password: &[u8]) -> Result<Key> {
    let canonical = password::canonical_bytes(password)?;
    open_password_slot(descriptor, &canonical)
}

pub fn open_recovery_slot_of(descriptor: &VaultDescriptor, phrase: &[u8]) -> Result<Key> {
    let phrase = std::str::from_utf8(phrase).map_err(|_| {
        chur_core::err!(
            AuthenticationFailed,
            "the credential did not open the backup"
        )
    })?;
    let secret = recovery::decode(phrase).map_err(|_| {
        chur_core::err!(
            AuthenticationFailed,
            "the credential did not open the backup"
        )
    })?;
    let mut found = false;
    for entry in descriptor
        .key_slots
        .iter()
        .filter(|entry| entry.slot_type == SlotType::Recovery)
    {
        found = true;
        let binding = entry.binding(descriptor.vault_id);
        if let Ok(root) =
            RecoverySlotBody::decode(&entry.slot_body).and_then(|body| body.open(&binding, &secret))
        {
            return Ok(root);
        }
    }
    ensure!(
        found,
        VaultIncomplete,
        "the descriptor carries no recovery slot"
    );
    bail!(
        AuthenticationFailed,
        "the credential did not open the backup"
    )
}

fn claim_registry(root_dir: &VaultRoot) -> Result<DirectoryClaim> {
    let registry = root_dir.registry();
    std::fs::create_dir_all(&registry)
        .map_err(|_| chur_core::err!(IoFailure, "the registry directory could not be created"))?;
    DirectoryClaim::take(&registry)
}

pub fn install_descriptor(
    root_dir: &VaultRoot,
    entry_name: &RegistryName,
    descriptor: &VaultDescriptor,
    root: &Key,
    password: Option<&[u8]>,
) -> Result<()> {
    let _registry_claim = claim_registry(root_dir)?;
    ensure_restorable(root_dir, descriptor, password)?;
    root_dir.finish_preparation(&descriptor.object_store.opaque_root_path_id)?;
    let _lock = install_locked_descriptor(root_dir, entry_name, descriptor, root)?;
    sync_directory(&root_dir.registry())
}

fn ensure_distinct_password(installed: &VaultDescriptor, canonical: &[u8]) -> Result<()> {
    if installed.password_slot().is_none() {
        return Ok(());
    }
    match open_password_slot(installed, canonical) {
        Ok(_) => bail!(
            Conflict,
            "that credential already opens an identity in this root"
        ),
        Err(error) if error.status() == ChurStatus::AuthenticationFailed => Ok(()),
        Err(error) => Err(error),
    }
}

pub fn ensure_restorable(
    root_dir: &VaultRoot,
    descriptor: &VaultDescriptor,
    password: Option<&[u8]>,
) -> Result<()> {
    let existing = root_dir.registry_names()?;
    ensure!(
        existing.len() < crate::paths::REGISTRY_MAX,
        Conflict,
        "the registry already holds the two identities §11 admits"
    );
    for name in &existing {
        let bytes = read_entry(root_dir, name)?;
        let installed = VaultDescriptor::parse(&bytes)?;
        ensure!(
            installed.vault_id != descriptor.vault_id,
            Conflict,
            "the registry already holds this identity"
        );
        if installed.password_slot().is_some() && descriptor.password_slot().is_some() {
            let password = password.ok_or_else(|| {
                chur_core::err!(
                    Conflict,
                    "the backup password is required to exclude a collision"
                )
            })?;
            ensure_distinct_password(&installed, password)?;
        }
    }
    Ok(())
}

pub fn prepare_restored_catalog(
    catalog: &mut CatalogDb,
    descriptor: &VaultDescriptor,
) -> Result<bool> {
    ensure!(
        descriptor.state == VaultState::Active,
        VaultIncomplete,
        "the restored descriptor is not active"
    );
    let version = schema::recorded_version(catalog.connection())?
        .ok_or_else(|| chur_core::err!(CatalogCorrupt, "the restored catalog schema is absent"))?;
    match (descriptor.catalog.catalog_format_version, version) {
        (CATALOG_FORMAT_VERSION_V1, CATALOG_FORMAT_VERSION_V1) => {
            schema::migrate_v1_to_v2(catalog, &descriptor.vault_id)?;
            schema::migrate_v2_to_v3(catalog)?;
            schema::migrate_v3_to_v4(catalog)?;
            schema::migrate_v4_to_v5(catalog)?;
            schema::migrate_v5_to_v6(catalog)?;
            schema::migrate_v6_to_v7(catalog)?;
            schema::migrate_v7_to_v8(catalog)?;
            schema::migrate_v8_to_v9(catalog)?;
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V2, CATALOG_FORMAT_VERSION_V2) => {
            schema::migrate_v2_to_v3(catalog)?;
            schema::migrate_v3_to_v4(catalog)?;
            schema::migrate_v4_to_v5(catalog)?;
            schema::migrate_v5_to_v6(catalog)?;
            schema::migrate_v6_to_v7(catalog)?;
            schema::migrate_v7_to_v8(catalog)?;
            schema::migrate_v8_to_v9(catalog)?;
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V3, CATALOG_FORMAT_VERSION_V3) => {
            schema::migrate_v3_to_v4(catalog)?;
            schema::migrate_v4_to_v5(catalog)?;
            schema::migrate_v5_to_v6(catalog)?;
            schema::migrate_v6_to_v7(catalog)?;
            schema::migrate_v7_to_v8(catalog)?;
            schema::migrate_v8_to_v9(catalog)?;
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V4, CATALOG_FORMAT_VERSION_V4) => {
            schema::migrate_v4_to_v5(catalog)?;
            schema::migrate_v5_to_v6(catalog)?;
            schema::migrate_v6_to_v7(catalog)?;
            schema::migrate_v7_to_v8(catalog)?;
            schema::migrate_v8_to_v9(catalog)?;
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V5, CATALOG_FORMAT_VERSION_V5) => {
            schema::migrate_v5_to_v6(catalog)?;
            schema::migrate_v6_to_v7(catalog)?;
            schema::migrate_v7_to_v8(catalog)?;
            schema::migrate_v8_to_v9(catalog)?;
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V6, CATALOG_FORMAT_VERSION_V6) => {
            schema::migrate_v6_to_v7(catalog)?;
            schema::migrate_v7_to_v8(catalog)?;
            schema::migrate_v8_to_v9(catalog)?;
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V7, CATALOG_FORMAT_VERSION_V7) => {
            schema::migrate_v7_to_v8(catalog)?;
            schema::migrate_v8_to_v9(catalog)?;
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V8, CATALOG_FORMAT_VERSION_V8) => {
            schema::migrate_v8_to_v9(catalog)?;
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V9, CATALOG_FORMAT_VERSION_V9) => {
            schema::migrate_v9_to_v10(catalog)?;
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V10, CATALOG_FORMAT_VERSION_V10) => {
            schema::migrate_v10_to_v11(catalog)?;
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V11, CATALOG_FORMAT_VERSION_V11) => {
            schema::migrate_v11_to_v12(catalog)?;
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V12, CATALOG_FORMAT_VERSION_V12) => {
            schema::migrate_v12_to_v13(catalog)?;
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V13, CATALOG_FORMAT_VERSION_V13) => {
            schema::migrate_v13_to_v14(catalog)?;
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V14, CATALOG_FORMAT_VERSION_V14) => {
            schema::migrate_v14_to_v15(catalog)?;
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V15, CATALOG_FORMAT_VERSION_V15) => {
            schema::migrate_v15_to_v16(catalog)?;
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V16, CATALOG_FORMAT_VERSION_V16) => {
            schema::migrate_v16_to_v17(catalog)?;
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V17, CATALOG_FORMAT_VERSION_V17) => {
            schema::migrate_v17_to_v18(catalog)?;
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V18, CATALOG_FORMAT_VERSION_V18) => {
            schema::migrate_v18_to_v19(catalog)?;
            catalog.checkpoint()?;
            Ok(true)
        }
        (CATALOG_FORMAT_VERSION_V19, CATALOG_FORMAT_VERSION_V19) => Ok(false),
        _ => bail!(
            MigrationRequired,
            "the restored descriptor and catalog versions are unsupported"
        ),
    }
}

fn open_password_slot(descriptor: &VaultDescriptor, canonical: &[u8]) -> Result<Key> {
    let Some(entry) = descriptor.password_slot() else {
        bail!(VaultIncomplete, "the descriptor carries no password slot");
    };
    let binding = entry.binding(descriptor.vault_id);
    PasswordSlotBody::decode(&entry.slot_body)?.open(&binding, canonical)
}

fn write_temporary(
    root_dir: &VaultRoot,
    entry_name: &RegistryName,
    descriptor: &VaultDescriptor,
    root: &Key,
) -> Result<()> {
    let bytes = descriptor.encode(root)?;
    write_durably(&root_dir.registry_temporary(entry_name), &bytes)
}

fn install_locked_descriptor(
    root_dir: &VaultRoot,
    entry_name: &RegistryName,
    descriptor: &VaultDescriptor,
    root: &Key,
) -> Result<DescriptorLock> {
    write_temporary(root_dir, entry_name, descriptor, root)?;
    let temporary = root_dir.registry_temporary(entry_name);
    let written = std::fs::read(&temporary)
        .map_err(|_| chur_core::err!(IoFailure, "the descriptor could not be read back"))?;
    let verified = VaultDescriptor::authenticate(&written, Some(root))?;
    ensure!(
        &verified == descriptor,
        VaultCorrupt,
        "the written descriptor is not the one that was built"
    );
    let lock = DescriptorLock::acquire(&temporary)?;
    std::fs::rename(&temporary, root_dir.registry_entry(entry_name))
        .map_err(|_| chur_core::err!(IoFailure, "the descriptor could not be installed"))?;
    Ok(lock)
}

#[cfg(test)]
fn install_authenticated_descriptor(
    root_dir: &VaultRoot,
    entry_name: &RegistryName,
    descriptor: &VaultDescriptor,
    root: &Key,
) -> Result<()> {
    let _lock = install_locked_descriptor(root_dir, entry_name, descriptor, root)?;
    sync_directory(&root_dir.registry())
}

fn write_durably(path: &std::path::Path, bytes: &[u8]) -> Result<()> {
    use std::io::Write as _;
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|_| chur_core::err!(IoFailure, "the descriptor directory is absent"))?;
    }
    let mut file = std::fs::File::create(path)
        .map_err(|_| chur_core::err!(IoFailure, "the descriptor could not be created"))?;
    file.write_all(bytes)
        .map_err(|_| chur_core::err!(IoFailure, "the descriptor could not be written"))?;
    file.sync_all()
        .map_err(|_| chur_core::err!(IoFailure, "the descriptor could not be made durable"))?;
    Ok(())
}

fn sync_directory(path: &std::path::Path) -> Result<()> {
    crate::paths::sync_directory(path)
}

pub fn catalog_header_commitment(path: &std::path::Path) -> Result<commit::Commitment> {
    use std::io::Read as _;
    let mut file = std::fs::File::open(path)
        .map_err(|_| chur_core::err!(IoFailure, "the catalog file could not be opened"))?;
    let mut header = [0u8; 16];
    file.read_exact(&mut header)
        .map_err(|_| chur_core::err!(CatalogCorrupt, "the catalog file has no header"))?;
    Ok(commit::commit(
        chur_crypto::tag::CATALOG_HEADER_COMMITMENT,
        &[&header],
    ))
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;
    use crate::query::{ObjectQuery, page};

    fn scratch() -> VaultRoot {
        let mut path = std::env::temp_dir();
        path.push(format!("chur-vault-{}", random::id().expect("id").to_hex()));
        std::fs::create_dir_all(&path).expect("create");
        VaultRoot::new(path)
    }

    const PASSWORD: &[u8] = b"correct horse battery staple";

    fn rejection<T>(outcome: Result<T>) -> ChurStatus {
        let Err(error) = outcome else {
            panic!("the vault accepted something the specification forbids");
        };
        error.status()
    }

    fn make(root_dir: &VaultRoot) -> Session {
        create(root_dir, PASSWORD, 1_700_000_000_000)
            .expect("create")
            .activate()
            .expect("activate")
    }

    fn install_v1_state(session: &mut Session) -> VaultDescriptor {
        schema::reset_to_v1(session.catalog().expect("catalog")).expect("reset to v1");
        let mut descriptor = session.descriptor.clone();
        descriptor.descriptor_generation += 1;
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V1;
        install_authenticated_descriptor(
            &session.root_dir,
            &session.entry_name,
            &descriptor,
            session.root_secret().expect("root"),
        )
        .expect("install v1 descriptor");
        descriptor
    }

    fn install_v2_state(session: &mut Session) -> VaultDescriptor {
        schema::reset_to_v2(session.catalog().expect("catalog")).expect("reset to v2");
        let mut descriptor = session.descriptor.clone();
        descriptor.descriptor_generation += 1;
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V2;
        install_authenticated_descriptor(
            &session.root_dir,
            &session.entry_name,
            &descriptor,
            session.root_secret().expect("root"),
        )
        .expect("install v2 descriptor");
        descriptor
    }

    fn install_v3_state(session: &mut Session) -> VaultDescriptor {
        schema::reset_to_v3(session.catalog().expect("catalog")).expect("reset to v3");
        let mut descriptor = session.descriptor.clone();
        descriptor.descriptor_generation += 1;
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V3;
        install_authenticated_descriptor(
            &session.root_dir,
            &session.entry_name,
            &descriptor,
            session.root_secret().expect("root"),
        )
        .expect("install v3 descriptor");
        descriptor
    }

    fn install_v5_state(session: &mut Session) -> VaultDescriptor {
        let catalog = session.catalog().expect("catalog");
        schema::reset_to_v3(catalog).expect("reset to v3");
        schema::migrate_v3_to_v4(catalog).expect("migrate v4");
        schema::migrate_v4_to_v5(catalog).expect("migrate v5");
        let mut descriptor = session.descriptor.clone();
        descriptor.descriptor_generation += 1;
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V5;
        install_authenticated_descriptor(
            &session.root_dir,
            &session.entry_name,
            &descriptor,
            session.root_secret().expect("root"),
        )
        .expect("install v5 descriptor");
        descriptor
    }

    fn migrating_descriptor(
        source: &VaultDescriptor,
        to_catalog_format_version: u16,
        migration_generation: u64,
    ) -> VaultDescriptor {
        let mut descriptor = source.clone();
        descriptor.descriptor_generation += 1;
        descriptor.state = VaultState::Migrating;
        descriptor.migration = Some(MigrationDescriptor {
            from_descriptor_version: DESCRIPTOR_VERSION_V1,
            to_descriptor_version: DESCRIPTOR_VERSION_V1,
            from_catalog_format_version: source.catalog.catalog_format_version,
            to_catalog_format_version,
            migration_generation,
            checkpoint_id: random::id().expect("checkpoint id"),
        });
        descriptor
    }

    #[test]
    fn descriptor_replacement_keeps_its_lock_when_directory_sync_fails() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let installed = root_dir.registry_entry(&session.entry_name);
        let mut candidate = session.descriptor.clone();
        candidate.descriptor_generation += 1;
        let expected = candidate
            .encode(session.root_secret().expect("root"))
            .expect("descriptor");
        let result = session.commit_descriptor(candidate.clone(), |_| {
            assert_eq!(
                rejection(DescriptorLock::acquire(&installed)),
                ChurStatus::Conflict,
                "the replacement is already locked at the directory barrier"
            );
            Err(chur_core::err!(
                IoFailure,
                "injected directory synchronization failure"
            ))
        });
        assert_eq!(rejection(result), ChurStatus::IoFailure);
        assert_eq!(
            session.descriptor, candidate,
            "memory follows the installed authenticated state"
        );
        assert_eq!(
            std::fs::read(&installed).expect("installed descriptor"),
            expected
        );
        assert_eq!(
            rejection(DescriptorLock::acquire(&installed)),
            ChurStatus::Conflict
        );
        assert_eq!(
            rejection(unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000)),
            ChurStatus::Conflict
        );
        drop(session);
        unlock_with_password(&root_dir, PASSWORD, 1_700_000_002_000).expect("unlock after close");
    }

    #[test]
    fn changed_descriptor_bytes_cannot_unwrap_a_prelock_slot_snapshot() {
        let root_dir = scratch();
        std::fs::create_dir_all(root_dir.registry()).expect("registry");
        let name = RegistryName::random().expect("name");
        let installed = root_dir.registry_entry(&name);
        std::fs::write(&installed, b"old slot").expect("old snapshot");
        let expected = std::fs::read(&installed).expect("candidate bytes");
        std::fs::write(&installed, b"new slot").expect("updated snapshot");
        assert_eq!(
            rejection(DescriptorLock::acquire_snapshot(&installed, &expected)),
            ChurStatus::Conflict
        );
        DescriptorLock::acquire_snapshot(&installed, b"new slot").expect("current slot snapshot");
    }

    #[test]
    fn slot_and_password_updates_keep_the_current_descriptor_exclusive() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        session.add_recovery_slot().expect("recovery slot update");
        assert_eq!(
            rejection(unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000)),
            ChurStatus::Conflict
        );
        let replacement = b"new synthetic exclusive session password";
        session
            .replace_password(replacement, Argon2Params::v1_default())
            .expect("password update");
        assert_eq!(
            rejection(unlock_with_password(
                &root_dir,
                replacement,
                1_700_000_002_000
            )),
            ChurStatus::Conflict
        );
        drop(session);
        assert_eq!(
            rejection(unlock_with_password(&root_dir, PASSWORD, 1_700_000_003_000)),
            ChurStatus::AuthenticationFailed
        );
        unlock_with_password(&root_dir, replacement, 1_700_000_004_000)
            .expect("replacement password after close");
    }

    #[cfg(unix)]
    #[test]
    fn an_opened_previous_descriptor_inode_cannot_bypass_its_replacement_lock() {
        let root_dir = scratch();
        std::fs::create_dir_all(root_dir.registry()).expect("registry");
        let name = RegistryName::random().expect("name");
        let installed = root_dir.registry_entry(&name);
        let temporary = root_dir.registry_temporary(&name);
        std::fs::write(&installed, b"previous").expect("old descriptor");
        let old = std::fs::OpenOptions::new()
            .read(true)
            .write(true)
            .open(&installed)
            .expect("open old inode");
        std::fs::write(&temporary, b"replacement").expect("new descriptor");
        let replacement_lock = DescriptorLock::acquire(&temporary).expect("lock replacement");
        std::fs::rename(&temporary, &installed).expect("install replacement");
        assert_eq!(
            rejection(DescriptorLock::lock_opened(old, &installed)),
            ChurStatus::Conflict,
            "the old file must not grant a lock on the current descriptor"
        );
        drop(replacement_lock);
    }

    #[test]
    fn a_created_session_keeps_the_installed_descriptor_exclusive() {
        let root_dir = scratch();
        let session = make(&root_dir);
        assert_eq!(
            rejection(unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000)),
            ChurStatus::Conflict,
            "an active creation session must hold the descriptor lock"
        );
        drop(session);
        unlock_with_password(&root_dir, PASSWORD, 1_700_000_002_000).expect("unlock after close");
    }

    #[test]
    fn a_pending_creation_reserves_the_registry_until_activation() {
        let root = scratch();
        let pending = create(&root, PASSWORD, 1_700_000_000_000).expect("first creation");
        assert_eq!(
            rejection(create(&root, PASSWORD, 1_700_000_000_000)),
            ChurStatus::Conflict
        );
        assert_eq!(root.sweep_temporary().expect("sweep"), 0);
        drop(pending.activate().expect("activate"));
        assert_eq!(
            rejection(create(&root, PASSWORD, 1_700_000_000_000)),
            ChurStatus::Conflict
        );
        assert_eq!(root.registry_names().expect("registry").len(), 1);
        std::fs::remove_dir_all(root.base()).expect("cleanup");
    }

    #[test]
    fn replacing_a_password_preserves_distinct_identities() {
        let root = scratch();
        let first = make(&root);
        let other = b"other identity password";
        let mut second = create(&root, other, 1).unwrap().activate().unwrap();
        assert_eq!(
            rejection(second.replace_password(PASSWORD, Argon2Params::v1_default())),
            ChurStatus::Conflict
        );
        let ids = (first.vault_id(), second.vault_id());
        drop((first, second));
        assert_eq!(
            unlock_with_password(&root, PASSWORD, 2).unwrap().vault_id(),
            ids.0
        );
        assert_eq!(
            unlock_with_password(&root, other, 2).unwrap().vault_id(),
            ids.1
        );
        std::fs::remove_dir_all(root.base()).unwrap();
    }

    #[test]
    fn a_legacy_password_collision_never_selects_an_identity_by_registry_order() {
        let root = scratch();
        let other = scratch();
        let first = make(&root);
        let second = make(&other);
        let name = second.entry_name.clone();
        drop(second);
        std::fs::copy(other.registry_entry(&name), root.registry_entry(&name)).unwrap();
        assert_eq!(
            rejection(unlock_with_password(&root, PASSWORD, 2)),
            ChurStatus::Conflict
        );
        drop(first);
        assert_eq!(
            rejection(unlock_with_password(&root, PASSWORD, 3)),
            ChurStatus::Conflict
        );
        std::fs::remove_dir_all(root.base()).unwrap();
        std::fs::remove_dir_all(other.base()).unwrap();
    }

    #[test]
    fn a_created_vault_unlocks_with_its_password() {
        let root_dir = scratch();
        let session = make(&root_dir);
        let vault_id = session.vault_id();
        drop(session);

        let mut reopened =
            unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("unlock");
        assert_eq!(reopened.vault_id(), vault_id);
        assert!(reopened.is_unlocked());
        page(
            reopened.catalog().expect("catalog"),
            &ObjectQuery::timeline(),
        )
        .expect("query");
    }

    #[test]
    fn a_lock_records_the_catalog_generation_the_session_leaves_behind() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        session
            .catalog()
            .expect("catalog")
            .transaction(schema::bump_generation)
            .expect("bump");
        session.lock().expect("lock");
        assert_eq!(session.descriptor.catalog.catalog_generation, 2);
    }

    #[test]
    fn an_unlock_records_the_generation_a_dead_session_left_behind() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        session
            .catalog()
            .expect("catalog")
            .transaction(schema::bump_generation)
            .expect("bump");
        drop(session);
        let mut session =
            unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("unlock");
        assert_eq!(session.descriptor.catalog.catalog_generation, 2);
        session.lock().expect("lock");
        assert!(unlock_with_password(&root_dir, PASSWORD, 1_700_000_002_000).is_ok());
    }

    #[test]
    fn a_catalog_older_than_the_descriptor_records_is_refused_at_unlock() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let catalog_path = root_dir.catalog(
            &session.descriptor.object_store.opaque_root_path_id,
            &session.descriptor.catalog.opaque_catalog_path_id,
        );
        session.lock().expect("lock");
        let rolled_back = std::fs::read(&catalog_path).expect("read the catalog");

        let mut session =
            unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("unlock");
        session
            .catalog()
            .expect("catalog")
            .transaction(schema::bump_generation)
            .expect("bump");
        session.lock().expect("lock");
        assert_eq!(session.descriptor.catalog.catalog_generation, 2);
        drop(session);

        std::fs::write(&catalog_path, rolled_back).expect("restore the old copy");
        let status = rejection(unlock_with_password(&root_dir, PASSWORD, 1_700_000_002_000));
        assert_eq!(status, ChurStatus::VaultCorrupt);
    }

    #[test]
    fn an_unlock_conflicts_while_another_process_holds_the_descriptor() {
        let root_dir = scratch();
        let session = make(&root_dir);
        let entry_name = session.entry_name.clone();
        drop(session);

        let held = std::fs::OpenOptions::new()
            .read(true)
            .write(true)
            .open(root_dir.registry_entry(&entry_name))
            .expect("open the descriptor");
        held.try_lock().expect("hold the descriptor lock");
        let status = rejection(unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000));
        assert_eq!(status, ChurStatus::Conflict);

        drop(held);
        assert!(unlock_with_password(&root_dir, PASSWORD, 1_700_000_002_000).is_ok());
    }

    #[test]
    fn a_v15_to_v16_capability_migration_resumes_before_and_after_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            session
                .catalog()
                .expect("catalog")
                .connection()
                .execute_batch("DROP TABLE sharing_issuer_marks; DROP TABLE trusted_time; DROP TABLE playback_positions; UPDATE vault_state SET catalog_format_version = 15")
                .expect("v15 catalog");
            let mut source = session.descriptor.clone();
            source.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V15;
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V16, 15);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("authenticated migration");
            if sql_committed {
                schema::migrate_v15_to_v16(session.catalog().expect("catalog"))
                    .expect("SQL commit");
            }
            drop(session);
            let reopened =
                unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("resume");
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert!(reopened.descriptor.migration.is_none());
        }
    }

    #[test]
    fn a_v16_to_v17_playback_migration_resumes_before_and_after_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            session
                .catalog()
                .expect("catalog")
                .connection()
                .execute_batch("DROP TABLE sharing_issuer_marks; DROP TABLE trusted_time; DROP TABLE playback_positions; UPDATE vault_state SET catalog_format_version = 16")
                .expect("v16 catalog");
            let mut source = session.descriptor.clone();
            source.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V16;
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V17, 16);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("authenticated migration");
            if sql_committed {
                schema::migrate_v16_to_v17(session.catalog().expect("catalog"))
                    .expect("SQL commit");
            }
            drop(session);
            let reopened =
                unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("resume");
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert!(reopened.descriptor.migration.is_none());
        }
    }

    #[test]
    fn an_active_v1_vault_migrates_before_unlock_returns() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let source = install_v1_state(&mut session);
        drop(session);

        let reopened = unlock_with_password(&root_dir, PASSWORD, 2).expect("migrate and unlock");
        assert_eq!(
            reopened.descriptor.catalog.catalog_format_version,
            CATALOG_FORMAT_VERSION_V19
        );
        assert_eq!(reopened.descriptor.state, VaultState::Active);
        assert!(reopened.descriptor.migration.is_none());
        assert_eq!(
            reopened.descriptor.descriptor_generation,
            source.descriptor_generation
                + 2 * u64::from(CATALOG_FORMAT_VERSION_V19 - source.catalog.catalog_format_version)
        );
    }

    #[test]
    fn a_v1_to_v2_migration_resumes_then_reaches_v11() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            let source = install_v1_state(&mut session);
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V2, 1);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("install migrating descriptor");
            if sql_committed {
                let vault_id = session.descriptor.vault_id;
                schema::migrate_v1_to_v2(session.catalog().expect("catalog"), &vault_id)
                    .expect("commit catalog v2");
            }
            drop(session);

            let reopened = unlock_with_password(&root_dir, PASSWORD, 2).expect("resume migration");
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert!(reopened.descriptor.migration.is_none());
            assert_eq!(
                reopened.descriptor.descriptor_generation,
                migrating.descriptor_generation
                    + 1
                    + 2 * u64::from(CATALOG_FORMAT_VERSION_V19 - CATALOG_FORMAT_VERSION_V2)
            );
        }
    }

    #[test]
    fn a_v2_to_v3_migration_resumes_then_reaches_v11() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            let source = install_v2_state(&mut session);
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V3, 2);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("install migrating descriptor");
            if sql_committed {
                schema::migrate_v2_to_v3(session.catalog().expect("catalog"))
                    .expect("commit catalog v3");
            }
            drop(session);

            let reopened = unlock_with_password(&root_dir, PASSWORD, 2).expect("resume migration");
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert!(reopened.descriptor.migration.is_none());
            assert_eq!(
                reopened.descriptor.descriptor_generation,
                migrating.descriptor_generation
                    + 1
                    + 2 * u64::from(CATALOG_FORMAT_VERSION_V19 - CATALOG_FORMAT_VERSION_V3)
            );
        }
    }

    #[test]
    fn a_v3_to_v4_migration_resumes_on_either_side_of_the_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            let source = install_v3_state(&mut session);
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V4, 3);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("install migrating descriptor");
            if sql_committed {
                schema::migrate_v3_to_v4(session.catalog().expect("catalog"))
                    .expect("commit catalog v4");
            }
            drop(session);

            let reopened = unlock_with_password(&root_dir, PASSWORD, 2).expect("resume migration");
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert!(reopened.descriptor.migration.is_none());
            assert_eq!(
                reopened.descriptor.descriptor_generation,
                migrating.descriptor_generation
                    + 1
                    + 2 * u64::from(CATALOG_FORMAT_VERSION_V19 - CATALOG_FORMAT_VERSION_V4)
            );
        }
    }

    #[test]
    fn a_v5_to_v6_migration_resumes_on_either_side_of_the_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            let source = install_v5_state(&mut session);
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V6, 5);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("install migrating descriptor");
            if sql_committed {
                schema::migrate_v5_to_v6(session.catalog().expect("catalog"))
                    .expect("commit catalog v6");
            }
            drop(session);

            let reopened = unlock_with_password(&root_dir, PASSWORD, 2).expect("resume migration");
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert!(reopened.descriptor.migration.is_none());
            assert_eq!(
                reopened.descriptor.descriptor_generation,
                migrating.descriptor_generation
                    + 1
                    + 2 * u64::from(CATALOG_FORMAT_VERSION_V19 - CATALOG_FORMAT_VERSION_V6)
            );
        }
    }

    #[test]
    fn a_wrong_password_is_one_external_result() {
        let root_dir = scratch();
        drop(make(&root_dir));
        assert_eq!(
            rejection(unlock_with_password(&root_dir, b"wrong", 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    #[test]
    fn an_empty_registry_fails_the_same_way_as_a_wrong_password() {
        let root_dir = scratch();
        assert_eq!(
            rejection(unlock_with_password(&root_dir, PASSWORD, 1)),
            ChurStatus::AuthenticationFailed,
            "an absent vault must not be distinguishable from a wrong credential"
        );
    }

    #[test]
    fn a_password_valid_for_a_sibling_identity_fails_like_any_other() {
        let root_dir = scratch();
        drop(make(&root_dir));
        let sibling = create(&root_dir, b"the other identity", 1)
            .expect("create")
            .activate()
            .expect("activate");
        let sibling_id = sibling.vault_id();
        drop(sibling);

        let first = unlock_with_password(&root_dir, PASSWORD, 1).expect("unlock");
        let second = unlock_with_password(&root_dir, b"the other identity", 1).expect("unlock");
        assert_ne!(first.vault_id(), second.vault_id());
        assert!(second.vault_id() == sibling_id || first.vault_id() == sibling_id);
        drop(first);
        drop(second);
        assert_eq!(
            rejection(unlock_with_password(&root_dir, b"neither", 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    #[test]
    fn the_registry_admits_only_two_identities() {
        let root_dir = scratch();
        drop(make(&root_dir));
        drop(
            create(&root_dir, b"the second identity", 1)
                .expect("create")
                .activate()
                .expect("activate"),
        );
        assert_eq!(
            rejection(create(&root_dir, b"the third identity", 1)),
            ChurStatus::ResourceLimitExceeded
        );
    }

    #[test]
    fn creation_interrupted_before_activation_leaves_no_openable_vault() {
        let root_dir = scratch();
        let creation = create(&root_dir, PASSWORD, 1).expect("create");
        assert!(root_dir.registry_names().expect("names").is_empty());
        assert_eq!(
            rejection(unlock_with_password(&root_dir, PASSWORD, 1)),
            ChurStatus::AuthenticationFailed
        );
        creation.abandon().expect("abandon");
        assert_eq!(root_dir.sweep_temporary().expect("sweep"), 0);
        assert!(root_dir.registry_names().expect("names").is_empty());
    }

    #[test]
    fn an_abandoned_creation_leaves_no_directory_behind() {
        let root_dir = scratch();
        let creation = create(&root_dir, PASSWORD, 1).expect("create");
        let store = creation.descriptor.object_store.opaque_root_path_id;
        assert!(root_dir.vault(&store).exists());
        creation.abandon().expect("abandon");
        assert!(!root_dir.vault(&store).exists());
    }

    #[test]
    fn a_dropped_creation_is_swept_rather_than_left_as_a_candidate() {
        let root_dir = scratch();
        drop(create(&root_dir, PASSWORD, 1).expect("create"));
        assert!(root_dir.registry_names().expect("names").is_empty());
        assert_eq!(root_dir.sweep_temporary().expect("sweep"), 1);
    }

    #[test]
    fn the_recovery_slot_offered_during_creation_unlocks_the_vault() {
        let root_dir = scratch();
        let mut creation = create(&root_dir, PASSWORD, 1).expect("create");
        let secret = creation.add_recovery_slot().expect("recovery");
        let phrase = recovery::to_phrase(&secret);
        let session = creation.activate().expect("activate");
        let vault_id = session.vault_id();
        drop(session);

        let reopened = unlock_with_recovery(&root_dir, &phrase, 1).expect("recover");
        assert_eq!(reopened.vault_id(), vault_id);
    }

    #[test]
    fn a_recovery_slot_added_after_activation_unlocks_the_vault() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let secret = session.add_recovery_slot().expect("recovery");
        let phrase = recovery::to_phrase(&secret);
        let vault_id = session.vault_id();
        drop(session);
        assert_eq!(
            unlock_with_recovery(&root_dir, &phrase, 1)
                .expect("recover")
                .vault_id(),
            vault_id
        );
    }

    #[test]
    fn a_confirmed_recovery_slot_retires_the_old_phrase() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let old = recovery::to_phrase(&session.add_recovery_slot().expect("recovery"));
        let before = session.descriptor.descriptor_generation;
        let new = recovery::to_phrase(&session.begin_recovery_slot().expect("begin"));
        session.finish_recovery_slot().expect("commit");
        assert_eq!(session.descriptor.descriptor_generation, before + 1);
        let recovery: Vec<u64> = session
            .slots()
            .into_iter()
            .filter(|(_, family, _)| *family == SlotType::Recovery)
            .map(|(_, _, generation)| generation)
            .collect();
        assert_eq!(recovery, vec![2]);
        drop(session);

        assert_eq!(
            rejection(unlock_with_recovery(&root_dir, &old, 1)),
            ChurStatus::AuthenticationFailed
        );
        unlock_with_recovery(&root_dir, &new, 1).expect("the new phrase opens the vault");
    }

    #[test]
    fn a_wrong_recovery_phrase_is_the_same_external_result() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        session.add_recovery_slot().expect("recovery");
        drop(session);
        let other: Key = random::secret::<32>().expect("secret");
        let phrase = recovery::to_phrase(&other);
        assert_eq!(
            rejection(unlock_with_recovery(&root_dir, &phrase, 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    #[test]
    fn an_apple_keychain_slot_unlocks_the_vault() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let item = random::id().expect("id");
        let secret = session.add_apple_keychain_slot(item).expect("slot");
        let vault_id = session.vault_id();
        drop(session);
        assert_eq!(
            unlock_with_apple_keychain(&root_dir, &secret, 1)
                .expect("unlock")
                .vault_id(),
            vault_id
        );
        let other: Key = random::secret::<32>().expect("secret");
        assert_eq!(
            rejection(unlock_with_apple_keychain(&root_dir, &other, 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    fn keystore_wrap(aad: &[u8], root: &[u8; 32]) -> ([u8; GCM_NONCE_LEN], [u8; WRAPPED_KEY_LEN]) {
        let nonce = random::array::<GCM_NONCE_LEN>().expect("nonce");
        let mask = commit::commit(b"chur/test/keystore-stand-in", &[&nonce, aad]);
        let mut wrapped = [0u8; WRAPPED_KEY_LEN];
        for (index, byte) in root.iter().enumerate() {
            wrapped[index] = byte ^ mask[index];
        }
        wrapped[32..].copy_from_slice(&mask[..16]);
        (nonce, wrapped)
    }

    fn keystore_unwrap(material: &KeystoreUnlockMaterial) -> Option<Key> {
        let mask = commit::commit(
            b"chur/test/keystore-stand-in",
            &[&material.gcm_nonce, &material.aad],
        );
        if material.wrapped_root_secret[32..] != mask[..16] {
            return None;
        }
        let mut root = [0u8; 32];
        for (index, byte) in root.iter_mut().enumerate() {
            *byte = material.wrapped_root_secret[index] ^ mask[index];
        }
        Some(Key::new(root))
    }

    #[test]
    fn an_android_keystore_slot_unlocks_the_vault() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let vault_id = session.vault_id();
        let enrollment = session.begin_android_keystore_slot().expect("begin");
        let (nonce, wrapped) = keystore_wrap(&enrollment.aad, enrollment.root_secret.expose());
        session
            .finish_android_keystore_slot(nonce, wrapped)
            .expect("finish");
        drop(session);

        let material = android_keystore_material(&root_dir).expect("material");
        assert_eq!(material.len(), 1);
        let root = keystore_unwrap(&material[0]).expect("the wrap opens under the stored AAD");
        assert_eq!(
            unlock_with_android_keystore(&root_dir, &root, 1)
                .expect("unlock")
                .vault_id(),
            vault_id
        );
    }

    #[test]
    fn a_damaged_catalog_is_not_reported_as_a_wrong_keystore_key() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let catalog = root_dir.catalog(
            &session.descriptor.object_store.opaque_root_path_id,
            &session.descriptor.catalog.opaque_catalog_path_id,
        );
        let enrollment = session.begin_android_keystore_slot().expect("begin");
        let (nonce, wrapped) = keystore_wrap(&enrollment.aad, enrollment.root_secret.expose());
        session
            .finish_android_keystore_slot(nonce, wrapped)
            .expect("finish");
        drop(session);
        let material = android_keystore_material(&root_dir).expect("material");
        let root = keystore_unwrap(&material[0]).expect("root");
        std::fs::remove_file(&catalog).expect("remove the catalog");
        std::fs::create_dir(&catalog).expect("block the catalog path");

        assert_ne!(
            rejection(unlock_with_android_keystore(&root_dir, &root, 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    #[test]
    fn a_root_that_is_not_the_vault_root_is_the_same_external_result() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let enrollment = session.begin_android_keystore_slot().expect("begin");
        let (nonce, wrapped) = keystore_wrap(&enrollment.aad, enrollment.root_secret.expose());
        session
            .finish_android_keystore_slot(nonce, wrapped)
            .expect("finish");
        drop(session);

        let other: Key = random::secret::<32>().expect("secret");
        assert_eq!(
            rejection(unlock_with_android_keystore(&root_dir, &other, 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    #[test]
    fn a_vault_with_no_keystore_slot_is_never_opened_by_a_root() {
        let root_dir = scratch();
        let session = make(&root_dir);
        drop(session);
        let material = android_keystore_material(&root_dir).expect("material");
        assert!(material.is_empty());
        let any: Key = random::secret::<32>().expect("secret");
        assert_eq!(
            rejection(unlock_with_android_keystore(&root_dir, &any, 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    #[test]
    fn the_stored_aad_is_the_one_the_wrap_received() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let enrollment = session.begin_android_keystore_slot().expect("begin");
        let (nonce, wrapped) = keystore_wrap(&enrollment.aad, enrollment.root_secret.expose());
        session
            .finish_android_keystore_slot(nonce, wrapped)
            .expect("finish");
        drop(session);

        let material = android_keystore_material(&root_dir).expect("material");
        assert_eq!(material[0].aad, enrollment.aad);
        assert_eq!(material[0].alias, enrollment.alias);
        let mut forged = KeystoreUnlockMaterial {
            alias: material[0].alias.clone(),
            aad: material[0].aad.clone(),
            gcm_nonce: material[0].gcm_nonce,
            wrapped_root_secret: material[0].wrapped_root_secret,
        };
        forged.aad[0] ^= 0x01;
        assert!(keystore_unwrap(&forged).is_none());
    }

    #[test]
    fn a_wrap_that_was_never_begun_is_refused() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        assert_eq!(
            rejection(
                session.finish_android_keystore_slot([0u8; GCM_NONCE_LEN], [0u8; WRAPPED_KEY_LEN])
            ),
            ChurStatus::Conflict
        );
    }

    #[test]
    fn only_one_identity_can_hold_a_device_slot() {
        let root_dir = scratch();
        let mut first = make(&root_dir);
        let enrollment = first.begin_android_keystore_slot().expect("begin");
        let (nonce, wrapped) = keystore_wrap(&enrollment.aad, enrollment.root_secret.expose());
        first
            .finish_android_keystore_slot(nonce, wrapped)
            .expect("finish");
        let enrollment = first.begin_android_keystore_slot().expect("replace");
        let (nonce, wrapped) = keystore_wrap(&enrollment.aad, enrollment.root_secret.expose());
        first
            .finish_android_keystore_slot(nonce, wrapped)
            .expect("finish the replacement");
        drop(first);

        let mut second = create(&root_dir, b"the other identity", 1)
            .expect("create")
            .activate()
            .expect("activate");
        let before = second.slots().len();
        assert_eq!(
            rejection(second.begin_android_keystore_slot().map(|_| ())),
            ChurStatus::PlatformKeyUnavailable
        );
        let item = random::id().expect("id");
        assert_eq!(
            rejection(second.add_apple_keychain_slot(item).map(|_| ())),
            ChurStatus::PlatformKeyUnavailable
        );
        assert_eq!(second.slots().len(), before);
        drop(second);

        let material = android_keystore_material(&root_dir).expect("material");
        assert_eq!(material.len(), 2);
    }

    #[test]
    fn a_legacy_install_with_two_device_slots_can_still_replace_each() {
        let root_dir = scratch();
        let mut first = make(&root_dir);
        let enrollment = first.begin_android_keystore_slot().expect("begin");
        let (nonce, wrapped) = keystore_wrap(&enrollment.aad, enrollment.root_secret.expose());
        first
            .finish_android_keystore_slot(nonce, wrapped)
            .expect("finish");

        let mut second = create(&root_dir, b"the other identity", 1)
            .expect("create")
            .activate()
            .expect("activate");
        let slot_id = random::id().expect("id");
        let generation = second.next_slot_generation(SlotType::AndroidKeystore);
        let binding = SlotBinding::v1(
            second.vault_id(),
            slot_id,
            SlotType::AndroidKeystore,
            generation,
        );
        let alias = random::array::<KEYSTORE_ALIAS_LEN>()
            .expect("alias")
            .to_vec();
        let body =
            AndroidKeystoreSlotBody::new(&binding, alias, [1; GCM_NONCE_LEN], [2; WRAPPED_KEY_LEN])
                .expect("body");
        let legacy = KeySlotDescriptor::v1(
            slot_id,
            SlotType::AndroidKeystore,
            generation,
            body.encode(),
        )
        .expect("slot");
        second
            .commit_slots(|slots| slots.push(legacy))
            .expect("commit the legacy slot");

        second
            .begin_android_keystore_slot()
            .expect("the second identity replaces its slot");
        first
            .begin_android_keystore_slot()
            .expect("the first identity replaces its slot");
        second
            .add_apple_keychain_slot(random::id().expect("id"))
            .expect("a second family in the same identity");
    }

    #[test]
    fn a_pending_device_slot_cannot_displace_another_identity() {
        let root = scratch();
        let mut first = make(&root);
        let mut second = create(&root, b"the other identity", 1)
            .unwrap()
            .activate()
            .unwrap();
        let pending = first.begin_android_keystore_slot().unwrap();
        let (nonce, wrapped) = keystore_wrap(&pending.aad, pending.root_secret.expose());
        let before = first.slots();
        second
            .add_apple_keychain_slot(random::id().unwrap())
            .unwrap();
        assert_eq!(
            rejection(first.finish_android_keystore_slot(nonce, wrapped)),
            ChurStatus::PlatformKeyUnavailable
        );
        assert_eq!(first.slots(), before);
        assert!(android_keystore_material(&root).unwrap().is_empty());
        drop((first, second));
        std::fs::remove_dir_all(root.base()).unwrap();
    }

    #[test]
    fn an_unreadable_entry_blocks_a_first_device_enrollment() {
        let root_dir = scratch();
        drop(make(&root_dir));
        let mut second = create(&root_dir, b"the other identity", 1)
            .expect("create")
            .activate()
            .expect("activate");
        let other = root_dir
            .registry_names()
            .expect("names")
            .into_iter()
            .find(|name| *name != second.entry_name)
            .expect("the first entry");
        let path = root_dir.registry_entry(&other);
        std::fs::remove_file(&path).expect("remove");
        std::fs::create_dir(&path).expect("directory");
        assert_eq!(
            rejection(second.begin_android_keystore_slot()),
            ChurStatus::PlatformKeyUnavailable
        );
        assert_eq!(
            rejection(second.add_apple_keychain_slot(random::id().unwrap())),
            ChurStatus::PlatformKeyUnavailable
        );
    }

    #[test]
    fn a_new_or_changed_password_needs_twelve_characters() {
        let root_dir = scratch();
        assert_eq!(
            rejection(create(&root_dir, b"1234a", 1)),
            ChurStatus::InvalidInput
        );
        assert_eq!(
            rejection(create(
                &root_dir,
                "\u{e9}\u{e9}\u{e9}\u{e9}\u{e9}\u{e9}abcde".as_bytes(),
                1
            )),
            ChurStatus::InvalidInput
        );
        let mut session = create(&root_dir, b"123456789012", 1)
            .expect("a 12-digit PIN")
            .activate()
            .expect("activate");
        assert_eq!(
            rejection(session.replace_password(b"short", Argon2Params::v1_default())),
            ChurStatus::InvalidInput
        );
        session
            .replace_password(b"a longer passphrase", Argon2Params::v1_default())
            .expect("change");
        drop(session);
        assert_eq!(
            rejection(unlock_with_password(&root_dir, b"short", 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    #[test]
    fn a_malformed_keystore_slot_does_not_hide_the_others() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let vault_id = session.vault_id();
        let generation = session.next_slot_generation(SlotType::AndroidKeystore);
        let damaged = KeySlotDescriptor::v1(
            random::id().expect("id"),
            SlotType::AndroidKeystore,
            generation,
            vec![0xff; 96],
        )
        .expect("slot");
        session
            .commit_slots(|slots| slots.push(damaged))
            .expect("commit the damaged slot");
        let enrollment = session.begin_android_keystore_slot().expect("begin");
        let (nonce, wrapped) = keystore_wrap(&enrollment.aad, enrollment.root_secret.expose());
        session
            .finish_android_keystore_slot(nonce, wrapped)
            .expect("finish");
        drop(session);

        let material = android_keystore_material(&root_dir).expect("material");
        assert_eq!(material.len(), 1, "the damaged body is skipped");
        let root = keystore_unwrap(&material[0]).expect("the good slot unwraps");
        assert_eq!(
            unlock_with_android_keystore(&root_dir, &root, 1)
                .expect("unlock")
                .vault_id(),
            vault_id
        );
    }

    #[test]
    fn an_identity_with_no_device_slot_does_not_block_another() {
        let root_dir = scratch();
        drop(make(&root_dir));
        let mut second = create(&root_dir, b"the other identity", 1)
            .expect("create")
            .activate()
            .expect("activate");
        let item = random::id().expect("id");
        second.add_apple_keychain_slot(item).expect("slot");
    }

    #[test]
    fn an_abandoned_enrollment_leaves_the_descriptor_alone() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let before = session.slots().len();
        session.begin_android_keystore_slot().expect("begin");
        drop(session);

        assert!(
            android_keystore_material(&root_dir)
                .expect("material")
                .is_empty()
        );
        let reopened = unlock_with_password(&root_dir, PASSWORD, 1).expect("unlock");
        assert_eq!(reopened.slots().len(), before);
    }

    #[test]
    fn the_last_portable_slot_cannot_be_removed() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let item = random::id().expect("id");
        session.add_apple_keychain_slot(item).expect("slot");
        let password_slot = session
            .descriptor
            .password_slot()
            .expect("a password slot")
            .slot_id;
        assert_eq!(
            rejection(session.remove_slot(&password_slot)),
            ChurStatus::Conflict,
            "removing the last portable slot left no verified recovery path"
        );
        session.add_recovery_slot().expect("recovery");
        session.remove_slot(&password_slot).expect("now removable");
    }

    #[test]
    fn a_password_replacement_verifies_before_the_old_slot_goes() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        session
            .replace_password(b"a new password", Argon2Params::v1_default())
            .expect("replace");
        drop(session);
        assert!(
            unlock_with_password(&root_dir, b"a new password", 1)
                .expect("unlock")
                .is_unlocked()
        );
        assert_eq!(
            rejection(unlock_with_password(&root_dir, PASSWORD, 1)),
            ChurStatus::AuthenticationFailed
        );
    }

    #[test]
    fn a_slot_change_advances_the_descriptor_generation() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        assert_eq!(session.descriptor.descriptor_generation, 1);
        session.add_recovery_slot().expect("recovery");
        assert_eq!(session.descriptor.descriptor_generation, 2);
    }

    #[test]
    fn a_v1_store_raises_its_container_ceiling_once_and_keeps_it() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        assert_eq!(session.descriptor.object_store.container_version_ceiling, 2);

        let mut old = session.descriptor.clone();
        old.descriptor_generation += 1;
        old.object_store.container_version_ceiling = 1;
        session
            .commit_descriptor(old, sync_directory)
            .expect("record a v1 ceiling");
        let generation = session.descriptor.descriptor_generation;

        session.admit_container_version(1).expect("v1 is admitted");
        assert_eq!(session.descriptor.descriptor_generation, generation);
        session
            .admit_container_version(2)
            .expect("raise the ceiling");
        assert_eq!(session.descriptor.object_store.container_version_ceiling, 2);
        assert_eq!(session.descriptor.descriptor_generation, generation + 1);
        session
            .admit_container_version(2)
            .expect("already admitted");
        assert_eq!(session.descriptor.descriptor_generation, generation + 1);
        drop(session);

        let reopened = unlock_with_password(&root_dir, PASSWORD, 2).expect("unlock");
        assert_eq!(
            reopened.descriptor.object_store.container_version_ceiling,
            2
        );
    }

    #[test]
    fn a_substituted_catalog_file_fails_at_unlock() {
        let first = scratch();
        let second = scratch();
        let session = make(&first);
        let store = session.object_store_id();
        let catalog_id = session.descriptor.catalog.opaque_catalog_path_id;
        drop(session);

        let stranger = make(&second);
        let other_store = stranger.object_store_id();
        let other_catalog = stranger.descriptor.catalog.opaque_catalog_path_id;
        drop(stranger);

        std::fs::copy(
            second.catalog(&other_store, &other_catalog),
            first.catalog(&store, &catalog_id),
        )
        .expect("substitute the catalog");
        assert_eq!(
            rejection(unlock_with_password(&first, PASSWORD, 1)),
            ChurStatus::VaultCorrupt,
            "a catalog from another vault opened"
        );
    }

    #[test]
    fn lock_closes_the_catalog_and_clears_the_scratch_directory() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let scratch_dir = root_dir.scratch(&session.object_store_id());
        std::fs::write(scratch_dir.join("aabbccdd"), b"decoded frame").expect("scratch");
        assert!(session.is_unlocked());

        session.lock().expect("lock");
        assert!(!session.is_unlocked());
        assert_eq!(
            rejection(session.catalog()),
            ChurStatus::VaultLocked,
            "the catalog survived the lock"
        );
        let remaining = std::fs::read_dir(&scratch_dir).expect("read").count();
        assert_eq!(remaining, 0, "a scratch entry survived the lock");
    }

    #[test]
    fn failed_generation_recording_still_releases_lock_and_clears_scratch() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let scratch_dir = root_dir.scratch(&session.object_store_id());
        std::fs::write(scratch_dir.join("aabbccdd"), b"decoded frame").expect("scratch");
        session.descriptor.catalog.catalog_generation = 0;
        session.descriptor.descriptor_generation = u64::MAX;

        assert_eq!(rejection(session.lock()), ChurStatus::VaultCorrupt);
        assert!(!session.is_unlocked());
        assert!(session.descriptor_lock.is_none());
        assert_eq!(std::fs::read_dir(&scratch_dir).expect("read").count(), 0);
    }

    #[test]
    fn locking_twice_is_not_a_failure() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        session.lock().expect("lock");
        session.lock().expect("lock again");
    }

    #[test]
    fn a_locked_session_mints_no_credential() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        session.lock().expect("lock");
        assert!(!session.is_unlocked());
        assert_eq!(
            rejection(session.add_recovery_slot()),
            ChurStatus::VaultLocked,
            "a locked session minted a recovery secret"
        );
        assert_eq!(
            rejection(session.begin_android_keystore_slot()),
            ChurStatus::VaultLocked,
            "a locked session handed out the vault root"
        );
        assert_eq!(
            rejection(session.root_secret()),
            ChurStatus::VaultLocked,
            "a locked session released the root"
        );
    }

    #[test]
    fn a_descriptor_that_fails_the_parser_is_skipped_without_a_credential() {
        let root_dir = scratch();
        drop(make(&root_dir));
        let damaged = RegistryName::random().expect("name");
        std::fs::write(root_dir.registry_entry(&damaged), b"not a descriptor").expect("write");
        assert!(unlock_with_password(&root_dir, PASSWORD, 1).is_ok());
    }

    #[test]
    fn the_catalog_of_a_new_vault_is_installed_and_empty() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let result = page(
            session.catalog().expect("catalog"),
            &ObjectQuery::timeline(),
        )
        .expect("page");
        assert!(result.objects.is_empty());
        assert_eq!(result.total_count, 0);
    }
    #[test]
    fn an_authenticated_v8_vault_migrates_to_v9_and_keeps_media_tables() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        session.catalog().expect("catalog").transaction(|tx| {
            tx.execute_batch("DROP TABLE IF EXISTS sharing_issuer_marks; DROP TABLE IF EXISTS trusted_time; DROP TABLE IF EXISTS playback_positions; DROP TABLE IF EXISTS own_sync_pending_album_memberships; DROP TABLE IF EXISTS content_index; DROP TABLE private_note_search; DROP TABLE private_note_history_files; DROP TABLE private_note_history_blobs; DROP TABLE private_note_history; DROP TABLE private_note_organization; DROP TABLE private_note_attachments; DROP TABLE private_notes; UPDATE vault_state SET catalog_format_version=8;")
                .expect("historical v8 fixture"); Ok(())
        }).expect("v8 catalog");
        let mut descriptor = session.descriptor.clone();
        descriptor.descriptor_generation += 1;
        descriptor.catalog.catalog_format_version =
            chur_format::constants::CATALOG_FORMAT_VERSION_V8;
        install_authenticated_descriptor(
            &session.root_dir,
            &session.entry_name,
            &descriptor,
            session.root_secret().expect("root"),
        )
        .expect("authenticated v8 descriptor");
        drop(session);
        let mut reopened =
            unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("v8 migration");
        assert_eq!(
            reopened.descriptor.catalog.catalog_format_version,
            CATALOG_FORMAT_VERSION_V19
        );
        let note = crate::notes::save(
            reopened.catalog().expect("catalog"),
            None,
            0,
            "title",
            "body",
            false,
            crate::notes::NoteFormat::PlainText,
            1_700_000_001_000,
        )
        .expect("save");
        let id = note.id;
        drop(note);
        reopened.lock().expect("lock");
        drop(reopened);
        let reopened =
            unlock_with_password(&root_dir, PASSWORD, 1_700_000_002_000).expect("reopen");
        assert_eq!(
            crate::notes::get(reopened.catalog_ref().expect("catalog"), &id)
                .expect("durable")
                .body,
            "body"
        );
    }
    #[test]
    fn a_v8_to_v9_migration_resumes_on_either_side_of_the_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            session.catalog().expect("catalog").transaction(|tx| {
                tx.execute_batch("DROP TABLE IF EXISTS sharing_issuer_marks; DROP TABLE IF EXISTS trusted_time; DROP TABLE IF EXISTS playback_positions; DROP TABLE IF EXISTS own_sync_pending_album_memberships; DROP TABLE IF EXISTS content_index; DROP TABLE private_note_search; DROP TABLE private_note_history_files; DROP TABLE private_note_history_blobs; DROP TABLE private_note_history; DROP TABLE private_note_organization; DROP TABLE private_note_attachments; DROP TABLE private_notes; UPDATE vault_state SET catalog_format_version=8;").expect("v8 fixture"); Ok(())
            }).expect("fixture");
            let mut source = session.descriptor.clone();
            source.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V8;
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V9, 8);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("migrating descriptor");
            if sql_committed {
                schema::migrate_v8_to_v9(session.catalog().expect("catalog")).expect("SQL commit");
            }
            drop(session);
            let reopened =
                unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("resume");
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert!(reopened.descriptor.migration.is_none());
            assert!(
                crate::notes::page(
                    reopened.catalog_ref().expect("catalog"),
                    "",
                    false,
                    50,
                    None
                )
                .expect("notes table")
                .notes
                .is_empty()
            );
        }
    }
    #[test]
    fn a_v13_workspace_migration_resumes_before_and_after_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            let note = crate::notes::save(
                session.catalog().expect("catalog"),
                None,
                0,
                "Legacy",
                "# exact",
                false,
                crate::notes::NoteFormat::Markdown,
                1_700_000_000_000,
            )
            .expect("note");
            session.catalog().expect("catalog").connection().execute_batch("DROP TABLE IF EXISTS sharing_issuer_marks; DROP TABLE IF EXISTS trusted_time; DROP TABLE IF EXISTS playback_positions; DROP TABLE private_note_history_files; DROP TABLE private_note_history_blobs; DROP TABLE private_note_history; DROP TABLE private_note_organization; UPDATE vault_state SET catalog_format_version=13;").expect("v13 fixture");
            let mut source = session.descriptor.clone();
            source.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V13;
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V14, 13);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("descriptor");
            if sql_committed {
                schema::migrate_v13_to_v14(session.catalog().expect("catalog"))
                    .expect("SQL commit");
            }
            drop(session);
            let mut reopened =
                unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("resume");
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert_eq!(
                crate::notes::get(reopened.catalog_ref().expect("catalog"), &note.id)
                    .expect("note")
                    .body,
                "# exact"
            );
            let n = crate::note_workspace::set_organization(
                reopened.catalog().expect("catalog"),
                &note.id,
                note.revision,
                "Folder",
                &["tag"],
                1_700_000_001_000,
            )
            .expect("organization");
            reopened.lock().expect("lock");
            drop(reopened);
            let reopened = unlock_with_password(&root_dir, PASSWORD, 1_700_000_002_000)
                .expect("reopen encrypted workspace");
            assert_eq!(
                crate::note_workspace::get_organization(
                    reopened.catalog_ref().expect("catalog"),
                    &n.id
                )
                .expect("organization")
                .folder,
                "Folder"
            );
            assert_eq!(
                crate::note_workspace::history(reopened.catalog_ref().expect("catalog"), &n.id)
                    .expect("history")[0]
                    .note
                    .body,
                "# exact"
            );
        }
    }

    #[test]
    fn a_v12_attachment_migration_resumes_before_and_after_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            let note = crate::notes::save(
                session.catalog().expect("catalog"),
                None,
                0,
                "Legacy",
                "# source",
                false,
                crate::notes::NoteFormat::Markdown,
                1_700_000_000_000,
            )
            .expect("note");
            session.catalog().expect("catalog").connection().execute_batch("DROP TABLE IF EXISTS sharing_issuer_marks; DROP TABLE IF EXISTS trusted_time; DROP TABLE IF EXISTS playback_positions; DROP TABLE private_note_history_files; DROP TABLE private_note_history_blobs; DROP TABLE private_note_history; DROP TABLE private_note_organization; DROP TABLE private_note_attachments; UPDATE vault_state SET catalog_format_version=12;").expect("v12");
            let mut source = session.descriptor.clone();
            source.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V12;
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V13, 12);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("descriptor");
            if sql_committed {
                schema::migrate_v12_to_v13(session.catalog().expect("catalog"))
                    .expect("SQL commit");
            }
            drop(session);
            let reopened =
                unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000).expect("resume");
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert!(reopened.descriptor.migration.is_none());
            let n = crate::notes::get(reopened.catalog_ref().expect("catalog"), &note.id)
                .expect("note");
            assert_eq!(n.body, note.body);
            assert_eq!(n.revision, note.revision);
            assert_eq!(n.attachment_count, 0);
        }
    }

    #[test]
    fn a_v11_note_format_migration_resumes_before_and_after_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            let note = crate::notes::save(
                session.catalog().expect("catalog"),
                None,
                0,
                "Legacy",
                "# literal source",
                true,
                crate::notes::NoteFormat::PlainText,
                1_700_000_000_000,
            )
            .expect("note");
            session.catalog().expect("catalog").connection().execute_batch("DROP TABLE IF EXISTS sharing_issuer_marks; DROP TABLE IF EXISTS trusted_time; DROP TABLE IF EXISTS playback_positions; DROP TABLE private_note_history_files; DROP TABLE private_note_history_blobs; DROP TABLE private_note_history; DROP TABLE private_note_organization; DROP TABLE private_note_attachments; ALTER TABLE private_notes DROP COLUMN format; UPDATE vault_state SET catalog_format_version=11;").expect("v11 catalog");
            let mut source = session.descriptor.clone();
            source.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V11;
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V12, 11);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("authenticated descriptor");
            if sql_committed {
                schema::migrate_v11_to_v12(session.catalog().expect("catalog"))
                    .expect("SQL commit");
            }
            drop(session);
            let reopened = unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000)
                .expect("resume note format migration");
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert!(reopened.descriptor.migration.is_none());
            let restored = crate::notes::get(reopened.catalog_ref().expect("catalog"), &note.id)
                .expect("legacy note");
            assert_eq!(restored.format, crate::notes::NoteFormat::PlainText);
            assert_eq!(restored.body, "# literal source");
            assert_eq!(restored.revision, note.revision);
        }
    }

    #[test]
    fn a_v10_to_v11_migration_resumes_before_and_after_the_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            session
                .catalog()
                .expect("catalog")
                .connection()
                .execute_batch(
                    "DROP TABLE IF EXISTS sharing_issuer_marks; DROP TABLE IF EXISTS trusted_time; DROP TABLE IF EXISTS playback_positions; DROP TABLE private_note_history_files; DROP TABLE private_note_history_blobs; DROP TABLE private_note_history; DROP TABLE private_note_organization; DROP TABLE private_note_attachments; ALTER TABLE private_notes DROP COLUMN format; DROP TABLE own_sync_pending_album_memberships;
                 UPDATE vault_state SET catalog_format_version = 10;",
                )
                .expect("v10 catalog");
            let mut source = session.descriptor.clone();
            source.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V10;
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V11, 10);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().expect("root"),
            )
            .expect("authenticated migrating descriptor");
            if sql_committed {
                schema::migrate_v10_to_v11(session.catalog().expect("catalog"))
                    .expect("SQL commit");
            }
            drop(session);
            let reopened = unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000)
                .expect("resume album intent migration");
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert!(reopened.descriptor.migration.is_none());
            let count: i64 = reopened
                .catalog_ref()
                .expect("catalog")
                .connection()
                .query_row(
                    "SELECT count(*) FROM own_sync_pending_album_memberships",
                    [],
                    |row| row.get(0),
                )
                .expect("pending table");
            assert_eq!(count, 0);
        }
    }

    #[test]
    fn restore_prepares_v10_and_preserves_current_v15_without_an_implicit_future_downgrade() {
        let root_dir = scratch();
        let mut session = make(&root_dir);
        let descriptor = session.descriptor.clone();
        assert!(
            !prepare_restored_catalog(session.catalog().expect("catalog"), &descriptor)
                .expect("current restore")
        );
        session
            .catalog()
            .expect("catalog")
            .connection()
            .execute_batch(
                "DROP TABLE IF EXISTS sharing_issuer_marks; DROP TABLE IF EXISTS trusted_time; DROP TABLE IF EXISTS playback_positions; DROP TABLE private_note_history_files; DROP TABLE private_note_history_blobs; DROP TABLE private_note_history; DROP TABLE private_note_organization; DROP TABLE private_note_attachments; ALTER TABLE private_notes DROP COLUMN format; DROP TABLE own_sync_pending_album_memberships;
             UPDATE vault_state SET catalog_format_version = 10;",
            )
            .expect("v10 restore fixture");
        let mut legacy = descriptor.clone();
        legacy.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V10;
        assert!(
            prepare_restored_catalog(session.catalog().expect("catalog"), &legacy)
                .expect("v10 restore migration")
        );
        assert_eq!(
            schema::recorded_version(session.catalog().expect("catalog").connection())
                .expect("version"),
            Some(CATALOG_FORMAT_VERSION_V19)
        );
        session
            .catalog()
            .expect("catalog")
            .connection()
            .execute("UPDATE vault_state SET catalog_format_version = 20", [])
            .expect("future catalog fixture");
        assert_eq!(
            rejection(prepare_restored_catalog(
                session.catalog().expect("catalog"),
                &descriptor
            )),
            ChurStatus::MigrationRequired
        );
        assert_eq!(
            schema::recorded_version(session.catalog().expect("catalog").connection())
                .expect("version"),
            Some(20)
        );
    }

    #[test]
    fn a_v9_to_v10_migration_resumes_before_and_after_the_sql_commit() {
        for sql_committed in [false, true] {
            let root_dir = scratch();
            let mut session = make(&root_dir);
            session.catalog().unwrap().transaction(|tx|{tx.execute_batch("DROP TABLE IF EXISTS sharing_issuer_marks; DROP TABLE IF EXISTS trusted_time; DROP TABLE IF EXISTS playback_positions; DROP TABLE private_note_history_files; DROP TABLE private_note_history_blobs; DROP TABLE private_note_history; DROP TABLE private_note_organization; DROP TABLE private_note_attachments; ALTER TABLE private_notes DROP COLUMN format; DROP TABLE own_sync_pending_album_memberships; DROP TABLE content_index; UPDATE vault_state SET catalog_format_version=9;").unwrap();Ok(())}).unwrap();
            let mut source = session.descriptor.clone();
            source.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V9;
            let migrating = migrating_descriptor(&source, CATALOG_FORMAT_VERSION_V10, 9);
            install_authenticated_descriptor(
                &root_dir,
                &session.entry_name,
                &migrating,
                session.root_secret().unwrap(),
            )
            .unwrap();
            if sql_committed {
                schema::migrate_v9_to_v10(session.catalog().unwrap()).unwrap();
            }
            drop(session);
            let reopened = unlock_with_password(&root_dir, PASSWORD, 1_700_000_001_000)
                .expect("resume content migration");
            assert_eq!(
                reopened.descriptor.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V19
            );
            assert_eq!(reopened.descriptor.state, VaultState::Active);
            assert!(reopened.descriptor.migration.is_none());
            assert!(
                crate::content_index::candidates(reopened.catalog_ref().unwrap(), None, 100, false)
                    .unwrap()
                    .is_empty()
            );
        }
    }
}
