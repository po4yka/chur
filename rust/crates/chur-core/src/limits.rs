pub const ID_LEN: usize = 16;

pub const KEY_LEN: usize = 32;

pub const COMMITMENT_LEN: usize = 32;

pub const NONCE_LEN: usize = 24;

pub const GCM_NONCE_LEN: usize = 12;

pub const TAG_LEN: usize = 16;

pub const WRAPPED_KEY_LEN: usize = KEY_LEN + TAG_LEN;

pub const MAGIC_LEN: usize = 8;

pub mod container {
    pub const PREAMBLE_LEN: usize = 28;
    pub const MANIFEST_RECORD_MIN: u32 = 40;
    pub const MANIFEST_RECORD_MAX: u32 = 65_536;
    pub const CANONICAL_MANIFEST_ORIGINAL_LEN: usize = 85;
    pub const CANONICAL_MANIFEST_DERIVED_LEN: usize = 89;
    pub const CHUNK_HEADER_LEN: usize = 20;
    pub const COMMIT_HEADER_LEN: usize = 32;
    pub const CANONICAL_FINAL_COMMIT_LEN: usize = 128;
    pub const COMMIT_CIPHERTEXT_MIN: u32 = 16;
    pub const COMMIT_CIPHERTEXT_MAX: u32 = 4_096;
    pub const CHUNK_SIZE_MIN: u32 = 65_536;
    pub const CHUNK_SIZE_MAX: u32 = 8_388_608;
    pub const CHUNK_SIZE_MULTIPLE: u32 = 4_096;
    pub const CHUNK_COUNT_MAX: u64 = 1_048_576;
    pub const TOTAL_PLAINTEXT_MAX: u64 = 1_099_511_627_776;
    pub const MAX_BUFFER: usize = 16_777_232;
}

pub mod envelope {
    pub const OBJECT_KEY_ENVELOPE_LEN: usize = 142;
    pub const COLLECTION_KEY_ENVELOPE_LEN: usize = 126;
    pub const MAX_PER_OBJECT: u32 = 64;
    pub const MAX_ACTIVE_PER_OBJECT: u32 = 4;
    pub const MAX_PER_COLLECTION_EPOCH: u32 = 8;
    pub const MAX_COLLECTIONS_PER_VAULT: u32 = 1_024;
}

pub mod descriptor {
    pub const HEAD_LEN: usize = 40;
    pub const LENGTH_MIN: u32 = 220;
    pub const LENGTH_MAX: u32 = 65_536;
    pub const CATALOG_DESCRIPTOR_LEN: usize = 60;
    pub const OBJECT_STORE_DESCRIPTOR_LEN: usize = 24;
    pub const SLOT_HEADER_LEN: usize = 34;
    pub const MIGRATION_DESCRIPTOR_LEN: usize = 32;
    pub const AUTH_TAG_LEN: usize = 32;
    pub const SLOT_COUNT_MIN: u32 = 1;
    pub const SLOT_COUNT_MAX: u32 = 16;
    pub const REGISTRY_MAX_ENTRIES: usize = 2;
}

pub mod slot {
    pub const BODY_MIN: u32 = 16;
    pub const BODY_MAX: u32 = 4_096;
    pub const BODY_TOTAL_MAX: u32 = 16_384;
    pub const SALT_MIN: u32 = 16;
    pub const SALT_MAX: u32 = 32;
    pub const SALT_DEFAULT: u32 = 16;
    pub const ALIAS_MIN: u32 = 16;
    pub const ALIAS_MAX: u32 = 64;
    pub const MAX_PASSWORD_SLOT_IDENTITIES: usize = 1;
    pub const PASSWORD_CANDIDATES_PER_ATTEMPT: usize = 2;
}

pub mod password {
    pub const ENCODED_MIN: usize = 1;
    pub const NEW_MIN_CHARS: usize = 12;
    pub const ENCODED_MAX: usize = 1_024;
    pub const MEMORY_FLOOR_KIB: u32 = 65_536;
    pub const MEMORY_MAX_KIB: u32 = 524_288;
    pub const ITERATIONS_FLOOR: u32 = 3;
    pub const ITERATIONS_MAX: u32 = 10;
    pub const PARALLELISM_MIN: u32 = 1;
    pub const PARALLELISM_MAX: u32 = 4;
    pub const OUTPUT_LEN: usize = 32;
}

pub mod catalog {
    pub const OBJECTS_MAX: u64 = 1_000_000;
    pub const STREAMS_PER_OBJECT_MAX: u32 = 16;
    pub const DERIVED_STREAMS_PER_OBJECT_MAX: u32 = STREAMS_PER_OBJECT_MAX - 1;
    pub const COLLECTIONS_MAX: u64 = 1_024;
    pub const OBJECT_ENVELOPES_MAX: u32 = 64;
    pub const OBJECT_ENVELOPES_ACTIVE_MAX: u32 = 4;
    pub const COLLECTION_ENVELOPES_MAX: u32 = 8;
    pub const COLLECTION_ENVELOPES_ACTIVE_MAX: u32 = 1;
    pub const ALBUMS_MAX: u64 = 10_000;
    pub const ALBUM_MEMBERSHIPS_MAX: u64 = 100_000;
    pub const TAGS_MAX: u64 = 10_000;
    pub const TAGS_PER_OBJECT_MAX: u32 = 128;
    pub const METADATA_REVISIONS_MAX: u32 = 1_024;
    pub const IMPORT_TRANSACTIONS_MAX: u32 = 128;

