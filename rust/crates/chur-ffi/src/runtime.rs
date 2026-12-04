use std::path::PathBuf;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

use chur_catalog::paths::VaultRoot;
use chur_core::Result;

pub struct Runtime {
    root: VaultRoot,
    unlocking: Arc<AtomicBool>,
}

impl Runtime {
    pub fn open(root: PathBuf) -> Result<Self> {
        std::fs::create_dir_all(&root)
            .map_err(|_| chur_core::err!(IoFailure, "the runtime root could not be created"))?;
        let root = std::fs::canonicalize(root)
            .map_err(|_| chur_core::err!(IoFailure, "the runtime root could not be resolved"))?;
        let root = VaultRoot::new(root);
        crate::external_archive::sweep_staging(root.base())?;
        root.sweep_temporary()?;
        chur_catalog::vault::sweep_orphaned_directories(&root);
        Ok(Self {
            root,
            unlocking: Arc::new(AtomicBool::new(false)),
        })
    }

    #[must_use]
    pub const fn root(&self) -> &VaultRoot {
        &self.root
    }

    pub fn begin_unlock(&self) -> Option<UnlockGuard> {
        self.unlocking
            .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
            .is_ok()
            .then_some(UnlockGuard(Arc::clone(&self.unlocking)))
    }
}

pub struct UnlockGuard(Arc<AtomicBool>);

impl Drop for UnlockGuard {
    fn drop(&mut self) {
        self.0.store(false, Ordering::Release);
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::expect_used, clippy::panic)]

    use super::*;
    use chur_catalog::vault;

    #[test]
    fn a_second_unlock_conflicts_until_the_first_releases() {
        let mut root = std::env::temp_dir();
        root.push(format!("chur-runtime-{}", std::process::id()));
        std::fs::create_dir_all(&root).expect("create");
        let runtime = Runtime::open(root).expect("open");

        let first = runtime.begin_unlock().expect("the first unlock claims");
        assert!(
            runtime.begin_unlock().is_none(),
            "a second unlock while one is in flight must be refused"
        );
        drop(first);
        assert!(
            runtime.begin_unlock().is_some(),
            "the release of the first unlock frees the runtime"
        );
    }

    #[test]
    fn a_restart_removes_the_directory_of_a_creation_that_never_reached_active() {
        let mut root = std::env::temp_dir();
        root.push(format!("chur-runtime-orphan-{}", std::process::id()));
        std::fs::create_dir_all(&root).expect("create");
        let runtime = Runtime::open(root.clone()).expect("open");
        drop(
            vault::create(runtime.root(), KEPT, 1)
                .expect("create")
                .activate()
                .expect("activate"),
        );
        drop(vault::create(runtime.root(), INTERRUPTED, 1).expect("create"));
        let directories = || {
            std::fs::read_dir(runtime.root().vaults())
                .expect("vaults")
                .count()
        };
        assert_eq!(directories(), 2);

        let restarted = Runtime::open(root.clone()).expect("restart");
        assert_eq!(directories(), 1, "the interrupted creation's directory");
        drop(vault::unlock_with_password(restarted.root(), KEPT, 1).expect("the installed vault"));
        std::fs::remove_dir_all(root).expect("cleanup");
    }

    #[test]
    fn a_second_runtime_keeps_the_directory_of_a_creation_that_still_waits() {
        let mut root = std::env::temp_dir();
        root.push(format!("chur-runtime-waiting-{}", std::process::id()));
        std::fs::create_dir_all(&root).expect("create");
        let runtime = Runtime::open(root.clone()).expect("open");
        let waiting = vault::create(runtime.root(), KEPT, 1).expect("create");

        let second = Runtime::open(root.clone()).expect("a second runtime");
        let directories = std::fs::read_dir(second.root().vaults())
            .expect("vaults")
            .count();
        assert_eq!(directories, 1, "the waiting creation's directory");
        drop(waiting.activate().expect("activate"));
        drop(vault::unlock_with_password(second.root(), KEPT, 1).expect("the activated vault"));
        std::fs::remove_dir_all(root).expect("cleanup");
    }

    #[cfg(unix)]
    #[test]
    fn an_orphan_the_sweep_cannot_remove_does_not_stop_the_runtime() {
        use std::os::unix::fs::PermissionsExt as _;
        let mut root = std::env::temp_dir();
        root.push(format!("chur-runtime-stuck-{}", std::process::id()));
        std::fs::create_dir_all(&root).expect("create");
        let runtime = Runtime::open(root.clone()).expect("open");
        drop(vault::create(runtime.root(), INTERRUPTED, 1).expect("create"));
        let vaults = runtime.root().vaults();
        let mode = |bits| std::fs::Permissions::from_mode(bits);
        std::fs::set_permissions(&vaults, mode(0o555)).expect("read-only");

        let reopened = Runtime::open(root.clone());
        std::fs::set_permissions(&vaults, mode(0o755)).expect("writable");
        assert!(reopened.is_ok(), "a sweep failure must not stop the open");
        std::fs::remove_dir_all(root).expect("cleanup");
    }

    const KEPT: &[u8] = b"correct horse battery staple";
    const INTERRUPTED: &[u8] = b"a creation that never reached ACTIVE";
}
