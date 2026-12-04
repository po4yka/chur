package dev.po4yka.chur.app.vault

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.po4yka.chur.ffi.ChurBuffer
import dev.po4yka.chur.ffi.JpegXlDecoder
import dev.po4yka.chur.ffi.JpegXlFrame
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFGetTypeID
import platform.CoreFoundation.CFNumberGetTypeID
import platform.CoreFoundation.CFNumberGetValue
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFNumberSInt64Type
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGDataProviderCreateWithData
import platform.CoreGraphics.CGDataProviderRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.kCGImagePropertyPixelWidth
import platform.ImageIO.kCGImagePropertyPixelHeight
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithDataProvider
import platform.ImageIO.CGImageSourceRef
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceShouldCacheImmediately
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.posix.memcpy

internal actual fun decodeThumbnail(bytes: ByteArray): ImageBitmap? =
    runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

@OptIn(ExperimentalForeignApi::class)
internal actual fun decodeForDisplay(original: ChurBuffer, maxEdgePx: Int): ImageBitmap? {
    if (jpegXlSignature(original)) {
        return runCatching {
            val decoder = JpegXlDecoder.open(original)
            try {
                if (!displayDimensionsAllowed(decoder.width.toLong(), decoder.height.toLong())) return null
                val frame = decoder.renderFrame(0, maxEdgePx)
                try { jpegXlFrameBitmap(frame) } finally { frame.close() }
            } finally { decoder.close() }
        }.getOrNull()
    }
    val provider = CGDataProviderCreateWithData(
        null,
        original.pointer,
        original.capacityBytes.toULong(),
        null,
    ) ?: return null
    val source = CGImageSourceCreateWithDataProvider(provider, null)
    CGDataProviderRelease(provider)
    if (source == null) return null
    val upright = try {
        if (!displayHeaderAllowed(source)) return null
        uprightThumbnail(source, maxEdgePx)
    } finally {
        CFRelease(source)
    } ?: return null
    return try {
        rasterOf(upright)
    } finally {
        CGImageRelease(upright)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun displayHeaderAllowed(source: CGImageSourceRef): Boolean = memScoped {
    val properties = CGImageSourceCopyPropertiesAtIndex(source, 0u, null) ?: return@memScoped false
    try {
        fun dimension(key: CFStringRef?): Long {
            val number = CFDictionaryGetValue(properties, key) ?: return 0
            if (CFGetTypeID(number) != CFNumberGetTypeID()) return 0
            val value = alloc<LongVar>()
            return if (CFNumberGetValue(number.reinterpret(), kCFNumberSInt64Type, value.ptr)) value.value else 0
        }
        displayDimensionsAllowed(dimension(kCGImagePropertyPixelWidth), dimension(kCGImagePropertyPixelHeight))
    } finally { CFRelease(properties) }
}

@OptIn(ExperimentalForeignApi::class)
internal fun uprightThumbnail(source: CGImageSourceRef, maxEdgePx: Int): CGImageRef? = memScoped {
    val edge = alloc<IntVar> { value = maxEdgePx }
    val maxPixelSize = CFNumberCreate(null, kCFNumberIntType, edge.ptr)
    val options = CFDictionaryCreateMutable(
        null,
        4,
        kCFTypeDictionaryKeyCallBacks.ptr,
        kCFTypeDictionaryValueCallBacks.ptr,
    )
    CFDictionarySetValue(options, kCGImageSourceCreateThumbnailFromImageAlways, kCFBooleanTrue)
    CFDictionarySetValue(options, kCGImageSourceCreateThumbnailWithTransform, kCFBooleanTrue)
    CFDictionarySetValue(options, kCGImageSourceShouldCacheImmediately, kCFBooleanTrue)
    CFDictionarySetValue(options, kCGImageSourceThumbnailMaxPixelSize, maxPixelSize)
    CFRelease(maxPixelSize)
    try {
        CGImageSourceCreateThumbnailAtIndex(source, 0u, options)
    } finally {
        CFRelease(options)
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun rasterOf(image: CGImageRef): ImageBitmap? {
    val width = CGImageGetWidth(image).toInt()
    val height = CGImageGetHeight(image).toInt()
    val bitmap = Bitmap()
    val pixels = if (bitmap.allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL))) {
        bitmap.peekPixels()
    } else {
        null
    }
    if (pixels == null) {
        bitmap.close()
        return null
    }
    val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
    val context = CGBitmapContextCreate(
        interpretCPointer<ByteVar>(pixels.addr),
        width.toULong(),
        height.toULong(),
        8u,
        bitmap.rowBytes.toULong(),
        space,
        CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value or kCGBitmapByteOrder32Big,
    )
    CGColorSpaceRelease(space)
    pixels.close()
    if (context == null) {
        bitmap.close()
        return null
    }
    CGContextDrawImage(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), image)
    CGContextRelease(context)
    bitmap.setImmutable()
    return bitmap.asComposeImageBitmap()
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun jpegXlFrameBitmap(frame: JpegXlFrame): ImageBitmap? {
    val bitmap = Bitmap()
    if (!bitmap.allocPixels(ImageInfo(frame.width, frame.height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL))) {
        bitmap.close()
        return null
    }
    val pixels = bitmap.peekPixels()
    if (pixels == null) { bitmap.close(); return null }
    try {
        memcpy(interpretCPointer<ByteVar>(pixels.addr), frame.pixels.pointer, frame.pixels.capacityBytes.toULong())
    } finally { pixels.close() }
    bitmap.setImmutable()
    return bitmap.asComposeImageBitmap()
}

@OptIn(ExperimentalForeignApi::class)
private fun jpegXlSignature(original: ChurBuffer): Boolean {
    if (original.capacityBytes >= 2 && original.pointer[0] == 0xffu.toUByte() && original.pointer[1] == 0x0au.toUByte()) return true
    val signature = intArrayOf(0, 0, 0, 12, 0x4a, 0x58, 0x4c, 0x20, 13, 10, 0x87, 10)
    return original.capacityBytes >= signature.size && signature.indices.all { original.pointer[it].toInt() == signature[it] }
}
