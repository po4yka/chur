package dev.po4yka.chur.app.vault

import androidx.compose.ui.graphics.ImageBitmap
import dev.po4yka.chur.imports.LivePhotoBundle
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.ffi.ObjectProjection
import dev.po4yka.chur.ffi.StreamKind
import dev.po4yka.chur.ffi.withChurBuffer
import dev.po4yka.chur.vault.VaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ViewerStillState { Loading, Ready, Unavailable }

internal fun stillSources(projection: ObjectProjection, highResolution: Boolean = false): List<StreamKind> = when (projection.mediaKind) {
    MEDIA_CLASS_VIDEO -> listOf(StreamKind.VIDEO_POSTER, StreamKind.THUMBNAIL)
    MEDIA_CLASS_AUDIO -> listOf(StreamKind.SCREEN_PREVIEW, StreamKind.GRID_PREVIEW, StreamKind.THUMBNAIL)
    MEDIA_CLASS_IMAGE -> buildList {
        if (!highResolution) add(StreamKind.SCREEN_PREVIEW)
        if (originalImageCandidate(projection) &&
            (highResolution || maxOf(projection.width, projection.height) <= ORIGINAL_EDGE_MAX)) {
            add(StreamKind.ORIGINAL)
        }
        if (highResolution) add(StreamKind.SCREEN_PREVIEW)
        add(StreamKind.GRID_PREVIEW)
        add(StreamKind.THUMBNAIL)
    }
    else -> listOf(StreamKind.THUMBNAIL)
}

suspend fun viewerStill(
    vault: VaultRepository,
    cache: ThumbnailCache,
    generation: Long,
    projection: ObjectProjection,
    highResolution: Boolean = false,
): ImageBitmap? {
    val sources = stillSources(projection, highResolution)
    for (kind in sources) {
        val image = if (kind == StreamKind.ORIGINAL) {
            decodeOriginal(vault, projection.objectId, if (highResolution) ZOOM_EDGE_MAX else ORIGINAL_EDGE_MAX)
        } else {
            cache.load(vault, generation, projection.objectId, projection.id, kind)
        }
        if (image != null) return image
    }
    if (StreamKind.ORIGINAL !in sources && originalImageCandidate(projection, allowUnknownDimensions = true)) {
        return decodeOriginal(vault, projection.objectId, if (highResolution) ZOOM_EDGE_MAX else ORIGINAL_EDGE_MAX)
    }
    return null
}

internal fun originalImageCandidate(projection: ObjectProjection, allowUnknownDimensions: Boolean = false): Boolean =
    projection.mediaKind == MEDIA_CLASS_IMAGE &&
        (displayDimensionsAllowed(projection.width.toLong(), projection.height.toLong()) ||
            allowUnknownDimensions && projection.width == 0 && projection.height == 0) &&
        projection.plaintextSize in 1..ORIGINAL_BYTES_MAX &&
        PresentedState.of(projection) != PresentedState.QUARANTINED

internal fun displayDimensionsAllowed(width: Long, height: Long): Boolean =
    width in 1..dev.po4yka.chur.imports.MediaBounds.IMAGE_EDGE_MAX.toLong() &&
        height in 1..dev.po4yka.chur.imports.MediaBounds.IMAGE_EDGE_MAX.toLong() &&
        width * height <= dev.po4yka.chur.imports.MediaBounds.IMAGE_AREA_MAX

internal suspend fun decodeOriginal(vault: VaultRepository, objectId: ByteArray, maxEdgePx: Int): ImageBitmap? =
    withContext(Dispatchers.Default) {
        val reader = try {
            vault.leaseReader(objectId)
        } catch (_: ChurFailure) {
            return@withContext null
        }
        try {
            val info = vault.readerContentInfo(reader)
            if (!info.complete) return@withContext null
            var offset = 0L
            var length = info.plaintextSize
            if (info.contentType == LivePhotoBundle.CONTENT_TYPE) {
                val bundle = readVaultLivePhoto(vault, objectId) ?: return@withContext null
                offset = bundle.displayPhoto.offset
                length = bundle.displayPhoto.byteLength
            }
            if (length !in 1..ORIGINAL_BYTES_MAX) return@withContext null
            withChurBuffer(length.toInt()) { original ->
                vault.readLeasedInto(reader, original, offset)
                decodeForDisplay(original, maxEdgePx)
            }
        } catch (_: dev.po4yka.chur.imports.LivePhotoBundleException) {
            null
        } catch (_: ChurFailure) {
            null
        } finally {
            vault.releaseReader(reader)
        }
    }

private const val ORIGINAL_EDGE_MAX = 2_048

private const val ZOOM_EDGE_MAX = 4_096

private const val ORIGINAL_BYTES_MAX = 32L * 1024 * 1024
