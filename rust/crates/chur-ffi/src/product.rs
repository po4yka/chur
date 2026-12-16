use chur_catalog::model::{Album, Tag};
use chur_catalog::vault::{self, Session};
use chur_catalog::{deletion, store, trash};
use chur_core::{ChurStatus, Error, Id, Result, bail, ensure};
use chur_crypto::password::Argon2Params;
use chur_format::constants::{ObjectState, StreamKind};
use zeroize::Zeroizing;

use crate::api::Status;
use crate::panic::guard_status_for;
use crate::records::{
    ChurCreateRequestV1, ChurObjectRefV1, ChurUnlockRequestV1, KEYSTORE_ENROLLMENT_MAX,
    KEYSTORE_MATERIAL_ENTRY_MAX,
};
use crate::registry::{self, Entry, Handle, Kind};

pub const SECRET_LEN: usize = 32;

pub const RECOVERY_PHRASE_MAX: usize = 24 * 9;

/// # Safety
///
/// `out_present` points to a writable `uint8_t`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_present(runtime: Handle, out_present: *mut u8) -> Status {
    guard_status_for(runtime, || {
        let entry = registry::get(runtime, Kind::Runtime)?;
        let Entry::Runtime(guarded) = entry.as_ref() else {
            return Err(wrong_type());
        };
        let present = {
            let guard = registry::lock(guarded);
            !guard.root().registry_names()?.is_empty()
        };
        // SAFETY: the caller guarantees `out_present` is writable.
        unsafe { crate::api::write_out(out_present, u8::from(present)) }
    })
}

/// # Safety
///
/// `request` points to a valid `ChurCreateRequestV1` and `out_creation` to a
/// writable handle.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_create_begin(
    runtime: Handle,
    request: *const ChurCreateRequestV1,
    out_creation: *mut Handle,
) -> Status {
    guard_status_for(runtime, || {
        let entry = registry::get(runtime, Kind::Runtime)?;
        // SAFETY: the caller guarantees the pointers above for the call.
        let request = unsafe { crate::api::read_request(request)? };
        let password =
            unsafe { crate::api::borrow_bytes(request.password, request.password_length)? };
        let Entry::Runtime(guarded) = entry.as_ref() else {
            return Err(wrong_type());
        };
        let root = {
            let guard = registry::lock(guarded);
            guard.root().clone()
        };
        let default = Argon2Params::v1_default();
        let params = Argon2Params::validated(
            if request.memory_kib == 0 {
                default.memory_kib()
            } else {
                request.memory_kib
            },
            if request.iterations == 0 {
                default.iterations()
            } else {
                request.iterations
            },
            if request.parallelism == 0 {
                default.parallelism()
            } else {
                request.parallelism
            },
        )?;
        let creation = vault::create_with_params(&root, password, params, crate::api::now_ms())?;
        let handle = registry::insert(Entry::Creation {
            runtime,
            creation: std::sync::Mutex::new(Some(creation)),
        })?;
        unsafe { crate::api::write_out(out_creation, handle) }
    })
}

/// # Safety
///
/// `destination` covers `capacity` writable bytes and `bytes_written` points to
/// a writable `size_t`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_creation_add_recovery_slot(
    creation: Handle,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(creation, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        ensure!(
            capacity >= RECOVERY_PHRASE_MAX,
            ResourceLimitExceeded,
            "the destination buffer is smaller than CHUR_RECOVERY_PHRASE_MAX"
        );
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        let entry = registry::get(creation, Kind::Creation)?;
        let Entry::Creation { creation, .. } = entry.as_ref() else {
            return Err(wrong_type());
        };
        let secret = {
            let mut guard = registry::lock(creation);
            let Some(pending) = guard.as_mut() else {
                return Err(Error::new(
                    ChurStatus::SessionExpired,
                    "the creation is already finished",
                ));
            };
            pending.add_recovery_slot()?
        };
        let phrase = chur_crypto::recovery::to_phrase(&secret);
        write_record(phrase.as_bytes(), buffer, bytes_written)
    })
}

/// # Safety
///
/// `out_session` points to a writable handle.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_creation_activate(
    creation: Handle,
    out_session: *mut Handle,
) -> Status {
    guard_status_for(creation, || {
        let entry = registry::get(creation, Kind::Creation)?;
        let Entry::Creation {
            runtime,
            creation: pending,
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let session = {
            let mut guard = registry::lock(pending);
            let Some(taken) = guard.take() else {
                return Err(Error::new(
                    ChurStatus::SessionExpired,
                    "the creation is already finished",
                ));
            };
            taken.activate()?
        };
        let handle = registry::insert(Entry::Session {
            runtime: *runtime,
            session: std::sync::Mutex::new(session),
            peer: std::sync::Mutex::new(None),
            publication_cache: std::sync::Mutex::new(
                crate::sharing_publish::VerificationCache::default(),
            ),
        })?;
        // SAFETY: the caller guarantees `out_session` is writable.
        unsafe { crate::api::write_out(out_session, handle) }
    })
}

/// # Safety
///
/// The handle is a value this process issued, or zero.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_creation_abandon(creation: Handle) -> Status {
    guard_status_for(creation, || {
        let taken = registry::close(creation)?;
        if let Some(Entry::Creation { creation, .. }) = taken.as_deref() {
            registry::lock(creation)
                .take()
                .map_or(Ok(()), |pending| pending.abandon())?;
        }
        Ok(())
    })
}

/// # Safety
///
/// As [`chur_vault_slots`].
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_add_recovery_slot(
    session: Handle,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        ensure!(
            capacity >= RECOVERY_PHRASE_MAX,
            ResourceLimitExceeded,
            "the destination buffer is smaller than CHUR_RECOVERY_PHRASE_MAX"
        );
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        let entry = registry::get(session, Kind::Session)?;
        let secret = with_session_mut(&entry, Session::add_recovery_slot)?;
        let phrase = chur_crypto::recovery::to_phrase(&secret);
        write_record(phrase.as_bytes(), buffer, bytes_written)
    })
}

