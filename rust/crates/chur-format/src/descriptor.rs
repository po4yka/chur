use chur_core::limits::{COMMITMENT_LEN, ID_LEN, descriptor as bounds, slot as slot_bounds};
use chur_core::status::ChurStatus;
use chur_core::{Error, Id, Result, ensure};
use chur_crypto::commit::{self, Commitment};
use chur_crypto::kdf::{self, Context, Label};
use chur_crypto::secret::{Key, constant_time_eq};
use chur_crypto::tuple::tag;

use crate::codec::{Reader, Writer};
use crate::constants::{
    CATALOG_FORMAT_VERSION_V1, CATALOG_FORMAT_VERSION_V2, CATALOG_FORMAT_VERSION_V3,
    CATALOG_FORMAT_VERSION_V4, CATALOG_FORMAT_VERSION_V5, CATALOG_FORMAT_VERSION_V6,
    CATALOG_FORMAT_VERSION_V7, CATALOG_FORMAT_VERSION_V8, CATALOG_FORMAT_VERSION_V9,
    CATALOG_FORMAT_VERSION_V10, CATALOG_FORMAT_VERSION_V11, CATALOG_FORMAT_VERSION_V12,
    CATALOG_FORMAT_VERSION_V13, CATALOG_FORMAT_VERSION_V14, CATALOG_FORMAT_VERSION_V15,
    CATALOG_FORMAT_VERSION_V16, CATALOG_FORMAT_VERSION_V17, CATALOG_FORMAT_VERSION_V18,
    CATALOG_FORMAT_VERSION_V19, CONTAINER_VERSION_V1, CONTAINER_VERSION_V2, CRYPTO_POLICY_V1,
    DESCRIPTOR_VERSION_V1, ENCODING_PROFILE_V1, FLAGS_V1, MAGIC_VAULT, NAMING_PROFILE_V1,
    OBJECT_STORE_FORMAT_VERSION_V1, SLOT_VERSION_V1, SUITE_V1, SlotType, VaultState,
};
use crate::slot::{SlotBinding, WRAP_SUITE_ANDROID_KEYSTORE, WRAP_SUITE_RUST};

const STRUCTURAL: ChurStatus = ChurStatus::VaultCorrupt;

