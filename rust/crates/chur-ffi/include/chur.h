#ifndef CHUR_H
#define CHUR_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef int32_t chur_status_t;

#define CHUR_OK 0

#define CHUR_AUTHENTICATION_FAILED 100
#define CHUR_PLATFORM_KEY_UNAVAILABLE 101
#define CHUR_PLATFORM_KEY_INVALIDATED 102
#define CHUR_RECOVERY_REQUIRED 103
#define CHUR_VAULT_LOCKED 104
#define CHUR_SESSION_EXPIRED 105
#define CHUR_PROTECTED_DATA_UNAVAILABLE 106
#define CHUR_KDF_MEMORY_UNAVAILABLE 107
#define CHUR_UNLOCK_DELAYED 108

#define CHUR_CANCELLED 200
#define CHUR_INVALID_INPUT 201
#define CHUR_RESOURCE_LIMIT_EXCEEDED 202
#define CHUR_PERMISSION_DENIED 203
#define CHUR_NOT_FOUND 204
#define CHUR_CONFLICT 205
#define CHUR_SYNC_CHAIN_FORK 206
#define CHUR_SYNC_HEAD_ROLLBACK 207

#define CHUR_UNSUPPORTED_VERSION 300
#define CHUR_UNSUPPORTED_SUITE 301
#define CHUR_NON_CANONICAL_ENCODING 302
#define CHUR_ABI_INCOMPATIBLE 303
#define CHUR_MIGRATION_REQUIRED 304
#define CHUR_MIGRATION_FAILED 305

#define CHUR_VAULT_INCOMPLETE 400
#define CHUR_VAULT_CORRUPT 401
#define CHUR_OBJECT_INCOMPLETE 402
#define CHUR_OBJECT_CORRUPT 403
#define CHUR_CATALOG_CORRUPT 404

#define CHUR_IO_FAILURE 500
#define CHUR_STORAGE_UNAVAILABLE 501
#define CHUR_SOURCE_NOT_SEEKABLE 502
#define CHUR_SOURCE_DOWNLOAD_REQUIRED 503

#define CHUR_NETWORK_FAILURE 600

#define CHUR_INTERNAL_FAILURE 900

#define CHUR_INTEGRITY_UNVERIFIED 0x01
#define CHUR_INTEGRITY_VERIFYING 0x02
#define CHUR_INTEGRITY_RANGE_VERIFIED 0x03
#define CHUR_INTEGRITY_COMPLETE_VERIFIED 0x04
#define CHUR_INTEGRITY_INCOMPLETE 0x05
#define CHUR_INTEGRITY_QUARANTINED 0x06
#define CHUR_INTEGRITY_UNSUPPORTED 0x07
#define CHUR_INTEGRITY_MIGRATION_REQUIRED 0x08

#define CHUR_CAP_DECOY_VAULT (UINT64_C(1) << 0)
#define CHUR_CAP_OBJECT_READER (UINT64_C(1) << 1)
#define CHUR_CAP_SEQUENTIAL_READER (UINT64_C(1) << 2)
#define CHUR_CAP_INTEGRITY_SCAN (UINT64_C(1) << 3)
#define CHUR_CAP_BACKUP_PACKAGE (UINT64_C(1) << 4)
#define CHUR_CAP_SYNC (UINT64_C(1) << 5)
#define CHUR_CAP_CONCURRENT_READS (UINT64_C(1) << 6)
#define CHUR_CAP_COLLECTION_SHARING (UINT64_C(1) << 7)
#define CHUR_CAP_SHARED_OBJECTS (UINT64_C(1) << 8)
#define CHUR_CAP_JPEG_XL (UINT64_C(1) << 9)

#define CHUR_FLAVOR_RELEASE (UINT32_C(1) << 0)
#define CHUR_FLAVOR_DEBUG_ASSERTIONS (UINT32_C(1) << 1)
#define CHUR_FLAVOR_TEST_HOOKS (UINT32_C(1) << 2)

