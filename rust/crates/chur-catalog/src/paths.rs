use std::path::{Path, PathBuf};

use chur_core::{Id, Result, bail, ensure};

pub const REGISTRY_SUFFIX: &str = ".vd";

pub const REGISTRY_TEMP_SUFFIX: &str = ".vd.tmp";

pub const REGISTRY_NAME_LEN: usize = 32;

pub const REGISTRY_MAX: usize = 2;

#[derive(Debug, Clone)]
pub struct VaultRoot {
    base: PathBuf,
}

impl VaultRoot {
    #[must_use]
    pub fn new(base: impl Into<PathBuf>) -> Self {
        Self { base: base.into() }
    }

    #[must_use]
    pub fn base(&self) -> &Path {
        &self.base
    }

    #[must_use]
    pub fn registry(&self) -> PathBuf {
        self.base.join("registry")
    }

    #[must_use]
    pub fn vaults(&self) -> PathBuf {
        self.base.join("vaults")
    }

    #[must_use]
    pub fn vault(&self, root_path_id: &Id) -> PathBuf {
        self.vaults().join(hex(root_path_id))
    }

    #[must_use]
    pub fn catalog(&self, root_path_id: &Id, catalog_path_id: &Id) -> PathBuf {
        self.vault(root_path_id)
            .join(format!("{}.db", hex(catalog_path_id)))
    }

    #[must_use]
    pub fn objects(&self, root_path_id: &Id) -> PathBuf {
        self.vault(root_path_id).join("objects")
    }

    #[must_use]
    pub fn incoming(&self, root_path_id: &Id) -> PathBuf {
        self.vault(root_path_id).join("incoming")
    }

    #[must_use]
    pub fn quarantine(&self, root_path_id: &Id) -> PathBuf {
        self.vault(root_path_id).join("quarantine")
    }

    #[must_use]
    pub fn scratch(&self, root_path_id: &Id) -> PathBuf {
        self.vault(root_path_id).join("scratch")
    }

    #[must_use]
    pub fn sync_staging(&self, root_path_id: &Id) -> PathBuf {
        self.vault(root_path_id).join("sync-staging")
    }

    #[must_use]
    pub fn sync_inbox(&self, vault_id: &Id) -> PathBuf {
        self.base.join("sync-staging").join(hex(vault_id))
    }

    #[must_use]
    pub fn container(&self, root_path_id: &Id, container_path_id: &Id) -> PathBuf {
        let name = hex(container_path_id);
        self.objects(root_path_id).join(&name[..2]).join(&name[2..])
    }

    #[must_use]
    pub fn temporary_container(&self, root_path_id: &Id, temp_path_id: &Id) -> PathBuf {
        self.incoming(root_path_id).join(hex(temp_path_id))
    }

    #[must_use]
    pub fn registry_entry(&self, entry_name: &RegistryName) -> PathBuf {
        self.registry()
            .join(format!("{}{REGISTRY_SUFFIX}", entry_name.0))
    }

    #[must_use]
    pub fn registry_temporary(&self, entry_name: &RegistryName) -> PathBuf {
        self.registry()
            .join(format!("{}{REGISTRY_TEMP_SUFFIX}", entry_name.0))
    }

    pub fn prepare(&self, root_path_id: &Id) -> Result<DirectoryClaim> {
        let vault = self.vault(root_path_id);
        for directory in [self.registry(), self.vaults()] {
            std::fs::create_dir_all(&directory).map_err(|_| {
                chur_core::err!(IoFailure, "a vault directory could not be created")
            })?;
        }
        std::fs::create_dir(&vault)
            .map_err(|_| chur_core::err!(IoFailure, "a fresh vault directory is required"))?;
        let claim = DirectoryClaim::take(&vault)?;
        std::fs::File::create_new(vault.join(".preparing")).map_err(|_| {
            chur_core::err!(IoFailure, "the preparation marker could not be created")
        })?;
        sync_directory(&vault)?;
        for directory in [
            self.objects(root_path_id),
            self.incoming(root_path_id),
            self.quarantine(root_path_id),
            self.scratch(root_path_id),
            self.sync_staging(root_path_id),
        ] {
            std::fs::create_dir_all(&directory).map_err(|_| {
                chur_core::err!(IoFailure, "a vault directory could not be created")
            })?;
        }
        Ok(claim)
    }

    pub fn finish_preparation(&self, id: &Id) -> Result<()> {
        let directory = self.vault(id);
        std::fs::remove_file(directory.join(".preparing")).map_err(|_| {
            chur_core::err!(IoFailure, "the preparation marker could not be removed")
        })?;
        sync_directory(&directory)
    }

