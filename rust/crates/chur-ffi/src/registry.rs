use std::sync::{Arc, Mutex, MutexGuard, OnceLock, PoisonError};

use chur_core::{ChurStatus, Error, Result};

pub type Handle = u64;

pub const NULL_HANDLE: Handle = 0;

pub const MAX_HANDLES: usize = 4_096;

pub enum Entry {
    JpegXl(Mutex<chur_media::jpeg_xl::Decoder>),
    Runtime(Mutex<crate::runtime::Runtime>),
    Session {
        runtime: Handle,
        session: Mutex<chur_catalog::vault::Session>,
        publication_cache: Mutex<crate::sharing_publish::VerificationCache>,
        peer: Mutex<Option<Box<chur_media::peer_transport::Peer>>>,
    },
    Reader {
        session: Handle,
        root: std::path::PathBuf,
        store_id: chur_core::Id,
        object_id: chur_core::Id,
        reader: Mutex<Option<chur_media::reader::ObjectReader>>,
    },
    Creation {
        runtime: Handle,
        creation: Mutex<Option<chur_catalog::vault::VaultCreation>>,
    },
    Operation {
        owner: Handle,
        operation: crate::operation::Operation,
    },
}

impl Entry {
    #[must_use]
    pub const fn owner(&self) -> Option<Handle> {
        match self {
            Entry::Runtime(_) | Entry::JpegXl(_) => None,
            Entry::Session { runtime, .. } | Entry::Creation { runtime, .. } => Some(*runtime),
            Entry::Reader { session, .. } => Some(*session),
            Entry::Operation { owner, .. } => Some(*owner),
        }
    }
}

impl Entry {
    const fn kind(&self) -> Kind {
        match self {
            Entry::Runtime(_) => Kind::Runtime,
            Entry::JpegXl(_) => Kind::JpegXl,
            Entry::Session { .. } => Kind::Session,
            Entry::Creation { .. } => Kind::Creation,
            Entry::Reader { .. } => Kind::Reader,
            Entry::Operation { .. } => Kind::Operation,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    JpegXl,
    Runtime,
    Session,
    Creation,
    Reader,
    Operation,
}

struct Slot {
    generation: u32,
    entry: Option<Arc<Entry>>,
    closing: bool,
}

struct Table {
    slots: Vec<Slot>,
}

fn table() -> MutexGuard<'static, Table> {
    static TABLE: OnceLock<Mutex<Table>> = OnceLock::new();
    TABLE
        .get_or_init(|| Mutex::new(Table { slots: Vec::new() }))
        .lock()
        .unwrap_or_else(PoisonError::into_inner)
}

fn split(handle: Handle) -> (usize, u32) {
    let index = u32::try_from(handle & 0xffff_ffff).unwrap_or(u32::MAX) as usize;
    let generation = u32::try_from(handle >> 32).unwrap_or(u32::MAX);
    (index, generation)
}

fn join(index: usize, generation: u32) -> Result<Handle> {
    let index = u32::try_from(index)
        .map_err(|_| Error::new(ChurStatus::InternalFailure, "the slot index exceeds a u32"))?;
    Ok((u64::from(generation) << 32) | u64::from(index))
}

pub fn insert(entry: Entry) -> Result<Handle> {
    let mut table = table();
    if let Some(owner) = entry.owner() {
        let (index, generation) = split(owner);
        let live = table.slots.get(index).is_some_and(|slot| {
            slot.generation == generation && slot.entry.is_some() && !slot.closing
        });
        if !live {
            drop(table);
            return Err(Error::new(
                ChurStatus::SessionExpired,
                "the owning handle is closing",
            ));
        }
    }
    if let Some(index) = table.slots.iter().position(|slot| slot.entry.is_none()) {
        let slot = &mut table.slots[index];
        slot.generation = slot.generation.wrapping_add(1).max(1);
        slot.closing = false;
        slot.entry = Some(Arc::new(entry));
        return join(index, slot.generation);
    }
    if table.slots.len() >= MAX_HANDLES {
        return Err(Error::new(
            ChurStatus::ResourceLimitExceeded,
            "the handle registry is full",
        ));
    }
    table.slots.push(Slot {
        generation: 1,
        closing: false,
        entry: Some(Arc::new(entry)),
    });
    let index = table.slots.len() - 1;
    join(index, 1)
}

pub fn get(handle: Handle, expected: Kind) -> Result<Arc<Entry>> {
    if handle == NULL_HANDLE {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "the null handle names nothing",
        ));
    }
    let (index, generation) = split(handle);
    let table = table();
    let Some(slot) = table.slots.get(index) else {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "the handle was never issued by this process",
        ));
    };
    if generation > slot.generation || generation == 0 {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "the handle was never issued by this process",
        ));
    }
    if generation < slot.generation {
        return Err(Error::new(
            ChurStatus::SessionExpired,
            "the handle belongs to an older generation of its slot",
        ));
    }
    if slot.closing && expected != Kind::Session {
        return Err(Error::new(
            ChurStatus::SessionExpired,
            "the handle is closing",
        ));
    }
    let Some(entry) = slot.entry.as_ref() else {
        return Err(Error::new(
            ChurStatus::SessionExpired,
            "the handle was closed",
        ));
    };
    if entry.kind() != expected {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "the handle is of another type",
        ));
    }
    Ok(Arc::clone(entry))
}