#define CHUR_PANIC_ABI_VERSION (UINT32_C(0))
#define CHUR_PANIC_FORMAT_MIN (UINT16_C(0xffff))
#define CHUR_PANIC_FORMAT_MAX (UINT16_C(0))
#define CHUR_PANIC_CAPABILITIES (UINT64_C(0))
#define CHUR_PANIC_BUILD_FLAVOR (UINT32_C(0))

uint32_t chur_abi_version_major(void);
uint32_t chur_abi_version_minor(void);
uint64_t chur_capabilities(void);
uint16_t chur_object_format_min(void);
uint16_t chur_object_format_max(void);
uint16_t chur_key_slot_format_min(void);
uint16_t chur_key_slot_format_max(void);
uint32_t chur_build_flavor(void);

bool chur_status_is_known(int32_t value);

typedef uint64_t chur_handle_t;
typedef int32_t chur_status_t;

#define CHUR_NULL_HANDLE (UINT64_C(0))

#define CHUR_CURSOR_LEN 42
#define CHUR_PROJECTION_LEN 79
#define CHUR_PAGE_HEADER_LEN 63

#define CHUR_SCOPE_TIMELINE 1
#define CHUR_SCOPE_ALBUM 2
#define CHUR_SCOPE_FAVORITES 3
#define CHUR_SCOPE_TAG 4
#define CHUR_SCOPE_SEARCH 5
#define CHUR_SCOPE_QUARANTINE 6
#define CHUR_SCOPE_TRASH 7

#define CHUR_SORT_CAPTURE_DESC 1
#define CHUR_SORT_CAPTURE_ASC 2
#define CHUR_SORT_IMPORT_DESC 3
#define CHUR_SORT_ALBUM_MANUAL 4

#define CHUR_FACTOR_PASSWORD 1
#define CHUR_FACTOR_RECOVERY 2
#define CHUR_FACTOR_APPLE_KEYCHAIN 3
#define CHUR_FACTOR_ANDROID_KEYSTORE 4

#define CHUR_OPERATION_IMPORT 1
#define CHUR_OPERATION_EXPORT 2
#define CHUR_OPERATION_INTEGRITY_SCAN 3
#define CHUR_OPERATION_BACKUP 4
#define CHUR_OPERATION_RESTORE 5
#define CHUR_OPERATION_REENCRYPTION 6

#define CHUR_STAGE_STARTING 1
#define CHUR_STAGE_RUNNING 2
#define CHUR_STAGE_COMMITTING 3
#define CHUR_STAGE_TERMINAL 4

#define CHUR_LOCK_REASON_USER 1
#define CHUR_LOCK_REASON_TIMEOUT 2
#define CHUR_LOCK_REASON_BACKGROUND 3
#define CHUR_LOCK_REASON_PANIC 4

typedef struct ChurRuntimeConfigV1 {
  const uint8_t *root_path;
  uint32_t root_path_length;
} ChurRuntimeConfigV1;

typedef struct ChurUnlockRequestV1 {
  uint8_t factor;
  uint8_t reserved[3];
  const uint8_t *secret;
  uint32_t secret_length;
} ChurUnlockRequestV1;

typedef struct ChurQueryV1 {
  uint8_t scope;
  uint8_t sort;
  uint16_t kinds;
  uint32_t limit;
  uint8_t scope_id[16];
  uint8_t cursor_present;
  uint8_t cursor[CHUR_CURSOR_LEN];
  const uint8_t *terms;
  uint32_t terms_length;
} ChurQueryV1;

typedef struct ChurObjectRefV1 {
  uint8_t object_id[16];
} ChurObjectRefV1;

