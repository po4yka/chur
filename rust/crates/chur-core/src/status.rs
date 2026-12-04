use core::fmt;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Retry {
    No,
    Yes,
    Sometimes,
}

pub const CHUR_OK: i32 = 0;

macro_rules! chur_status {
    ($( $(#[$meta:meta])* $variant:ident = $value:literal, $name:literal, $retry:ident; )+) => {
        #[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
        #[non_exhaustive]
        #[repr(i32)]
        pub enum ChurStatus {
            $( $(#[$meta])* $variant = $value, )+
        }

        impl ChurStatus {
            pub const ALL: &'static [ChurStatus] = &[ $( ChurStatus::$variant, )+ ];

            #[must_use]
            pub const fn as_i32(self) -> i32 {
                self as i32
            }

            #[must_use]
            pub const fn name(self) -> &'static str {
                match self {
                    $( ChurStatus::$variant => $name, )+
                }
            }

            #[must_use]
            pub const fn retry(self) -> Retry {
                match self {
                    $( ChurStatus::$variant => Retry::$retry, )+
                }
            }

            #[must_use]
            pub const fn from_i32(value: i32) -> ChurStatus {
                match value {
                    $( $value => ChurStatus::$variant, )+
                    _ => ChurStatus::InternalFailure,
                }
            }

            #[must_use]
            pub const fn is_allocated(value: i32) -> bool {
                matches!(value, $( $value )|+)
            }
        }
    };
}

chur_status! {
    AuthenticationFailed = 100, "AUTHENTICATION_FAILED", Yes;
    PlatformKeyUnavailable = 101, "PLATFORM_KEY_UNAVAILABLE", Yes;
    PlatformKeyInvalidated = 102, "PLATFORM_KEY_INVALIDATED", No;
    RecoveryRequired = 103, "RECOVERY_REQUIRED", No;
    VaultLocked = 104, "VAULT_LOCKED", Yes;
    SessionExpired = 105, "SESSION_EXPIRED", Yes;
    ProtectedDataUnavailable = 106, "PROTECTED_DATA_UNAVAILABLE", Yes;
    KdfMemoryUnavailable = 107, "KDF_MEMORY_UNAVAILABLE", Yes;
    UnlockDelayed = 108, "UNLOCK_DELAYED", Yes;

    Cancelled = 200, "CANCELLED", Yes;
    InvalidInput = 201, "INVALID_INPUT", No;
    ResourceLimitExceeded = 202, "RESOURCE_LIMIT_EXCEEDED", No;
    PermissionDenied = 203, "PERMISSION_DENIED", Yes;
    NotFound = 204, "NOT_FOUND", Sometimes;
    Conflict = 205, "CONFLICT", Yes;
    SyncChainFork = 206, "SYNC_CHAIN_FORK", No;
    SyncHeadRollback = 207, "SYNC_HEAD_ROLLBACK", No;

    UnsupportedVersion = 300, "UNSUPPORTED_VERSION", No;
    UnsupportedSuite = 301, "UNSUPPORTED_SUITE", No;
    NonCanonicalEncoding = 302, "NON_CANONICAL_ENCODING", No;
    AbiIncompatible = 303, "ABI_INCOMPATIBLE", No;
    MigrationRequired = 304, "MIGRATION_REQUIRED", Yes;
    MigrationFailed = 305, "MIGRATION_FAILED", Sometimes;

    VaultIncomplete = 400, "VAULT_INCOMPLETE", Sometimes;
    VaultCorrupt = 401, "VAULT_CORRUPT", No;
    ObjectIncomplete = 402, "OBJECT_INCOMPLETE", Sometimes;
    ObjectCorrupt = 403, "OBJECT_CORRUPT", No;
    CatalogCorrupt = 404, "CATALOG_CORRUPT", No;

    IoFailure = 500, "IO_FAILURE", Sometimes;
    StorageUnavailable = 501, "STORAGE_UNAVAILABLE", Sometimes;
    SourceNotSeekable = 502, "SOURCE_NOT_SEEKABLE", No;
    SourceDownloadRequired = 503, "SOURCE_DOWNLOAD_REQUIRED", Yes;

    NetworkFailure = 600, "NETWORK_FAILURE", Yes;

    InternalFailure = 900, "INTERNAL_FAILURE", Sometimes;
}

impl fmt::Display for ChurStatus {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.name())
    }
}

impl From<ChurStatus> for i32 {
    fn from(status: ChurStatus) -> i32 {
        status.as_i32()
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    #[test]
    fn every_value_round_trips_through_the_abi_representation() {
        for status in ChurStatus::ALL {
            assert_eq!(ChurStatus::from_i32(status.as_i32()), *status);
            assert!(ChurStatus::is_allocated(status.as_i32()));
        }
    }

    #[test]
    fn values_are_unique_positive_and_ascending() {
        let mut previous = 0;
        for status in ChurStatus::ALL {
            let value = status.as_i32();
            assert!(value > previous, "{} breaks ascending order", status.name());
            previous = value;
        }
    }

    #[test]
    fn success_and_the_reserved_low_block_are_not_allocated() {
        assert!(!ChurStatus::is_allocated(CHUR_OK));
        for value in 1..=99 {
            assert!(!ChurStatus::is_allocated(value), "{value} is allocated");
        }
    }

    #[test]
    fn an_unknown_value_fails_closed() {
        for value in [-1, i32::MIN, CHUR_OK, 42, 700, 899, 1000, i32::MAX] {
            assert_eq!(ChurStatus::from_i32(value), ChurStatus::InternalFailure);
        }
        assert!(!ChurStatus::is_allocated(700));
        assert!(!ChurStatus::is_allocated(899));
    }

    #[test]
    fn the_derived_ordering_is_the_numeric_ordering() {
        let mut sorted = ChurStatus::ALL.to_vec();
        sorted.sort_unstable();
        assert_eq!(sorted, ChurStatus::ALL);
        assert!(ChurStatus::AuthenticationFailed < ChurStatus::InternalFailure);
    }

    #[test]
    fn the_registry_holds_the_documented_count() {
        assert_eq!(ChurStatus::ALL.len(), 34);
    }
}