pub fn close(handle: Handle) -> Result<Option<Arc<Entry>>> {
    let _lifecycle = reader_lifecycle();
    if handle == NULL_HANDLE {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "the null handle names nothing",
        ));
    }
    let (index, generation) = split(handle);
    let mut table = table();
    let Some(slot) = table.slots.get_mut(index) else {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "the handle was never issued by this process",
        ));
    };
    if generation == 0 || generation > slot.generation {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "the handle was never issued by this process",
        ));
    }
    if generation < slot.generation {
        return Ok(None);
    }
    let taken = slot.entry.take();
    drop(table);
    if let Some(entry) = taken.as_ref() {
        revoke_reader(entry);
    }
    Ok(taken)
}

pub fn closing(handle: Handle) -> bool {
    let (index, generation) = split(handle);
    table()
        .slots
        .get(index)
        .is_none_or(|slot| slot.generation != generation || slot.closing || slot.entry.is_none())
}

pub fn drain_owned_by(owner: Handle) -> Vec<Arc<Entry>> {
    let _lifecycle = reader_lifecycle();
    let mut frontier = vec![owner];
    let mut taken = Vec::new();
    let mut table = table();
    let (index, generation) = split(owner);
    if let Some(slot) = table.slots.get_mut(index)
        && slot.generation == generation
    {
        slot.closing = true;
    }
    while let Some(current) = frontier.pop() {
        let owned: Vec<(usize, Handle)> = table
            .slots
            .iter()
            .enumerate()
            .filter(|(_, slot)| {
                slot.entry
                    .as_ref()
                    .is_some_and(|entry| entry.owner() == Some(current))
            })
            .filter_map(|(index, slot)| {
                join(index, slot.generation)
                    .ok()
                    .map(|handle| (index, handle))
            })
            .collect();
        for (index, handle) in owned {
            if let Some(entry) = table.slots[index].entry.take() {
                taken.push(entry);
                frontier.push(handle);
            }
        }
    }
    drop(table);
    for entry in &taken {
        if let Entry::Operation { operation, .. } = entry.as_ref() {
            operation.cancel();
        }
    }
    for entry in &taken {
        revoke_reader(entry);
    }
    taken
}

fn revoke_reader(entry: &Entry) {
    if let Entry::Session { peer, .. } = entry {
        drop(lock(peer).take());
    }
    if let Entry::Reader { reader, .. } = entry {
        drop(lock(reader).take());
    }
}

pub fn invalidate_object_readers(
    session: &chur_catalog::vault::Session,
    object: &chur_core::Id,
) -> Result<()> {
    let scope = std::fs::canonicalize(session.root_dir().base()).map_err(|_| {
        Error::new(
            ChurStatus::IoFailure,
            "the reader storage root could not be resolved",
        )
    })?;
    let entries = {
        let mut table = table();
        table
            .slots
            .iter_mut()
            .filter_map(|slot| {
                let matches = slot.entry.as_ref().is_some_and(|entry| {
                    matches!(entry.as_ref(), Entry::Reader {
                root, store_id, object_id, ..
            } if root == &scope && store_id == &session.object_store_id() && object_id == object)
                });
                if matches { slot.entry.take() } else { None }
            })
            .collect::<Vec<_>>()
    };
    for entry in entries {
        revoke_reader(&entry);
    }
    Ok(())
}

pub fn reader_lifecycle() -> MutexGuard<'static, ()> {
    static LIFECYCLE: Mutex<()> = Mutex::new(());
    lock(&LIFECYCLE)
}

#[must_use]
pub fn live() -> usize {
    table()
        .slots
        .iter()
        .filter(|slot| slot.entry.is_some())
        .count()
}

pub fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