typedef struct ChurImportRequestV2 {
  const uint8_t *requested_object_id;
  uint8_t seekable;
  uint8_t known_length_present;
  uint8_t media_class;
  uint8_t reserved;
  uint32_t width;
  uint32_t height;
  uint64_t duration_ms;
  uint64_t known_length;
  uint64_t capture_time_ms;
  uint8_t capture_time_present;
  uint8_t reserved_two[7];
  const uint8_t *content_type;
  uint32_t content_type_length;
  const uint8_t *original_filename;
  uint32_t original_filename_length;
} ChurImportRequestV2;

typedef struct ChurScanRequestV1 {
  uint8_t single_object;
  uint8_t reserved[7];
  uint8_t object_id[16];
} ChurScanRequestV1;

typedef struct ChurProgressV1 {
  uint32_t kind;
  uint32_t stage;
  uint64_t processed;
  uint64_t total;
  uint8_t terminal;
  uint8_t reserved[3];
  int32_t status;
  uint8_t object_id[16];
} ChurProgressV1;

typedef struct ChurContentInfoV1 {
  uint64_t plaintext_size;
  uint8_t content_type[64];
  uint16_t media_kind;
  uint8_t byte_range_supported;
  uint8_t complete;
  uint8_t reserved[4];
} ChurContentInfoV1;

typedef struct ChurSyncReportV1 {
  uint64_t applied;
  uint64_t duplicates;
  uint64_t pending;
  uint64_t rejected;
  int32_t first_rejection;
  uint8_t reserved[4];
} ChurSyncReportV1;

chur_status_t chur_runtime_open(const ChurRuntimeConfigV1 *config,
                                chur_handle_t *out_runtime);
chur_status_t chur_runtime_close(chur_handle_t runtime);
chur_status_t chur_vault_unlock(chur_handle_t runtime,
                                const ChurUnlockRequestV1 *request,
                                chur_handle_t *out_session);
chur_status_t chur_vault_lock(chur_handle_t session, uint32_t reason);
chur_status_t chur_session_close(chur_handle_t session);

#define CHUR_SYNC_RECORD_OPERATION 1
#define CHUR_SYNC_RECORD_CHECKPOINT 2
#define CHUR_SYNC_RECORD_OPERATION_PAGE 3
chur_status_t chur_sync_stage(chur_handle_t runtime, const uint8_t vault_id[16],
                              uint8_t kind, uint64_t staged_at_ms,
                              const uint8_t *record, uint32_t record_length);
chur_status_t chur_sync_process(chur_handle_t session, uint64_t now_ms,
                                ChurSyncReportV1 *out_report);
chur_status_t chur_sync_heads(chur_handle_t session, uint8_t *destination,
                              size_t capacity, size_t *bytes_written);

chur_status_t chur_own_sync_collections(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);

