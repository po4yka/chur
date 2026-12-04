pub mod api;
pub mod content_index;
pub mod device_pairing;
pub mod external_archive;
pub mod jpeg_xl;
pub mod own_sync;
pub mod peer;
pub mod playback;
pub mod selective;
pub mod sharing;
pub mod sharing_publish;
pub mod sync;

#[must_use]
pub fn registry_live_handles() -> usize {
    registry::live()
}
mod operation;
mod panic;
pub mod private_notes;
pub mod product;
mod provider_io;
pub mod records;
pub mod reencrypt;
mod registry;
mod runtime;
mod unlock_throttle;

use chur_core::ChurStatus;
use chur_format::constants::{CONTAINER_VERSION_V1, CONTAINER_VERSION_V2, SLOT_VERSION_V1};

use crate::panic::guard;

pub const ABI_VERSION_MAJOR: u32 = 7;

pub const ABI_VERSION_MINOR: u32 = 4;

pub const CHUR_CAP_DECOY_VAULT: u64 = 1 << 0;
pub const CHUR_CAP_OBJECT_READER: u64 = 1 << 1;
pub const CHUR_CAP_SEQUENTIAL_READER: u64 = 1 << 2;
pub const CHUR_CAP_INTEGRITY_SCAN: u64 = 1 << 3;
pub const CHUR_CAP_BACKUP_PACKAGE: u64 = 1 << 4;
pub const CHUR_CAP_SYNC: u64 = 1 << 5;
pub const CHUR_CAP_CONCURRENT_READS: u64 = 1 << 6;
pub const CHUR_CAP_COLLECTION_SHARING: u64 = 1 << 7;
pub const CHUR_CAP_SHARED_OBJECTS: u64 = 1 << 8;

pub const CHUR_CAP_JPEG_XL: u64 = 1 << 9;

pub const CHUR_FLAVOR_RELEASE: u32 = 1 << 0;
pub const CHUR_FLAVOR_DEBUG_ASSERTIONS: u32 = 1 << 1;
pub const CHUR_FLAVOR_TEST_HOOKS: u32 = 1 << 2;

pub const PANIC_ABI_VERSION: u32 = 0;
pub const PANIC_FORMAT_MIN: u16 = u16::MAX;
pub const PANIC_FORMAT_MAX: u16 = 0;
pub const PANIC_CAPABILITIES: u64 = 0;
pub const PANIC_BUILD_FLAVOR: u32 = 0;

const _: () = assert!(PANIC_ABI_VERSION != ABI_VERSION_MAJOR);
const _: () = assert!(PANIC_FORMAT_MIN > PANIC_FORMAT_MAX);
const _: () = assert!(PANIC_CAPABILITIES == 0);
const _: () = assert!(PANIC_BUILD_FLAVOR & CHUR_FLAVOR_RELEASE == 0);
const _: () = assert!(PANIC_BUILD_FLAVOR & CHUR_FLAVOR_DEBUG_ASSERTIONS == 0);

const CAPABILITIES: u64 = CHUR_CAP_DECOY_VAULT
    | CHUR_CAP_OBJECT_READER
    | CHUR_CAP_SEQUENTIAL_READER
    | CHUR_CAP_INTEGRITY_SCAN
    | CHUR_CAP_BACKUP_PACKAGE
    | CHUR_CAP_SYNC
    | CHUR_CAP_COLLECTION_SHARING
    | CHUR_CAP_SHARED_OBJECTS
    | CHUR_CAP_JPEG_XL;

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_abi_version_major() -> u32 {
    guard(PANIC_ABI_VERSION, || ABI_VERSION_MAJOR)
}

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_abi_version_minor() -> u32 {
    guard(PANIC_ABI_VERSION, || ABI_VERSION_MINOR)
}

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_capabilities() -> u64 {
    guard(PANIC_CAPABILITIES, || CAPABILITIES)
}

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_object_format_min() -> u16 {
    guard(PANIC_FORMAT_MIN, || CONTAINER_VERSION_V1)
}

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_object_format_max() -> u16 {
    guard(PANIC_FORMAT_MAX, || CONTAINER_VERSION_V2)
}

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_key_slot_format_min() -> u16 {
    guard(PANIC_FORMAT_MIN, || SLOT_VERSION_V1)
}

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_key_slot_format_max() -> u16 {
    guard(PANIC_FORMAT_MAX, || SLOT_VERSION_V1)
}

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_build_flavor() -> u32 {
    guard(PANIC_BUILD_FLAVOR, || {
        if cfg!(debug_assertions) {
            CHUR_FLAVOR_DEBUG_ASSERTIONS
        } else {
            CHUR_FLAVOR_RELEASE
        }
    })
}

