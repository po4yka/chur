package dev.po4yka.chur.imports

import dev.po4yka.chur.ffi.StreamKind

data class PickedMedia(
    val descriptor: Int,
    val seekable: Boolean,
    val knownLength: Long?,
    val contentTypeHint: String,
    val originalFilename: String?,
    val captureTimeMs: Long?,
    val platformHandle: Any?,
    val close: () -> Unit,
    val importAsFile: Boolean = false,
    val livePhoto: LivePhotoBundle? = null,
    val mediaPreviewUnavailable: Boolean = false,
    val nativeDescriptor: Int = descriptor,
    val nativeSeekable: Boolean = seekable,
)

data class ProbedMedia(
    val mediaClass: Int,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val contentType: String,
)

fun normalizedFileContentType(hint: String): String {
    val type = hint.substringBefore(';').trim().lowercase()
    if (type.length !in 3..63) return "application/octet-stream"
    val parts = type.split('/')
    fun token(value: String) = value.isNotEmpty() && value.all {
        it in 'a'..'z' || it in '0'..'9' || it in "!#$&^_.+-"
    }
    return if (parts.size == 2 && parts.all(::token)) type else "application/octet-stream"
}

fun fileImportProbe(source: PickedMedia): ProbedMedia = ProbedMedia(
    mediaClass = MediaBounds.CLASS_OPAQUE,
    width = 0,
    height = 0,
    durationMs = 0,
    contentType = normalizedFileContentType(source.contentTypeHint),
)

data class Derivative(
    val kind: StreamKind,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is Derivative && kind == other.kind && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = kind.hashCode() * 31 + bytes.contentHashCode()
}

object MediaBounds {
    const val AUDIO_ART_ENCODED_MAX_BYTES = 8 * 1024 * 1024

    const val IMAGE_EDGE_MAX = 16_384

    const val IMAGE_AREA_MAX = 67_108_864L

    const val VIDEO_WIDTH_MAX = 7_680

    const val VIDEO_HEIGHT_MAX = 4_320

    const val DURATION_MS_MAX = 14_400_000L

    fun longEdge(kind: StreamKind): Int? = when (kind) {
        StreamKind.THUMBNAIL -> 320
        StreamKind.GRID_PREVIEW -> 640
        StreamKind.SCREEN_PREVIEW -> 2_048
        StreamKind.VIDEO_POSTER -> 2_048
        StreamKind.VIDEO_STORYBOARD -> 640
        StreamKind.COMPATIBLE_VIDEO -> null
        StreamKind.AUDIO_WAVEFORM -> null
        StreamKind.ORIGINAL -> null
    }

    fun quality(kind: StreamKind): Int = when (kind) {
        StreamKind.THUMBNAIL -> 80
        StreamKind.GRID_PREVIEW -> 82
        else -> 85
    }

    fun check(probe: ProbedMedia): String? = when {
        probe.mediaClass == CLASS_IMAGE && maxOf(probe.width, probe.height) > IMAGE_EDGE_MAX ->
            "The image is larger than Chur can import."
        probe.mediaClass == CLASS_IMAGE &&
            probe.width.toLong() * probe.height.toLong() > IMAGE_AREA_MAX ->
            "The image has more pixels than Chur can import."
        probe.mediaClass == CLASS_VIDEO &&
            (maxOf(probe.width, probe.height) > VIDEO_WIDTH_MAX || minOf(probe.width, probe.height) > VIDEO_HEIGHT_MAX) ->
            "The video is larger than Chur can import."
        probe.durationMs > DURATION_MS_MAX ->
            "The recording is longer than four hours."
        else -> null
    }

    const val CLASS_IMAGE = 1

    const val CLASS_VIDEO = 2

    const val CLASS_AUDIO = 3

    const val CLASS_OPAQUE = 4

    fun targetSize(kind: StreamKind, width: Int, height: Int): Pair<Int, Int>? {
        val edge = longEdge(kind) ?: return null
        if (width <= 0 || height <= 0) return null
        val longest = maxOf(width, height)
        if (longest <= edge) return width to height
        val scale = edge.toDouble() / longest
        val scaledWidth = (width * scale).toInt().coerceAtLeast(1)
        val scaledHeight = (height * scale).toInt().coerceAtLeast(1)
        return scaledWidth to scaledHeight
    }

    fun artworkTargetSize(kind: StreamKind, width: Int, height: Int, encodedSize: Long): Pair<Int, Int>? {
        if (kind != StreamKind.THUMBNAIL && kind != StreamKind.GRID_PREVIEW && kind != StreamKind.SCREEN_PREVIEW) return null
        if (encodedSize !in 1L..AUDIO_ART_ENCODED_MAX_BYTES.toLong() || width <= 0 || height <= 0 ||
            maxOf(width, height) > IMAGE_EDGE_MAX || width.toLong() * height.toLong() > IMAGE_AREA_MAX) return null
        return targetSize(kind, width, height)
    }
}

class DecoderCleanupException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface MediaCodec {
    fun probe(media: PickedMedia): ProbedMedia?

    fun derive(
        media: PickedMedia,
        probe: ProbedMedia,
        kind: StreamKind,
        cancelRequested: () -> Boolean = { false },
    ): Derivative?

    suspend fun deriveBounded(
        media: PickedMedia,
        probe: ProbedMedia,
        kind: StreamKind,
        cancelRequested: () -> Boolean = { false },
    ): Derivative? = derive(media, probe, kind, cancelRequested)
}

fun requiredDerivatives(probe: ProbedMedia): List<StreamKind> = when (probe.mediaClass) {
    MediaBounds.CLASS_IMAGE -> buildList {
        add(StreamKind.THUMBNAIL)
        if (maxOf(probe.width, probe.height) > 640) add(StreamKind.GRID_PREVIEW)
        if (maxOf(probe.width, probe.height) > 2_048) add(StreamKind.SCREEN_PREVIEW)
    }
    MediaBounds.CLASS_VIDEO -> listOf(StreamKind.THUMBNAIL, StreamKind.VIDEO_POSTER)
    MediaBounds.CLASS_AUDIO -> listOf(StreamKind.AUDIO_WAVEFORM, StreamKind.THUMBNAIL,
        StreamKind.GRID_PREVIEW, StreamKind.SCREEN_PREVIEW)
    else -> emptyList()
}