/// # Safety
///
/// As [`chur_vault_slots`].
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_recovery_begin(
    session: Handle,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        ensure!(
            capacity >= RECOVERY_PHRASE_MAX,
            ResourceLimitExceeded,
            "the destination buffer is smaller than CHUR_RECOVERY_PHRASE_MAX"
        );
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        let entry = registry::get(session, Kind::Session)?;
        let secret = with_session_mut(&entry, Session::begin_recovery_slot)?;
        let phrase = chur_crypto::recovery::to_phrase(&secret);
        write_record(phrase.as_bytes(), buffer, bytes_written)
    })
}

#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the C ABI requires an exported symbol"
)]
pub extern "C" fn chur_vault_recovery_commit(session: Handle) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        with_session_mut(&entry, Session::finish_recovery_slot)
    })
}

/// # Safety
///
/// `item_id` points to 16 bytes and `out_secret` to 32 writable bytes.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_add_device_slot(
    session: Handle,
    item_id: *const u8,
    out_secret: *mut u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees 16 readable bytes.
        let bytes = unsafe { crate::api::borrow_bytes(item_id, 16)? };
        let item = Id::from_slice(bytes)?;
        let secret = with_session_mut(&entry, |session| session.add_apple_keychain_slot(item))?;
        // SAFETY: the caller guarantees 32 writable bytes.
        unsafe { crate::api::write_secret(out_secret, secret.expose()) }
    })
}

/// # Safety
///
/// `destination` covers `capacity` writable bytes and `bytes_written` points to
/// a writable `size_t`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_keystore_begin(
    session: Handle,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        let entry = registry::get(session, Kind::Session)?;
        let enrollment = with_session_mut(&entry, vault::Session::begin_android_keystore_slot)?;
        let mut encoded = Zeroizing::new(Vec::with_capacity(KEYSTORE_ENROLLMENT_MAX));
        push_bounded(&mut encoded, &enrollment.alias);
        push_bounded(&mut encoded, &enrollment.aad);
        encoded.extend_from_slice(enrollment.root_secret.expose());
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        write_record(&encoded, buffer, bytes_written)
    })
}

/// # Safety
///
/// `gcm_nonce` points to 12 readable bytes and `wrapped_root_secret` to 48.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_keystore_commit(
    session: Handle,
    gcm_nonce: *const u8,
    wrapped_root_secret: *const u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the two lengths above.
        let nonce = unsafe { crate::api::borrow_bytes(gcm_nonce, 12)? };
        let wrapped = unsafe { crate::api::borrow_bytes(wrapped_root_secret, 48)? };
        let nonce: [u8; 12] = nonce
            .try_into()
            .map_err(|_| Error::new(ChurStatus::InvalidInput, "a GCM nonce is 12 bytes"))?;
        let wrapped: [u8; 48] = wrapped
            .try_into()
            .map_err(|_| Error::new(ChurStatus::InvalidInput, "a wrapped root is 48 bytes"))?;
        with_session_mut(&entry, |session| {
            session.finish_android_keystore_slot(nonce, wrapped)
        })
    })
}

/// # Safety
///
/// `destination` covers `capacity` writable bytes and `bytes_written` points to
/// a writable `size_t`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_keystore_material(
    runtime: Handle,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(runtime, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        let entry = registry::get(runtime, Kind::Runtime)?;
        let Entry::Runtime(guarded) = entry.as_ref() else {
            return Err(wrong_type());
        };
        let root = {
            let guard = registry::lock(guarded);
            guard.root().clone()
        };
        let material = vault::android_keystore_material(&root)?;
        let count = u32::try_from(material.len())
            .map_err(|_| Error::new(ChurStatus::InternalFailure, "the registry is unbounded"))?;
        let mut encoded = Vec::with_capacity(4 + material.len() * KEYSTORE_MATERIAL_ENTRY_MAX);
        encoded.extend_from_slice(&count.to_be_bytes());
        for entry in &material {
            push_bounded(&mut encoded, &entry.alias);
            push_bounded(&mut encoded, &entry.aad);
            encoded.extend_from_slice(&entry.gcm_nonce);
            encoded.extend_from_slice(&entry.wrapped_root_secret);
        }
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        write_record(&encoded, buffer, bytes_written)
    })
}

fn push_bounded(destination: &mut Vec<u8>, source: &[u8]) {
    let length = u32::try_from(source.len()).unwrap_or(u32::MAX);
    destination.extend_from_slice(&length.to_be_bytes());
    destination.extend_from_slice(source);
}

/// # Safety
///
/// `slot_id` points to 16 readable bytes.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_remove_slot(session: Handle, slot_id: *const u8) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees 16 readable bytes.
        let bytes = unsafe { crate::api::borrow_bytes(slot_id, 16)? };
        let slot = Id::from_slice(bytes)?;
        with_session_mut(&entry, |session| session.remove_slot(&slot))
    })
}

/// # Safety
///
/// `request` points to a valid `ChurUnlockRequestV1` whose `secret` covers
/// `secret_length` bytes.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_change_password(
    session: Handle,
    request: *const ChurUnlockRequestV1,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointers above for the call.
        let request = unsafe { crate::api::read_request(request)? };
        ensure!(
            request.factor == 1,
            InvalidInput,
            "a password change takes the password factor"
        );
        let password =
            unsafe { crate::api::borrow_bytes(request.secret, request.secret_length)? }.to_vec();
        with_session_mut(&entry, |session| {
            session.replace_password(&password, Argon2Params::v1_default())
        })
    })
}

