package dev.po4yka.chur.app.vault

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.po4yka.chur.ffi.ChurBuffer
import dev.po4yka.chur.ffi.JpegXlDecoder
import dev.po4yka.chur.ffi.JpegXlFrame
import dev.po4yka.chur.imports.jpegXlBitmap
import dev.po4yka.chur.imports.jpegXlSignature

internal actual fun decodeThumbnail(bytes: ByteArray): ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

internal actual fun decodeForDisplay(original: ChurBuffer, maxEdgePx: Int): ImageBitmap? {
    if (jpegXlSignature(original.buffer)) {
        val decoder = runCatching { JpegXlDecoder.open(original) }.getOrNull() ?: return null
        try {
            if (!displayDimensionsAllowed(decoder.width.toLong(), decoder.height.toLong())) return null
            val frame = decoder.renderFrame(0, maxEdgePx)
            return try { jpegXlFrameBitmap(frame) } finally { frame.close() }
        } catch (_: Exception) { return null }
        finally { decoder.close() }
    }
    return runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(original.buffer)) { decoder, info, _ ->
            require(displayDimensionsAllowed(info.size.width.toLong(), info.size.height.toLong()))
            val edge = maxOf(info.size.width, info.size.height)
            if (edge > maxEdgePx) {
                decoder.setTargetSize(
                    (info.size.width * maxEdgePx / edge).coerceAtLeast(1),
                    (info.size.height * maxEdgePx / edge).coerceAtLeast(1),
                )
            }
        }.asImageBitmap()
    }.getOrNull()
}

internal actual fun jpegXlFrameBitmap(frame: JpegXlFrame): ImageBitmap? =
    runCatching { jpegXlBitmap(frame).asImageBitmap() }.getOrNull()