    pub const QUERY_LIMIT_MIN: u32 = 1;
    pub const QUERY_LIMIT_MAX: u32 = 500;
    pub const QUERY_LIMIT_DEFAULT: u32 = 200;
    pub const PROJECTION_LEN: usize = 16 + 16 + 2 + 8 + 8 + 1 + 8 + 4 + 4 + 8 + 1 + 1 + 1 + 1;
    pub const CURSOR_LEN: usize = 8 + super::ID_LEN + 1 + 1 + super::ID_LEN;

    pub const ALBUM_NAME_MAX: usize = 4_096;
    pub const TAG_NAME_MAX: usize = 4_096;
    pub const SEARCH_TERMS_MAX: usize = 512;
}

pub mod backup {
    pub const RECORD_COUNT_MIN: u64 = 2;
    pub const RECORD_COUNT_MAX: u64 = 1_048_576;
    pub const RECORD_COUNT_MAX_V2: u64 = RECORD_COUNT_MAX + CATALOG_EXPORT_RECORDS_MAX;
    pub const CATALOG_EXPORT_RECORDS_MAX: u64 = 65_536;
    pub const CATALOG_EXPORT_CHUNK_LEN: usize = 1_048_576;
    pub const CATALOG_EXPORT_PAYLOAD_MAX: u64 =
        (super::NONCE_LEN + CATALOG_EXPORT_CHUNK_LEN + super::TAG_LEN) as u64;
    pub const CATALOG_EXPORT_TABLES_MAX: u32 = 256;
    pub const CATALOG_EXPORT_COLUMNS_MAX: u16 = 64;
    pub const CATALOG_EXPORT_NAME_MAX: u32 = 64;
    pub const CATALOG_EXPORT_VALUE_MAX: u32 = 16_777_216;
    pub const CATALOG_EXPORT_ROW_MAX: u64 = 33_554_432;
    pub const STREAM_ENTRIES_MAX: usize = 1_048_576;
    pub const SLOT_ENTRIES_MAX: usize = 16;
    pub const MANIFEST_PAYLOAD_MAX: usize = 16_777_216;
    pub const RESTORE_HEADROOM: u64 = 67_108_864;
}

pub mod sync {
    pub const ACTIVE_DEVICES_MAX: usize = OBSERVED_HEADS_MAX + 1;
    pub const OBSERVED_HEADS_MAX: usize = 31;
    pub const OBSERVED_HEAD_LEN: usize = super::ID_LEN + 8;
    pub const COLLECTION_OBSERVED_HEADS_MAX: usize = 287;
    pub const COLLECTION_OBSERVED_HEAD_LEN: usize = (super::ID_LEN * 2) + 8;
    pub const COLLECTION_RECIPIENT_DEVICES_MAX: usize = 256;
    pub const CHECKPOINT_HEADS_MAX: usize = OBSERVED_HEADS_MAX + 1;
    pub const CHECKPOINT_HEAD_LEN: usize = super::ID_LEN + 8 + super::COMMITMENT_LEN;
    pub const ENCRYPTED_PAYLOAD_MIN: usize = super::NONCE_LEN + super::TAG_LEN;
    pub const PAYLOAD_PLAINTEXT_MAX: usize = 1_048_576;
    pub const ENCRYPTED_PAYLOAD_MAX: usize =
        super::NONCE_LEN + PAYLOAD_PLAINTEXT_MAX + super::TAG_LEN;
    pub const RESPONSE_OPERATIONS_MAX: usize = 256;
    pub const RESPONSE_BYTES_MAX: usize = 16_777_216;
    pub const STAGED_RECORDS_MAX: usize = 4_096;
    pub const STAGED_BYTES_MAX: u64 = 67_108_864;
    pub const STAGED_RETENTION_MS: u64 = 7 * 24 * 60 * 60 * 1_000;
}

pub mod media {
    pub const IMAGE_EDGE_MAX: u32 = 16_384;
    pub const IMAGE_AREA_MAX: u64 = 67_108_864;
    pub const VIDEO_WIDTH_MAX: u32 = 7_680;
    pub const VIDEO_HEIGHT_MAX: u32 = 4_320;
    pub const VIDEO_TRACKS_MAX: u32 = 8;
    pub const DURATION_MS_MAX: u64 = 14_400_000;
    pub const METADATA_FIELDS_MAX: u32 = 128;
    pub const METADATA_FIELD_VALUE_MAX: usize = 8_192;
    pub const METADATA_REVISION_MAX: usize = 65_536;
    pub const THUMBNAIL_SMALL_EDGE: u32 = 320;
    pub const GRID_PREVIEW_EDGE: u32 = 640;
    pub const SCREEN_PREVIEW_EDGE: u32 = 2_048;
    pub const VIDEO_POSTER_EDGE: u32 = 2_048;
    pub const WAVEFORM_BUCKETS_MAX: usize = 4_096;
    pub const WAVEFORM_BYTES_MAX: usize = 8 + WAVEFORM_BUCKETS_MAX;
    pub const IMPORT_BUFFER_MAX: u64 = 268_435_456;
    pub const DERIVATIVE_TIMEOUT_MS: u64 = 30_000;
    pub const CONTENT_TYPE_MAX: usize = 63;
}

