use chur_core::limits::MAGIC_LEN;

pub const MAGIC_OBJECT: [u8; MAGIC_LEN] = *b"CHUROBJ1";
pub const MAGIC_VAULT: [u8; MAGIC_LEN] = *b"CHURVLT1";
pub const MAGIC_BACKUP: [u8; MAGIC_LEN] = *b"CHURBAK1";

pub const SUITE_V1: u16 = 0x0001;
pub const ENCODING_PROFILE_V1: u16 = 0x0001;
pub const CONTAINER_VERSION_V1: u16 = 0x0001;
pub const CONTAINER_VERSION_V2: u16 = 0x0002;
pub const RECORD_VERSION_V1: u8 = 0x01;
pub const DESCRIPTOR_VERSION_V1: u16 = 0x0001;
pub const ENVELOPE_FORMAT_VERSION_V1: u16 = 0x0001;
pub const BACKUP_VERSION_V1: u16 = 0x0001;
pub const BACKUP_VERSION_V2: u16 = 0x0002;
pub const CATALOG_EXPORT_VERSION_V1: u16 = 0x0001;
pub const CATALOG_FORMAT_VERSION_V1: u16 = 0x0001;
pub const CATALOG_FORMAT_VERSION_V2: u16 = 0x0002;
pub const CATALOG_FORMAT_VERSION_V3: u16 = 0x0003;
pub const CATALOG_FORMAT_VERSION_V4: u16 = 0x0004;
pub const CATALOG_FORMAT_VERSION_V5: u16 = 0x0005;
pub const CATALOG_FORMAT_VERSION_V6: u16 = 0x0006;
pub const CATALOG_FORMAT_VERSION_V7: u16 = 0x0007;
pub const CATALOG_FORMAT_VERSION_V8: u16 = 0x0008;
pub const CATALOG_FORMAT_VERSION_V9: u16 = 0x0009;
pub const CATALOG_FORMAT_VERSION_V10: u16 = 0x000a;
pub const CATALOG_FORMAT_VERSION_V11: u16 = 0x000b;
pub const CATALOG_FORMAT_VERSION_V12: u16 = 0x000c;
pub const CATALOG_FORMAT_VERSION_V13: u16 = 0x000d;
pub const CATALOG_FORMAT_VERSION_V14: u16 = 0x000e;
pub const CATALOG_FORMAT_VERSION_V15: u16 = 0x000f;
pub const CATALOG_FORMAT_VERSION_V16: u16 = 0x0010;
pub const CATALOG_FORMAT_VERSION_V17: u16 = 0x0011;
pub const CATALOG_FORMAT_VERSION_V18: u16 = 0x0012;
pub const CATALOG_FORMAT_VERSION_V19: u16 = 0x0013;
pub const OBJECT_STORE_FORMAT_VERSION_V1: u16 = 0x0001;
pub const SLOT_VERSION_V1: u16 = 0x0001;
pub const CHUNK_RECORD_PROFILE_V1: u16 = 0x0001;
pub const COMMITMENT_PROFILE_V1: u16 = 0x0001;
pub const CRYPTO_POLICY_V1: u16 = 0x0001;
pub const NAMING_PROFILE_V1: u16 = 0x0001;
pub const PASSWORD_PROFILE_V1: u16 = 0x0001;
pub const RECOVERY_PROFILE_V1: u16 = 0x0001;
pub const KEYSTORE_PROFILE_V1: u16 = 0x0001;
pub const KEYCHAIN_PROFILE_V1: u16 = 0x0001;

pub const FLAGS_V1: u16 = 0x0000;
pub const RESERVED_V1: u16 = 0x0000;

