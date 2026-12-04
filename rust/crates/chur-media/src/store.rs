use std::fs::{File, OpenOptions};
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};

use chur_catalog::paths::VaultRoot;
use chur_core::{Id, Result, err};

pub struct TemporaryContainer {
    path: PathBuf,
    file: File,
}

impl TemporaryContainer {
    pub fn open(root_dir: &VaultRoot, store: &Id, temp_path_id: &Id) -> Result<Self> {
        let path = root_dir.temporary_container(store, temp_path_id);
        if let Some(parent) = path.parent() {
            std::fs::create_dir_all(parent)
                .map_err(|_| err!(IoFailure, "the incoming directory could not be created"))?;
        }
        let file = OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(false)
            .open(&path)
            .map_err(|_| err!(IoFailure, "the temporary container could not be opened"))?;
        Ok(Self { path, file })
    }

    pub fn write(&mut self, bytes: &[u8]) -> Result<()> {
        self.file
            .write_all(bytes)
            .map_err(|_| err!(IoFailure, "the container could not be written"))
    }

    pub fn sync(&mut self) -> Result<()> {
        self.file
            .sync_all()
            .map_err(|_| err!(IoFailure, "the container could not be made durable"))
    }

    pub fn truncate_to(&mut self, length: u64) -> Result<()> {
        self.file
            .set_len(length)
            .map_err(|_| err!(IoFailure, "the container could not be truncated"))?;
        self.file
            .seek(SeekFrom::Start(length))
            .map_err(|_| err!(IoFailure, "the container could not be positioned"))?;
        Ok(())
    }

    pub fn length(&self) -> Result<u64> {
        self.file
            .metadata()
            .map(|metadata| metadata.len())
            .map_err(|_| err!(IoFailure, "the container length could not be read"))
    }

    pub fn read_at(&mut self, offset: u64, length: usize) -> Result<Vec<u8>> {
        self.file
            .seek(SeekFrom::Start(offset))
            .map_err(|_| err!(IoFailure, "the container could not be positioned"))?;
        let mut buffer = vec![0u8; length];
        self.file
            .read_exact(&mut buffer)
            .map_err(|_| err!(ObjectIncomplete, "the reserved record is absent or short"))?;
        self.file
            .seek(SeekFrom::End(0))
            .map_err(|_| err!(IoFailure, "the container could not be positioned"))?;
        Ok(buffer)
    }

    pub fn commit(mut self, root_dir: &VaultRoot, store: &Id, container: &Id) -> Result<()> {
        self.sync()?;
        let destination = root_dir.container(store, container);
        if let Some(parent) = destination.parent() {
            std::fs::create_dir_all(parent)
                .map_err(|_| err!(IoFailure, "the object directory could not be created"))?;
        }
        normalize_times(&self.path)?;
        drop(self.file);
        std::fs::rename(&self.path, &destination)
            .map_err(|_| err!(IoFailure, "the container could not be committed"))?;
        sync_directory(destination.parent())?;
        sync_directory(destination.parent().and_then(Path::parent))?;
        Ok(())
    }

    pub fn discard(self) -> Result<()> {
        drop(self.file);
        match std::fs::remove_file(&self.path) {
            Ok(()) => Ok(()),
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => Ok(()),
            Err(_) => Err(err!(
                IoFailure,
                "the temporary container could not be deleted"
            )),
        }
    }
}

pub fn read_container(root_dir: &VaultRoot, store: &Id, container: &Id) -> Result<Vec<u8>> {
    std::fs::read(root_dir.container(store, container))
        .map_err(|_| err!(NotFound, "the container is absent"))
}

#[must_use]
pub fn container_exists(root_dir: &VaultRoot, store: &Id, container: &Id) -> bool {
    root_dir.container(store, container).exists()
}

#[must_use]
pub fn temporary_exists(root_dir: &VaultRoot, store: &Id, temp_path_id: &Id) -> bool {
    root_dir.temporary_container(store, temp_path_id).exists()
}

pub fn unlink_container(root_dir: &VaultRoot, store: &Id, container: &Id) -> Result<()> {
    match std::fs::remove_file(root_dir.container(store, container)) {
        Ok(()) => Ok(()),
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => Ok(()),
        Err(_) => Err(err!(IoFailure, "the container could not be unlinked")),
    }
}

pub struct ContainerFile {
    file: File,
    length: u64,
}

impl ContainerFile {
    pub fn open(root_dir: &VaultRoot, store: &Id, container: &Id) -> Result<Self> {
        let path = root_dir.container(store, container);
        let file = File::open(&path).map_err(|_| err!(NotFound, "the container is absent"))?;
        let length = file
            .metadata()
            .map(|metadata| metadata.len())
            .map_err(|_| err!(IoFailure, "the container length could not be read"))?;
        Ok(Self { file, length })
    }

    #[must_use]
    pub const fn length(&self) -> u64 {
        self.length
    }

    pub fn read_at(&mut self, offset: u64, length: usize) -> Result<Vec<u8>> {
        self.file
            .seek(SeekFrom::Start(offset))
            .map_err(|_| err!(IoFailure, "the container could not be positioned"))?;
        let mut buffer = vec![0u8; length];
        self.file
            .read_exact(&mut buffer)
            .map_err(|_| err!(ObjectIncomplete, "the container record is absent or short"))?;
        Ok(buffer)
    }
}

fn normalize_times(path: &Path) -> Result<()> {
    let file = OpenOptions::new()
        .write(true)
        .open(path)
        .map_err(|_| err!(IoFailure, "the container could not be reopened"))?;
    let epoch = std::fs::FileTimes::new()
        .set_accessed(std::time::UNIX_EPOCH)
        .set_modified(std::time::UNIX_EPOCH);
    file.set_times(epoch).map_err(|_| {
        err!(
            IoFailure,
            "the container timestamps could not be normalized"
        )
    })?;
    Ok(())
}

fn sync_directory(path: Option<&Path>) -> Result<()> {
    let Some(path) = path else {
        return Ok(());
    };
    chur_catalog::paths::sync_directory(path)
}

impl Write for TemporaryContainer {
    fn write(&mut self, buffer: &[u8]) -> std::io::Result<usize> {
        self.file.write(buffer)
    }

    fn flush(&mut self) -> std::io::Result<()> {
        self.file.flush()
    }
}

#[cfg(test)]
mod tests {
    use super::sync_directory;
    use chur_core::ChurStatus;

    #[test]
    fn a_failed_directory_sync_is_not_a_successful_commit() {
        let absent = std::env::temp_dir().join(format!(
            "chur-store-absent-{}",
            chur_crypto::random::id()
                .map(|id| id.to_hex())
                .unwrap_or_default()
        ));
        assert_eq!(
            sync_directory(Some(&absent))
                .err()
                .map(|error| error.status()),
            Some(ChurStatus::IoFailure)
        );
        assert!(sync_directory(Some(&std::env::temp_dir())).is_ok());
        assert!(sync_directory(None).is_ok());
    }
}