fn descriptor_id(bytes: [u8; ID_LEN]) -> Result<Id> {
    Id::new(bytes).map_err(|_| {
        Error::new(
            STRUCTURAL,
            "the descriptor carries the reserved all-zero identifier",
        )
    })
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CatalogDescriptor {
    pub catalog_format_version: u16,
    pub opaque_catalog_path_id: Id,
    pub catalog_generation: u64,
    pub catalog_header_commitment: Commitment,
}

impl CatalogDescriptor {
    pub const LEN: usize = bounds::CATALOG_DESCRIPTOR_LEN;

    fn write(&self, writer: &mut Writer) {
        writer
            .u16(self.catalog_format_version)
            .u16(SUITE_V1)
            .id(&self.opaque_catalog_path_id)
            .u64(self.catalog_generation)
            .fixed(&self.catalog_header_commitment);
    }

    fn read(reader: &mut Reader<'_>) -> Result<Self> {
        let catalog_format_version = reader.u16()?;
        ensure!(
            matches!(
                catalog_format_version,
                CATALOG_FORMAT_VERSION_V1
                    | CATALOG_FORMAT_VERSION_V2
                    | CATALOG_FORMAT_VERSION_V3
                    | CATALOG_FORMAT_VERSION_V4
                    | CATALOG_FORMAT_VERSION_V5
                    | CATALOG_FORMAT_VERSION_V6
                    | CATALOG_FORMAT_VERSION_V7
                    | CATALOG_FORMAT_VERSION_V8
                    | CATALOG_FORMAT_VERSION_V9
                    | CATALOG_FORMAT_VERSION_V10
                    | CATALOG_FORMAT_VERSION_V11
                    | CATALOG_FORMAT_VERSION_V12
                    | CATALOG_FORMAT_VERSION_V13
                    | CATALOG_FORMAT_VERSION_V14
                    | CATALOG_FORMAT_VERSION_V15
                    | CATALOG_FORMAT_VERSION_V16
                    | CATALOG_FORMAT_VERSION_V17
                    | CATALOG_FORMAT_VERSION_V18
                    | CATALOG_FORMAT_VERSION_V19
            ),
            UnsupportedVersion,
            "catalog format version is not supported"
        );
        ensure!(
            reader.u16()? == SUITE_V1,
            UnsupportedSuite,
            "catalog crypto suite is not supported"
        );
        Ok(Self {
            catalog_format_version,
            opaque_catalog_path_id: descriptor_id(reader.fixed()?)?,
            catalog_generation: reader.u64()?,
            catalog_header_commitment: reader.fixed::<COMMITMENT_LEN>()?,
        })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ObjectStoreDescriptor {
    pub opaque_root_path_id: Id,
    pub container_version_floor: u16,
    pub container_version_ceiling: u16,
}

impl ObjectStoreDescriptor {
    pub const LEN: usize = bounds::OBJECT_STORE_DESCRIPTOR_LEN;

    #[must_use]
    pub const fn v1(opaque_root_path_id: Id) -> Self {
        Self {
            opaque_root_path_id,
            container_version_floor: CONTAINER_VERSION_V1,
            container_version_ceiling: CONTAINER_VERSION_V1,
        }
    }

    #[must_use]
    pub const fn current(opaque_root_path_id: Id) -> Self {
        Self {
            opaque_root_path_id,
            container_version_floor: CONTAINER_VERSION_V1,
            container_version_ceiling: CONTAINER_VERSION_V2,
        }
    }

    fn write(&self, writer: &mut Writer) {
        writer
            .u16(OBJECT_STORE_FORMAT_VERSION_V1)
            .id(&self.opaque_root_path_id)
            .u16(NAMING_PROFILE_V1)
            .u16(self.container_version_floor)
            .u16(self.container_version_ceiling);
    }

    fn read(reader: &mut Reader<'_>) -> Result<Self> {
        ensure!(
            reader.u16()? == OBJECT_STORE_FORMAT_VERSION_V1,
            UnsupportedVersion,
            "object store format version is not supported"
        );
        let opaque_root_path_id = descriptor_id(reader.fixed()?)?;
        ensure!(
            reader.u16()? == NAMING_PROFILE_V1,
            UnsupportedVersion,
            "object store naming profile is not supported"
        );
        let container_version_floor = reader.u16()?;
        let container_version_ceiling = reader.u16()?;
        ensure!(
            container_version_floor <= container_version_ceiling,
            VaultCorrupt,
            "container version floor exceeds the ceiling"
        );
        ensure!(
            container_version_floor == CONTAINER_VERSION_V1
                && (container_version_ceiling == CONTAINER_VERSION_V1
                    || container_version_ceiling == CONTAINER_VERSION_V2),
            UnsupportedVersion,
            "container version range is not supported"
        );
        Ok(Self {
            opaque_root_path_id,
            container_version_floor,
            container_version_ceiling,
        })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MigrationDescriptor {
    pub from_descriptor_version: u16,
    pub to_descriptor_version: u16,
    pub from_catalog_format_version: u16,
    pub to_catalog_format_version: u16,
    pub migration_generation: u64,
    pub checkpoint_id: Id,
}

impl MigrationDescriptor {
    pub const LEN: usize = bounds::MIGRATION_DESCRIPTOR_LEN;

    fn write(&self, writer: &mut Writer) {
        writer
            .u16(self.from_descriptor_version)
            .u16(self.to_descriptor_version)
            .u16(self.from_catalog_format_version)
            .u16(self.to_catalog_format_version)
            .u64(self.migration_generation)
            .id(&self.checkpoint_id);
    }

    fn read(reader: &mut Reader<'_>) -> Result<Self> {
        Ok(Self {
            from_descriptor_version: reader.u16()?,
            to_descriptor_version: reader.u16()?,
            from_catalog_format_version: reader.u16()?,
            to_catalog_format_version: reader.u16()?,
            migration_generation: reader.u64()?,
            checkpoint_id: descriptor_id(reader.fixed()?)?,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct KeySlotDescriptor {
    pub slot_id: Id,
    pub slot_type: SlotType,
    pub slot_version: u16,
    pub wrap_suite_id: u16,
    pub slot_generation: u64,
    pub slot_body: Vec<u8>,
}

impl KeySlotDescriptor {
    pub const HEADER_LEN: usize = bounds::SLOT_HEADER_LEN;

    pub fn v1(
        slot_id: Id,
        slot_type: SlotType,
        slot_generation: u64,
        slot_body: Vec<u8>,
    ) -> Result<Self> {
        let entry = Self {
            slot_id,
            slot_type,
            slot_version: SLOT_VERSION_V1,
            wrap_suite_id: match slot_type {
                SlotType::AndroidKeystore => WRAP_SUITE_ANDROID_KEYSTORE,
                _ => WRAP_SUITE_RUST,
            },
            slot_generation,
            slot_body,
        };
        entry.check()?;
        Ok(entry)
    }

    #[must_use]
    pub const fn binding(&self, vault_id: Id) -> SlotBinding {
        SlotBinding {
            vault_id,
            slot_id: self.slot_id,
            slot_type: self.slot_type,
            slot_version: self.slot_version,
            wrap_suite_id: self.wrap_suite_id,
            slot_generation: self.slot_generation,
        }
    }

    #[must_use]
    pub fn len(&self) -> usize {
        Self::HEADER_LEN + self.slot_body.len()
    }

    #[must_use]
    pub const fn is_empty(&self) -> bool {
        false
    }

    fn check(&self) -> Result<()> {
        let length = u32::try_from(self.slot_body.len()).unwrap_or(u32::MAX);
        ensure!(
            (slot_bounds::BODY_MIN..=slot_bounds::BODY_MAX).contains(&length),
            ResourceLimitExceeded,
            "slot body length is outside the v1 bounds"
        );
        check_slot_family(
            self.slot_type,
            self.slot_version,
            self.wrap_suite_id,
            self.slot_generation,
        )
    }

    fn write(&self, writer: &mut Writer) {
        writer
            .id(&self.slot_id)
            .u8(self.slot_type.value())
            .u8(0x00)
            .u16(self.slot_version)
            .u16(self.wrap_suite_id)
            .u64(self.slot_generation)
            .u32(self.slot_body.len() as u32)
            .fixed(&self.slot_body);
    }

    fn read(reader: &mut Reader<'_>) -> Result<Self> {
        let slot_id = descriptor_id(reader.fixed()?)?;
        let slot_type = SlotType::from_value(reader.u8()?)
            .ok_or_else(|| Error::new(STRUCTURAL, "slot type is unallocated"))?;
        ensure!(
            reader.u8()? == 0x00,
            VaultCorrupt,
            "key-slot descriptor reserved byte is not zero"
        );
        let slot_version = reader.u16()?;
        let wrap_suite_id = reader.u16()?;
        let slot_generation = reader.u64()?;
        let slot_body = reader.variable(slot_bounds::BODY_MAX)?.to_vec();
        let entry = Self {
            slot_id,
            slot_type,
            slot_version,
            wrap_suite_id,
            slot_generation,
            slot_body,
        };
        entry.check()?;
        Ok(entry)
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct VaultDescriptor {
    pub vault_id: Id,
    pub descriptor_generation: u64,
    pub state: VaultState,
    pub catalog: CatalogDescriptor,
    pub object_store: ObjectStoreDescriptor,
    pub key_slots: Vec<KeySlotDescriptor>,
    pub migration: Option<MigrationDescriptor>,
}

fn check_slot_family(
    slot_type: SlotType,
    slot_version: u16,
    wrap_suite_id: u16,
    slot_generation: u64,
) -> Result<()> {
    ensure!(
        slot_version == SLOT_VERSION_V1,
        UnsupportedVersion,
        "slot version is not supported"
    );
    let expected = match slot_type {
        SlotType::AndroidKeystore => WRAP_SUITE_ANDROID_KEYSTORE,
        _ => WRAP_SUITE_RUST,
    };
    ensure!(
        wrap_suite_id == expected,
        UnsupportedSuite,
        "slot family and wrap suite are not a permitted pairing"
    );
    ensure!(
        slot_generation != u64::MAX,
        VaultCorrupt,
        "slot generation has no successor"
    );
    Ok(())
}

pub fn descriptor_auth_key(root: &Key, vault_id: &Id) -> Result<Key> {
    kdf::derive_from(root, Label::RootDescriptorAuth, &Context::vault(vault_id))
}

#[must_use]
pub fn descriptor_auth_tag(auth_key: &Key, descriptor_body: &[u8]) -> Commitment {
    commit::keyed_commit(auth_key, tag::VAULT_DESCRIPTOR_AUTH, descriptor_body)
}

impl VaultDescriptor {
    pub fn encode(&self, root: &Key) -> Result<Vec<u8>> {
        self.check()?;
        let mut body = Writer::with_capacity(512);
        body.u64(self.descriptor_generation).u8(self.state.value());
        self.catalog.write(&mut body);
        self.object_store.write(&mut body);
        body.u32(self.key_slots.len() as u32);
        for entry in &self.key_slots {
            entry.write(&mut body);
        }
        match &self.migration {
            Some(migration) => {
                body.presence(true);
                migration.write(&mut body);
            }
            None => {
                body.presence(false);
            }
        }
        let body = body.finish();

        let descriptor_length = u32::try_from(bounds::HEAD_LEN + body.len() + bounds::AUTH_TAG_LEN)
            .map_err(|_| Error::new(ChurStatus::ResourceLimitExceeded, "descriptor exceeds u32"))?;
        ensure!(
            (bounds::LENGTH_MIN..=bounds::LENGTH_MAX).contains(&descriptor_length),
            ResourceLimitExceeded,
            "descriptor length is outside the v1 bounds"
        );

        let mut out = Writer::with_capacity(descriptor_length as usize);
        out.fixed(&MAGIC_VAULT)
            .u16(DESCRIPTOR_VERSION_V1)
            .u16(ENCODING_PROFILE_V1)
            .u16(CRYPTO_POLICY_V1)
            .u16(FLAGS_V1)
            .u32(bounds::HEAD_LEN as u32)
            .u32(descriptor_length)
            .id(&self.vault_id)
            .fixed(&body);
        debug_assert_eq!(out.len(), descriptor_length as usize - bounds::AUTH_TAG_LEN);

        let auth_key = descriptor_auth_key(root, &self.vault_id)?;
        let auth_tag = descriptor_auth_tag(&auth_key, out.as_slice());
        out.fixed(&auth_tag);
        Ok(out.finish())
    }

    pub fn parse(bytes: &[u8]) -> Result<Self> {
        ensure!(
            bytes.len() >= bounds::LENGTH_MIN as usize,
            VaultCorrupt,
            "descriptor is shorter than the smallest v1 descriptor"
        );
        ensure!(
            bytes.len() <= bounds::LENGTH_MAX as usize,
            ResourceLimitExceeded,
            "descriptor exceeds the v1 maximum length"
        );
        let mut reader = Reader::new(bytes, STRUCTURAL);
        reader.constant(&MAGIC_VAULT, STRUCTURAL, "wrong vault descriptor magic")?;
        ensure!(
            reader.u16()? == DESCRIPTOR_VERSION_V1,
            UnsupportedVersion,
            "descriptor version is not supported"
        );
        ensure!(
            reader.u16()? == ENCODING_PROFILE_V1,
            UnsupportedVersion,
            "descriptor encoding profile is not supported"
        );
        ensure!(
            reader.u16()? == CRYPTO_POLICY_V1,
            UnsupportedVersion,
            "descriptor crypto policy is not supported"
        );
        ensure!(
            reader.u16()? == FLAGS_V1,
            VaultCorrupt,
            "descriptor flags are not the v1 value"
        );
        ensure!(
            reader.u32()? == bounds::HEAD_LEN as u32,
            VaultCorrupt,
            "descriptor public header length is not 40"
        );
        let descriptor_length = reader.u32()?;
        ensure!(
            descriptor_length as usize == bytes.len(),
            VaultCorrupt,
            "declared descriptor length does not match the encoded bytes"
        );
        let vault_id = descriptor_id(reader.fixed()?)?;

        let descriptor_generation = reader.u64()?;
        ensure!(
            descriptor_generation != u64::MAX,
            VaultCorrupt,
            "descriptor generation has no successor"
        );
        let state = VaultState::from_value(reader.u8()?)
            .ok_or_else(|| Error::new(STRUCTURAL, "descriptor state is unallocated"))?;
        let catalog = CatalogDescriptor::read(&mut reader)?;
        let object_store = ObjectStoreDescriptor::read(&mut reader)?;

        let slot_count = reader.u32()?;
        ensure!(
            (bounds::SLOT_COUNT_MIN..=bounds::SLOT_COUNT_MAX).contains(&slot_count),
            ResourceLimitExceeded,
            "key-slot count is outside the v1 bounds"
        );
        let mut key_slots = Vec::with_capacity(slot_count as usize);
        for _ in 0..slot_count {
            key_slots.push(KeySlotDescriptor::read(&mut reader)?);
        }

        let migration = if reader.presence()? {
            Some(MigrationDescriptor::read(&mut reader)?)
        } else {
            None
        };

        reader.fixed::<COMMITMENT_LEN>()?;
        reader
            .finish()
            .map_err(|_| Error::new(STRUCTURAL, "descriptor carries bytes after its tag"))?;

        let descriptor = Self {
            vault_id,
            descriptor_generation,
            state,
            catalog,
            object_store,
            key_slots,
            migration,
        };
        descriptor.check()?;
        Ok(descriptor)
    }

    fn check(&self) -> Result<()> {
        ensure!(
            self.descriptor_generation != u64::MAX,
            VaultCorrupt,
            "descriptor generation has no successor"
        );
        ensure!(
            self.catalog.catalog_generation != u64::MAX,
            VaultCorrupt,
            "catalog generation has no successor"
        );
        ensure!(
            matches!(
                self.catalog.catalog_format_version,
                CATALOG_FORMAT_VERSION_V1
                    | CATALOG_FORMAT_VERSION_V2
                    | CATALOG_FORMAT_VERSION_V3
                    | CATALOG_FORMAT_VERSION_V4
                    | CATALOG_FORMAT_VERSION_V5
                    | CATALOG_FORMAT_VERSION_V6
                    | CATALOG_FORMAT_VERSION_V7
                    | CATALOG_FORMAT_VERSION_V8
                    | CATALOG_FORMAT_VERSION_V9
                    | CATALOG_FORMAT_VERSION_V10
                    | CATALOG_FORMAT_VERSION_V11
                    | CATALOG_FORMAT_VERSION_V12
                    | CATALOG_FORMAT_VERSION_V13
                    | CATALOG_FORMAT_VERSION_V14
                    | CATALOG_FORMAT_VERSION_V15
                    | CATALOG_FORMAT_VERSION_V16
                    | CATALOG_FORMAT_VERSION_V17
                    | CATALOG_FORMAT_VERSION_V18
                    | CATALOG_FORMAT_VERSION_V19
            ),
            UnsupportedVersion,
            "catalog format version is not supported"
        );
        let count = u32::try_from(self.key_slots.len()).unwrap_or(u32::MAX);
        ensure!(
            (bounds::SLOT_COUNT_MIN..=bounds::SLOT_COUNT_MAX).contains(&count),
            ResourceLimitExceeded,
            "key-slot count is outside the v1 bounds"
        );
        let migration_expected =
            matches!(self.state, VaultState::Migrating | VaultState::Recovering);
        ensure!(
            self.migration.is_some() == migration_expected,
            VaultCorrupt,
            "migration descriptor is not present exactly for MIGRATING or RECOVERING"
        );
        if let Some(migration) = &self.migration {
            ensure!(
                migration.migration_generation != u64::MAX,
                VaultCorrupt,
                "migration generation has no successor"
            );
        }

        let mut total_body = 0u32;
        let mut password_identities = 0usize;
        for (index, entry) in self.key_slots.iter().enumerate() {
            entry.check()?;
            total_body = total_body
                .checked_add(entry.slot_body.len() as u32)
                .ok_or_else(|| {
                    Error::new(
                        ChurStatus::ResourceLimitExceeded,
                        "total slot body length overflows",
                    )
                })?;
            for other in self.key_slots.iter().take(index) {
                ensure!(
                    other.slot_id != entry.slot_id,
                    VaultCorrupt,
                    "two key-slot descriptors share one slot identity"
                );
            }
            if entry.slot_type == SlotType::Password {
                password_identities += 1;
            }
        }
        ensure!(
            total_body <= slot_bounds::BODY_TOTAL_MAX,
            ResourceLimitExceeded,
            "total slot body length exceeds the v1 maximum"
        );
        ensure!(
            password_identities <= slot_bounds::MAX_PASSWORD_SLOT_IDENTITIES,
            ResourceLimitExceeded,
            "descriptor offers more than one password-slot identity"
        );
        Ok(())
    }

    pub fn verify(bytes: &[u8], candidate_root: &Key) -> Result<bool> {
        let descriptor = Self::parse(bytes)?;
        let split = bytes.len() - bounds::AUTH_TAG_LEN;
        let auth_key = descriptor_auth_key(candidate_root, &descriptor.vault_id)?;
        let recomputed = descriptor_auth_tag(&auth_key, &bytes[..split]);
        Ok(constant_time_eq(&recomputed, &bytes[split..]))
    }

    pub fn authenticate(bytes: &[u8], candidate_root: Option<&Key>) -> Result<VaultDescriptor> {
        let descriptor = Self::parse(bytes)?;
        let substitute;
        let candidate = match candidate_root {
            Some(root) => root,
            None => {
                substitute = chur_crypto::random::secret::<32>()?;
                &substitute
            }
        };
        let split = bytes.len() - bounds::AUTH_TAG_LEN;
        let auth_key = descriptor_auth_key(candidate, &descriptor.vault_id)?;
        let recomputed = descriptor_auth_tag(&auth_key, &bytes[..split]);
        let matched = constant_time_eq(&recomputed, &bytes[split..]) && candidate_root.is_some();
        if matched {
            Ok(descriptor)
        } else {
            Err(Error::new(
                ChurStatus::AuthenticationFailed,
                "no candidate root authenticated this vault descriptor",
            ))
        }
    }

    #[must_use]
    pub fn password_slot(&self) -> Option<&KeySlotDescriptor> {
        self.key_slots
            .iter()
            .filter(|entry| entry.slot_type == SlotType::Password)
            .max_by_key(|entry| entry.slot_generation)
    }
}

const _: () = assert!(CatalogDescriptor::LEN == 2 + 2 + ID_LEN + 8 + COMMITMENT_LEN);
const _: () = assert!(ObjectStoreDescriptor::LEN == 2 + ID_LEN + 2 + 2 + 2);
const _: () = assert!(MigrationDescriptor::LEN == 2 + 2 + 2 + 2 + 8 + ID_LEN);
const _: () = assert!(KeySlotDescriptor::HEADER_LEN == ID_LEN + 1 + 1 + 2 + 2 + 8 + 4);

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    fn id(byte: u8) -> Id {
        Id::new([byte; ID_LEN]).unwrap()
    }

    fn root() -> Key {
        Key::new([0x0f; 32])
    }

    fn minimal() -> VaultDescriptor {
        VaultDescriptor {
            vault_id: id(0x01),
            descriptor_generation: 1,
            state: VaultState::Active,
            catalog: CatalogDescriptor {
                catalog_format_version: CATALOG_FORMAT_VERSION_V1,
                opaque_catalog_path_id: id(0x02),
                catalog_generation: 1,
                catalog_header_commitment: [0x03; COMMITMENT_LEN],
            },
            object_store: ObjectStoreDescriptor::v1(id(0x04)),
            key_slots: vec![
                KeySlotDescriptor::v1(id(0x05), SlotType::Password, 1, vec![0xaa; 16]).unwrap(),
            ],
            migration: None,
        }
    }

    #[test]
    fn the_smallest_descriptor_is_220_bytes() {
        let encoded = minimal().encode(&root()).unwrap();
        assert_eq!(encoded.len(), bounds::LENGTH_MIN as usize);
        assert_eq!(encoded.len(), 220);
    }

    #[test]
    fn the_head_holds_the_documented_bytes() {
        let encoded = minimal().encode(&root()).unwrap();
        assert_eq!(&encoded[0x00..0x08], b"CHURVLT1");
        assert_eq!(&encoded[0x08..0x0a], &[0, 1]);
        assert_eq!(&encoded[0x0a..0x0c], &[0, 1]);
        assert_eq!(&encoded[0x0c..0x0e], &[0, 1]);
        assert_eq!(&encoded[0x0e..0x10], &[0, 0]);
        assert_eq!(&encoded[0x10..0x14], &40u32.to_be_bytes());
        assert_eq!(&encoded[0x14..0x18], &220u32.to_be_bytes());
        assert_eq!(&encoded[0x18..0x28], &[0x01; 16]);
    }

    #[test]
    fn a_descriptor_round_trips_and_authenticates() {
        let descriptor = minimal();
        let encoded = descriptor.encode(&root()).unwrap();
        assert_eq!(VaultDescriptor::parse(&encoded).unwrap(), descriptor);
        assert!(VaultDescriptor::verify(&encoded, &root()).unwrap());
        assert_eq!(
            VaultDescriptor::authenticate(&encoded, Some(&root())).unwrap(),
            descriptor
        );
    }

    #[test]
    fn the_v1_descriptor_carries_supported_catalog_versions() {
        let mut descriptor = minimal();
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V2;
        let encoded = descriptor.encode(&root()).expect("catalog v2 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V3;
        let encoded = descriptor.encode(&root()).expect("catalog v3 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V4;
        let encoded = descriptor.encode(&root()).expect("catalog v4 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V5;
        let encoded = descriptor.encode(&root()).expect("catalog v5 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V6;
        let encoded = descriptor.encode(&root()).expect("catalog v6 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V7;
        let encoded = descriptor.encode(&root()).expect("catalog v7 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V8;
        let encoded = descriptor.encode(&root()).expect("catalog v8 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V9;
        let encoded = descriptor.encode(&root()).expect("catalog v9 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V10;
        let encoded = descriptor.encode(&root()).expect("catalog v10 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V11;
        let encoded = descriptor.encode(&root()).expect("catalog v11 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V12;
        let encoded = descriptor.encode(&root()).expect("catalog v12 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V13;
        let encoded = descriptor.encode(&root()).expect("catalog v13 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);

        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V14;
        let encoded = descriptor.encode(&root()).expect("catalog v14 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V15;
        let encoded = descriptor.encode(&root()).expect("catalog v15 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V16;
        let encoded = descriptor.encode(&root()).expect("catalog v16 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V17;
        let encoded = descriptor.encode(&root()).expect("catalog v17 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V18;
        let encoded = descriptor.encode(&root()).expect("catalog v18 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);
        descriptor.catalog.catalog_format_version = CATALOG_FORMAT_VERSION_V19;
        let encoded = descriptor.encode(&root()).expect("catalog v19 descriptor");
        assert_eq!(VaultDescriptor::parse(&encoded).expect("parse"), descriptor);
        descriptor.catalog.catalog_format_version = 20;
        assert_eq!(
            descriptor
                .encode(&root())
                .expect_err("catalog v20")
                .status(),
            ChurStatus::UnsupportedVersion
        );
    }

    #[test]
    fn a_wrong_root_fails_as_authentication_and_never_as_corruption() {
        let encoded = minimal().encode(&root()).unwrap();
        assert!(!VaultDescriptor::verify(&encoded, &Key::new([0x10; 32])).unwrap());
        let Err(error) = VaultDescriptor::authenticate(&encoded, Some(&Key::new([0x10; 32])))
        else {
            panic!("a wrong root authenticated")
        };
        assert_eq!(error.status(), ChurStatus::AuthenticationFailed);
    }

    #[test]
    fn a_failed_slot_unwrap_still_returns_the_authentication_failure() {
        let encoded = minimal().encode(&root()).unwrap();
        let Err(error) = VaultDescriptor::authenticate(&encoded, None) else {
            panic!("an absent candidate authenticated")
        };
        assert_eq!(error.status(), ChurStatus::AuthenticationFailed);
    }

    #[test]
    fn the_tag_covers_every_body_byte() {
        let encoded = minimal().encode(&root()).unwrap();
        for index in 0..encoded.len() - bounds::AUTH_TAG_LEN {
            let mut damaged = encoded.clone();
            damaged[index] ^= 0x01;
            let caught = match VaultDescriptor::verify(&damaged, &root()) {
                Ok(matched) => !matched,
                Err(_) => true,
            };
            assert!(
                caught,
                "a flipped bit at byte {index} did not change the outcome"
            );
        }
    }

    #[test]
    fn a_descriptor_bound_to_another_vault_does_not_authenticate() {
        let mut other = minimal();
        other.vault_id = id(0x09);
        let encoded = other.encode(&root()).unwrap();
        let mut swapped = encoded.clone();
        swapped[0x18..0x28].copy_from_slice(&[0x01; 16]);
        assert!(!VaultDescriptor::verify(&swapped, &root()).unwrap());
    }

    #[test]
    fn a_wrong_declared_length_is_rejected_before_any_credential() {
        let mut encoded = minimal().encode(&root()).unwrap();
        encoded[0x17] = 0xdb;
        assert_eq!(
            VaultDescriptor::parse(&encoded).unwrap_err().status(),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn an_unknown_identifier_fails_closed() {
        for (offset, expected) in [
            (0x09, ChurStatus::UnsupportedVersion),
            (0x0b, ChurStatus::UnsupportedVersion),
            (0x0d, ChurStatus::UnsupportedVersion),
        ] {
            let mut encoded = minimal().encode(&root()).unwrap();
            encoded[offset] = 0x02;
            assert_eq!(
                VaultDescriptor::parse(&encoded).unwrap_err().status(),
                expected,
                "offset {offset:#x}"
            );
        }
        let mut encoded = minimal().encode(&root()).unwrap();
        encoded[0x0f] = 0x01;
        assert_eq!(
            VaultDescriptor::parse(&encoded).unwrap_err().status(),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn an_unallocated_state_or_slot_type_is_rejected() {
        let encoded = minimal().encode(&root()).unwrap();
        let mut damaged = encoded.clone();
        damaged[0x30] = 0x06;
        assert_eq!(
            VaultDescriptor::parse(&damaged).unwrap_err().status(),
            ChurStatus::VaultCorrupt
        );
        let slot_type_offset = 0x28 + 8 + 1 + 60 + 24 + 4 + 16;
        let mut damaged = encoded;
        damaged[slot_type_offset] = 0x06;
        assert_eq!(
            VaultDescriptor::parse(&damaged).unwrap_err().status(),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn a_migration_descriptor_is_present_exactly_for_two_states() {
        let mut descriptor = minimal();
        descriptor.state = VaultState::Migrating;
        assert!(descriptor.encode(&root()).is_err());
        descriptor.migration = Some(MigrationDescriptor {
            from_descriptor_version: 1,
            to_descriptor_version: 1,
            from_catalog_format_version: 1,
            to_catalog_format_version: 1,
            migration_generation: 1,
            checkpoint_id: id(0x0a),
        });
        let encoded = descriptor.encode(&root()).unwrap();
        assert_eq!(encoded.len(), 220 + 32);
        assert_eq!(VaultDescriptor::parse(&encoded).unwrap(), descriptor);

        descriptor.state = VaultState::Active;
        assert!(descriptor.encode(&root()).is_err());
    }

    #[test]
    fn a_reserved_identifier_in_the_descriptor_is_vault_corrupt() {
        let mut descriptor = minimal();
        descriptor.state = VaultState::Migrating;
        descriptor.migration = Some(MigrationDescriptor {
            from_descriptor_version: 1,
            to_descriptor_version: 1,
            from_catalog_format_version: 1,
            to_catalog_format_version: 1,
            migration_generation: 1,
            checkpoint_id: id(0x0a),
        });
        let encoded = descriptor.encode(&root()).unwrap();
        for byte in [0x01, 0x02, 0x04, 0x05, 0x0a] {
            let at = encoded
                .windows(ID_LEN)
                .position(|window| window == [byte; ID_LEN])
                .unwrap();
            let mut bytes = encoded.clone();
            bytes[at..at + ID_LEN].fill(0);
            assert_eq!(
                VaultDescriptor::parse(&bytes).unwrap_err().status(),
                ChurStatus::VaultCorrupt,
                "identifier {byte:#04x}"
            );
        }
    }

    #[test]
    fn a_generation_without_a_successor_is_rejected_in_every_generation_field() {
        let mut descriptor = minimal();
        descriptor.catalog.catalog_generation = u64::MAX;
        assert_eq!(
            descriptor.encode(&root()).unwrap_err().status(),
            ChurStatus::VaultCorrupt
        );

        let mut descriptor = minimal();
        descriptor.state = VaultState::Migrating;
        descriptor.migration = Some(MigrationDescriptor {
            from_descriptor_version: 1,
            to_descriptor_version: 1,
            from_catalog_format_version: 1,
            to_catalog_format_version: 1,
            migration_generation: u64::MAX,
            checkpoint_id: id(0x0a),
        });
        assert_eq!(
            descriptor.encode(&root()).unwrap_err().status(),
            ChurStatus::VaultCorrupt
        );

        let mut encoded = minimal().encode(&root()).unwrap();
        let generation_offset = 0x28 + 8 + 1 + 2 + 2 + 16;
        encoded[generation_offset..generation_offset + 8].copy_from_slice(&u64::MAX.to_be_bytes());
        assert_eq!(
            VaultDescriptor::parse(&encoded).unwrap_err().status(),
            ChurStatus::VaultCorrupt
        );
    }

    #[test]
    fn duplicate_slot_identities_and_a_second_password_identity_are_rejected() {
        let mut descriptor = minimal();
        descriptor
            .key_slots
            .push(KeySlotDescriptor::v1(id(0x05), SlotType::Recovery, 1, vec![0xbb; 16]).unwrap());
        assert_eq!(
            descriptor.encode(&root()).unwrap_err().status(),
            ChurStatus::VaultCorrupt
        );

        let mut descriptor = minimal();
        descriptor
            .key_slots
            .push(KeySlotDescriptor::v1(id(0x06), SlotType::Password, 1, vec![0xbb; 16]).unwrap());
        assert_eq!(
            descriptor.encode(&root()).unwrap_err().status(),
            ChurStatus::ResourceLimitExceeded
        );
    }

    #[test]
    fn the_slot_count_and_body_bounds_hold() {
        let mut descriptor = minimal();
        descriptor.key_slots.clear();
        assert_eq!(
            descriptor.encode(&root()).unwrap_err().status(),
            ChurStatus::ResourceLimitExceeded
        );

        let mut descriptor = minimal();
        for index in 1..16u8 {
            descriptor.key_slots.push(
                KeySlotDescriptor::v1(id(0x10 + index), SlotType::Recovery, 1, vec![0xbb; 16])
                    .unwrap(),
            );
        }
        assert_eq!(descriptor.key_slots.len(), 16);
        assert!(descriptor.encode(&root()).is_ok());
        descriptor
            .key_slots
            .push(KeySlotDescriptor::v1(id(0x40), SlotType::Recovery, 1, vec![0xbb; 16]).unwrap());
        assert_eq!(
            descriptor.encode(&root()).unwrap_err().status(),
            ChurStatus::ResourceLimitExceeded
        );

        assert!(KeySlotDescriptor::v1(id(0x07), SlotType::Recovery, 1, vec![0; 15]).is_err());
        assert!(KeySlotDescriptor::v1(id(0x07), SlotType::Recovery, 1, vec![0; 4097]).is_err());
    }

    #[test]
    fn the_peer_device_family_parses_and_offers_no_unlock() {
        let mut descriptor = minimal();
        descriptor.key_slots.push(
            KeySlotDescriptor::v1(id(0x08), SlotType::PeerDevice, 1, vec![0xcc; 16]).unwrap(),
        );
        let encoded = descriptor.encode(&root()).unwrap();
        let parsed = VaultDescriptor::parse(&encoded).unwrap();
        assert_eq!(parsed.key_slots[1].slot_type, SlotType::PeerDevice);
        assert_eq!(parsed.password_slot().unwrap().slot_id, id(0x05));
    }

    #[test]
    fn the_password_candidate_is_the_highest_generation() {
        let mut descriptor = minimal();
        descriptor.key_slots[0].slot_generation = 3;
        assert_eq!(descriptor.password_slot().unwrap().slot_generation, 3);
    }

    #[test]
    fn truncation_at_every_boundary_is_rejected() {
        let encoded = minimal().encode(&root()).unwrap();
        for cut in 0..encoded.len() {
            assert!(
                VaultDescriptor::parse(&encoded[..cut]).is_err(),
                "cut {cut}"
            );
        }
        let mut extended = encoded;
        extended.push(0);
        assert!(VaultDescriptor::parse(&extended).is_err());
    }
}
