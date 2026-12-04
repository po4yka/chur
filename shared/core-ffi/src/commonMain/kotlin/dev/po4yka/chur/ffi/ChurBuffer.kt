package dev.po4yka.chur.ffi

expect class ChurBuffer(capacity: Int) {
    val capacityBytes: Int

    fun copyOut(length: Int): ByteArray

    fun copyIn(bytes: ByteArray)

    fun clear()

    fun release()
}

inline fun <T> withChurBuffer(capacity: Int, body: (ChurBuffer) -> T): T {
    val buffer = ChurBuffer(capacity)
    try {
        return body(buffer)
    } finally {
        buffer.clear()
        buffer.release()
    }
}
