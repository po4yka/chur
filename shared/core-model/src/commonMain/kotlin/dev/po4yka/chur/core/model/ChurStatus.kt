package dev.po4yka.chur.core.model

public enum class ChurStatus(
    public val value: Int,
    public val retry: Retry,
) {
    AUTHENTICATION_FAILED(100, Retry.YES),

    PLATFORM_KEY_UNAVAILABLE(101, Retry.YES),

    PLATFORM_KEY_INVALIDATED(102, Retry.NO),

    RECOVERY_REQUIRED(103, Retry.NO),

    VAULT_LOCKED(104, Retry.YES),

    SESSION_EXPIRED(105, Retry.YES),

    PROTECTED_DATA_UNAVAILABLE(106, Retry.YES),

    KDF_MEMORY_UNAVAILABLE(107, Retry.YES),

    UNLOCK_DELAYED(108, Retry.YES),

    CANCELLED(200, Retry.YES),

    INVALID_INPUT(201, Retry.NO),

    RESOURCE_LIMIT_EXCEEDED(202, Retry.NO),

    PERMISSION_DENIED(203, Retry.YES),

    NOT_FOUND(204, Retry.SOMETIMES),

    CONFLICT(205, Retry.YES),

    SYNC_CHAIN_FORK(206, Retry.NO),

    SYNC_HEAD_ROLLBACK(207, Retry.NO),

    UNSUPPORTED_VERSION(300, Retry.NO),

    UNSUPPORTED_SUITE(301, Retry.NO),

    NON_CANONICAL_ENCODING(302, Retry.NO),

    ABI_INCOMPATIBLE(303, Retry.NO),

    MIGRATION_REQUIRED(304, Retry.YES),

    MIGRATION_FAILED(305, Retry.SOMETIMES),

    VAULT_INCOMPLETE(400, Retry.SOMETIMES),

    VAULT_CORRUPT(401, Retry.NO),

    OBJECT_INCOMPLETE(402, Retry.SOMETIMES),

    OBJECT_CORRUPT(403, Retry.NO),

    CATALOG_CORRUPT(404, Retry.NO),

    IO_FAILURE(500, Retry.SOMETIMES),

    STORAGE_UNAVAILABLE(501, Retry.SOMETIMES),

    SOURCE_NOT_SEEKABLE(502, Retry.NO),

    SOURCE_DOWNLOAD_REQUIRED(503, Retry.YES),

    NETWORK_FAILURE(600, Retry.YES),

    INTERNAL_FAILURE(900, Retry.SOMETIMES),
    ;

    public companion object {
        public const val OK: Int = 0

        private val byValue: Map<Int, ChurStatus> = entries.associateBy { it.value }

        public fun fromValue(value: Int): ChurStatus = byValue[value] ?: INTERNAL_FAILURE

        public fun isAllocated(value: Int): Boolean = byValue.containsKey(value)
    }
}

public enum class Retry {
    NO,

    YES,

    SOMETIMES,
}