/// # Safety
///
/// `destination` covers `capacity` writable bytes and `bytes_written` points to
/// a writable `size_t`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_slots(
    session: Handle,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        let entry = registry::get(session, Kind::Session)?;
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let encoded = {
            let guard = registry::lock(guarded);
            crate::records::encode_slot_list(guard.slots())
        };
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        write_record(&encoded, buffer, bytes_written)
    })
}

/// # Safety
///
/// `slot_id` covers 16 bytes, `destination` covers `capacity` writable bytes,
/// and `bytes_written` points to a writable `size_t`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_vault_platform_slot_identifier(
    session: Handle,
    slot_id: *const u8,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        // SAFETY: the caller guarantees `slot_id` covers 16 bytes.
        let slot = Id::from_slice(unsafe { crate::api::borrow_bytes(slot_id, 16)? })?;
        let entry = registry::get(session, Kind::Session)?;
        let identifier =
            with_session_mut(&entry, |session| session.platform_slot_identifier(&slot))?;
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        write_record(&identifier, buffer, bytes_written)
    })
}

/// # Safety
///
/// `object` points to a valid `ChurObjectRefV1`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_object_set_favorite(
    session: Handle,
    object: *const ChurObjectRefV1,
    favorite: u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointer above for the call.
        let object_id = unsafe { object_id_of(object)? };
        let flag = boolean(favorite)?;
        let now = crate::api::now_ms();
        with_catalog_mut(&entry, |catalog| {
            store::set_favorite(catalog, &object_id, flag, now)
        })
    })
}

/// # Safety
///
/// `object` points to a valid `ChurObjectRefV1`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_object_delete(
    session: Handle,
    object: *const ChurObjectRefV1,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointer above for the call.
        let object_id = unsafe { object_id_of(object)? };
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let mut guard = registry::lock(guarded);
        crate::api::delete_object(&mut guard, &object_id, crate::api::now_ms())
    })
}

/// # Safety
/// `object_ids` points to `object_count * 16` readable bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI supplies a raw selection pointer")]
pub unsafe extern "C" fn chur_trash_set(
    session: Handle,
    object_ids: *const u8,
    object_count: u32,
    restore: u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let ids = unsafe { selection_ids(object_ids, object_count)? };
        let restore = boolean(restore)?;
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let mut guard = registry::lock(guarded);
        let trusted = sweep_expired_trash(&mut guard, crate::api::now_ms())?;
        trash::set(guard.catalog()?, &ids, restore, trusted)
    })
}

#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the C ABI requires an exported symbol"
)]
pub extern "C" fn chur_trash_empty(session: Handle) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let mut guard = registry::lock(guarded);
        sweep_expired_trash(&mut guard, crate::api::now_ms())?;
        let ids = trash::pending(guard.catalog_ref()?, None)?;
        for id in ids {
            run_deletion(&mut guard, &id, crate::api::now_ms())?;
        }
        Ok(())
    })
}

#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub extern "C" fn chur_corrupt_empty(session: Handle) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let mut session = registry::lock(guarded);
        {
            let _lifecycle = registry::reader_lifecycle();
            for id in deletion::corrupt_objects(session.catalog_ref()?)? {
                registry::invalidate_object_readers(&session, &id)?;
                deletion::discard_corrupt_replica(session.catalog()?, &id)?;
            }
        }
        finish_pending_deletions(&mut session, crate::api::now_ms())
    })
}

#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the C ABI requires an exported symbol"
)]
pub extern "C" fn chur_trash_restore_all(session: Handle) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let mut guard = registry::lock(guarded);
        let trusted = sweep_expired_trash(&mut guard, crate::api::now_ms())?;
        let ids = trash::pending(guard.catalog_ref()?, None)?;
        if ids.is_empty() {
            return Ok(());
        }
        trash::set(guard.catalog()?, &ids, true, trusted)
    })
}

/// # Safety
///
/// As [`chur_vault_slots`], with a valid `ChurObjectRefV1`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_object_metadata(
    session: Handle,
    object: *const ChurObjectRefV1,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointer above for the call.
        let object_id = unsafe { object_id_of(object)? };
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let encoded = {
            let guard = registry::lock(guarded);
            let catalog = guard.catalog_ref()?;
            let row = store::object(catalog, &object_id)?;
            ensure!(
                matches!(row.state, ObjectState::Active | ObjectState::Trashed),
                NotFound,
                "the object is not listable"
            );
            let metadata = store::active_metadata(catalog, &object_id)?;
            let tags = store::object_tags(catalog, &object_id)?;
            crate::records::encode_object_metadata(&row, &metadata, &tags)
        };
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        write_record(&encoded, buffer, bytes_written)
    })
}

/// # Safety
///
/// `name` covers `name_length` bytes, a non-null `requested_album_id` covers
/// 16 readable bytes, and `out_album_id` points to 16 writable bytes.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_album_create(
    session: Handle,
    name: *const u8,
    name_length: u32,
    requested_album_id: *const u8,
    out_album_id: *mut u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointer above for the call.
        let text = unsafe { crate::api::borrow_bytes(name, name_length)? };
        let text = core::str::from_utf8(text)
            .map_err(|_| Error::new(ChurStatus::InvalidInput, "the album name is not UTF-8"))?;
        let album_id = if requested_album_id.is_null() {
            chur_crypto::random::id()?
        } else {
            // SAFETY: a non-null requested identity covers 16 readable bytes for this call.
            Id::from_slice(unsafe { crate::api::borrow_bytes(requested_album_id, 16)? })?
        };
        let album = Album {
            album_id,
            name: text.to_owned(),
            created_ms: crate::api::now_ms(),
            revision: 1,
        };
        with_session_mut(&entry, |session| {
            if let Some(existing) = store::album_name(session.catalog_ref()?, &album_id)? {
                ensure!(
                    existing == album.name,
                    InvalidInput,
                    "the requested album identity has different metadata"
                );
                return Ok(());
            }
            mutate_album_session(
                session,
                chur_catalog::own_sync::AlbumMutation::Create(&album),
            )?;
            Ok(())
        })?;
        // SAFETY: the caller guarantees 16 writable bytes.
        unsafe { crate::api::write_id(out_album_id, &album_id) }
    })
}