pub mod scratch {
    pub const ENTRY_MAX: u64 = 4 * 1_073_741_824;
    pub const ENTRIES_MAX: u32 = 4;
    pub const DIRECTORY_MAX: u64 = 8 * 1_073_741_824;
    pub const HOLD_MS_MAX: u64 = 1_800_000;
}

const _: () = assert!(262_144 >= container::CHUNK_SIZE_MIN);
const _: () = assert!(262_144 <= container::CHUNK_SIZE_MAX);
const _: () = assert!(262_144 % container::CHUNK_SIZE_MULTIPLE == 0);
const _: () = assert!(1_048_576 >= container::CHUNK_SIZE_MIN);
const _: () = assert!(1_048_576 <= container::CHUNK_SIZE_MAX);
const _: () = assert!(1_048_576 % container::CHUNK_SIZE_MULTIPLE == 0);

const _: () =
    assert!(2 * container::CHUNK_SIZE_MAX as u64 + TAG_LEN as u64 == container::MAX_BUFFER as u64);

const _: () = assert!(container::CHUNK_COUNT_MAX * 1_048_576 == container::TOTAL_PLAINTEXT_MAX);

const SMALLEST_DESCRIPTOR_BODY: usize = 8
    + 1
    + descriptor::CATALOG_DESCRIPTOR_LEN
    + descriptor::OBJECT_STORE_DESCRIPTOR_LEN
    + 4
    + descriptor::SLOT_HEADER_LEN
    + slot::BODY_MIN as usize
    + 1;
const _: () = assert!(SMALLEST_DESCRIPTOR_BODY == 148);
const _: () = assert!(
    (descriptor::HEAD_LEN + SMALLEST_DESCRIPTOR_BODY + descriptor::AUTH_TAG_LEN) as u32
        == descriptor::LENGTH_MIN
);

const _: () = assert!(password::MEMORY_FLOOR_KIB <= password::MEMORY_MAX_KIB);
const _: () = assert!(password::ITERATIONS_FLOOR <= password::ITERATIONS_MAX);
const _: () = assert!(password::PARALLELISM_MIN <= password::PARALLELISM_MAX);
const _: () = assert!(password::OUTPUT_LEN == KEY_LEN);

const _: () = assert!(slot::SALT_DEFAULT >= slot::SALT_MIN);
const _: () = assert!(slot::SALT_DEFAULT <= slot::SALT_MAX);
const _: () = assert!(92 + slot::SALT_MAX <= slot::BODY_MAX);
const _: () = assert!(66 + slot::ALIAS_MAX <= slot::BODY_MAX);
const _: () = assert!(74 >= slot::BODY_MIN);
const _: () = assert!(90 >= slot::BODY_MIN);

const _: () = assert!(catalog::PROJECTION_LEN == 79);
const _: () = assert!(catalog::CURSOR_LEN == 42);
const _: () = assert!(catalog::QUERY_LIMIT_DEFAULT <= catalog::QUERY_LIMIT_MAX);
const _: () = assert!(catalog::QUERY_LIMIT_MIN <= catalog::QUERY_LIMIT_DEFAULT);
const _: () = assert!(catalog::QUERY_LIMIT_MAX as usize * catalog::PROJECTION_LEN == 39_500);

const _: () =
    assert!(catalog::DERIVED_STREAMS_PER_OBJECT_MAX + 1 == catalog::STREAMS_PER_OBJECT_MAX);
const _: () = assert!(catalog::OBJECT_ENVELOPES_ACTIVE_MAX <= catalog::OBJECT_ENVELOPES_MAX);
const _: () =
    assert!(catalog::COLLECTION_ENVELOPES_ACTIVE_MAX <= catalog::COLLECTION_ENVELOPES_MAX);

const _: () = assert!(media::THUMBNAIL_SMALL_EDGE < media::GRID_PREVIEW_EDGE);
const _: () = assert!(media::GRID_PREVIEW_EDGE < media::SCREEN_PREVIEW_EDGE);
const _: () = assert!(media::SCREEN_PREVIEW_EDGE <= media::IMAGE_EDGE_MAX);
const _: () =
    assert!(media::IMAGE_EDGE_MAX as u64 * media::IMAGE_EDGE_MAX as u64 > media::IMAGE_AREA_MAX);
const _: () = assert!(media::METADATA_REVISION_MAX <= container::MANIFEST_RECORD_MAX as usize);

const _: () = assert!(scratch::ENTRY_MAX * scratch::ENTRIES_MAX as u64 >= scratch::DIRECTORY_MAX);
const _: () = assert!(scratch::ENTRY_MAX < container::TOTAL_PLAINTEXT_MAX);