    pub fn registry_names(&self) -> Result<Vec<RegistryName>> {
        let directory = self.registry();
        let listing = match std::fs::read_dir(&directory) {
            Ok(listing) => listing,
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(Vec::new()),
            Err(_) => bail!(IoFailure, "the registry could not be read"),
        };
        let mut names = Vec::new();
        for entry in listing {
            let entry = entry
                .map_err(|_| chur_core::err!(IoFailure, "a registry entry could not be read"))?;
            let Ok(name) = entry.file_name().into_string() else {
                continue;
            };
            let Some(stem) = name.strip_suffix(REGISTRY_SUFFIX) else {
                continue;
            };
            if let Some(parsed) = RegistryName::parse(stem) {
                names.push(parsed);
            }
        }
        names.sort_by(|left, right| left.0.cmp(&right.0));
        ensure!(
            names.len() <= REGISTRY_MAX,
            ResourceLimitExceeded,
            "the registry holds more than the two entries §11 admits"
        );
        Ok(names)
    }

    pub fn sweep_temporary(&self) -> Result<usize> {
        let directory = self.registry();
        let listing = match std::fs::read_dir(&directory) {
            Ok(listing) => listing,
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(0),
            Err(_) => bail!(IoFailure, "the registry could not be read"),
        };
        let _registry_claim = match DirectoryClaim::take(&directory) {
            Ok(claim) => claim,
            Err(error) if error.status() == chur_core::ChurStatus::Conflict => return Ok(0),
            Err(error) => return Err(error),
        };
        let mut removed = 0;
        for entry in listing {
            let entry = entry
                .map_err(|_| chur_core::err!(IoFailure, "a registry entry could not be read"))?;
            let Ok(name) = entry.file_name().into_string() else {
                continue;
            };
            if name.ends_with(REGISTRY_TEMP_SUFFIX) {
                std::fs::remove_file(entry.path()).map_err(|_| {
                    chur_core::err!(IoFailure, "a temporary descriptor could not be removed")
                })?;
                removed += 1;
            }
        }
        Ok(removed)
    }
}

pub fn sync_directory(path: &Path) -> Result<()> {
    let directory = std::fs::File::open(path)
        .map_err(|_| chur_core::err!(IoFailure, "a directory could not be opened for a sync"))?;
    match directory.sync_all() {
        Ok(()) => Ok(()),
        Err(error) if sync_is_unsupported(&error) => Ok(()),
        Err(_) => Err(chur_core::err!(
            IoFailure,
            "a directory could not be made durable"
        )),
    }
}

#[cfg(any(target_os = "linux", target_os = "android"))]
const SYNC_UNSUPPORTED: &[i32] = &[22, 95];
#[cfg(target_vendor = "apple")]
const SYNC_UNSUPPORTED: &[i32] = &[22, 45, 102];
#[cfg(not(any(target_os = "linux", target_os = "android", target_vendor = "apple")))]
const SYNC_UNSUPPORTED: &[i32] = &[22];

fn sync_is_unsupported(error: &std::io::Error) -> bool {
    error.kind() == std::io::ErrorKind::Unsupported
        || error
            .raw_os_error()
            .is_some_and(|code| SYNC_UNSUPPORTED.contains(&code))
}

const CLAIM_NAME: &str = "lock";