/// # Safety
/// `album_id` points to 16 readable bytes and `name` covers `name_length` bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_album_rename(
    session: Handle,
    album_id: *const u8,
    name: *const u8,
    name_length: u32,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let id = Id::from_slice(unsafe { crate::api::borrow_bytes(album_id, 16)? })?;
        let bytes = unsafe { crate::api::borrow_bytes(name, name_length)? };
        let text = core::str::from_utf8(bytes)
            .map_err(|_| Error::new(ChurStatus::InvalidInput, "the album name is not UTF-8"))?;
        with_album_mutation(
            &entry,
            chur_catalog::own_sync::AlbumMutation::Rename(&id, text),
        )
        .map(|_| ())
    })
}

/// # Safety
/// `album_id` points to 16 readable bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_album_delete(session: Handle, album_id: *const u8) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let id = Id::from_slice(unsafe { crate::api::borrow_bytes(album_id, 16)? })?;
        with_catalog_mut(&entry, |catalog| store::delete_album(catalog, &id))
    })
}

/// # Safety
/// Every identifier points to 16 readable bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_album_move(
    session: Handle,
    album_id: *const u8,
    parent_id: *const u8,
    before_id: *const u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let id = Id::from_slice(unsafe { crate::api::borrow_bytes(album_id, 16)? })?;
        let parent = unsafe { optional_album_id(parent_id)? };
        let before = unsafe { optional_album_id(before_id)? };
        with_catalog_mut(&entry, |catalog| {
            store::move_album(catalog, &id, parent.as_ref(), before.as_ref())
        })
    })
}

/// # Safety
/// Every identifier points to 16 readable bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_album_move_member(
    session: Handle,
    album_id: *const u8,
    object_id: *const u8,
    before_id: *const u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let album = Id::from_slice(unsafe { crate::api::borrow_bytes(album_id, 16)? })?;
        let object = Id::from_slice(unsafe { crate::api::borrow_bytes(object_id, 16)? })?;
        let before = unsafe { optional_album_id(before_id)? };
        with_catalog_mut(&entry, |catalog| {
            store::move_album_member(catalog, &album, &object, before.as_ref())
        })
    })
}

/// # Safety
///
/// `album_id` points to 16 readable bytes and `object` to a valid reference.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_album_set_membership(
    session: Handle,
    album_id: *const u8,
    object: *const ChurObjectRefV1,
    member: u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointers above for the call.
        let album = Id::from_slice(unsafe { crate::api::borrow_bytes(album_id, 16)? })?;
        let object_id = unsafe { object_id_of(object)? };
        let flag = boolean(member)?;
        let now = crate::api::now_ms();
        with_album_mutation(
            &entry,
            chur_catalog::own_sync::AlbumMutation::Membership(&album, &object_id, flag, now),
        )
        .map(|_| ())
    })
}

/// # Safety
/// Identifiers point to 16 readable bytes, `object_ids` to `object_count * 16`
/// readable bytes, `name` to `name_length` bytes, and `out_album_id` to 16
/// writable bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_album_place_objects(
    session: Handle,
    target_id: *const u8,
    name: *const u8,
    name_length: u32,
    parent_id: *const u8,
    source_id: *const u8,
    object_ids: *const u8,
    object_count: u32,
    move_members: u8,
    out_album_id: *mut u8,
) -> Status {
    guard_status_for(session, || {
        ensure!(
            object_count > 0
                && u64::from(object_count) <= chur_core::limits::catalog::ALBUM_MEMBERSHIPS_MAX,
            InvalidInput,
            "the selection size is outside the album bound"
        );
        let entry = registry::get(session, Kind::Session)?;
        let target = unsafe { optional_album_id(target_id)? };
        let parent = unsafe { optional_album_id(parent_id)? };
        let source = unsafe { optional_album_id(source_id)? };
        let move_members = boolean(move_members)?;
        ensure!(
            move_members || source.is_none(),
            InvalidInput,
            "an add must not name a source"
        );
        ensure!(
            !out_album_id.is_null(),
            InvalidInput,
            "the album output is null"
        );
        let byte_count = usize::try_from(object_count)
            .ok()
            .and_then(|count| count.checked_mul(16))
            .ok_or_else(|| {
                Error::new(
                    ChurStatus::ResourceLimitExceeded,
                    "the selection length overflows",
                )
            })?;
        let length = u32::try_from(byte_count).map_err(|_| {
            Error::new(
                ChurStatus::ResourceLimitExceeded,
                "the selection length overflows",
            )
        })?;
        let bytes = unsafe { crate::api::borrow_bytes(object_ids, length)? };
        let objects = bytes
            .as_chunks::<16>()
            .0
            .iter()
            .map(|chunk| Id::new(*chunk))
            .collect::<Result<Vec<_>>>()?;
        let now = crate::api::now_ms();
        let album = if target.is_none() {
            let bytes = unsafe { crate::api::borrow_bytes(name, name_length)? };
            let name = core::str::from_utf8(bytes)
                .map_err(|_| Error::new(ChurStatus::InvalidInput, "the album name is not UTF-8"))?;
            Some(Album {
                album_id: chur_crypto::random::id()?,
                name: name.to_owned(),
                created_ms: now,
                revision: 1,
            })
        } else {
            ensure!(
                name_length == 0 && parent.is_none(),
                InvalidInput,
                "an existing destination cannot carry a new name or parent"
            );
            None
        };
        let destination = match (&target, &album) {
            (Some(id), _) => store::AlbumDestination::Existing(id),
            (None, Some(album)) => store::AlbumDestination::New(album, parent.as_ref()),
            _ => unreachable!("the target shape was validated"),
        };
        let id = with_album_mutation(
            &entry,
            chur_catalog::own_sync::AlbumMutation::Place(
                destination,
                source.as_ref(),
                &objects,
                move_members,
                now,
            ),
        )?
        .ok_or_else(|| {
            Error::new(
                ChurStatus::InternalFailure,
                "album placement has no destination",
            )
        })?;
        unsafe { crate::api::write_id(out_album_id, &id) }
    })
}