pub const CHUR_OK: i32 = chur_core::CHUR_OK;

// SAFETY: the function takes no pointer, reads no caller memory, and returns a
// scalar by value, so the only unsafe property is the unmangled symbol name. It
// is unique to this library and is declared in include/chur.h.
#[expect(
    unsafe_code,
    reason = "FFI_CONTRACT.md section 2 fixes this exported symbol name; a mangled name is not callable from the platform host"
)]
#[unsafe(no_mangle)]
pub extern "C" fn chur_status_is_known(value: i32) -> bool {
    guard(false, || ChurStatus::is_allocated(value))
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    #[test]
    fn the_handshake_answers_every_documented_fact() {
        assert_eq!(chur_abi_version_major(), 7);
        assert_eq!(chur_abi_version_minor(), 4);
        assert_eq!(chur_object_format_min(), 1);
        assert_eq!(chur_object_format_max(), 2);
        assert_eq!(chur_key_slot_format_min(), 1);
        assert_eq!(chur_key_slot_format_max(), 1);
    }

    #[test]
    fn the_format_ranges_are_ordered() {
        assert!(chur_object_format_min() <= chur_object_format_max());
        assert!(chur_key_slot_format_min() <= chur_key_slot_format_max());
    }

    #[test]
    fn no_capability_is_declared_before_its_surface_exists() {
        let declared = chur_capabilities();
        assert_ne!(declared & CHUR_CAP_OBJECT_READER, 0, "the reader exists");
        assert_ne!(
            declared & CHUR_CAP_SEQUENTIAL_READER,
            0,
            "sequential export exists"
        );
        assert_ne!(
            declared & CHUR_CAP_INTEGRITY_SCAN,
            0,
            "the integrity scan exists"
        );
        assert_ne!(
            declared & CHUR_CAP_BACKUP_PACKAGE,
            0,
            "the §6.7 backup surface exists"
        );
        assert_ne!(
            declared & CHUR_CAP_DECOY_VAULT,
            0,
            "a second identity is provisionable and openable"
        );
        assert_ne!(
            declared & CHUR_CAP_SYNC,
            0,
            "the ciphertext sync inbox exists"
        );
        assert_ne!(
            declared & CHUR_CAP_COLLECTION_SHARING,
            0,
            "the sharing identity surface exists"
        );
        assert_ne!(
            declared & CHUR_CAP_SHARED_OBJECTS,
            0,
            "shared object verification exists"
        );
        assert_eq!(
            declared & CHUR_CAP_CONCURRENT_READS,
            0,
            "a capability is declared but every reader handle is still serialized"
        );
        assert_ne!(declared & CHUR_CAP_JPEG_XL, 0);
        for bit in 10..64 {
            assert_eq!(
                declared & (1 << bit),
                0,
                "bit {bit} is reserved and must be zero in v1"
            );
        }
    }

    #[test]
    fn the_build_flavor_never_declares_test_hooks() {
        assert_eq!(chur_build_flavor() & CHUR_FLAVOR_TEST_HOOKS, 0);
        let release = chur_build_flavor() & CHUR_FLAVOR_RELEASE != 0;
        let debug = chur_build_flavor() & CHUR_FLAVOR_DEBUG_ASSERTIONS != 0;
        assert!(release ^ debug, "a build is release or debug, never both");
    }

    #[test]
    fn the_status_predicate_agrees_with_the_registry() {
        assert!(!chur_status_is_known(CHUR_OK));
        for status in ChurStatus::ALL {
            assert!(chur_status_is_known(status.as_i32()));
        }
        assert!(!chur_status_is_known(42));
        assert!(!chur_status_is_known(-1));
    }
}