#[must_use = "the directory is claimed only while this value lives"]
pub struct DirectoryClaim(#[expect(dead_code)] std::fs::File);

impl DirectoryClaim {
    pub fn take(directory: &Path) -> Result<Self> {
        let file = std::fs::OpenOptions::new()
            .write(true)
            .create(true)
            .truncate(false)
            .open(directory.join(CLAIM_NAME))
            .map_err(|_| chur_core::err!(IoFailure, "the vault directory could not be claimed"))?;
        file.try_lock().map_err(|error| match error {
            std::fs::TryLockError::WouldBlock => {
                chur_core::err!(Conflict, "the vault directory is claimed by other work")
            }
            std::fs::TryLockError::Error(_) => {
                chur_core::err!(IoFailure, "the vault directory could not be claimed")
            }
        })?;
        Ok(Self(file))
    }
}

#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord)]
pub struct RegistryName(String);

impl RegistryName {
    pub fn random() -> Result<Self> {
        let bytes = chur_crypto::random::array::<16>()?;
        let mut name = String::with_capacity(REGISTRY_NAME_LEN);
        for byte in bytes {
            name.push_str(HEX[usize::from(byte >> 4)]);
            name.push_str(HEX[usize::from(byte & 0x0f)]);
        }
        Ok(Self(name))
    }

    #[must_use]
    pub fn parse(value: &str) -> Option<Self> {
        if value.len() != REGISTRY_NAME_LEN {
            return None;
        }
        if !value
            .bytes()
            .all(|byte| byte.is_ascii_digit() || (b'a'..=b'f').contains(&byte))
        {
            return None;
        }
        Some(Self(value.to_owned()))
    }

    #[must_use]
    pub fn as_str(&self) -> &str {
        &self.0
    }
}

const HEX: [&str; 16] = [
    "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "a", "b", "c", "d", "e", "f",
];

fn hex(id: &Id) -> String {
    id.to_hex()
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;
    use chur_crypto::random;

    fn scratch_root() -> VaultRoot {
        let mut path = std::env::temp_dir();
        path.push(format!("chur-paths-{}", random::id().expect("id").to_hex()));
        std::fs::create_dir_all(&path).expect("create");
        VaultRoot::new(path)
    }

    #[test]
    fn a_directory_sync_reports_failures_and_tolerates_only_unsupported() {
        let root = scratch_root();
        sync_directory(root.base()).expect("a real directory syncs");
        assert_eq!(
            sync_directory(&root.base().join("absent"))
                .err()
                .map(|error| error.status()),
            Some(chur_core::ChurStatus::IoFailure)
        );
        assert!(sync_is_unsupported(&std::io::Error::from_raw_os_error(22)));
        assert!(sync_is_unsupported(&std::io::Error::from(
            std::io::ErrorKind::Unsupported
        )));
        assert!(!sync_is_unsupported(&std::io::Error::from_raw_os_error(5)));
        assert!(!sync_is_unsupported(&std::io::Error::from_raw_os_error(28)));
        std::fs::remove_dir_all(root.base()).expect("cleanup");
    }

    #[test]
    fn a_container_path_is_sharded_by_its_first_byte() {
        let root = scratch_root();
        let store = random::id().expect("id");
        let container = Id::new([0xab; 16]).expect("id");
        let path = root.container(&store, &container);
        assert!(path.ends_with("ab/ababababababababababababababab"));
    }

    #[test]
    fn no_path_carries_a_name_that_is_not_hexadecimal() {
        let root = scratch_root();
        let store = random::id().expect("id");
        let paths = [
            root.vault(&store),
            root.catalog(&store, &random::id().expect("id")),
            root.container(&store, &random::id().expect("id")),
            root.temporary_container(&store, &random::id().expect("id")),
        ];
        for path in paths {
            for component in path.strip_prefix(root.base()).expect("under the root") {
                let name = component.to_string_lossy();
                let stem = name.strip_suffix(".db").unwrap_or(&name);
                assert!(
                    matches!(stem, "vaults" | "objects" | "incoming")
                        || stem.bytes().all(|byte| byte.is_ascii_hexdigit()),
                    "{name} is neither a fixed label nor hexadecimal"
                );
            }
        }
    }

    #[test]
    fn a_registry_name_is_exactly_thirty_two_lowercase_hexadecimal_characters() {
        let name = RegistryName::random().expect("name");
        assert_eq!(name.as_str().len(), 32);
        assert!(RegistryName::parse(name.as_str()).is_some());
        for bad in [
            "",
            "0123456789abcdef0123456789abcde",
            "0123456789abcdef0123456789abcdef0",
            "0123456789ABCDEF0123456789abcdef",
            "0123456789abcdef0123456789abcdeg",
        ] {
            assert!(RegistryName::parse(bad).is_none(), "{bad} was accepted");
        }
    }

    #[test]
    fn the_registry_enumerates_in_ascending_filename_order() {
        let root = scratch_root();
        std::fs::create_dir_all(root.registry()).expect("create");
        let names = ["ff".repeat(16), "00".repeat(16), "aa".repeat(16)];
        for name in &names {
            std::fs::write(root.registry().join(format!("{name}.vd")), b"x").expect("write");
        }
        let listed: Vec<String> = root
            .registry_names()
            .err()
            .map(|_| Vec::new())
            .unwrap_or_default();
        assert!(listed.is_empty(), "three entries exceed the §11 cap");

        std::fs::remove_file(root.registry().join(format!("{}.vd", names[0]))).expect("remove");
        let listed = root.registry_names().expect("names");
        assert_eq!(
            listed.iter().map(RegistryName::as_str).collect::<Vec<_>>(),
            vec!["00".repeat(16), "aa".repeat(16)]
        );
    }

    #[test]
    fn a_file_that_is_not_an_entry_is_skipped_and_does_not_count() {
        let root = scratch_root();
        std::fs::create_dir_all(root.registry()).expect("create");
        for name in [
            "not-a-descriptor",
            "0123456789abcdef0123456789abcdef.vd.tmp",
            "README",
        ] {
            std::fs::write(root.registry().join(name), b"x").expect("write");
        }
        let real = RegistryName::random().expect("name");
        std::fs::write(root.registry_entry(&real), b"x").expect("write");
        let listed = root.registry_names().expect("names");
        assert_eq!(listed, vec![real]);
    }

    #[test]
    fn a_temporary_descriptor_is_never_a_candidate_and_is_swept() {
        let root = scratch_root();
        std::fs::create_dir_all(root.registry()).expect("create");
        let name = RegistryName::random().expect("name");
        std::fs::write(root.registry_temporary(&name), b"half written").expect("write");
        assert!(root.registry_names().expect("names").is_empty());
        assert_eq!(root.sweep_temporary().expect("sweep"), 1);
        assert!(!root.registry_temporary(&name).exists());
    }

    #[test]
    fn an_absent_registry_enumerates_as_empty_rather_than_failing() {
        let root = VaultRoot::new(std::env::temp_dir().join("chur-absent-registry-probe"));
        assert!(root.registry_names().expect("names").is_empty());
        assert_eq!(root.sweep_temporary().expect("sweep"), 0);
    }
}