/// # Safety
/// `album_id` covers 16 bytes and `object_ids` covers `object_count * 16` bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI borrows caller-owned identifiers")]
pub unsafe extern "C" fn chur_album_remove_objects(
    session: Handle,
    album_id: *const u8,
    object_ids: *const u8,
    object_count: u32,
) -> Status {
    guard_status_for(session, || {
        ensure!(
            object_count > 0
                && u64::from(object_count) <= chur_core::limits::catalog::ALBUM_MEMBERSHIPS_MAX,
            InvalidInput,
            "the selection size is outside the album bound"
        );
        let entry = registry::get(session, Kind::Session)?;
        let album = Id::from_slice(unsafe { crate::api::borrow_bytes(album_id, 16)? })?;
        let length = object_count.checked_mul(16).ok_or_else(|| {
            Error::new(
                ChurStatus::ResourceLimitExceeded,
                "the selection length overflows",
            )
        })?;
        let bytes = unsafe { crate::api::borrow_bytes(object_ids, length)? };
        let objects = bytes
            .as_chunks::<16>()
            .0
            .iter()
            .map(|chunk| Id::new(*chunk))
            .collect::<Result<Vec<_>>>()?;
        with_album_mutation(
            &entry,
            chur_catalog::own_sync::AlbumMutation::Remove(&album, &objects),
        )
        .map(|_| ())
    })
}

/// # Safety
///
/// As [`chur_vault_slots`].
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_album_list(
    session: Handle,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        let entry = registry::get(session, Kind::Session)?;
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let encoded = {
            let guard = registry::lock(guarded);
            let albums = store::albums(guard.catalog_ref()?)?;
            crate::records::encode_album_list(&albums)
        };
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        if buffer.len() < encoded.len() {
            // SAFETY: the caller provides a writable count even when its buffer is too small.
            unsafe { crate::api::write_out(bytes_written, encoded.len())? };
            bail!(
                ResourceLimitExceeded,
                "the destination buffer is smaller than the album list"
            );
        }
        write_record(&encoded, buffer, bytes_written)
    })
}

/// # Safety
///
/// As [`chur_album_create`].
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_tag_create(
    session: Handle,
    name: *const u8,
    name_length: u32,
    out_tag_id: *mut u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointer above for the call.
        let text = unsafe { crate::api::borrow_bytes(name, name_length)? };
        let text = core::str::from_utf8(text)
            .map_err(|_| Error::new(ChurStatus::InvalidInput, "the tag name is not UTF-8"))?;
        let tag_id = chur_crypto::random::id()?;
        let tag = Tag {
            tag_id,
            name: text.to_owned(),
            created_ms: crate::api::now_ms(),
        };
        with_catalog_mut(&entry, |catalog| store::put_tag(catalog, &tag))?;
        // SAFETY: the caller guarantees 16 writable bytes.
        unsafe { crate::api::write_id(out_tag_id, &tag_id) }
    })
}

/// # Safety
///
/// `destination` points to `capacity` writable bytes and `bytes_written`
/// points to one writable `usize`, as in [`chur_album_list`].
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_tag_list(
    session: Handle,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        let entry = registry::get(session, Kind::Session)?;
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let encoded = {
            let guard = registry::lock(guarded);
            let tags = store::tags(guard.catalog_ref()?)?;
            crate::records::encode_tag_list(&tags)
        };
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        if buffer.len() < encoded.len() {
            unsafe { crate::api::write_out(bytes_written, encoded.len())? };
            bail!(
                ResourceLimitExceeded,
                "the destination buffer is smaller than the tag list"
            );
        }
        write_record(&encoded, buffer, bytes_written)
    })
}

/// # Safety
///
/// As [`chur_album_set_membership`].
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_object_set_tag(
    session: Handle,
    tag_id: *const u8,
    object: *const ChurObjectRefV1,
    tagged: u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointers above for the call.
        let tag = Id::from_slice(unsafe { crate::api::borrow_bytes(tag_id, 16)? })?;
        let object_id = unsafe { object_id_of(object)? };
        let flag = boolean(tagged)?;
        with_catalog_mut(&entry, |catalog| {
            store::set_object_tag(catalog, &tag, &object_id, flag)
        })
    })
}

/// # Safety
/// `object_ids` points to `object_count * 16` readable bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_favorites_set(
    session: Handle,
    object_ids: *const u8,
    object_count: u32,
    favorite: u8,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let ids = unsafe { selection_ids(object_ids, object_count)? };
        let favorite = boolean(favorite)?;
        let now = crate::api::now_ms();
        with_catalog_mut(&entry, |catalog| {
            store::set_favorites(catalog, &ids, favorite, now)
        })
    })
}