macro_rules! discriminant_enum {
    (
        $(#[$outer:meta])*
        $name:ident : $repr:ty {
            $( $(#[$meta:meta])* $variant:ident = $value:literal; )+
        }
    ) => {
        $(#[$outer])*
        #[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
        #[non_exhaustive]
        #[repr($repr)]
        pub enum $name {
            $( $(#[$meta])* $variant = $value, )+
        }

        impl $name {
            pub const ALL: &'static [$name] = &[ $( $name::$variant, )+ ];

            #[must_use]
            pub const fn value(self) -> $repr {
                self as $repr
            }

            #[must_use]
            pub const fn from_value(value: $repr) -> Option<$name> {
                match value {
                    $( $value => Some($name::$variant), )+
                    _ => None,
                }
            }
        }
    };
}

discriminant_enum! {
    ContainerRecordType: u8 {
        Chunk = 0x01;
        FinalCommit = 0x02;
    }
}

discriminant_enum! {
    VaultState: u8 {
        Initializing = 0x01;
        Active = 0x02;
        Migrating = 0x03;
        Recovering = 0x04;
        Deleting = 0x05;
    }
}

discriminant_enum! {
    SlotType: u8 {
        Password = 0x01;
        AndroidKeystore = 0x02;
        AppleKeychain = 0x03;
        Recovery = 0x04;
        PeerDevice = 0x05;
    }
}

discriminant_enum! {
    StreamKind: u8 {
        Original = 0x01;
        ThumbnailSmall = 0x02;
        GridPreview = 0x03;
        ScreenPreview = 0x04;
        VideoPoster = 0x05;
        AudioWaveform = 0x06;
        OcrText = 0x07;
        FaceRecord = 0x08;
        EmbeddingRecord = 0x09;
        CompatibleVideo = 0x0a;
        VideoStoryboard = 0x0b;
    }
}

impl StreamKind {
    #[must_use]
    pub const fn is_derived(self) -> bool {
        !matches!(self, StreamKind::Original)
    }
}

discriminant_enum! {
    MediaClass: u8 {
        Image = 0x01;
        Video = 0x02;
        Audio = 0x03;
        Opaque = 0x04;
    }
}

impl MediaClass {
    #[must_use]
    pub const fn has_pixels(self) -> bool {
        matches!(self, MediaClass::Image | MediaClass::Video)
    }

    #[must_use]
    pub const fn has_duration(self) -> bool {
        matches!(self, MediaClass::Video | MediaClass::Audio)
    }
}

discriminant_enum! {
    ObjectState: u8 {
        Active = 0x01;
        Deleting = 0x02;
        Tombstoned = 0x03;
        Corrupt = 0x04;
        SharedDeleted = 0x05;
        Trashed = 0x06;
    }
}

discriminant_enum! {
    IntegritySummary: u8 {
        Unverified = 0x01;
        Verifying = 0x02;
        RangeVerified = 0x03;
        CompleteVerified = 0x04;
        Incomplete = 0x05;
        Quarantined = 0x06;
        Unsupported = 0x07;
        MigrationRequired = 0x08;
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    #[test]
    fn the_three_magics_are_pairwise_distinct_at_bytes_four_to_six() {
        let magics = [MAGIC_OBJECT, MAGIC_VAULT, MAGIC_BACKUP];
        for (index, left) in magics.iter().enumerate() {
            assert_eq!(&left[..4], b"CHUR");
            assert_eq!(left[7], b'1');
            for right in magics.iter().skip(index + 1) {
                assert_ne!(left[4], right[4], "byte 4 alone must separate all three");
                assert_ne!(left[5], right[5]);
                assert_ne!(left[6], right[6]);
            }
        }
    }

    #[test]
    fn zero_is_allocated_in_no_discriminant_namespace() {
        assert!(ContainerRecordType::from_value(0).is_none());
        assert!(VaultState::from_value(0).is_none());
        assert!(SlotType::from_value(0).is_none());
        assert!(StreamKind::from_value(0).is_none());
        assert!(MediaClass::from_value(0).is_none());
        assert!(IntegritySummary::from_value(0).is_none());
    }

    #[test]
    fn the_experiment_reserved_range_is_unallocated() {
        for value in 0xf0..=0xffu8 {
            assert!(ContainerRecordType::from_value(value).is_none());
            assert!(VaultState::from_value(value).is_none());
            assert!(SlotType::from_value(value).is_none());
            assert!(StreamKind::from_value(value).is_none());
            assert!(MediaClass::from_value(value).is_none());
            assert!(IntegritySummary::from_value(value).is_none());
        }
    }

    #[test]
    fn every_namespace_allocates_the_lowest_free_values_without_a_gap() {
        fn ascending<T: Copy>(all: &[T], value: impl Fn(T) -> u8) {
            for (index, entry) in all.iter().enumerate() {
                assert_eq!(value(*entry), u8::try_from(index + 1).unwrap());
            }
        }
        ascending(ContainerRecordType::ALL, ContainerRecordType::value);
        ascending(VaultState::ALL, VaultState::value);
        ascending(SlotType::ALL, SlotType::value);
        ascending(StreamKind::ALL, StreamKind::value);
        ascending(MediaClass::ALL, MediaClass::value);
        ascending(IntegritySummary::ALL, IntegritySummary::value);
    }

    #[test]
    fn only_the_original_stream_kind_is_not_derived() {
        for kind in StreamKind::ALL {
            assert_eq!(kind.is_derived(), *kind != StreamKind::Original);
        }
    }

    #[test]
    fn media_class_property_rules_match_the_manifest_field_list() {
        assert!(MediaClass::Image.has_pixels() && !MediaClass::Image.has_duration());
        assert!(MediaClass::Video.has_pixels() && MediaClass::Video.has_duration());
        assert!(!MediaClass::Audio.has_pixels() && MediaClass::Audio.has_duration());
        assert!(!MediaClass::Opaque.has_pixels() && !MediaClass::Opaque.has_duration());
    }
}
