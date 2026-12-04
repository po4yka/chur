#![expect(
    unsafe_code,
    reason = "ADR-0040: JNI requires an exported symbol whose name encodes the Java class and method"
)]
use chur_ffi::api::Status;
use chur_ffi::records::{
    ChurContentInfoV1, ChurCreateRequestV1, ChurImportRequestV2, ChurObjectRefV1, ChurProgressV1,
    ChurQueryV1, ChurRuntimeConfigV1, ChurScanRequestV1, ChurUnlockRequestV1,
};
use chur_ffi::sync::ChurSyncReportV1;
use jni::objects::{JByteArray, JByteBuffer, JClass, JIntArray, JLongArray, JString};
use jni::sys::{jboolean, jint, jlong};
use jni::{Env, EnvUnowned};

use crate::convert::{
    INTERNAL_FAILURE, INVALID_INPUT, byte_array, direct_buffer, fixed_array, string_bytes,
    write_bytes, write_ints, write_long, write_longs,
};

const ID_LEN: usize = 16;

const SECRET_LEN: usize = 32;

const CURSOR_LEN: usize = 42;

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_abiVersionMajor(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> jint {
    crate::convert::contain(0, || chur_ffi::chur_abi_version_major() as jint)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_abiVersionMinor(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> jint {
    crate::convert::contain(0, || chur_ffi::chur_abi_version_minor() as jint)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_capabilities(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> jlong {
    crate::convert::contain(0, || chur_ffi::chur_capabilities() as jlong)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectFormatMin(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> jint {
    crate::convert::contain(0xffff, || jint::from(chur_ffi::chur_object_format_min()))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectFormatMax(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> jint {
    crate::convert::contain(0, || jint::from(chur_ffi::chur_object_format_max()))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_keySlotFormatMin(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> jint {
    crate::convert::contain(0xffff, || jint::from(chur_ffi::chur_key_slot_format_min()))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_keySlotFormatMax(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> jint {
    crate::convert::contain(0, || jint::from(chur_ffi::chur_key_slot_format_max()))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_buildFlavor(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> jint {
    crate::convert::contain(0, || chur_ffi::chur_build_flavor() as jint)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_statusIsKnown(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    value: jint,
) -> jboolean {
    crate::convert::contain(jboolean::from(false), || {
        jboolean::from(chur_ffi::chur_status_is_known(value))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_runtimeOpen<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    root: JString<'local>,
    out_runtime: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(bytes) = string_bytes(env, &root) else {
            return INVALID_INPUT;
        };
        let config = ChurRuntimeConfigV1 {
            root_path: bytes.as_ptr(),
            root_path_length: match u32::try_from(bytes.len()) {
                Ok(value) => value,
                Err(_) => return INVALID_INPUT,
            },
        };
        let mut handle = 0u64;
        // SAFETY: `config` is a live local and `handle` is a live local, so both
        // satisfy the pointer contract of the export for the length of the call.
        let status = unsafe { chur_ffi::api::chur_runtime_open(&config, &mut handle) };
        finish_handle(env, status, &out_runtime, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_runtimeClose(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    runtime: jlong,
) -> jint {
    crate::convert::contain(INTERNAL_FAILURE, || {
        // SAFETY: the handle is a scalar the export validates itself.
        unsafe { chur_ffi::api::chur_runtime_close(handle_of(runtime)) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_syncStage<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    runtime: jlong,
    vault_id: JByteArray<'local>,
    kind: jint,
    staged_at_ms: jlong,
    record: JByteBuffer<'local>,
    length: jint,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(vault_id) = fixed_array(env, &vault_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &record) else {
            return INVALID_INPUT;
        };
        let (Ok(kind), Ok(staged_at_ms), Ok(length)) = (
            u8::try_from(kind),
            u64::try_from(staged_at_ms),
            u32::try_from(length),
        ) else {
            return INVALID_INPUT;
        };
        if length as usize > capacity {
            return INVALID_INPUT;
        }
        // SAFETY: the identifier and direct buffer remain live for this call.
        unsafe {
            chur_ffi::sync::chur_sync_stage(
                handle_of(runtime),
                vault_id.as_ptr(),
                kind,
                staged_at_ms,
                address,
                length,
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_syncProcess<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    now_ms: jlong,
    out_counts: JLongArray<'local>,
    out_status: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Ok(now_ms) = u64::try_from(now_ms) else {
            return INVALID_INPUT;
        };
        let mut report = ChurSyncReportV1 {
            applied: 0,
            duplicates: 0,
            pending: 0,
            rejected: 0,
            first_rejection: 0,
            reserved: [0; 4],
        };
        // SAFETY: `report` is a live writable local.
        let status =
            unsafe { chur_ffi::sync::chur_sync_process(handle_of(session), now_ms, &mut report) };
        if status != 0 {
            return status;
        }
        if !write_longs(
            env,
            &out_counts,
            &[
                report.applied as jlong,
                report.duplicates as jlong,
                report.pending as jlong,
                report.rejected as jlong,
            ],
            0,
        ) || !write_ints(env, &out_status, &[report.first_rejection])
        {
            return INVALID_INPUT;
        }
        0
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_syncHeads<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: the direct buffer and writable local remain live for this call.
        let status = unsafe {
            chur_ffi::sync::chur_sync_heads(handle_of(session), address, capacity, &mut written)
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_syncForkState<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    out_counts: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let (mut detected, mut acknowledged) = (0u64, 0u64);
        // SAFETY: both out-parameters are live writable locals.
        let status = unsafe {
            chur_ffi::sync::chur_sync_fork_state(
                handle_of(session),
                &mut detected,
                &mut acknowledged,
            )
        };
        if status != 0 {
            return status;
        }
        if !write_longs(
            env,
            &out_counts,
            &[detected as jlong, acknowledged as jlong],
            0,
        ) {
            return INVALID_INPUT;
        }
        0
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_syncForkAcknowledge<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |_env| {
        chur_ffi::sync::chur_sync_fork_acknowledge(handle_of(session))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultPresent<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    runtime: jlong,
    out_present: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut present = 0u8;
        // SAFETY: `present` is a live local.
        let status =
            unsafe { chur_ffi::product::chur_vault_present(handle_of(runtime), &mut present) };
        if status != 0 {
            return status;
        }
        if write_bytes(env, &out_present, &[present]) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultCreateBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    runtime: jlong,
    password: JByteArray<'local>,
    memory_kib: jint,
    iterations: jint,
    parallelism: jint,
    out_creation: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(bytes) = byte_array(env, &password) else {
            return INVALID_INPUT;
        };
        let request = ChurCreateRequestV1 {
            password: bytes.as_ptr(),
            password_length: match u32::try_from(bytes.len()) {
                Ok(value) => value,
                Err(_) => return INVALID_INPUT,
            },
            memory_kib: memory_kib as u32,
            iterations: iterations as u32,
            parallelism: parallelism as u32,
        };
        let mut handle = 0u64;
        // SAFETY: `request` and `handle` are live locals.
        let status = unsafe {
            chur_ffi::product::chur_vault_create_begin(handle_of(runtime), &request, &mut handle)
        };
        finish_handle(env, status, &out_creation, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultCreationAddRecoverySlot<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    creation: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_vault_creation_add_recovery_slot(
                handle_of(creation),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultCreationActivate<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    creation: jlong,
    out_session: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut handle = 0u64;
        // SAFETY: `handle` is a live local.
        let status = unsafe {
            chur_ffi::product::chur_vault_creation_activate(handle_of(creation), &mut handle)
        };
        finish_handle(env, status, &out_session, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultCreationAbandon(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    creation: jlong,
) -> jint {
    crate::convert::contain(INTERNAL_FAILURE, || {
        // SAFETY: the handle is a scalar the export validates itself.
        unsafe { chur_ffi::product::chur_vault_creation_abandon(handle_of(creation)) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultUnlock<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    runtime: jlong,
    factor: jint,
    secret: JByteArray<'local>,
    out_session: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(bytes) = byte_array(env, &secret) else {
            return INVALID_INPUT;
        };
        let Ok(factor) = u8::try_from(factor) else {
            return INVALID_INPUT;
        };
        let request = ChurUnlockRequestV1 {
            factor,
            reserved: [0; 3],
            secret: bytes.as_ptr(),
            secret_length: match u32::try_from(bytes.len()) {
                Ok(value) => value,
                Err(_) => return INVALID_INPUT,
            },
        };
        let mut handle = 0u64;
        // SAFETY: `request` and `handle` are live locals.
        let status =
            unsafe { chur_ffi::api::chur_vault_unlock(handle_of(runtime), &request, &mut handle) };
        finish_handle(env, status, &out_session, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultLock(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    session: jlong,
    reason: jint,
) -> jint {
    crate::convert::contain(INTERNAL_FAILURE, || {
        // SAFETY: both arguments are scalars the export validates itself.
        unsafe { chur_ffi::api::chur_vault_lock(handle_of(session), reason as u32) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sessionClose(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    session: jlong,
) -> jint {
    crate::convert::contain(INTERNAL_FAILURE, || {
        // SAFETY: the handle is a scalar the export validates itself.
        unsafe { chur_ffi::api::chur_session_close(handle_of(session)) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingIdentity<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_identity(
                handle_of(session),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingOverview<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is live and the buffer is direct.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_overview(
                handle_of(session),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingInspectEnrollment<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    enrollment: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(enrollment) = byte_array(env, &enrollment) else {
            return INVALID_INPUT;
        };
        let Ok(enrollment_length) = u32::try_from(enrollment.len()) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: the vector, `written`, and direct buffer stay live for the call.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_inspect_enrollment(
                enrollment.as_ptr(),
                enrollment_length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingPrepare<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    collection_id: JByteArray<'local>,
    recipient_enrollment: JByteArray<'local>,
    permissions: jint,
    fingerprint_verified: jboolean,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(collection_id) = fixed_array(env, &collection_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(recipient_enrollment) = byte_array(env, &recipient_enrollment) else {
            return INVALID_INPUT;
        };
        let Ok(recipient_enrollment_length) = u32::try_from(recipient_enrollment.len()) else {
            return INVALID_INPUT;
        };
        let Ok(permissions) = u8::try_from(permissions) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: the vectors, `written`, and direct buffer stay live for the call.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_prepare(
                handle_of(session),
                collection_id.as_ptr(),
                recipient_enrollment.as_ptr(),
                recipient_enrollment_length,
                permissions,
                u8::from(fingerprint_verified),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingPrepareDevice<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    collection_id: JByteArray<'local>,
    recipient_evidence: JByteBuffer<'local>,
    recipient_evidence_length: jint,
    recipient_device_id: JByteArray<'local>,
    permissions: jint,
    fingerprint_verified: jboolean,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(collection_id) = fixed_array(env, &collection_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(recipient_device_id) = fixed_array(env, &recipient_device_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some((evidence_address, evidence_capacity)) = direct_buffer(env, &recipient_evidence)
        else {
            return INVALID_INPUT;
        };
        let Ok(evidence_length) = usize::try_from(recipient_evidence_length) else {
            return INVALID_INPUT;
        };
        if evidence_length > evidence_capacity {
            return INVALID_INPUT;
        }
        let Ok(evidence_length) = u32::try_from(evidence_length) else {
            return INVALID_INPUT;
        };
        let Ok(permissions) = u8::try_from(permissions) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: the arrays, direct buffers, and `written` stay live for the call.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_prepare_device(
                handle_of(session),
                collection_id.as_ptr(),
                evidence_address,
                evidence_length,
                recipient_device_id.as_ptr(),
                permissions,
                u8::from(fingerprint_verified),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingRevoke<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    collection_id: JByteArray<'local>,
    recipient_vault_id: JByteArray<'local>,
    recipient_device_id: JByteArray<'local>,
    accepted_at_ms: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(collection_id) = fixed_array(env, &collection_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(recipient_vault_id) = fixed_array(env, &recipient_vault_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(recipient_device_id) = fixed_array(env, &recipient_device_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Ok(accepted_at_ms) = u64::try_from(accepted_at_ms) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: the identifier vectors, `written`, and direct buffer stay live.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_revoke(
                handle_of(session),
                collection_id.as_ptr(),
                recipient_vault_id.as_ptr(),
                recipient_device_id.as_ptr(),
                accepted_at_ms,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingAccept<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    bundle: JByteBuffer<'local>,
    length: jint,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &bundle) else {
            return INVALID_INPUT;
        };
        let Ok(length) = usize::try_from(length) else {
            return INVALID_INPUT;
        };
        if length > capacity {
            return INVALID_INPUT;
        }
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        // SAFETY: the direct buffer covers `length` live readable bytes.
        unsafe { chur_ffi::sharing::chur_sharing_accept(handle_of(session), address, length) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingPublication<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    collection_id: JByteArray<'local>,
    after_object_id: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(collection_id) = fixed_array(env, &collection_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(after_object_id) = fixed_array(env, &after_object_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some((destination_ptr, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0;
        // SAFETY: the fixed IDs, direct buffer, and output remain live for this call.
        let status = unsafe {
            chur_ffi::sharing_publish::chur_sharing_publication(
                handle_of(session),
                collection_id.as_ptr(),
                after_object_id.as_ptr(),
                destination_ptr,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingAuthor<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    collection_id: JByteArray<'local>,
    object_id: JByteArray<'local>,
    store_id: JByteArray<'local>,
    expected_length: jlong,
    expected_sha256: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(collection_id) = fixed_array(env, &collection_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(object_id) = fixed_array(env, &object_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(store_id) = fixed_array(env, &store_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(expected_sha256) = fixed_array(env, &expected_sha256, 32) else {
            return INVALID_INPUT;
        };
        let Some((destination_ptr, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(expected_length) = u64::try_from(expected_length) else {
            return INVALID_INPUT;
        };
        let mut written = 0;
        // SAFETY: fixed inputs, direct buffer, and output remain live for this call.
        let status = unsafe {
            chur_ffi::sharing_publish::chur_sharing_author(
                handle_of(session),
                collection_id.as_ptr(),
                object_id.as_ptr(),
                store_id.as_ptr(),
                expected_length,
                expected_sha256.as_ptr(),
                destination_ptr,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingObjectRead<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    offset: jlong,
    max_bytes: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
    range_sha256: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(object_id) = fixed_array(env, &object_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some((destination_ptr, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Some(_) = fixed_array(env, &range_sha256, 32) else {
            return INVALID_INPUT;
        };
        let Ok(offset) = u64::try_from(offset) else {
            return INVALID_INPUT;
        };
        let Ok(max_bytes) = u32::try_from(max_bytes) else {
            return INVALID_INPUT;
        };
        let mut written = 0;
        let mut sha256 = [0u8; 32];
        // SAFETY: the fixed ID, direct buffer, and outputs remain live for this call.
        let status = unsafe {
            chur_ffi::sharing_publish::chur_sharing_object_read(
                handle_of(session),
                object_id.as_ptr(),
                offset,
                max_bytes,
                destination_ptr,
                capacity,
                &mut written,
                sha256.as_mut_ptr(),
            )
        };
        if status == 0 && !write_bytes(env, &range_sha256, &sha256) {
            return INVALID_INPUT;
        }
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingReceive<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    bundle: JByteBuffer<'local>,
    bundle_length: jint,
    operations: JByteBuffer<'local>,
    operations_length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((bundle_ptr, bundle_capacity)) = direct_buffer(env, &bundle) else {
            return INVALID_INPUT;
        };
        let Some((operations_ptr, operations_capacity)) = direct_buffer(env, &operations) else {
            return INVALID_INPUT;
        };
        let Some((destination_ptr, destination_capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(bundle_length) = usize::try_from(bundle_length) else {
            return INVALID_INPUT;
        };
        let Ok(operations_length) = usize::try_from(operations_length) else {
            return INVALID_INPUT;
        };
        if bundle_length > bundle_capacity || operations_length > operations_capacity {
            return INVALID_INPUT;
        }
        let Ok(bundle_length) = u32::try_from(bundle_length) else {
            return INVALID_INPUT;
        };
        let Ok(operations_length) = u32::try_from(operations_length) else {
            return INVALID_INPUT;
        };
        let mut written = 0;
        // SAFETY: direct buffers and the out-parameter remain live for the call.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_receive(
                handle_of(session),
                bundle_ptr,
                bundle_length,
                operations_ptr,
                operations_length,
                destination_ptr,
                destination_capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingDownloadOffset<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    collection_id: JByteArray<'local>,
    object_id: JByteArray<'local>,
    out_offset: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(collection_id) = fixed_array(env, &collection_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(object_id) = fixed_array(env, &object_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let mut offset = 0u64;
        // SAFETY: the fixed identifier arrays and output local remain live for the call.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_download_offset(
                handle_of(session),
                collection_id.as_ptr(),
                object_id.as_ptr(),
                &mut offset,
            )
        };
        if status != 0 {
            return status;
        }
        if write_long(env, &out_offset, 0, offset as jlong) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingDownloadAppend<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    collection_id: JByteArray<'local>,
    object_id: JByteArray<'local>,
    offset: jlong,
    bytes: JByteBuffer<'local>,
    length: jint,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(collection_id) = fixed_array(env, &collection_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(object_id) = fixed_array(env, &object_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some((bytes_ptr, capacity)) = direct_buffer(env, &bytes) else {
            return INVALID_INPUT;
        };
        let Ok(offset) = u64::try_from(offset) else {
            return INVALID_INPUT;
        };
        let Ok(length) = usize::try_from(length) else {
            return INVALID_INPUT;
        };
        if length > capacity {
            return INVALID_INPUT;
        }
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        // SAFETY: the fixed identifiers and direct buffer remain live for the call.
        unsafe {
            chur_ffi::sharing::chur_sharing_download_append(
                handle_of(session),
                collection_id.as_ptr(),
                object_id.as_ptr(),
                offset,
                bytes_ptr,
                length,
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingDownloadFinish<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    collection_id: JByteArray<'local>,
    object_id: JByteArray<'local>,
    now_ms: jlong,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(collection_id) = fixed_array(env, &collection_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(object_id) = fixed_array(env, &object_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Ok(now_ms) = u64::try_from(now_ms) else {
            return INVALID_INPUT;
        };
        // SAFETY: both fixed identifier arrays remain live for the call.
        unsafe {
            chur_ffi::sharing::chur_sharing_download_finish(
                handle_of(session),
                collection_id.as_ptr(),
                object_id.as_ptr(),
                now_ms,
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_catalogQuery<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    scope: jint,
    sort: jint,
    kinds: jint,
    limit: jint,
    scope_id: JByteArray<'local>,
    cursor: JByteArray<'local>,
    terms: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(scope_bytes) = fixed_array(env, &scope_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let mut scope_array = [0u8; ID_LEN];
        scope_array.copy_from_slice(&scope_bytes);

        let cursor_bytes = byte_array(env, &cursor);
        let mut cursor_array = [0u8; CURSOR_LEN];
        let cursor_present = match &cursor_bytes {
            Some(bytes) if bytes.len() == CURSOR_LEN => {
                cursor_array.copy_from_slice(bytes);
                1
            }
            Some(_) => return INVALID_INPUT,
            None => 0,
        };
        let terms_bytes = byte_array(env, &terms).unwrap_or_default();
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let (Ok(scope), Ok(sort), Ok(kinds), Ok(limit)) = (
            u8::try_from(scope),
            u8::try_from(sort),
            u16::try_from(kinds),
            u32::try_from(limit),
        ) else {
            return INVALID_INPUT;
        };
        let query = ChurQueryV1 {
            scope,
            sort,
            kinds,
            limit,
            scope_id: scope_array,
            cursor_present,
            cursor: cursor_array,
            terms: terms_bytes.as_ptr(),
            terms_length: match u32::try_from(terms_bytes.len()) {
                Ok(value) => value,
                Err(_) => return INVALID_INPUT,
            },
        };
        let mut written = 0usize;
        // SAFETY: `query` and `written` are live locals, and `address` with
        // `capacity` come from a direct buffer the JVM keeps alive for the call.
        let status = unsafe {
            chur_ffi::api::chur_catalog_query(
                handle_of(session),
                &query,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_importBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    source_fd: jint,
    seekable: jboolean,
    media_class: jint,
    width: jint,
    height: jint,
    duration_ms: jlong,
    known_length: jlong,
    capture_time_ms: jlong,
    content_type: JString<'local>,
    original_filename: JString<'local>,
    requested_object_id: JByteArray<'local>,
    out_import: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(content) = string_bytes(env, &content_type) else {
            return INVALID_INPUT;
        };
        let filename = string_bytes(env, &original_filename);
        let requested_id = if requested_object_id.is_null() {
            None
        } else {
            let Some(id) = fixed_array(env, &requested_object_id, ID_LEN) else {
                return INVALID_INPUT;
            };
            Some(id)
        };
        let (Ok(media_class), Ok(width), Ok(height)) = (
            u8::try_from(media_class),
            u32::try_from(width),
            u32::try_from(height),
        ) else {
            return INVALID_INPUT;
        };
        let request = ChurImportRequestV2 {
            requested_object_id: requested_id
                .as_ref()
                .map_or(core::ptr::null(), |id| id.as_ptr()),
            seekable: u8::from(seekable),
            known_length_present: u8::from(known_length >= 0),
            media_class,
            reserved: 0,
            width,
            height,
            duration_ms: duration_ms.max(0) as u64,
            known_length: known_length.max(0) as u64,
            capture_time_ms: capture_time_ms.max(0) as u64,
            capture_time_present: u8::from(capture_time_ms >= 0),
            reserved_two: [0; 7],
            content_type: content.as_ptr(),
            content_type_length: match u32::try_from(content.len()) {
                Ok(value) => value,
                Err(_) => return INVALID_INPUT,
            },
            original_filename: filename
                .as_ref()
                .map_or(core::ptr::null(), |bytes| bytes.as_ptr()),
            original_filename_length: filename
                .as_ref()
                .and_then(|bytes| u32::try_from(bytes.len()).ok())
                .unwrap_or(0),
        };
        let mut handle = 0u64;
        // SAFETY: every pointer in `request` refers to a live local, and `handle`
        // is a live local.
        let status = unsafe {
            chur_ffi::api::chur_import_begin(handle_of(session), source_fd, &request, &mut handle)
        };
        finish_handle(env, status, &out_import, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_exportBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    destination_fd: jint,
    out_export: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        let mut handle = 0u64;
        // SAFETY: `reference` and `handle` are live locals.
        let status = unsafe {
            chur_ffi::api::chur_export_begin(
                handle_of(session),
                &reference,
                destination_fd,
                &mut handle,
            )
        };
        finish_handle(env, status, &out_export, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_integrityScanBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    out_scan: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let single = byte_array(env, &object_id);
        let mut request = ChurScanRequestV1 {
            single_object: 0,
            reserved: [0; 7],
            object_id: [0; ID_LEN],
        };
        if let Some(bytes) = single {
            if bytes.len() != ID_LEN {
                return INVALID_INPUT;
            }
            request.single_object = 1;
            request.object_id.copy_from_slice(&bytes);
        }
        let mut handle = 0u64;
        // SAFETY: `request` and `handle` are live locals.
        let status = unsafe {
            chur_ffi::api::chur_integrity_scan_begin(handle_of(session), &request, &mut handle)
        };
        finish_handle(env, status, &out_scan, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_reencryptionBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    out_operation: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut handle = 0u64;
        // SAFETY: `handle` is a live local.
        let status = unsafe {
            chur_ffi::reencrypt::chur_reencryption_begin(handle_of(session), &mut handle)
        };
        finish_handle(env, status, &out_operation, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_reencryptionCounts<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    out_counts: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let (mut pending, mut failed) = (0u64, 0u64);
        // SAFETY: both targets are live locals.
        let status = unsafe {
            chur_ffi::reencrypt::chur_reencryption_counts(
                handle_of(session),
                &mut pending,
                &mut failed,
            )
        };
        if status != 0 {
            return status;
        }
        let values = [
            i64::try_from(pending).unwrap_or(i64::MAX),
            i64::try_from(failed).unwrap_or(i64::MAX),
        ];
        if crate::convert::write_longs(env, &out_counts, &values, 0) {
            0
        } else {
            INTERNAL_FAILURE
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_operationPoll<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    operation: jlong,
    out_counts: JLongArray<'local>,
    out_states: JIntArray<'local>,
    out_object_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut progress = ChurProgressV1 {
            kind: 0,
            stage: 0,
            processed: 0,
            total: 0,
            terminal: 0,
            reserved: [0; 3],
            status: 0,
            object_id: [0; 16],
        };
        // SAFETY: `progress` is a live local.
        let status =
            unsafe { chur_ffi::api::chur_operation_poll(handle_of(operation), &mut progress) };
        if status != 0 {
            return status;
        }
        let counts = [progress.processed as jlong, progress.total as jlong];
        let states = [
            progress.kind as jint,
            progress.stage as jint,
            jint::from(progress.terminal),
            progress.status,
        ];
        if write_longs(env, &out_counts, &counts, 0)
            && write_ints(env, &out_states, &states)
            && write_bytes(env, &out_object_id, &progress.object_id)
        {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_operationCancel(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    operation: jlong,
) -> jint {
    crate::convert::contain(INTERNAL_FAILURE, || {
        // SAFETY: the handle is a scalar the export validates itself.
        unsafe { chur_ffi::api::chur_operation_cancel(handle_of(operation)) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_operationClose(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    operation: jlong,
) -> jint {
    crate::convert::contain(INTERNAL_FAILURE, || {
        // SAFETY: the handle is a scalar the export validates itself.
        unsafe { chur_ffi::api::chur_operation_close(handle_of(operation)) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_playbackPositionGet<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    out_position: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        let mut position = 0u64;
        // SAFETY: the aligned reference and output are live local storage for the synchronous call.
        let status = unsafe {
            chur_ffi::playback::chur_playback_position_get(
                handle_of(session),
                &reference,
                &mut position,
            )
        };
        if status != 0 {
            return status;
        }
        if write_long(env, &out_position, 0, position as jlong) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_playbackPositionPut<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    position_ms: jlong,
    duration_ms: jlong,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        let (Ok(position), Ok(duration)) = (u64::try_from(position_ms), u64::try_from(duration_ms))
        else {
            return INVALID_INPUT;
        };
        // SAFETY: the aligned object reference is a live local and no pointer is retained.
        unsafe {
            chur_ffi::playback::chur_playback_position_put(
                handle_of(session),
                &reference,
                position,
                duration,
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectReaderOpen<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    stream_kind: jint,
    out_reader: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        let Ok(kind) = u32::try_from(stream_kind) else {
            return INVALID_INPUT;
        };
        let mut handle = 0u64;
        // SAFETY: `reference` and `handle` are live locals.
        let status = unsafe {
            chur_ffi::api::chur_object_reader_open(
                handle_of(session),
                &reference,
                kind,
                &mut handle,
            )
        };
        finish_handle(env, status, &out_reader, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectReaderSize<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    reader: jlong,
    out_size: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut size = 0u64;
        // SAFETY: `size` is a live local.
        let status =
            unsafe { chur_ffi::api::chur_object_reader_size(handle_of(reader), &mut size) };
        if status != 0 {
            return status;
        }
        if write_long(env, &out_size, 0, size as jlong) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectReaderContentInfo<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    reader: jlong,
    out_numbers: JLongArray<'local>,
    out_content_type: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut info = ChurContentInfoV1 {
            plaintext_size: 0,
            content_type: [0; 64],
            media_kind: 0,
            byte_range_supported: 0,
            complete: 0,
            reserved: [0; 4],
        };
        // SAFETY: `info` is a live local.
        let status =
            unsafe { chur_ffi::api::chur_object_reader_content_info(handle_of(reader), &mut info) };
        if status != 0 {
            return status;
        }
        let numbers = [
            info.plaintext_size as jlong,
            jlong::from(info.media_kind),
            jlong::from(info.byte_range_supported),
            jlong::from(info.complete),
        ];
        let terminator = info
            .content_type
            .iter()
            .position(|byte| *byte == 0)
            .unwrap_or(info.content_type.len());
        if write_longs(env, &out_numbers, &numbers, 0)
            && write_bytes(env, &out_content_type, &info.content_type[..terminator])
        {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectReaderReadAt<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    reader: jlong,
    offset: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        if offset < 0 {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: `written` is a live local, and the buffer is direct and kept
        // alive by the JVM for the call.
        let status = unsafe {
            chur_ffi::api::chur_object_reader_read_at(
                handle_of(reader),
                offset as u64,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectReaderVerifyComplete<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    reader: jlong,
    out_state: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut state = 0u32;
        // SAFETY: `state` is a live local.
        let status = unsafe {
            chur_ffi::api::chur_object_reader_verify_complete(handle_of(reader), &mut state)
        };
        if status != 0 {
            return status;
        }
        if write_ints(env, &out_state, &[state as jint]) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectReaderClose(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    reader: jlong,
) -> jint {
    crate::convert::contain(INTERNAL_FAILURE, || {
        // SAFETY: the handle is a scalar the export validates itself.
        unsafe { chur_ffi::api::chur_object_reader_close(handle_of(reader)) }
    })
}

const fn handle_of(value: jlong) -> u64 {
    value as u64
}

fn object_reference(env: &mut Env<'_>, object_id: &JByteArray<'_>) -> Option<ChurObjectRefV1> {
    let bytes = fixed_array(env, object_id, ID_LEN)?;
    let mut value = [0u8; ID_LEN];
    value.copy_from_slice(&bytes);
    Some(ChurObjectRefV1 { object_id: value })
}

fn finish_handle(env: &mut Env<'_>, status: Status, target: &JLongArray<'_>, handle: u64) -> jint {
    if status != 0 {
        return status;
    }
    if write_long(env, target, 0, handle as jlong) {
        0
    } else {
        INTERNAL_FAILURE
    }
}

fn finish_written(
    env: &mut Env<'_>,
    status: Status,
    target: &JIntArray<'_>,
    written: usize,
) -> jint {
    let Ok(count) = jint::try_from(written) else {
        return INTERNAL_FAILURE;
    };
    if !write_ints(env, target, &[count]) {
        return INVALID_INPUT;
    }
    status
}

fn finish_secret(
    env: &mut Env<'_>,
    status: Status,
    target: &JByteArray<'_>,
    secret: &mut [u8; SECRET_LEN],
) -> jint {
    let outcome = if status != 0 {
        status
    } else if write_bytes(env, target, secret) {
        0
    } else {
        INVALID_INPUT
    };
    secret.fill(0);
    outcome
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultAddRecoverySlot<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_vault_add_recovery_slot(
                handle_of(session),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultRecoveryBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_vault_recovery_begin(
                handle_of(session),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultRecoveryCommit<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |_env| {
        chur_ffi::product::chur_vault_recovery_commit(handle_of(session))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultAddDeviceSlot<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    item_id: JByteArray<'local>,
    out_secret: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(item) = fixed_array(env, &item_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let mut secret = [0u8; SECRET_LEN];
        // SAFETY: `item` and `secret` are live locals of the required lengths.
        let status = unsafe {
            chur_ffi::product::chur_vault_add_device_slot(
                handle_of(session),
                item.as_ptr(),
                secret.as_mut_ptr(),
            )
        };
        finish_secret(env, status, &out_secret, &mut secret)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultKeystoreBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_vault_keystore_begin(
                handle_of(session),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultKeystoreCommit<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    gcm_nonce: JByteArray<'local>,
    wrapped_root_secret: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(nonce) = fixed_array(env, &gcm_nonce, 12) else {
            return INVALID_INPUT;
        };
        let Some(wrapped) = fixed_array(env, &wrapped_root_secret, 48) else {
            return INVALID_INPUT;
        };
        // SAFETY: both vectors are live locals of the required lengths.
        unsafe {
            chur_ffi::product::chur_vault_keystore_commit(
                handle_of(session),
                nonce.as_ptr(),
                wrapped.as_ptr(),
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultKeystoreMaterial<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    runtime: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_vault_keystore_material(
                handle_of(runtime),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultRemoveSlot<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    slot_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(slot) = fixed_array(env, &slot_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        // SAFETY: `slot` is a live 16-byte local.
        unsafe { chur_ffi::product::chur_vault_remove_slot(handle_of(session), slot.as_ptr()) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultChangePassword<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    password: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(bytes) = byte_array(env, &password) else {
            return INVALID_INPUT;
        };
        let request = ChurUnlockRequestV1 {
            factor: 1,
            reserved: [0; 3],
            secret: bytes.as_ptr(),
            secret_length: match u32::try_from(bytes.len()) {
                Ok(value) => value,
                Err(_) => return INVALID_INPUT,
            },
        };
        // SAFETY: `request` refers to a live local.
        unsafe { chur_ffi::product::chur_vault_change_password(handle_of(session), &request) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultSlots<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_vault_slots(handle_of(session), address, capacity, &mut written)
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_vaultPlatformSlotIdentifier<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    slot_id: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(slot) = fixed_array(env, &slot_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `slot` is a live 16-byte local, and `address` covers capacity.
        let status = unsafe {
            chur_ffi::product::chur_vault_platform_slot_identifier(
                handle_of(session),
                slot.as_ptr(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectSetFavorite<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    favorite: jboolean,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        // SAFETY: `reference` is a live local.
        unsafe {
            chur_ffi::product::chur_object_set_favorite(
                handle_of(session),
                &reference,
                u8::from(favorite),
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectDelete<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        // SAFETY: `reference` is a live local.
        unsafe { chur_ffi::product::chur_object_delete(handle_of(session), &reference) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_trashSet<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_ids: JByteArray<'local>,
    restore: jboolean,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(ids) = byte_array(env, &object_ids) else {
            return INVALID_INPUT;
        };
        if ids.is_empty() || ids.len() % ID_LEN != 0 {
            return INVALID_INPUT;
        }
        let Ok(count) = u32::try_from(ids.len() / ID_LEN) else {
            return INVALID_INPUT;
        };
        // SAFETY: the byte array remains live through the synchronous call.
        unsafe {
            chur_ffi::product::chur_trash_set(
                handle_of(session),
                ids.as_ptr(),
                count,
                u8::from(restore),
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_corruptEmpty<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |_env| {
        chur_ffi::product::chur_corrupt_empty(handle_of(session))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_trashEmpty<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |_env| {
        chur_ffi::product::chur_trash_empty(handle_of(session))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_trashRestoreAll<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |_env| {
        chur_ffi::product::chur_trash_restore_all(handle_of(session))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectMetadata<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `reference` and `written` are live locals and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_object_metadata(
                handle_of(session),
                &reference,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumCreate<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    name: JString<'local>,
    requested_id: JByteArray<'local>,
    out_album_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(bytes) = string_bytes(env, &name) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(bytes.len()) else {
            return INVALID_INPUT;
        };
        let requested = if requested_id.is_null() {
            None
        } else {
            let Some(id) = fixed_array(env, &requested_id, ID_LEN) else {
                return INVALID_INPUT;
            };
            Some(id)
        };
        let mut album = [0u8; ID_LEN];
        // SAFETY: `bytes` and `album` are live locals.
        let status = unsafe {
            chur_ffi::product::chur_album_create(
                handle_of(session),
                bytes.as_ptr(),
                length,
                requested
                    .as_ref()
                    .map_or(core::ptr::null(), |id| id.as_ptr()),
                album.as_mut_ptr(),
            )
        };
        if status != 0 {
            return status;
        }
        if write_bytes(env, &out_album_id, &album) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumRename<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    album_id: JByteArray<'local>,
    name: JString<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(album) = fixed_array(env, &album_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(bytes) = string_bytes(env, &name) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(bytes.len()) else {
            return INVALID_INPUT;
        };
        // SAFETY: both arrays remain live for this call.
        unsafe {
            chur_ffi::product::chur_album_rename(
                handle_of(session),
                album.as_ptr(),
                bytes.as_ptr(),
                length,
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumDelete<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    album_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(album) = fixed_array(env, &album_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        // SAFETY: the array remains live for this call.
        unsafe { chur_ffi::product::chur_album_delete(handle_of(session), album.as_ptr()) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumMove<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    album_id: JByteArray<'local>,
    parent_id: JByteArray<'local>,
    before_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(album) = fixed_array(env, &album_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(parent) = fixed_array(env, &parent_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(before) = fixed_array(env, &before_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        // SAFETY: all arrays remain live for this call.
        unsafe {
            chur_ffi::product::chur_album_move(
                handle_of(session),
                album.as_ptr(),
                parent.as_ptr(),
                before.as_ptr(),
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumMoveMember<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    album_id: JByteArray<'local>,
    object_id: JByteArray<'local>,
    before_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(album) = fixed_array(env, &album_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(object) = fixed_array(env, &object_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(before) = fixed_array(env, &before_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        // SAFETY: all arrays remain live for this call.
        unsafe {
            chur_ffi::product::chur_album_move_member(
                handle_of(session),
                album.as_ptr(),
                object.as_ptr(),
                before.as_ptr(),
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumSetMembership<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    album_id: JByteArray<'local>,
    object_id: JByteArray<'local>,
    member: jboolean,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(album) = fixed_array(env, &album_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        // SAFETY: `album` and `reference` are live locals.
        unsafe {
            chur_ffi::product::chur_album_set_membership(
                handle_of(session),
                album.as_ptr(),
                &reference,
                u8::from(member),
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumRemoveObjects<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    album_id: JByteArray<'local>,
    object_ids: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(album) = fixed_array(env, &album_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(objects) = byte_array(env, &object_ids) else {
            return INVALID_INPUT;
        };
        if objects.is_empty() || objects.len() % ID_LEN != 0 {
            return INVALID_INPUT;
        }
        let Ok(count) = u32::try_from(objects.len() / ID_LEN) else {
            return INVALID_INPUT;
        };
        // SAFETY: both arrays remain live through the synchronous call.
        unsafe {
            chur_ffi::product::chur_album_remove_objects(
                handle_of(session),
                album.as_ptr(),
                objects.as_ptr(),
                count,
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumPlaceObjects<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    target_id: JByteArray<'local>,
    name: JString<'local>,
    parent_id: JByteArray<'local>,
    source_id: JByteArray<'local>,
    object_ids: JByteArray<'local>,
    move_members: jboolean,
    out_album_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(target) = fixed_array(env, &target_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(parent) = fixed_array(env, &parent_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(source) = fixed_array(env, &source_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        if fixed_array(env, &out_album_id, ID_LEN).is_none() {
            return INVALID_INPUT;
        }
        let Some(name) = string_bytes(env, &name) else {
            return INVALID_INPUT;
        };
        let Some(objects) = byte_array(env, &object_ids) else {
            return INVALID_INPUT;
        };
        if objects.is_empty() || objects.len() % ID_LEN != 0 {
            return INVALID_INPUT;
        }
        let (Ok(name_length), Ok(count)) = (
            u32::try_from(name.len()),
            u32::try_from(objects.len() / ID_LEN),
        ) else {
            return INVALID_INPUT;
        };
        let mut output = [0u8; ID_LEN];
        // SAFETY: every pointer names a live local through the synchronous call.
        let status = unsafe {
            chur_ffi::product::chur_album_place_objects(
                handle_of(session),
                target.as_ptr(),
                name.as_ptr(),
                name_length,
                parent.as_ptr(),
                source.as_ptr(),
                objects.as_ptr(),
                count,
                u8::from(move_members),
                output.as_mut_ptr(),
            )
        };
        if status != 0 {
            return status;
        }
        if write_bytes(env, &out_album_id, &output) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_albumList<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_album_list(handle_of(session), address, capacity, &mut written)
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_tagList<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `written` is a live local and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_tag_list(handle_of(session), address, capacity, &mut written)
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_tagCreate<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    name: JString<'local>,
    out_tag_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(bytes) = string_bytes(env, &name) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(bytes.len()) else {
            return INVALID_INPUT;
        };
        let mut tag = [0u8; ID_LEN];
        // SAFETY: `bytes` and `tag` are live locals.
        let status = unsafe {
            chur_ffi::product::chur_tag_create(
                handle_of(session),
                bytes.as_ptr(),
                length,
                tag.as_mut_ptr(),
            )
        };
        if status != 0 {
            return status;
        }
        if write_bytes(env, &out_tag_id, &tag) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectSetTag<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    tag_id: JByteArray<'local>,
    object_id: JByteArray<'local>,
    tagged: jboolean,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(tag) = fixed_array(env, &tag_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        // SAFETY: `tag` and `reference` are live locals.
        unsafe {
            chur_ffi::product::chur_object_set_tag(
                handle_of(session),
                tag.as_ptr(),
                &reference,
                u8::from(tagged),
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_favoritesSet<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_ids: JByteArray<'local>,
    favorite: jboolean,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(ids) = byte_array(env, &object_ids) else {
            return INVALID_INPUT;
        };
        if ids.is_empty() || ids.len() % ID_LEN != 0 {
            return INVALID_INPUT;
        }
        let Ok(count) = u32::try_from(ids.len() / ID_LEN) else {
            return INVALID_INPUT;
        };
        unsafe {
            chur_ffi::product::chur_favorites_set(
                handle_of(session),
                ids.as_ptr(),
                count,
                u8::from(favorite),
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_tagApplySelection<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    tag_id: JByteArray<'local>,
    name: JString<'local>,
    object_ids: JByteArray<'local>,
    tagged: jboolean,
    out_tag_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(tag) = fixed_array(env, &tag_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        if fixed_array(env, &out_tag_id, ID_LEN).is_none() {
            return INVALID_INPUT;
        }
        let Some(name) = string_bytes(env, &name) else {
            return INVALID_INPUT;
        };
        let Some(ids) = byte_array(env, &object_ids) else {
            return INVALID_INPUT;
        };
        if ids.is_empty() || ids.len() % ID_LEN != 0 {
            return INVALID_INPUT;
        }
        let (Ok(length), Ok(count)) =
            (u32::try_from(name.len()), u32::try_from(ids.len() / ID_LEN))
        else {
            return INVALID_INPUT;
        };
        let mut output = [0u8; ID_LEN];
        let status = unsafe {
            chur_ffi::product::chur_tag_apply_selection(
                handle_of(session),
                tag.as_ptr(),
                name.as_ptr(),
                length,
                ids.as_ptr(),
                count,
                u8::from(tagged),
                output.as_mut_ptr(),
            )
        };
        if status != 0 {
            return status;
        }
        if write_bytes(env, &out_tag_id, &output) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_tagRename<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    tag_id: JByteArray<'local>,
    name: JString<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(tag) = fixed_array(env, &tag_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        let Some(name) = string_bytes(env, &name) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(name.len()) else {
            return INVALID_INPUT;
        };
        unsafe {
            chur_ffi::product::chur_tag_rename(
                handle_of(session),
                tag.as_ptr(),
                name.as_ptr(),
                length,
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_tagDelete<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    tag_id: JByteArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(tag) = fixed_array(env, &tag_id, ID_LEN) else {
            return INVALID_INPUT;
        };
        unsafe { chur_ffi::product::chur_tag_delete(handle_of(session), tag.as_ptr()) }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_derivedPut<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    kind: jint,
    width: jint,
    height: jint,
    source: JByteBuffer<'local>,
    length: jint,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &source) else {
            return INVALID_INPUT;
        };
        let (Ok(kind), Ok(width), Ok(height), Ok(length)) = (
            u32::try_from(kind),
            u32::try_from(width),
            u32::try_from(height),
            u32::try_from(length),
        ) else {
            return INVALID_INPUT;
        };
        if length as usize > capacity {
            return INVALID_INPUT;
        }
        // SAFETY: `reference` is a live local, and the buffer is direct with at
        // least `length` bytes, which the check above enforces.
        unsafe {
            chur_ffi::product::chur_derived_put(
                handle_of(session),
                &reference,
                kind,
                width,
                height,
                address,
                length,
            )
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_derivedRead<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    object_id: JByteArray<'local>,
    kind: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(reference) = object_reference(env, &object_id) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(kind) = u32::try_from(kind) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: `reference` and `written` are live locals and the buffer is direct.
        let status = unsafe {
            chur_ffi::product::chur_derived_read(
                handle_of(session),
                &reference,
                kind,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_backupCreate<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    destination_fd: jint,
    out_operation: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut handle = 0u64;
        // SAFETY: `handle` is a live local.
        let status = unsafe {
            chur_ffi::product::chur_backup_create(handle_of(session), destination_fd, &mut handle)
        };
        finish_handle(env, status, &out_operation, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_backupRestore<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    runtime: jlong,
    source_fd: jint,
    password: JByteArray<'local>,
    out_operation: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(secret) = byte_array(env, &password) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(secret.len()) else {
            return INVALID_INPUT;
        };
        let mut handle = 0u64;
        // SAFETY: `secret` and `handle` are live locals.
        let status = unsafe {
            chur_ffi::product::chur_backup_restore(
                handle_of(runtime),
                source_fd,
                secret.as_ptr(),
                length,
                &mut handle,
            )
        };
        finish_handle(env, status, &out_operation, handle)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectKeyRequest<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    input_length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_ptr, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((destination_ptr, destination_capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = usize::try_from(input_length) else {
            return INVALID_INPUT;
        };
        if length > input_capacity {
            return INVALID_INPUT;
        }
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        let mut written = 0;
        // SAFETY: validated direct buffers remain live during this call.
        let status = unsafe {
            chur_ffi::sharing::chur_object_key_request(
                handle_of(session),
                input_ptr,
                length,
                destination_ptr,
                destination_capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectKeyIssue<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    input_length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_ptr, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((destination_ptr, destination_capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = usize::try_from(input_length) else {
            return INVALID_INPUT;
        };
        if length > input_capacity {
            return INVALID_INPUT;
        }
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        let mut written = 0;
        // SAFETY: validated direct buffers remain live during this call.
        let status = unsafe {
            chur_ffi::sharing::chur_object_key_issue(
                handle_of(session),
                input_ptr,
                length,
                destination_ptr,
                destination_capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_objectKeyAccept<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    input_length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_ptr, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((destination_ptr, destination_capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = usize::try_from(input_length) else {
            return INVALID_INPUT;
        };
        if length > input_capacity {
            return INVALID_INPUT;
        }
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        let mut written = 0;
        // SAFETY: validated direct buffers remain live during this call.
        let status = unsafe {
            chur_ffi::sharing::chur_object_key_accept(
                handle_of(session),
                input_ptr,
                length,
                destination_ptr,
                destination_capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_ownSyncCollections<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::own_sync::chur_own_sync_collections(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_ownSyncOperations<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::own_sync::chur_own_sync_operations(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_ownSyncPlan<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::own_sync::chur_own_sync_plan(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_ownSyncAuthor<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::own_sync::chur_own_sync_author(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_devicePairingPrepare<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::device_pairing::chur_device_pairing_prepare(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_devicePairingInspect<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::device_pairing::chur_device_pairing_inspect(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_devicePairingApprove<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::device_pairing::chur_device_pairing_approve(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_devicePairingStart<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::device_pairing::chur_device_pairing_start(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_devicePairingFinish<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::device_pairing::chur_device_pairing_finish(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_sharingOutbound<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    after_cursor: jlong,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Ok(after_cursor) = u64::try_from(after_cursor) else {
            return INVALID_INPUT;
        };
        let Some((pointer, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0;
        // SAFETY: validated direct output remains live during this call.
        let status = unsafe {
            chur_ffi::sharing::chur_sharing_outbound(
                handle_of(session),
                after_cursor,
                pointer,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_devicePairingOverview<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::device_pairing::chur_device_pairing_overview(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_devicePairingRevoke<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::device_pairing::chur_device_pairing_revoke(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_devicePairingCheckpoint<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::device_pairing::chur_device_pairing_checkpoint(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_privateNotesQuery<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(input) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let input = zeroize::Zeroizing::new(input);
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: copied request, direct output buffer, and local written live through this call.
        let status = unsafe {
            chur_ffi::private_notes::chur_private_notes_query(
                handle_of(session),
                input.as_ptr(),
                input.len(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_privateNoteAttachments<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Ok(length) = request.len(env) else {
            return INVALID_INPUT;
        };
        if length > 16 * 1024 * 1024 + 524288 {
            return INVALID_INPUT;
        }
        let Some(input) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let input = zeroize::Zeroizing::new(input);
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: copied request, direct output buffer, and local written live through this call.
        let status = unsafe {
            chur_ffi::private_notes::chur_private_note_attachments(
                handle_of(session),
                input.as_ptr(),
                input.len(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_privateNoteGet<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(input) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let input = zeroize::Zeroizing::new(input);
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: copied request, direct output buffer, and local written live through this call.
        let status = unsafe {
            chur_ffi::private_notes::chur_private_note_get(
                handle_of(session),
                input.as_ptr(),
                input.len(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_privateNoteSave<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(input) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let input = zeroize::Zeroizing::new(input);
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: copied request, direct output buffer, and local written live through this call.
        let status = unsafe {
            chur_ffi::private_notes::chur_private_note_save(
                handle_of(session),
                input.as_ptr(),
                input.len(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_privateNoteChange<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(input) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let input = zeroize::Zeroizing::new(input);
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: copied request, direct output buffer, and local written live through this call.
        let status = unsafe {
            chur_ffi::private_notes::chur_private_note_change(
                handle_of(session),
                input.as_ptr(),
                input.len(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_privateNoteExportBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    note_id: JByteArray<'local>,
    expected: jlong,
    fd: jint,
    out: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(id) = fixed_array(env, &note_id, 16) else {
            return INVALID_INPUT;
        };
        if expected <= 0 {
            return INVALID_INPUT;
        }
        let mut operation = 0;
        // SAFETY: id and operation are live locals; the C ABI duplicates fd.
        let status = unsafe {
            chur_ffi::private_notes::chur_private_note_export_begin(
                handle_of(session),
                id.as_ptr(),
                expected as u64,
                fd,
                &mut operation,
            )
        };
        if status != 0 {
            return status;
        }
        if write_long(env, &out, 0, operation as jlong) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_privateNoteAttachmentExportBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    note_id: JByteArray<'local>,
    expected: jlong,
    attachment_id: JByteArray<'local>,
    fd: jint,
    out: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(id) = fixed_array(env, &note_id, 16) else {
            return INVALID_INPUT;
        };
        let Some(attachment) = fixed_array(env, &attachment_id, 16) else {
            return INVALID_INPUT;
        };
        if expected <= 0 {
            return INVALID_INPUT;
        }
        let mut operation = 0;
        // SAFETY: id and operation are live locals; the C ABI duplicates fd.
        let status = unsafe {
            chur_ffi::private_notes::chur_private_note_attachment_export_begin(
                handle_of(session),
                id.as_ptr(),
                attachment.as_ptr(),
                expected as u64,
                fd,
                &mut operation,
            )
        };
        if status != 0 {
            return status;
        }
        if write_long(env, &out, 0, operation as jlong) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_selectiveExportBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    descriptor: jint,
    out: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(bytes) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let bytes = zeroize::Zeroizing::new(bytes);
        let Ok(length) = u32::try_from(bytes.len()) else {
            return INVALID_INPUT;
        };
        let mut operation = 0;
        // SAFETY: copied request and local operation outlive this synchronous call; fd is duplicated.
        let status = unsafe {
            chur_ffi::selective::chur_selective_export_begin(
                handle_of(session),
                bytes.as_ptr(),
                length,
                descriptor,
                &mut operation,
            )
        };
        if status != 0 {
            return status;
        }
        if write_long(env, &out, 0, operation as jlong) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_selectiveImportBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    descriptor: jint,
    out: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(bytes) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let bytes = zeroize::Zeroizing::new(bytes);
        let Ok(length) = u32::try_from(bytes.len()) else {
            return INVALID_INPUT;
        };
        let mut operation = 0;
        // SAFETY: copied request and local operation outlive this synchronous call; fd is duplicated.
        let status = unsafe {
            chur_ffi::selective::chur_selective_import_begin(
                handle_of(session),
                bytes.as_ptr(),
                length,
                descriptor,
                &mut operation,
            )
        };
        if status != 0 {
            return status;
        }
        if write_long(env, &out, 0, operation as jlong) {
            0
        } else {
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_externalArchiveBegin<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    runtime: jlong,
    request: JByteArray<'local>,
    source_fds: JIntArray<'local>,
    destination_fd: jint,
    out: JLongArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        if request.is_null() || source_fds.is_null() || out.is_null() {
            return INVALID_INPUT;
        }
        let Ok(request_length) = request.len(env) else {
            return INVALID_INPUT;
        };
        if request_length > 128 * 1024 {
            return INVALID_INPUT;
        }
        let Ok(count) = source_fds.len(env) else {
            return INVALID_INPUT;
        };
        if !(1..=32).contains(&count) {
            return INVALID_INPUT;
        }
        let Ok(out_count) = out.len(env) else {
            return INVALID_INPUT;
        };
        if out_count < 1 {
            return INVALID_INPUT;
        }
        let Some(bytes) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let mut descriptors = vec![0; count];
        if source_fds.get_region(env, 0, &mut descriptors).is_err() {
            return INVALID_INPUT;
        }
        let mut operation = 0;
        // SAFETY: bounded copied arrays and local output are live through the call;
        // native code duplicates descriptors before returning.
        let status = unsafe {
            chur_ffi::external_archive::chur_external_archive_begin(
                handle_of(runtime),
                bytes.as_ptr(),
                bytes.len() as u32,
                descriptors.as_ptr(),
                count as u32,
                destination_fd,
                &mut operation,
            )
        };
        if status != 0 {
            return status;
        }
        if write_long(env, &out, 0, operation as jlong) {
            0
        } else {
            unsafe {
                chur_ffi::api::chur_operation_close(operation);
            }
            INVALID_INPUT
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_contentIndexCandidates<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(input) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let input = zeroize::Zeroizing::new(input);
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: copied request, direct output buffer, and local written live through this call.
        let status = unsafe {
            chur_ffi::content_index::chur_content_index_candidates(
                handle_of(session),
                input.as_ptr(),
                input.len(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_contentIndexPut<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(input) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let input = zeroize::Zeroizing::new(input);
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: copied request, direct output buffer, and local written live through this call.
        let status = unsafe {
            chur_ffi::content_index::chur_content_index_put(
                handle_of(session),
                input.as_ptr(),
                input.len(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_contentIndexClear<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    request: JByteArray<'local>,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some(input) = byte_array(env, &request) else {
            return INVALID_INPUT;
        };
        let input = zeroize::Zeroizing::new(input);
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let mut written = 0usize;
        // SAFETY: copied request, direct output buffer, and local written live through this call.
        let status = unsafe {
            chur_ffi::content_index::chur_content_index_clear(
                handle_of(session),
                input.as_ptr(),
                input.len(),
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_peerCall<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    session: jlong,
    input: JByteBuffer<'local>,
    length: jint,
    destination: JByteBuffer<'local>,
    out_written: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((input_address, input_capacity)) = direct_buffer(env, &input) else {
            return INVALID_INPUT;
        };
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        let Ok(length) = u32::try_from(length) else {
            return INVALID_INPUT;
        };
        if length as usize > input_capacity {
            return INVALID_INPUT;
        }
        let mut written = 0usize;
        // SAFETY: both live direct buffers cover their checked lengths, and the output local is writable.
        let status = unsafe {
            chur_ffi::peer::chur_peer_call(
                handle_of(session),
                input_address,
                length,
                address,
                capacity,
                &mut written,
            )
        };
        finish_written(env, status, &out_written, written)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_jpegXlOpen<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    source: JByteBuffer<'local>,
    length: jint,
    out_handle: JLongArray<'local>,
    out_info: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &source) else {
            return INVALID_INPUT;
        };
        if length <= 0 || length as usize > capacity {
            return INVALID_INPUT;
        }
        let mut handle = 0;
        let mut info = chur_ffi::jpeg_xl::ChurJpegXlInfoV1::default();
        // SAFETY: direct buffer capacity and both local records are valid for the call.
        let status = unsafe {
            chur_ffi::jpeg_xl::chur_jpeg_xl_open(address, length as usize, &mut handle, &mut info)
        };
        jpeg_xl_open_result(env, status, handle, info, &out_handle, &out_info)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_jpegXlOpenFd<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    descriptor: jint,
    out_handle: JLongArray<'local>,
    out_info: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let mut handle = 0;
        let mut info = chur_ffi::jpeg_xl::ChurJpegXlInfoV1::default();
        // SAFETY: both output records are live locals.
        let status =
            unsafe { chur_ffi::jpeg_xl::chur_jpeg_xl_open_fd(descriptor, &mut handle, &mut info) };
        jpeg_xl_open_result(env, status, handle, info, &out_handle, &out_info)
    })
}

fn jpeg_xl_open_result(
    env: &mut Env<'_>,
    status: jint,
    handle: u64,
    info: chur_ffi::jpeg_xl::ChurJpegXlInfoV1,
    out_handle: &JLongArray<'_>,
    out_info: &JIntArray<'_>,
) -> jint {
    if status != 0 {
        return status;
    }
    if !write_ints(
        env,
        out_info,
        &[
            info.width as jint,
            info.height as jint,
            info.frame_count as jint,
            info.loop_count as jint,
        ],
    ) || !write_long(env, out_handle, 0, handle as jlong)
    {
        chur_ffi::jpeg_xl::chur_jpeg_xl_close(handle);
        return INVALID_INPUT;
    }
    0
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_jpegXlRender<'local>(
    env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    index: jint,
    max_edge: jint,
    destination: JByteBuffer<'local>,
    out_duration: JIntArray<'local>,
) -> jint {
    crate::convert::contain_env(INTERNAL_FAILURE, env, |env| {
        let Some((address, capacity)) = direct_buffer(env, &destination) else {
            return INVALID_INPUT;
        };
        if index < 0 || max_edge < 1 {
            return INVALID_INPUT;
        }
        let mut duration = 0;
        // SAFETY: destination is a direct buffer; duration is a writable local.
        let status = unsafe {
            chur_ffi::jpeg_xl::chur_jpeg_xl_render(
                handle_of(handle),
                index as u32,
                max_edge as u32,
                address,
                capacity,
                &mut duration,
            )
        };
        if status != 0 {
            return status;
        }
        if !write_ints(env, &out_duration, &[duration.min(i32::MAX as u32) as jint]) {
            return INVALID_INPUT;
        }
        0
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_po4yka_chur_ffi_ChurJni_jpegXlClose(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    handle: jlong,
) -> jint {
    crate::convert::contain(INTERNAL_FAILURE, || {
        chur_ffi::jpeg_xl::chur_jpeg_xl_close(handle_of(handle))
    })
}
