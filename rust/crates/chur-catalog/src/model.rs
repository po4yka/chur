use chur_core::{Id, Result, bail, limits::catalog as limits, limits::media};
use chur_format::constants::{IntegritySummary, MediaClass, ObjectState, StreamKind};

pub const COLLECTION_POLICY_VAULT_DEFAULT: u8 = 0x01;

pub const COLLECTION_POLICY_SHARED: u8 = 0x02;

pub const COLLECTION_STATUS_ACTIVE: u8 = 0x01;

pub const COLLECTION_STATUS_RETIRED: u8 = 0x02;

pub const ENVELOPE_STATUS_ACTIVE: u8 = 0x01;

pub const ENVELOPE_STATUS_SUPERSEDED: u8 = 0x02;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Collection {
    pub collection_id: Id,
    pub current_epoch: u64,
    pub policy_type: u8,
    pub created_revision: u64,
    pub status: u8,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Object {
    pub object_id: Id,
    pub object_generation: u64,
    pub collection_id: Id,
    pub primary_stream_id: Id,
    pub media_kind: MediaClass,
    pub capture_time_ms: u64,
    pub import_time_ms: u64,
    pub capture_time_substituted: bool,
    pub plaintext_size: u64,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
    pub favorite: bool,
    pub state: ObjectState,
    pub integrity_summary: IntegritySummary,
    pub thumbnail_ready: bool,
    pub active_metadata_revision: u32,
}

impl Object {
    pub fn check(&self) -> Result<()> {
        if self.state != ObjectState::Active
            && self.integrity_summary != IntegritySummary::Unverified
        {
            bail!(
                InvalidInput,
                "integrity_summary is meaningful only while state is ACTIVE"
            );
        }
        match self.media_kind {
            MediaClass::Image => {
                self.check_pixels()?;
                if self.duration_ms != 0 {
                    bail!(InvalidInput, "a still image carries no duration");
                }
            }
            MediaClass::Video => {
                if self.width > media::VIDEO_WIDTH_MAX || self.height > media::VIDEO_HEIGHT_MAX {
                    bail!(
                        ResourceLimitExceeded,
                        "the video exceeds the §12 track bound"
                    );
                }
                self.check_duration()?;
            }
            MediaClass::Audio => {
                if self.width != 0 || self.height != 0 {
                    bail!(InvalidInput, "an audio object carries no dimensions");
                }
                self.check_duration()?;
            }
            _ => {
                if self.width != 0 || self.height != 0 || self.duration_ms != 0 {
                    bail!(
                        InvalidInput,
                        "an opaque object carries no dimensions and no duration"
                    );
                }
            }
        }
        Ok(())
    }

    fn check_pixels(&self) -> Result<()> {
        if self.width > media::IMAGE_EDGE_MAX || self.height > media::IMAGE_EDGE_MAX {
            bail!(
                ResourceLimitExceeded,
                "the image exceeds the §12 edge bound"
            );
        }
        if u64::from(self.width) * u64::from(self.height) > media::IMAGE_AREA_MAX {
            bail!(
                ResourceLimitExceeded,
                "the image exceeds the §12 area bound"
            );
        }
        Ok(())
    }

    fn check_duration(&self) -> Result<()> {
        if self.duration_ms > media::DURATION_MS_MAX {
            bail!(
                ResourceLimitExceeded,
                "the duration exceeds the §12 four-hour bound"
            );
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Stream {
    pub stream_id: Id,
    pub object_id: Id,
    pub stream_kind: StreamKind,
    pub stream_revision: u32,
    pub source_content_revision: u32,
    pub container_path_id: Id,
    pub container_version: u16,
    pub suite_id: u16,
    pub ciphertext_size: u64,
    pub plaintext_size: u64,
    pub chunk_size: u32,
    pub complete_verified_ms: Option<u64>,
    pub final_commitment: [u8; chur_core::limits::COMMITMENT_LEN],
}

impl Stream {
    pub fn check(&self) -> Result<()> {
        let original = self.stream_kind == StreamKind::Original;
        if original && self.source_content_revision != 0 {
            bail!(
                InvalidInput,
                "an original stream has no source content revision"
            );
        }
        if !original && self.source_content_revision == 0 {
            bail!(
                InvalidInput,
                "a derived stream names the content revision it was generated from"
            );
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MetadataRevision {
    pub object_id: Id,
    pub revision: u32,
    pub active: bool,
    pub record: Vec<u8>,
    pub original_filename: Option<String>,
    pub caption: Option<String>,
    pub content_type: String,
    pub capture_time_ms: Option<u64>,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
}

impl MetadataRevision {
    pub fn check(&self) -> Result<()> {
        if self.revision == 0 {
            bail!(InvalidInput, "a metadata revision is numbered from one");
        }
        if self.revision > limits::METADATA_REVISIONS_MAX {
            bail!(
                ResourceLimitExceeded,
                "the metadata revision exceeds the §21 bound"
            );
        }
        if self.record.len() > media::METADATA_REVISION_MAX {
            bail!(
                ResourceLimitExceeded,
                "the metadata record exceeds the §12 bound"
            );
        }
        if self.content_type.len() > media::CONTENT_TYPE_MAX {
            bail!(
                ResourceLimitExceeded,
                "the content type exceeds the §6.1 bound"
            );
        }
        if !is_media_type(&self.content_type) {
            bail!(
                InvalidInput,
                "the content type is not a lowercase IANA type"
            );
        }
        for text in [&self.original_filename, &self.caption]
            .into_iter()
            .flatten()
        {
            if text.len() > media::METADATA_FIELD_VALUE_MAX {
                bail!(
                    ResourceLimitExceeded,
                    "a metadata field exceeds the §12 value bound"
                );
            }
        }
        Ok(())
    }
}

#[must_use]
pub fn is_media_type(value: &str) -> bool {
    let Some((kind, subtype)) = value.split_once('/') else {
        return false;
    };
    if kind.is_empty() || subtype.is_empty() {
        return false;
    }
    let token = |part: &str| {
        part.bytes().all(|byte| {
            byte.is_ascii_lowercase() || byte.is_ascii_digit() || b"!#$&^_.+-".contains(&byte)
        })
    };
    token(kind) && token(subtype)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DerivedAsset {
    pub object_id: Id,
    pub kind: StreamKind,
    pub source_content_revision: u32,
    pub asset_revision: u32,
    pub generator_profile: u32,
    pub stream_id: Id,
}

impl DerivedAsset {
    pub fn check(&self) -> Result<()> {
        if self.kind == StreamKind::Original {
            bail!(InvalidInput, "an original is a stream, not a derived asset");
        }
        if self.source_content_revision == 0 {
            bail!(
                InvalidInput,
                "a derived asset names the content revision it was generated from"
            );
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Album {
    pub album_id: Id,
    pub name: String,
    pub created_ms: u64,
    pub revision: u64,
}

impl Album {
    pub fn check(&self) -> Result<()> {
        check_label(&self.name, limits::ALBUM_NAME_MAX)
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Tag {
    pub tag_id: Id,
    pub name: String,
    pub created_ms: u64,
}

impl Tag {
    pub fn check(&self) -> Result<()> {
        check_label(&self.name, limits::TAG_NAME_MAX)
    }
}

fn check_label(value: &str, maximum: usize) -> Result<()> {
    if value.is_empty() {
        bail!(InvalidInput, "the label is empty");
    }
    if value.len() > maximum {
        bail!(ResourceLimitExceeded, "the label exceeds its catalog bound");
    }
    if value.chars().any(char::is_control) {
        bail!(InvalidInput, "the label carries a control character");
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;
    use chur_core::ChurStatus;
    use chur_crypto::random;

    fn object(kind: MediaClass) -> Object {
        Object {
            object_id: random::id().expect("id"),
            object_generation: 1,
            collection_id: random::id().expect("id"),
            primary_stream_id: random::id().expect("id"),
            media_kind: kind,
            capture_time_ms: 1_700_000_000_000,
            import_time_ms: 1_700_000_000_001,
            capture_time_substituted: false,
            plaintext_size: 4_096,
            width: 0,
            height: 0,
            duration_ms: 0,
            favorite: false,
            state: ObjectState::Active,
            integrity_summary: IntegritySummary::Unverified,
            thumbnail_ready: false,
            active_metadata_revision: 1,
        }
    }

    fn rejection(outcome: Result<()>) -> ChurStatus {
        let Err(error) = outcome else {
            panic!("a value the specification forbids was accepted");
        };
        error.status()
    }

    #[test]
    fn an_image_is_bounded_by_edge_and_area() {
        let mut row = object(MediaClass::Image);
        row.width = 4_000;
        row.height = 3_000;
        row.check().expect("an ordinary photograph");
        row.width = 16_385;
        assert_eq!(rejection(row.check()), ChurStatus::ResourceLimitExceeded);
        row.width = 16_384;
        row.height = 16_384;
        assert_eq!(rejection(row.check()), ChurStatus::ResourceLimitExceeded);
    }

    #[test]
    fn a_still_image_carries_no_duration() {
        let mut row = object(MediaClass::Image);
        row.duration_ms = 1;
        assert_eq!(rejection(row.check()), ChurStatus::InvalidInput);
    }

    #[test]
    fn a_video_is_bounded_by_track_size_and_duration() {
        let mut row = object(MediaClass::Video);
        row.width = 3_840;
        row.height = 2_160;
        row.duration_ms = 60_000;
        row.check().expect("an ordinary clip");
        row.width = 7_681;
        assert_eq!(rejection(row.check()), ChurStatus::ResourceLimitExceeded);
        row.width = 3_840;
        row.duration_ms = 14_400_001;
        assert_eq!(rejection(row.check()), ChurStatus::ResourceLimitExceeded);
    }

    #[test]
    fn an_integrity_summary_is_meaningful_only_while_active() {
        let mut row = object(MediaClass::Opaque);
        row.state = ObjectState::Deleting;
        row.integrity_summary = IntegritySummary::CompleteVerified;
        assert_eq!(rejection(row.check()), ChurStatus::InvalidInput);
        row.integrity_summary = IntegritySummary::Unverified;
        row.check().expect("a deleting row carries no verdict");
    }

    #[test]
    fn only_an_original_has_no_source_content_revision() {
        let base = Stream {
            stream_id: random::id().expect("id"),
            object_id: random::id().expect("id"),
            stream_kind: StreamKind::Original,
            stream_revision: 1,
            source_content_revision: 0,
            container_path_id: random::id().expect("id"),
            container_version: 1,
            suite_id: 1,
            ciphertext_size: 4_200,
            plaintext_size: 4_096,
            chunk_size: 262_144,
            complete_verified_ms: None,
            final_commitment: [0u8; 32],
        };
        base.check().expect("an original");
        let mut derived = base.clone();
        derived.stream_kind = StreamKind::ThumbnailSmall;
        assert_eq!(rejection(derived.check()), ChurStatus::InvalidInput);
        derived.source_content_revision = 1;
        derived.check().expect("a thumbnail of revision one");
        let mut original = base.clone();
        original.source_content_revision = 1;
        assert_eq!(rejection(original.check()), ChurStatus::InvalidInput);
    }

    #[test]
    fn a_media_type_is_a_lowercase_iana_type_and_nothing_else() {
        for good in ["image/jpeg", "video/mp4", "image/x-canon-cr2", "audio/aac"] {
            assert!(is_media_type(good), "{good} was refused");
        }
        for bad in [
            "Image/JPEG",
            "image",
            "image/",
            "/jpeg",
            "image/jpeg; charset=utf-8",
            "../../etc/passwd",
            "image/jpeg\n",
        ] {
            assert!(!is_media_type(bad), "{bad} was accepted");
        }
    }

    #[test]
    fn a_metadata_revision_is_bounded() {
        let base = MetadataRevision {
            object_id: random::id().expect("id"),
            revision: 1,
            active: true,
            record: vec![0u8; 128],
            original_filename: Some(String::from("holiday.jpg")),
            caption: None,
            content_type: String::from("image/jpeg"),
            capture_time_ms: Some(1_700_000_000_000),
            width: 4_000,
            height: 3_000,
            duration_ms: 0,
        };
        base.check().expect("an ordinary revision");
        let mut zero = base.clone();
        zero.revision = 0;
        assert_eq!(rejection(zero.check()), ChurStatus::InvalidInput);
        let mut large = base.clone();
        large.record = vec![0u8; 65_537];
        assert_eq!(rejection(large.check()), ChurStatus::ResourceLimitExceeded);
        let mut typed = base.clone();
        typed.content_type = String::from("image/jpeg; charset=utf-8");
        assert_eq!(rejection(typed.check()), ChurStatus::InvalidInput);
        let mut named = base;
        named.original_filename = Some("a".repeat(8_193));
        assert_eq!(rejection(named.check()), ChurStatus::ResourceLimitExceeded);
    }

    #[test]
    fn a_label_is_bounded_and_carries_no_control_character() {
        let album = |name: &str| Album {
            album_id: random::id().expect("id"),
            name: String::from(name),
            created_ms: 0,
            revision: 1,
        };
        album("Holiday").check().expect("an ordinary album");
        assert_eq!(rejection(album("").check()), ChurStatus::InvalidInput);
        assert_eq!(
            rejection(album("a\u{0}b").check()),
            ChurStatus::InvalidInput
        );
        assert_eq!(
            rejection(album(&"a".repeat(limits::ALBUM_NAME_MAX + 1)).check()),
            ChurStatus::ResourceLimitExceeded
        );
        album(&"a".repeat(limits::ALBUM_NAME_MAX))
            .check()
            .expect("a name the sync protocol accepts");
    }

    #[test]
    fn a_derived_asset_is_never_the_original() {
        let asset = DerivedAsset {
            object_id: random::id().expect("id"),
            kind: StreamKind::Original,
            source_content_revision: 1,
            asset_revision: 1,
            generator_profile: 1,
            stream_id: random::id().expect("id"),
        };
        assert_eq!(rejection(asset.check()), ChurStatus::InvalidInput);
        let mut thumbnail = asset;
        thumbnail.kind = StreamKind::ThumbnailSmall;
        thumbnail.check().expect("a thumbnail");
    }
}
