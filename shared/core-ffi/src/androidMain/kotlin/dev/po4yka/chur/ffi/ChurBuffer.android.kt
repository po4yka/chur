package dev.po4yka.chur.ffi

import java.nio.ByteBuffer

actual class ChurBuffer actual constructor(
    capacity: Int,
) {
    val buffer: ByteBuffer = ByteBuffer.allocateDirect(capacity)

    actual val capacityBytes: Int get() = buffer.capacity()

    actual fun copyOut(length: Int): ByteArray {
        val bytes = ByteArray(length)
        buffer.duplicate().apply {
            position(0)
            get(bytes, 0, length)
        }
        return bytes
    }

    actual fun copyIn(bytes: ByteArray) {
        buffer.duplicate().apply {
            position(0)
            put(bytes)
        }
    }

    actual fun clear() {
        val wipe = buffer.duplicate()
        wipe.position(0)
        var remaining = wipe.capacity()
        while (remaining > 0) {
            val chunk = minOf(remaining, ZERO_CHUNK.size)
            wipe.put(ZERO_CHUNK, 0, chunk)
            remaining -= chunk
        }
    }

    actual fun release() {
    }

    private companion object {
        val ZERO_CHUNK = ByteArray(WIPE_CHUNK_BYTES)
    }
}

private const val WIPE_CHUNK_BYTES = 64 * 1024
