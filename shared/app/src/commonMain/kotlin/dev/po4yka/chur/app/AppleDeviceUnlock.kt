package dev.po4yka.chur.app

interface AppleDeviceUnlock {
    val available: Boolean

    fun newItemId(): ByteArray
    fun itemIds(): List<ByteArray>
    fun storeSecret(itemId: ByteArray, secret: ByteArray, strict: Boolean)
    fun releaseSecret(itemId: ByteArray): ByteArray

    fun beginUnlock()
    fun endUnlock()

    suspend fun confirmOwner(strict: Boolean): OwnerCheck = OwnerCheck.NOT_SET_UP
}

object NoAppleDeviceUnlock : AppleDeviceUnlock {
    override val available = false

    override fun newItemId(): ByteArray = error("no Apple device slot")
    override fun itemIds(): List<ByteArray> = emptyList()
    override fun storeSecret(itemId: ByteArray, secret: ByteArray, strict: Boolean): Unit =
        error("no Apple device slot")
    override fun releaseSecret(itemId: ByteArray): ByteArray = error("no Apple device slot")
    override fun beginUnlock() = Unit
    override fun endUnlock() = Unit
}