pub fn invalidate(handle: Handle) {
    let owned = drain_owned_by(handle);
    drop(owned);
    let taken = close(handle);
    drop(taken);
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
#[expect(unsafe_code, reason = "the regression tests drive the real C ABI")]
mod reader_teardown_tests {
    use super::*;
    use crate::{api, records::*};
    use chur_catalog::{paths::VaultRoot, vault};
    use chur_media::import::{self, CanonicalMedia, SourceCapability};
    use zeroize::Zeroizing;

    #[test]
    fn close_and_owner_drain_erase_a_reader_retained_by_an_in_flight_arc() {
        for owner_drain in [false, true] {
            let path = std::env::temp_dir().join(format!(
                "chur-reader-drain-{}",
                chur_crypto::random::id().unwrap().to_hex()
            ));
            std::fs::create_dir_all(&path).unwrap();
            let password = b"synthetic reader teardown password";
            let mut native =
                vault::create(&VaultRoot::new(path.clone()), password, 1_700_000_000_000)
                    .unwrap()
                    .activate()
                    .unwrap();
            let object = import::import_bytes(
                &mut native,
                SourceCapability {
                    requested_object_id: None,
                    seekable: true,
                    known_length: Some(4096),
                    content_type_hint: "application/octet-stream".into(),
                    original_filename: None,
                    capture_time_ms: None,
                },
                CanonicalMedia::opaque(),
                "application/octet-stream",
                &Zeroizing::new(vec![17; 4096]),
                1_700_000_000_001,
            )
            .unwrap();
            drop(native);
            let bytes = path.to_str().unwrap().as_bytes();
            let config = ChurRuntimeConfigV1 {
                root_path: bytes.as_ptr(),
                root_path_length: bytes.len() as u32,
            };
            let mut runtime = 0;
            assert_eq!(unsafe { api::chur_runtime_open(&config, &mut runtime) }, 0);
            let request = ChurUnlockRequestV1 {
                factor: 1,
                reserved: [0; 3],
                secret: password.as_ptr(),
                secret_length: password.len() as u32,
            };
            let mut session = 0;
            assert_eq!(
                unsafe { api::chur_vault_unlock(runtime, &request, &mut session) },
                0
            );
            let mut reader = 0;
            assert_eq!(
                unsafe {
                    api::chur_object_reader_open(
                        session,
                        &ChurObjectRefV1 {
                            object_id: *object.as_bytes(),
                        },
                        1,
                        &mut reader,
                    )
                },
                0
            );
            let mut buffer = [0; 32];
            let mut written = 0;
            assert_eq!(
                unsafe {
                    api::chur_object_reader_read_at(
                        reader,
                        0,
                        buffer.as_mut_ptr(),
                        buffer.len(),
                        &mut written,
                    )
                },
                0
            );
            assert_eq!(buffer, [17; 32]);
            let unpublished = if owner_drain {
                let entry = get(session, Kind::Session).unwrap();
                let Entry::Session {
                    session: guarded, ..
                } = entry.as_ref()
                else {
                    unreachable!()
                };
                let native = lock(guarded);
                Some((
                    chur_media::reader::open(
                        &native,
                        &object,
                        chur_format::constants::StreamKind::Original,
                    )
                    .unwrap(),
                    native.object_store_id(),
                ))
            } else {
                None
            };
            let retained = get(reader, Kind::Reader).unwrap();
            if owner_drain {
                assert_eq!(unsafe { api::chur_vault_lock(session, 0) }, 0);
            } else {
                assert_eq!(unsafe { api::chur_object_reader_close(reader) }, 0);
            }
            let Entry::Reader {
                reader: retained_reader,
                ..
            } = retained.as_ref()
            else {
                unreachable!()
            };
            assert!(
                lock(retained_reader).is_none(),
                "a detached Arc must not retain keys or cached plaintext"
            );
            assert_eq!(unsafe { api::chur_object_reader_close(reader) }, 0);
            if let Some((opened, store_id)) = unpublished {
                let result = insert(Entry::Reader {
                    session,
                    root: std::fs::canonicalize(&path).unwrap(),
                    store_id,
                    object_id: object,
                    reader: Mutex::new(Some(opened)),
                });
                assert_eq!(
                    result.err().map(|error| error.status()),
                    Some(ChurStatus::SessionExpired),
                    "a prepared reader cannot publish after its owner was closed"
                );
            }
            drop(retained);
            assert_eq!(unsafe { api::chur_runtime_close(runtime) }, 0);
            std::fs::remove_dir_all(path).unwrap();
        }
    }
}
