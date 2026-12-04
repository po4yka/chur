package dev.po4yka.chur.app

interface DeviceUnlock {
    val available: Boolean

    suspend fun wrap(
        alias: ByteArray,
        aad: ByteArray,
        rootSecret: ByteArray,
    ): Pair<ByteArray, ByteArray>

    suspend fun unwrap(
        alias: ByteArray,
        aad: ByteArray,
        gcmNonce: ByteArray,
        wrappedRootSecret: ByteArray,
    ): ByteArray?

    suspend fun confirmOwner(strict: Boolean): OwnerCheck = OwnerCheck.NOT_SET_UP

    fun ownerCheckTakesScreen(strict: Boolean): Boolean = false
}

enum class OwnerCheck {
    CONFIRMED,

    CANCELLED,

    NOT_SET_UP,
}

object NoDeviceUnlock : DeviceUnlock {
    override val available: Boolean = false

    override suspend fun wrap(
        alias: ByteArray,
        aad: ByteArray,
        rootSecret: ByteArray,
    ): Pair<ByteArray, ByteArray> = throw UnsupportedOperationException("no device slot here")

    override suspend fun unwrap(
        alias: ByteArray,
        aad: ByteArray,
        gcmNonce: ByteArray,
        wrappedRootSecret: ByteArray,
    ): ByteArray? = null
}
