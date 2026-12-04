package dev.po4yka.chur.ffi

expect class JpegXlDecoder {
    val width: Int
    val height: Int
    val frameCount: Int
    val loopCount: Int
    fun renderFrame(index: Int, maxEdge: Int): JpegXlFrame
    fun close()
    companion object {
        fun open(descriptor: Int): JpegXlDecoder
        fun open(original: ChurBuffer, length: Int = original.capacityBytes): JpegXlDecoder
    }
}

class JpegXlFrame(val width: Int, val height: Int, val durationMs: Int, val pixels: ChurBuffer) {
    private var closed = false
    fun close() {
        if (closed) return
        closed = true
        pixels.clear()
        pixels.release()
    }
}

internal fun jpegXlDimensions(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
    require(maxEdge in 1..4096) { "JPEG XL output edge exceeds limits" }
    val edge = maxOf(width, height)
    return if (edge <= maxEdge) width to height else {
        maxOf(1, (width.toLong() * maxEdge / edge).toInt()) to
            maxOf(1, (height.toLong() * maxEdge / edge).toInt())
    }
}

internal fun requireJpegXlCapability() {
    if (ChurNative.abiVersionMajor() != 7 || ChurNative.abiVersionMinor() < 1 ||
        ChurNative.capabilities() and (1L shl 9) == 0L) {
        throw ChurFailure(dev.po4yka.chur.core.model.ChurStatus.ABI_INCOMPATIBLE, "portable JPEG XL requires ABI 7.1")
    }
}