chur_status_t chur_peer_call(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_own_sync_operations(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_own_sync_plan(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_own_sync_author(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);

chur_status_t chur_device_pairing_prepare(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_device_pairing_inspect(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_device_pairing_approve(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_device_pairing_start(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_device_pairing_finish(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_device_pairing_checkpoint(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_device_pairing_overview(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_device_pairing_revoke(chur_handle_t session, const uint8_t *input,
    uint32_t input_length, uint8_t *destination, size_t capacity, size_t *bytes_written);

chur_status_t chur_sync_fork_state(chur_handle_t session, uint64_t *out_detected,
                                   uint64_t *out_acknowledged);
chur_status_t chur_sync_fork_acknowledge(chur_handle_t session);

chur_status_t chur_sharing_identity(chur_handle_t session,
                                    uint8_t *destination, size_t capacity,
                                    size_t *bytes_written);

chur_status_t chur_sharing_overview(chur_handle_t session,
                                    uint8_t *destination, size_t capacity,
                                    size_t *bytes_written);

chur_status_t chur_sharing_inspect_enrollment(const uint8_t *enrollment,
                                               uint32_t enrollment_length,
                                               uint8_t *destination, size_t capacity,
                                               size_t *bytes_written);

chur_status_t chur_sharing_prepare(chur_handle_t session,
                                   const uint8_t collection_id[16],
                                   const uint8_t *recipient_enrollment,
                                   uint32_t recipient_enrollment_length,
                                   uint8_t permissions,
                                   uint8_t fingerprint_verified,
                                   uint8_t *destination, size_t capacity,
                                   size_t *bytes_written);

chur_status_t chur_sharing_prepare_device(chur_handle_t session,
                                          const uint8_t collection_id[16],
                                          const uint8_t *recipient_evidence,
                                          uint32_t recipient_evidence_length,
                                          const uint8_t recipient_device_id[16],
                                          uint8_t permissions,
                                          uint8_t fingerprint_verified,
                                          uint8_t *destination, size_t capacity,
                                          size_t *bytes_written);

chur_status_t chur_sharing_accept(chur_handle_t session,
                                  const uint8_t *bundle,
                                  uint32_t bundle_length);

chur_status_t chur_sharing_publication(chur_handle_t session,
                                       const uint8_t collection_id[16],
                                       const uint8_t after_object_id[16],
                                       uint8_t *destination, size_t capacity,
                                       size_t *bytes_written);

chur_status_t chur_sharing_author(chur_handle_t session,
                                 const uint8_t collection_id[16],
                                 const uint8_t object_id[16],
                                 const uint8_t store_id[16],
                                 uint64_t expected_length,
                                 const uint8_t expected_sha256[32],
                                 uint8_t *destination, size_t capacity,
                                 size_t *bytes_written);

chur_status_t chur_sharing_object_read(chur_handle_t session,
                                      const uint8_t object_id[16],
                                      uint64_t offset, uint32_t max_bytes,
                                      uint8_t *destination, size_t capacity,
                                      size_t *bytes_written,
                                      uint8_t range_sha256[32]);

chur_status_t chur_object_key_request(chur_handle_t session,
    const uint8_t *input, uint32_t input_length,
    uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_object_key_issue(chur_handle_t session,
    const uint8_t *input, uint32_t input_length,
    uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_object_key_accept(chur_handle_t session,
    const uint8_t *input, uint32_t input_length,
    uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_sharing_outbound(chur_handle_t session, uint64_t after_cursor,
    uint8_t *destination, size_t capacity, size_t *bytes_written);
chur_status_t chur_sharing_receive(chur_handle_t session,
                                   const uint8_t *bundle, uint32_t bundle_length,
                                   const uint8_t *operations, uint32_t operations_length,
                                   uint8_t *destination, size_t capacity,
                                   size_t *bytes_written);
chur_status_t chur_sharing_download_offset(chur_handle_t session,
                                           const uint8_t collection_id[16],
                                           const uint8_t object_id[16],
                                           uint64_t *out_offset);
chur_status_t chur_sharing_download_append(chur_handle_t session,
                                           const uint8_t collection_id[16],
                                           const uint8_t object_id[16],
                                           uint64_t offset,
                                           const uint8_t *bytes, uint32_t length);
chur_status_t chur_sharing_download_finish(chur_handle_t session,
                                           const uint8_t collection_id[16],
                                           const uint8_t object_id[16],
                                           uint64_t now_ms);

chur_status_t chur_sharing_revoke(chur_handle_t session,
                                  const uint8_t collection_id[16],
                                  const uint8_t recipient_vault_id[16],
                                  const uint8_t recipient_device_id[16],
                                  uint64_t accepted_at_ms,
                                  uint8_t *destination, size_t capacity,
                                  size_t *bytes_written);

chur_status_t chur_catalog_query(chur_handle_t session, const ChurQueryV1 *query,
                                 uint8_t *destination, size_t capacity,
                                 size_t *bytes_written);

chur_status_t chur_import_begin(chur_handle_t session, int32_t source_fd,
                                const ChurImportRequestV2 *request,
                                chur_handle_t *out_import);
chur_status_t chur_export_begin(chur_handle_t session,
                                const ChurObjectRefV1 *object,
                                int32_t destination_fd,
                                chur_handle_t *out_export);
chur_status_t chur_integrity_scan_begin(chur_handle_t session,
                                        const ChurScanRequestV1 *request,
                                        chur_handle_t *out_scan);
chur_status_t chur_operation_poll(chur_handle_t operation,
                                  ChurProgressV1 *out_progress);
chur_status_t chur_operation_cancel(chur_handle_t operation);
chur_status_t chur_operation_close(chur_handle_t operation);

chur_status_t chur_reencryption_begin(chur_handle_t session,
                                      chur_handle_t *out_operation);
chur_status_t chur_reencryption_counts(chur_handle_t session,
                                       uint64_t *out_pending,
                                       uint64_t *out_failed);

chur_status_t chur_object_reader_open(chur_handle_t session,
                                      const ChurObjectRefV1 *object,
                                      uint32_t stream_kind,
                                      chur_handle_t *out_reader);
chur_status_t chur_object_reader_size(chur_handle_t reader, uint64_t *out_size);
chur_status_t chur_playback_position_get(chur_handle_t session,
                                         const ChurObjectRefV1 *object,
                                         uint64_t *out_position_ms);
chur_status_t chur_playback_position_put(chur_handle_t session,
                                         const ChurObjectRefV1 *object,
                                         uint64_t position_ms, uint64_t duration_ms);
chur_status_t chur_object_reader_content_info(chur_handle_t reader,
                                              ChurContentInfoV1 *out_info);
chur_status_t chur_object_reader_read_at(chur_handle_t reader, uint64_t offset,
                                         uint8_t *destination, size_t capacity,
                                         size_t *bytes_written);
chur_status_t chur_object_reader_verify_complete(chur_handle_t reader,
                                                 uint32_t *out_state);
chur_status_t chur_object_reader_close(chur_handle_t reader);

typedef struct ChurCreateRequestV1 {
  const uint8_t *password;
  uint32_t password_length;
  uint32_t memory_kib;
  uint32_t iterations;
  uint32_t parallelism;
} ChurCreateRequestV1;

#define CHUR_SECRET_LEN 32

#define CHUR_RECOVERY_PHRASE_MAX 216

chur_status_t chur_vault_present(chur_handle_t runtime, uint8_t *out_present);
chur_status_t chur_vault_create_begin(chur_handle_t runtime,
                                      const ChurCreateRequestV1 *request,
                                      chur_handle_t *out_creation);
chur_status_t chur_vault_creation_add_recovery_slot(chur_handle_t creation,
                                                    uint8_t *destination,
                                                    size_t capacity,
                                                    size_t *bytes_written);
chur_status_t chur_vault_creation_activate(chur_handle_t creation,
                                           chur_handle_t *out_session);
chur_status_t chur_vault_creation_abandon(chur_handle_t creation);

chur_status_t chur_vault_add_recovery_slot(chur_handle_t session,
                                           uint8_t *destination, size_t capacity,
                                           size_t *bytes_written);

chur_status_t chur_vault_recovery_begin(chur_handle_t session,
                                        uint8_t *destination, size_t capacity,
                                        size_t *bytes_written);
chur_status_t chur_vault_recovery_commit(chur_handle_t session);
chur_status_t chur_vault_add_device_slot(chur_handle_t session,
                                         const uint8_t *item_id,
                                         uint8_t *out_secret);
chur_status_t chur_vault_remove_slot(chur_handle_t session,
                                     const uint8_t *slot_id);
chur_status_t chur_vault_change_password(chur_handle_t session,
                                         const ChurUnlockRequestV1 *request);
chur_status_t chur_vault_slots(chur_handle_t session, uint8_t *destination,
                               size_t capacity, size_t *bytes_written);

chur_status_t chur_vault_platform_slot_identifier(
    chur_handle_t session, const uint8_t *slot_id, uint8_t *destination,
    size_t capacity, size_t *bytes_written);

chur_status_t chur_vault_keystore_begin(chur_handle_t session,
                                        uint8_t *destination, size_t capacity,
                                        size_t *bytes_written);
chur_status_t chur_vault_keystore_commit(chur_handle_t session,
                                         const uint8_t *gcm_nonce,
                                         const uint8_t *wrapped_root_secret);
chur_status_t chur_vault_keystore_material(chur_handle_t runtime,
                                           uint8_t *destination, size_t capacity,
                                           size_t *bytes_written);

chur_status_t chur_object_set_favorite(chur_handle_t session,
                                       const ChurObjectRefV1 *object,
                                       uint8_t favorite);
chur_status_t chur_object_delete(chur_handle_t session,
                                 const ChurObjectRefV1 *object);
chur_status_t chur_trash_set(chur_handle_t session, const uint8_t *object_ids,
                             uint32_t object_count, uint8_t restore);
chur_status_t chur_trash_empty(chur_handle_t session);
chur_status_t chur_corrupt_empty(chur_handle_t session);
chur_status_t chur_trash_restore_all(chur_handle_t session);
chur_status_t chur_object_metadata(chur_handle_t session,
                                   const ChurObjectRefV1 *object,
                                   uint8_t *destination, size_t capacity,
                                   size_t *bytes_written);
chur_status_t chur_album_create(chur_handle_t session, const uint8_t *name,
                                uint32_t name_length, const uint8_t *requested_album_id,
                                uint8_t *out_album_id);
chur_status_t chur_album_rename(chur_handle_t session, const uint8_t *album_id,
                                const uint8_t *name, uint32_t name_length);
chur_status_t chur_album_delete(chur_handle_t session, const uint8_t *album_id);
chur_status_t chur_album_move(chur_handle_t session, const uint8_t *album_id,
                              const uint8_t *parent_id, const uint8_t *before_id);
chur_status_t chur_album_move_member(chur_handle_t session, const uint8_t *album_id,
                                     const uint8_t *object_id, const uint8_t *before_id);
chur_status_t chur_album_set_membership(chur_handle_t session,
                                        const uint8_t *album_id,
                                        const ChurObjectRefV1 *object,
                                        uint8_t member);
chur_status_t chur_album_remove_objects(chur_handle_t session,
                                       const uint8_t *album_id,
                                       const uint8_t *object_ids, uint32_t object_count);
chur_status_t chur_album_place_objects(chur_handle_t session,
                                       const uint8_t *target_id,
                                       const uint8_t *name, uint32_t name_length,
                                       const uint8_t *parent_id,
                                       const uint8_t *source_id,
                                       const uint8_t *object_ids, uint32_t object_count,
                                       uint8_t move_members,
                                       uint8_t *out_album_id);
chur_status_t chur_album_list(chur_handle_t session, uint8_t *destination,
                              size_t capacity, size_t *bytes_written);
chur_status_t chur_tag_create(chur_handle_t session, const uint8_t *name,
                              uint32_t name_length, uint8_t *out_tag_id);
chur_status_t chur_tag_list(chur_handle_t session, uint8_t *destination,
                            size_t capacity, size_t *bytes_written);
chur_status_t chur_object_set_tag(chur_handle_t session, const uint8_t *tag_id,
                                  const ChurObjectRefV1 *object, uint8_t tagged);
chur_status_t chur_favorites_set(chur_handle_t session,
                                const uint8_t *object_ids, uint32_t object_count,
                                uint8_t favorite);
chur_status_t chur_tag_apply_selection(chur_handle_t session,
                                      const uint8_t *tag_id,
                                      const uint8_t *name, uint32_t name_length,
                                      const uint8_t *object_ids, uint32_t object_count,
                                      uint8_t tagged, uint8_t *out_tag_id);
chur_status_t chur_tag_rename(chur_handle_t session, const uint8_t *tag_id,
                              const uint8_t *name, uint32_t name_length);
chur_status_t chur_tag_delete(chur_handle_t session, const uint8_t *tag_id);

chur_status_t chur_derived_put(chur_handle_t session,
                               const ChurObjectRefV1 *object, uint32_t kind,
                               uint32_t width, uint32_t height,
                               const uint8_t *bytes, uint32_t length);
chur_status_t chur_derived_read(chur_handle_t session,
                                const ChurObjectRefV1 *object, uint32_t kind,
                                uint8_t *destination, size_t capacity,
                                size_t *bytes_written);

chur_status_t chur_backup_create(chur_handle_t session, int32_t destination_fd,
                                 chur_handle_t *out_operation);
chur_status_t chur_backup_restore(chur_handle_t runtime, int32_t source_fd,
                                  const uint8_t *password,
                                  uint32_t password_length,
                                  chur_handle_t *out_operation);

chur_status_t chur_private_notes_query(chur_handle_t session, const uint8_t *request, size_t request_len, uint8_t *destination, size_t capacity, size_t *written);
chur_status_t chur_private_note_get(chur_handle_t session, const uint8_t *request, size_t request_len, uint8_t *destination, size_t capacity, size_t *written);
chur_status_t chur_private_note_save(chur_handle_t session, const uint8_t *request, size_t request_len, uint8_t *destination, size_t capacity, size_t *written);
chur_status_t chur_private_note_change(chur_handle_t session, const uint8_t *request, size_t request_len, uint8_t *destination, size_t capacity, size_t *written);
chur_status_t chur_private_note_attachments(chur_handle_t session, const uint8_t *request, size_t request_len, uint8_t *destination, size_t capacity, size_t *written);
chur_status_t chur_private_note_export_begin(chur_handle_t session, const uint8_t *note_id, uint64_t expected_revision, int32_t destination_fd, chur_handle_t *out_operation);
chur_status_t chur_private_note_attachment_export_begin(chur_handle_t session, const uint8_t *note_id, const uint8_t *attachment_id, uint64_t expected_revision, int32_t destination_fd, chur_handle_t *out_operation);

chur_status_t chur_content_index_candidates(chur_handle_t session, const uint8_t *request, size_t request_len, uint8_t *destination, size_t capacity, size_t *written);
chur_status_t chur_content_index_put(chur_handle_t session, const uint8_t *request, size_t request_len, uint8_t *destination, size_t capacity, size_t *written);
chur_status_t chur_content_index_clear(chur_handle_t session, const uint8_t *request, size_t request_len, uint8_t *destination, size_t capacity, size_t *written);

chur_status_t chur_external_archive_begin(chur_handle_t runtime, const uint8_t *request, uint32_t length, const int32_t *source_fds, uint32_t source_count, int32_t destination_fd, chur_handle_t *out_operation);

chur_status_t chur_selective_export_begin(chur_handle_t session, const uint8_t *request, uint32_t length, int32_t descriptor, chur_handle_t *out_operation);
chur_status_t chur_selective_import_begin(chur_handle_t session, const uint8_t *request, uint32_t length, int32_t descriptor, chur_handle_t *out_operation);

typedef struct ChurJpegXlInfoV1 {
    uint32_t width;
    uint32_t height;
    uint32_t frame_count;
    uint32_t loop_count;
} ChurJpegXlInfoV1;
chur_status_t chur_jpeg_xl_open(const uint8_t *source, size_t length, chur_handle_t *out_handle, ChurJpegXlInfoV1 *out_info);
chur_status_t chur_jpeg_xl_open_fd(int32_t descriptor, chur_handle_t *out_handle, ChurJpegXlInfoV1 *out_info);
chur_status_t chur_jpeg_xl_render(chur_handle_t handle, uint32_t index, uint32_t max_edge, uint8_t *destination, size_t capacity, uint32_t *out_duration_ms);
chur_status_t chur_jpeg_xl_close(chur_handle_t handle);

#ifdef __cplusplus
}
#endif

#endif
