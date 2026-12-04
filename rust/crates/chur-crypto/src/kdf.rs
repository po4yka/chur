use hkdf::Hkdf;
use sha2::Sha256;

use chur_core::limits::KEY_LEN;
use chur_core::status::ChurStatus;
use chur_core::{Error, Id, Result};

use crate::secret::Key;
use crate::tuple::{Tuple, tag};

const EXTRACT_SALT: [u8; 32] = [0u8; 32];

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ContextShape {
    Vault,
    CollectionEnvelope,
    ObjectEnvelope,
    CollectionMetadata,
    ContainerStream,
    DerivedAsset,
    ObjectMetadata,
    Slot,
    PeerSession,
    PeerTranscript,
}

macro_rules! labels {
    ($( $(#[$meta:meta])* $variant:ident = $text:literal, $shape:ident; )+) => {
        #[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
        #[non_exhaustive]
        pub enum Label {
            $( $(#[$meta])* $variant, )+
        }

        impl Label {
            pub const ALL: &'static [Label] = &[ $( Label::$variant, )+ ];

            #[must_use]
            pub const fn as_str(self) -> &'static str {
                match self {
                    $( Label::$variant => $text, )+
                }
            }

            #[must_use]
            pub const fn shape(self) -> ContextShape {
                match self {
                    $( Label::$variant => ContextShape::$shape, )+
                }
            }
        }
    };
}

labels! {
    RootCollectionEnvelope = "chur/v1/root/collection-envelope", CollectionEnvelope;
    RootCatalogDatabase = "chur/v1/root/catalog-database", Vault;
    RootCatalogRecords = "chur/v1/root/catalog-records", Vault;
    RootSearch = "chur/v1/root/search", Vault;
    RootIdentifiers = "chur/v1/root/identifiers", Vault;
    RootLocalFingerprint = "chur/v1/root/local-fingerprint", Vault;
    RootPrivateSettings = "chur/v1/root/private-settings", Vault;
    RootDeviceIdentityWrap = "chur/v1/root/device-identity-wrap", Vault;
    RootBackupManifest = "chur/v1/root/backup-manifest", Vault;
    RootDescriptorAuth = "chur/v1/root/descriptor-auth", Vault;
    RootSyncOperations = "chur/v1/root/sync-operations", Vault;
    RootSyncSelector = "chur/v1/root/sync-selector", Vault;

    CollectionObjectEnvelope = "chur/v1/collection/object-envelope", ObjectEnvelope;
    CollectionMetadata = "chur/v1/collection/metadata", CollectionMetadata;
    CollectionSyncOperations = "chur/v1/collection/sync-operations", CollectionMetadata;
    CollectionSyncSelector = "chur/v1/collection/sync-selector", CollectionMetadata;

    ObjectManifest = "chur/v1/object/manifest", ContainerStream;
    ObjectContent = "chur/v1/object/content", ContainerStream;
    ObjectMetadata = "chur/v1/object/metadata", ObjectMetadata;
    ObjectThumbnail = "chur/v1/object/thumbnail", DerivedAsset;
    ObjectPreview = "chur/v1/object/preview", DerivedAsset;
    ObjectPosterFrame = "chur/v1/object/poster-frame", DerivedAsset;
    ObjectWaveform = "chur/v1/object/waveform", DerivedAsset;
    ObjectOcr = "chur/v1/object/ocr", DerivedAsset;
    ObjectFace = "chur/v1/object/face", DerivedAsset;
    ObjectEmbedding = "chur/v1/object/embedding", DerivedAsset;
    ObjectFinalCommit = "chur/v1/object/final-commit", ContainerStream;

    RecoveryRootEnvelope = "chur/v1/recovery/root-envelope", Slot;
    SlotAppleDeviceKek = "chur/v1/slot/apple-device-kek", Slot;

    PeerSession = "chur/v1/peer/session", PeerSession;
    PeerTranscriptBinding = "chur/v1/peer/transcript-binding", PeerTranscript;
}

#[derive(Clone)]
pub struct Context {
    shape: ContextShape,
    elements: Vec<u8>,
}

impl Context {
    #[must_use]
    pub fn vault(vault_id: &Id) -> Self {
        Self {
            shape: ContextShape::Vault,
            elements: vault_id.as_bytes().to_vec(),
        }
    }

    #[must_use]
    pub fn collection_envelope(vault_id: &Id, collection_id: &Id, collection_epoch: u64) -> Self {
        let mut elements = Vec::with_capacity(40);
        elements.extend_from_slice(vault_id.as_bytes());
        elements.extend_from_slice(collection_id.as_bytes());
        elements.extend_from_slice(&collection_epoch.to_be_bytes());
        Self {
            shape: ContextShape::CollectionEnvelope,
            elements,
        }
    }

    #[must_use]
    pub fn object_envelope(collection_id: &Id, collection_epoch: u64, object_id: &Id) -> Self {
        let mut elements = Vec::with_capacity(40);
        elements.extend_from_slice(collection_id.as_bytes());
        elements.extend_from_slice(&collection_epoch.to_be_bytes());
        elements.extend_from_slice(object_id.as_bytes());
        Self {
            shape: ContextShape::ObjectEnvelope,
            elements,
        }
    }

    #[must_use]
    pub fn collection_metadata(collection_id: &Id, collection_epoch: u64) -> Self {
        let mut elements = Vec::with_capacity(24);
        elements.extend_from_slice(collection_id.as_bytes());
        elements.extend_from_slice(&collection_epoch.to_be_bytes());
        Self {
            shape: ContextShape::CollectionMetadata,
            elements,
        }
    }

    #[must_use]
    pub fn container_stream(
        object_id: &Id,
        stream_id: &Id,
        stream_kind: u8,
        stream_revision: u32,
    ) -> Self {
        let mut elements = Vec::with_capacity(37);
        elements.extend_from_slice(object_id.as_bytes());
        elements.extend_from_slice(stream_id.as_bytes());
        elements.push(stream_kind);
        elements.extend_from_slice(&stream_revision.to_be_bytes());
        Self {
            shape: ContextShape::ContainerStream,
            elements,
        }
    }

    #[must_use]
    pub fn derived_asset(
        object_id: &Id,
        stream_kind: u8,
        source_content_revision: u32,
        stream_revision: u32,
    ) -> Self {
        let mut elements = Vec::with_capacity(25);
        elements.extend_from_slice(object_id.as_bytes());
        elements.push(stream_kind);
        elements.extend_from_slice(&source_content_revision.to_be_bytes());
        elements.extend_from_slice(&stream_revision.to_be_bytes());
        Self {
            shape: ContextShape::DerivedAsset,
            elements,
        }
    }

    #[must_use]
    pub fn object_metadata(object_id: &Id, metadata_revision: u32) -> Self {
        let mut elements = Vec::with_capacity(20);
        elements.extend_from_slice(object_id.as_bytes());
        elements.extend_from_slice(&metadata_revision.to_be_bytes());
        Self {
            shape: ContextShape::ObjectMetadata,
            elements,
        }
    }

    #[must_use]
    pub fn slot(vault_id: &Id, slot_id: &Id, slot_generation: u64) -> Self {
        let mut elements = Vec::with_capacity(40);
        elements.extend_from_slice(vault_id.as_bytes());
        elements.extend_from_slice(slot_id.as_bytes());
        elements.extend_from_slice(&slot_generation.to_be_bytes());
        Self {
            shape: ContextShape::Slot,
            elements,
        }
    }

    #[must_use]
    pub fn peer_session(transcript_hash: &[u8; 32], direction: u8) -> Self {
        let mut elements = Vec::with_capacity(33);
        elements.extend_from_slice(transcript_hash);
        elements.push(direction);
        Self {
            shape: ContextShape::PeerSession,
            elements,
        }
    }

    #[must_use]
    pub fn peer_transcript(transcript_hash: &[u8; 32]) -> Self {
        Self {
            shape: ContextShape::PeerTranscript,
            elements: transcript_hash.to_vec(),
        }
    }

    #[must_use]
    pub const fn shape(&self) -> ContextShape {
        self.shape
    }

    #[must_use]
    pub fn elements(&self) -> &[u8] {
        &self.elements
    }
}

pub fn info(label: Label, context: &Context) -> Result<Vec<u8>> {
    if label.shape() != context.shape() {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "context element list does not match the registered label",
        ));
    }
    Ok(Tuple::new(tag::KDF_INFO)
        .string(label.as_str())?
        .fixed(context.elements())
        .finish())
}

pub fn derive(input_key: &[u8], label: Label, context: &Context) -> Result<Key> {
    let info = info(label, context)?;
    let hkdf = Hkdf::<Sha256>::new(Some(&EXTRACT_SALT), input_key);
    let mut derived = Key::zeroed();
    hkdf.expand(&info, derived.expose_mut()).map_err(|_| {
        Error::new(
            ChurStatus::InternalFailure,
            "HKDF-Expand rejected the v1 output length",
        )
    })?;
    Ok(derived)
}

pub fn derive_from(parent: &Key, label: Label, context: &Context) -> Result<Key> {
    derive(parent.expose(), label, context)
}

const _: () = assert!(KEY_LEN == 32);

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    #[test]
    fn hkdf_and_sha_state_keep_drop_wipes_enabled() {
        fn requires_drop_wipe<T: zeroize::ZeroizeOnDrop>() {}
        requires_drop_wipe::<Sha256>();
        requires_drop_wipe::<hkdf::Hkdf<Sha256>>();
        requires_drop_wipe::<hkdf::HkdfExtract<Sha256>>();
        requires_drop_wipe::<hkdf::SimpleHkdf<Sha256>>();
        requires_drop_wipe::<hkdf::SimpleHkdfExtract<Sha256>>();
        requires_drop_wipe::<hkdf::hmac::HmacReset<Sha256>>();
        requires_drop_wipe::<hkdf::hmac::SimpleHmacReset<Sha256>>();
    }

    fn id(byte: u8) -> Id {
        Id::new([byte; 16]).unwrap()
    }

    #[test]
    fn the_registry_holds_thirty_one_labels() {
        assert_eq!(Label::ALL.len(), 31);
        assert!(Label::ALL.contains(&Label::RootSyncOperations));
        assert!(Label::ALL.contains(&Label::RootSyncSelector));
        assert!(Label::ALL.contains(&Label::CollectionSyncOperations));
        assert!(Label::ALL.contains(&Label::CollectionSyncSelector));
    }

    #[test]
    fn every_label_string_is_unique_and_follows_the_naming_rules() {
        let mut seen = std::collections::BTreeSet::new();
        for label in Label::ALL {
            let text = label.as_str();
            assert!(seen.insert(text), "duplicate label {text}");
            let segments: Vec<&str> = text.split('/').collect();
            assert_eq!(segments.len(), 4, "{text} is not four segments");
            assert_eq!(segments[0], "chur");
            assert_eq!(segments[1], "v1");
            assert!(
                matches!(
                    segments[2],
                    "root" | "collection" | "object" | "recovery" | "slot" | "peer"
                ),
                "{text} names an unregistered tier"
            );
            assert!(
                text.chars()
                    .all(|c| c.is_ascii_lowercase() || c == '/' || c == '-' || c == '1'),
                "{text} is not lowercase ASCII"
            );
        }
    }

    #[test]
    fn a_context_of_the_wrong_shape_is_refused() {
        let outcome = derive(
            &[1u8; 32],
            Label::RootCatalogDatabase,
            &Context::collection_metadata(&id(2), 1),
        );
        let Err(error) = outcome else {
            panic!("a mismatched context shape was accepted")
        };
        assert_eq!(error.status(), ChurStatus::InvalidInput);
    }

    #[test]
    fn the_info_tuple_is_the_tag_the_prefixed_label_and_the_elements() {
        let context = Context::vault(&id(0x11));
        let encoded = info(Label::RootSearch, &context).unwrap();
        let label = Label::RootSearch.as_str().as_bytes();
        let mut expected = tag::KDF_INFO.to_vec();
        expected.extend_from_slice(&u32::try_from(label.len()).unwrap().to_be_bytes());
        expected.extend_from_slice(label);
        expected.extend_from_slice(&[0x11; 16]);
        assert_eq!(encoded, expected);
    }

    #[test]
    fn every_label_derives_a_distinct_key_from_one_input() {
        let input = [9u8; 32];
        let mut keys = std::collections::BTreeSet::new();
        for label in Label::ALL {
            let context = match label.shape() {
                ContextShape::Vault => Context::vault(&id(1)),
                ContextShape::CollectionEnvelope => Context::collection_envelope(&id(1), &id(2), 1),
                ContextShape::ObjectEnvelope => Context::object_envelope(&id(2), 1, &id(3)),
                ContextShape::CollectionMetadata => Context::collection_metadata(&id(2), 1),
                ContextShape::ContainerStream => Context::container_stream(&id(3), &id(4), 1, 1),
                ContextShape::DerivedAsset => Context::derived_asset(&id(3), 2, 1, 1),
                ContextShape::ObjectMetadata => Context::object_metadata(&id(3), 1),
                ContextShape::Slot => Context::slot(&id(1), &id(5), 1),
                ContextShape::PeerSession => Context::peer_session(&[6; 32], 1),
                ContextShape::PeerTranscript => Context::peer_transcript(&[6; 32]),
            };
            let key = derive(&input, *label, &context).unwrap();
            assert!(keys.insert(*key.expose()), "{} collides", label.as_str());
        }
        assert_eq!(keys.len(), 31);
    }

    #[test]
    fn one_label_with_two_contexts_derives_two_keys() {
        let input = [5u8; 32];
        let first = derive(&input, Label::RootCatalogDatabase, &Context::vault(&id(1))).unwrap();
        let second = derive(&input, Label::RootCatalogDatabase, &Context::vault(&id(2))).unwrap();
        assert_ne!(first.expose(), second.expose());
    }

    #[test]
    fn the_derivation_is_deterministic() {
        let context = Context::container_stream(&id(7), &id(8), 0x01, 1);
        let first = derive(&[2u8; 32], Label::ObjectContent, &context).unwrap();
        let second = derive(&[2u8; 32], Label::ObjectContent, &context).unwrap();
        assert_eq!(first.expose(), second.expose());
    }

    #[test]
    fn context_lengths_match_the_registered_element_lists() {
        assert_eq!(Context::vault(&id(1)).elements().len(), 16);
        assert_eq!(
            Context::collection_envelope(&id(1), &id(2), 1)
                .elements()
                .len(),
            40
        );
        assert_eq!(
            Context::object_envelope(&id(1), 1, &id(2)).elements().len(),
            40
        );
        assert_eq!(Context::collection_metadata(&id(1), 1).elements().len(), 24);
        assert_eq!(
            Context::container_stream(&id(1), &id(2), 1, 1)
                .elements()
                .len(),
            37
        );
        assert_eq!(Context::derived_asset(&id(1), 1, 1, 1).elements().len(), 25);
        assert_eq!(Context::object_metadata(&id(1), 1).elements().len(), 20);
        assert_eq!(Context::slot(&id(1), &id(2), 1).elements().len(), 40);
    }
}