/// # Safety
/// Identifiers, name, selection, and output point to their declared lengths.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_tag_apply_selection(
    session: Handle,
    tag_id: *const u8,
    name: *const u8,
    name_length: u32,
    object_ids: *const u8,
    object_count: u32,
    tagged: u8,
    out_tag_id: *mut u8,
) -> Status {
    guard_status_for(session, || {
        ensure!(
            !out_tag_id.is_null(),
            InvalidInput,
            "the tag output is null"
        );
        let entry = registry::get(session, Kind::Session)?;
        let id = unsafe { optional_album_id(tag_id)? };
        let tagged = boolean(tagged)?;
        let ids = unsafe { selection_ids(object_ids, object_count)? };
        let new_tag = if id.is_none() {
            let bytes = unsafe { crate::api::borrow_bytes(name, name_length)? };
            let text = core::str::from_utf8(bytes)
                .map_err(|_| Error::new(ChurStatus::InvalidInput, "the tag name is not UTF-8"))?;
            Some(Tag {
                tag_id: chur_crypto::random::id()?,
                name: text.to_owned(),
                created_ms: crate::api::now_ms(),
            })
        } else {
            ensure!(
                name_length == 0,
                InvalidInput,
                "an existing tag needs no new name"
            );
            None
        };
        let result = with_catalog_mut(&entry, |catalog| {
            store::apply_tag_selection(catalog, id.as_ref(), new_tag.as_ref(), &ids, tagged)
        })?;
        unsafe { crate::api::write_id(out_tag_id, &result) }
    })
}

/// # Safety
/// `tag_id` points to 16 bytes and `name` to `name_length` bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_tag_rename(
    session: Handle,
    tag_id: *const u8,
    name: *const u8,
    name_length: u32,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let id = Id::from_slice(unsafe { crate::api::borrow_bytes(tag_id, 16)? })?;
        let bytes = unsafe { crate::api::borrow_bytes(name, name_length)? };
        let text = core::str::from_utf8(bytes)
            .map_err(|_| Error::new(ChurStatus::InvalidInput, "the tag name is not UTF-8"))?;
        with_catalog_mut(&entry, |catalog| store::rename_tag(catalog, &id, text))
    })
}

/// # Safety
/// `tag_id` points to 16 readable bytes.
#[unsafe(no_mangle)]
#[expect(unsafe_code, reason = "the C ABI requires an exported symbol")]
pub unsafe extern "C" fn chur_tag_delete(session: Handle, tag_id: *const u8) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let id = Id::from_slice(unsafe { crate::api::borrow_bytes(tag_id, 16)? })?;
        with_catalog_mut(&entry, |catalog| store::delete_tag(catalog, &id))
    })
}

#[expect(unsafe_code, reason = "the C ABI supplies a raw selection pointer")]
unsafe fn selection_ids(pointer: *const u8, count: u32) -> Result<Vec<Id>> {
    ensure!(
        count > 0 && u64::from(count) <= chur_core::limits::catalog::OBJECTS_MAX,
        InvalidInput,
        "the selection size is outside the object bound"
    );
    let size = count.checked_mul(16).ok_or_else(|| {
        Error::new(
            ChurStatus::ResourceLimitExceeded,
            "the selection length overflows",
        )
    })?;
    ensure!(
        !pointer.is_null(),
        InvalidInput,
        "the selection pointer is null"
    );
    // SAFETY: the caller supplies `count * 16` readable bytes for this call.
    // The size was checked above against the catalog's object bound.
    let bytes = unsafe { core::slice::from_raw_parts(pointer, size as usize) };
    bytes
        .as_chunks::<16>()
        .0
        .iter()
        .map(|chunk| Id::new(*chunk))
        .collect()
}

/// # Safety
///
/// `object` points to a valid reference and `bytes` covers `length` bytes.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_derived_put(
    session: Handle,
    object: *const ChurObjectRefV1,
    kind: u32,
    width: u32,
    height: u32,
    bytes: *const u8,
    length: u32,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointers above for the call.
        let object_id = unsafe { object_id_of(object)? };
        let kind = stream_kind(kind)?;
        let payload = Zeroizing::new(unsafe { crate::api::borrow_large(bytes, length)? }.to_vec());
        let now = crate::api::now_ms();
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let mut guard = registry::lock(guarded);
        chur_media::derived::put(&mut guard, &object_id, kind, width, height, &payload, now)?;
        Ok(())
    })
}

/// # Safety
///
/// As [`chur_vault_slots`], with a valid `ChurObjectRefV1`.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_derived_read(
    session: Handle,
    object: *const ChurObjectRefV1,
    kind: u32,
    destination: *mut u8,
    capacity: usize,
    bytes_written: *mut usize,
) -> Status {
    guard_status_for(session, || {
        // SAFETY: the caller guarantees `bytes_written` is writable.
        let _ = unsafe { crate::api::write_out(bytes_written, 0usize) };
        let entry = registry::get(session, Kind::Session)?;
        // SAFETY: the caller guarantees the pointer above for the call.
        let object_id = unsafe { object_id_of(object)? };
        let kind = stream_kind(kind)?;
        let Entry::Session {
            session: guarded, ..
        } = entry.as_ref()
        else {
            return Err(wrong_type());
        };
        let plaintext = {
            let guard = registry::lock(guarded);
            chur_media::derived::read(&guard, &object_id, kind)?
        };
        // SAFETY: the caller guarantees `destination` covers `capacity` bytes.
        let buffer = unsafe { crate::api::borrow_bytes_mut(destination, capacity)? };
        write_record(&plaintext, buffer, bytes_written)
    })
}

fn wrong_type() -> Error {
    Error::new(ChurStatus::InvalidInput, "the handle is of another type")
}

#[expect(unsafe_code, reason = "the C ABI passes a borrowed identifier")]
unsafe fn optional_album_id(pointer: *const u8) -> Result<Option<Id>> {
    let bytes = unsafe { crate::api::borrow_bytes(pointer, 16)? };
    if bytes.iter().all(|byte| *byte == 0) {
        Ok(None)
    } else {
        Id::from_slice(bytes).map(Some)
    }
}

