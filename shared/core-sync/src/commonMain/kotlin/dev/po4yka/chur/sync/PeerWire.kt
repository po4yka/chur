package dev.po4yka.chur.sync

import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.core.model.ChurStatus
import kotlinx.serialization.Serializable

@Serializable
internal data class PeerHead(val device: ByteArray, val sequence: String)

@Serializable
internal data class PeerMessage(
    val kind: String,
    val bytes: ByteArray = byteArrayOf(),
    val id: ByteArray = byteArrayOf(),
    val offset: String = "0",
    val records: List<ByteArray> = emptyList(),
    val heads: List<PeerHead> = emptyList(),
    val failure: Int? = null,
    val pendingChanges: Long = 0,
    val missingOriginals: Long = 0,
)

internal class PeerBytes(private val bytes: ByteArray) {
    private var offset = 0
    fun take(size: Int): ByteArray {
        require(size >= 0 && size <= bytes.size - offset) { "truncated peer record" }
        return bytes.copyOfRange(offset, offset + size).also { offset += size }
    }
    fun number(size: Int): ULong = take(size).fold(0uL) { n, byte -> (n shl 8) or (byte.toInt() and 255).toULong() }
    fun record(): ByteArray {
        val size = number(4)
        require(size <= (4 * 1024 * 1024).toULong())
        return take(size.toInt())
    }
    fun end() { require(offset == bytes.size) { "trailing peer data" } }
}
internal fun number(value: ULong, size: Int): ByteArray = ByteArray(size) { (value shr ((size - it - 1) * 8)).toByte() }
internal fun record(bytes: ByteArray): ByteArray = number(bytes.size.toULong(), 4) + bytes
internal fun ByteArray.hex(): String = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
internal fun String.unhex(): ByteArray {
    require(length % 2 == 0 && all { it in "0123456789abcdefABCDEF" }) { "invalid peer code" }
    return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
internal fun locked(): Nothing = throw ChurFailure(ChurStatus.VAULT_LOCKED, "the peer vault locked")

internal object PeerCommand {
    fun listen(address: String): ByteArray =
        byteArrayOf(1) + record(address.encodeToByteArray())
    fun connect(address: String, port: Int, secret: ByteArray): ByteArray =
        byteArrayOf(2) + record(address.encodeToByteArray()) + number(port.toULong(), 2) + secret
    fun poll(): ByteArray =
        byteArrayOf(3)
    fun queue(bytes: ByteArray): ByteArray =
        byteArrayOf(4) + record(bytes)
    fun receive(): ByteArray =
        byteArrayOf(5)
    fun close(): ByteArray =
        byteArrayOf(6)
    fun flush(): ByteArray =
        byteArrayOf(7)
    fun history(request: PeerMessage): ByteArray =
        byteArrayOf(8) + request.id + number(request.offset.toULong(), 8) + request.bytes
    fun remoteDevice(): ByteArray =
        byteArrayOf(9)
    fun pairingEvidence(): ByteArray =
        byteArrayOf(10)
    fun objectKey(request: ByteArray): ByteArray =
        byteArrayOf(11) + request
    fun range(request: PeerMessage): ByteArray =
        byteArrayOf(12) + request.id + number(request.offset.toULong(), 8) + number(256uL * 1024uL, 4)
    fun checkpoint(checkpoint: ByteArray): ByteArray =
        byteArrayOf(13) + record(checkpoint)
    fun available(): ByteArray =
        byteArrayOf(14)
    fun heads(verify: Boolean, after: ByteArray): ByteArray =
        byteArrayOf(15, if (verify) 2 else 0) + after
    fun stage(device: ByteArray, after: ULong, now: Long, encoded: ByteArray): ByteArray =
        byteArrayOf(16) + device + number(after, 8) + number(now.toULong(), 8) + record(encoded)
    fun sources(collection: ByteArray, after: ByteArray): ByteArray =
        byteArrayOf(17) + collection + after
    fun localHeads(heads: List<PeerHead>): ByteArray {
        val input = ByteArray(3 + heads.size * 16)
        input[0] = 15
        input[1] = 1
        input[2] = heads.size.toByte()
        heads.forEachIndexed { i, head -> head.device.copyInto(input, 3 + 16 * i) }
        return input
    }
}