fn boolean(value: u8) -> Result<bool> {
    match value {
        0 => Ok(false),
        1 => Ok(true),
        _ => Err(Error::new(
            ChurStatus::NonCanonicalEncoding,
            "a boolean argument is neither 0x00 nor 0x01",
        )),
    }
}

fn stream_kind(value: u32) -> Result<StreamKind> {
    u8::try_from(value)
        .ok()
        .and_then(StreamKind::from_value)
        .ok_or_else(|| {
            Error::new(
                ChurStatus::InvalidInput,
                "the call names an unallocated stream kind",
            )
        })
}

/// # Safety
///
/// `object` points to a valid `ChurObjectRefV1`.
#[expect(unsafe_code, reason = "the caller's pointer contract is stated above")]
unsafe fn object_id_of(object: *const ChurObjectRefV1) -> Result<Id> {
    // SAFETY: the caller guarantees a valid, aligned structure for the call.
    let reference = unsafe { crate::api::read_request(object)? };
    Id::from_slice(&reference.object_id)
}

fn with_session_mut<T>(
    entry: &std::sync::Arc<Entry>,
    body: impl FnOnce(&mut Session) -> Result<T>,
) -> Result<T> {
    let Entry::Session {
        session: guarded, ..
    } = entry.as_ref()
    else {
        return Err(wrong_type());
    };
    let mut guard = registry::lock(guarded);
    body(&mut guard)
}

fn with_album_mutation(
    entry: &std::sync::Arc<Entry>,
    mutation: chur_catalog::own_sync::AlbumMutation<'_>,
) -> Result<Option<Id>> {
    with_session_mut(entry, |session| mutate_album_session(session, mutation))
}

fn mutate_album_session(
    session: &mut Session,
    mutation: chur_catalog::own_sync::AlbumMutation<'_>,
) -> Result<Option<Id>> {
    chur_media::keys::ensure_default_collection(session)?;
    let root = session.root_secret()?.duplicate();
    let vault = session.vault_id();
    if chur_catalog::sync_membership::load(session.catalog_ref()?)?.is_none() {
        chur_catalog::sync_receive::provision_local_identity(session.catalog()?, &root, vault)?;
    }
    chur_catalog::own_sync::mutate_album(session.catalog()?, &root, vault, mutation)
}

fn with_catalog_mut<T>(
    entry: &std::sync::Arc<Entry>,
    body: impl FnOnce(&mut chur_catalog::CatalogDb) -> Result<T>,
) -> Result<T> {
    with_session_mut(entry, |session| body(session.catalog()?))
}

/// # Safety
///
/// `bytes_written` points to a writable `size_t`.
fn write_record(record: &[u8], buffer: &mut [u8], bytes_written: *mut usize) -> Result<()> {
    ensure!(
        buffer.len() >= record.len(),
        ResourceLimitExceeded,
        "the destination buffer is smaller than the record"
    );
    buffer[..record.len()].copy_from_slice(record);
    // SAFETY: the caller guarantees `bytes_written` is writable, which every
    // export that reaches here has already checked once.
    #[expect(unsafe_code, reason = "the caller's pointer contract is stated above")]
    unsafe {
        crate::api::write_out(bytes_written, record.len())
    }
}

pub(crate) fn run_deletion(session: &mut Session, object_id: &Id, now_ms: u64) -> Result<()> {
    deletion::begin(session.catalog()?, object_id)?;
    finish_pending_deletions(session, now_ms)
}

pub(crate) fn sweep_expired_trash(session: &mut Session, now_ms: u64) -> Result<u64> {
    let trusted = chur_catalog::trusted_time::now(session.catalog()?, now_ms)?;
    finish_pending_deletions(session, now_ms)?;
    chur_catalog::notes::purge_expired(session.catalog()?, trusted)?;
    let ids = trash::pending(session.catalog_ref()?, Some(trusted))?;
    for id in ids {
        run_deletion(session, &id, now_ms)?;
    }
    if let Ok(catalog) = session.catalog() {
        let _ = catalog.checkpoint();
    }
    Ok(trusted)
}

pub(crate) fn finish_pending_deletions(session: &mut Session, now_ms: u64) -> Result<()> {
    let _lifecycle = registry::reader_lifecycle();
    let store_id = session.object_store_id();
    let root = session.root_dir().clone();
    let pending = deletion::sweep(session.catalog_ref()?)?;
    for entry in pending {
        registry::invalidate_object_readers(session, &entry.object_id)?;
        if !entry.erased {
            let secret = session.root_secret()?.duplicate();
            let vault_id = session.vault_id();
            deletion::erase_with_sync(
                session.catalog()?,
                &secret,
                vault_id,
                &entry.object_id,
                now_ms,
            )?;
        }
        for container in &entry.containers {
            chur_media::store::unlink_container(&root, &store_id, container)?;
        }
        deletion::finish(session.catalog()?, &entry.object_id)?;
        deletion::discard_tombstone(session.catalog()?, &entry.object_id)?;
    }
    session.catalog()?.checkpoint()?;
    Ok(())
}

/// # Safety
///
/// `destination_fd` is open, writable, and seekable for the duration of the
/// call, and `out_operation` points to a writable handle. §13 has Rust
/// duplicate the descriptor, so the caller closes its own on its own schedule.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_backup_create(
    session: Handle,
    destination_fd: i32,
    out_operation: *mut Handle,
) -> Status {
    guard_status_for(session, || {
        let entry = registry::get(session, Kind::Session)?;
        let Entry::Session { .. } = entry.as_ref() else {
            return Err(wrong_type());
        };
        // SAFETY: the caller guarantees the descriptor for the duration of the
        // call; the duplicate is Rust's from here on.
        let mut destination = unsafe { crate::api::duplicate_descriptor(destination_fd)? };
        crate::provider_io::require_archive_output(&mut destination)?;
        let now = crate::api::now_ms();
        let operation = crate::operation::Operation::spawn(
            crate::operation::OperationKind::Backup,
            0,
            move |shared| {
                let Entry::Session { session, .. } = entry.as_ref() else {
                    return Err(wrong_type());
                };
                let mut guard = registry::lock(session);
                let mut progress =
                    crate::operation::SharedProgress::new(shared, crate::operation::Stage::Running);
                chur_media::backup::create(&mut guard, &mut destination, now, &mut progress)?;
                destination
                    .sync_all()
                    .map_err(|_| {
                        chur_core::err!(IoFailure, "the package could not be made durable")
                    })
                    .map(|_| None)
            },
        )?;
        let handle = registry::insert(Entry::Operation {
            owner: session,
            operation,
        })?;
        // SAFETY: the caller guarantees `out_operation` is writable.
        unsafe { crate::api::write_out(out_operation, handle) }
    })
}

/// # Safety
///
/// `source_fd` is open, readable, and seekable for the duration of the call,
/// `password` points to `password_length` readable bytes, and `out_operation`
/// points to a writable handle. The credential is not retained after the call
/// returns.
#[unsafe(no_mangle)]
#[expect(
    unsafe_code,
    reason = "ADR-0016: the v1 C ABI requires an exported symbol"
)]
pub unsafe extern "C" fn chur_backup_restore(
    runtime: Handle,
    source_fd: i32,
    password: *const u8,
    password_length: u32,
    out_operation: *mut Handle,
) -> Status {
    guard_status_for(runtime, || {
        let entry = registry::get(runtime, Kind::Runtime)?;
        let Entry::Runtime(guarded) = entry.as_ref() else {
            return Err(wrong_type());
        };
        // SAFETY: the caller guarantees the pointer above for the call. §12
        // keeps the credential inside Rust: it is copied into a zeroizing
        // buffer here and the caller's pointer is not retained.
        let secret = zeroize::Zeroizing::new(
            unsafe { crate::api::borrow_bytes(password, password_length)? }.to_vec(),
        );
        let root = {
            let guard = registry::lock(guarded);
            guard.root().clone()
        };
        // SAFETY: as above for the descriptor.
        let mut source = unsafe { crate::api::duplicate_descriptor(source_fd)? };
        crate::provider_io::require_regular(&source)?;
        let operation = crate::operation::Operation::spawn(
            crate::operation::OperationKind::Restore,
            0,
            move |shared| {
                let mut progress =
                    crate::operation::SharedProgress::new(shared, crate::operation::Stage::Running);
                chur_media::backup::restore(&root, &mut source, &secret, &mut progress)
                    .map(|_| None)
            },
        )?;
        let handle = registry::insert(Entry::Operation {
            owner: runtime,
            operation,
        })?;
        // SAFETY: the caller guarantees `out_operation` is writable.
        unsafe { crate::api::write_out(out_operation, handle) }
    })
}

#[cfg(test)]
mod tests {
    #![allow(clippy::expect_used, clippy::unwrap_used)]

    use super::*;
    use chur_catalog::{notes, paths::VaultRoot};
    use chur_crypto::random;
    use chur_format::constants::MediaClass;

    const PASSWORD: &[u8] = b"trusted time sweep password";
    const NOW: u64 = 1_700_000_000_000;
    const MONTH: u64 = chur_catalog::trash::RETENTION_MS;

    struct Directory(std::path::PathBuf);
    impl Drop for Directory {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    #[test]
    fn a_forward_clock_jump_erases_nothing_trashed_just_before_it() {
        let directory = Directory(std::env::temp_dir().join(format!(
            "chur-trusted-time-{}",
            random::id().unwrap().to_hex()
        )));
        let mut session = vault::create(&VaultRoot::new(&directory.0), PASSWORD, NOW)
            .unwrap()
            .activate()
            .unwrap();
        let bytes = Zeroizing::new(vec![7u8; 1_000]);
        let object = chur_media::import::import_bytes(
            &mut session,
            chur_media::import::SourceCapability {
                requested_object_id: None,
                seekable: true,
                known_length: Some(1_000),
                content_type_hint: "application/octet-stream".into(),
                original_filename: Some("item.bin".into()),
                capture_time_ms: Some(7),
            },
            chur_media::import::CanonicalMedia {
                media_class: MediaClass::Opaque,
                width: 0,
                height: 0,
                duration_ms: 0,
            },
            "application/octet-stream",
            &bytes,
            NOW,
        )
        .unwrap();
        let trusted = sweep_expired_trash(&mut session, NOW).unwrap();
        assert_eq!(trusted, NOW);
        trash::set(session.catalog().unwrap(), &[object], false, trusted).unwrap();
        let note = notes::save(
            session.catalog().unwrap(),
            None,
            0,
            "kept",
            "body",
            false,
            notes::NoteFormat::PlainText,
            NOW,
        )
        .unwrap();
        notes::change(
            session.catalog().unwrap(),
            &note.id,
            note.revision,
            3,
            trusted,
        )
        .unwrap();

        let after = sweep_expired_trash(&mut session, NOW + MONTH + 1).unwrap();
        assert_eq!(after, NOW);
        assert_eq!(
            trash::pending(session.catalog_ref().unwrap(), None).unwrap(),
            vec![object]
        );
        assert_eq!(
            notes::get(session.catalog_ref().unwrap(), &note.id)
                .unwrap()
                .deleted_ms,
            Some(NOW)
        );
    }
}
