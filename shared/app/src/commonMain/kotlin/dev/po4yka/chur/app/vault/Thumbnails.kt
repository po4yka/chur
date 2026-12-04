package dev.po4yka.chur.app.vault

import androidx.compose.ui.graphics.ImageBitmap
import dev.po4yka.chur.ffi.ChurBuffer
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.ffi.ObjectProjection
import dev.po4yka.chur.ffi.StreamKind
import dev.po4yka.chur.vault.VaultRepository
import dev.po4yka.chur.vault.VaultState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class ThumbnailRendition { Plain, Mosaic }

class ThumbnailCache internal constructor(
    private val capacity: Int,
    private val dispatcher: CoroutineDispatcher,
    private val maxDecodedBytes: Long = DEFAULT_BYTES,
    private val render: (ByteArray, ThumbnailRendition) -> ImageBitmap?,
) {
    constructor(capacity: Int = DEFAULT_CAPACITY) : this(capacity, Dispatchers.Default, DEFAULT_BYTES, ::renderThumbnail)

    init {
        require(capacity > 0) { "Thumbnail cache capacity must be positive" }
        require(maxDecodedBytes > 0) { "Thumbnail cache byte budget must be positive" }
    }

    private data class Key(
        val generation: Long,
        val id: String,
        val kind: StreamKind,
        val rendition: ThumbnailRendition,
    )

    private val mutex = Mutex()
    private val entries = LinkedHashMap<Key, ImageBitmap>()
    private val epoch = MutableStateFlow(0L)
    private var entriesEpoch = 0L
    private var cachedDecodedBytes = 0L

    suspend fun load(
        repository: VaultRepository,
        generation: Long,
        objectId: ByteArray,
        id: String,
        kind: StreamKind = StreamKind.THUMBNAIL,
        rendition: ThumbnailRendition = ThumbnailRendition.Plain,
    ): ImageBitmap? = load(generation, id, kind, rendition) { repository.readDerived(objectId, kind) }

    suspend fun loadOriginal(
        repository: VaultRepository,
        generation: Long,
        projection: ObjectProjection,
        rendition: ThumbnailRendition = ThumbnailRendition.Plain,
    ): ImageBitmap? {
        if (!originalImageCandidate(projection) ||
            (repository.state.value as? VaultState.Unlocked)?.generation != generation) return null
        return loadRendered(generation, projection.id, StreamKind.ORIGINAL, rendition) {
            val decoded = decodeOriginal(repository, projection.objectId, 320) ?: return@loadRendered null
            when (rendition) {
                ThumbnailRendition.Plain -> decoded
                ThumbnailRendition.Mosaic -> thumbnailMosaic(decoded)
            }
        }
    }

    internal suspend fun load(
        generation: Long,
        id: String,
        kind: StreamKind = StreamKind.THUMBNAIL,
        rendition: ThumbnailRendition = ThumbnailRendition.Plain,
        read: suspend () -> ByteArray,
    ): ImageBitmap? {
        val loadEpoch = epoch.value
        return loadRendered(generation, id, kind, rendition) {
            val bytes = read()
            try {
                if (epoch.value != loadEpoch) return@loadRendered null
                currentCoroutineContext().ensureActive()
                render(bytes, rendition)
            } finally { bytes.fill(0) }
        }
    }

    internal suspend fun loadRendered(
        generation: Long,
        id: String,
        kind: StreamKind,
        rendition: ThumbnailRendition,
        decode: suspend () -> ImageBitmap?,
    ): ImageBitmap? {
        currentCoroutineContext().ensureActive()
        val key = Key(generation, id, kind, rendition)
        val loadEpoch = epoch.value
        mutex.withLock {
            if (epoch.value != loadEpoch) return null
            if (entriesEpoch != loadEpoch) {
                entries.clear()
                cachedDecodedBytes = 0
                entriesEpoch = loadEpoch
            }
            entries[key]?.let { return it.takeIf { epoch.value == loadEpoch } }
        }
        val image = try {
            withContext(dispatcher) {
                if (epoch.value != loadEpoch) return@withContext null
                currentCoroutineContext().ensureActive()
                decode()
            }
        } catch (_: ChurFailure) {
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        return mutex.withLock {
            currentCoroutineContext().ensureActive()
            if (epoch.value != loadEpoch) return null
            val cost = estimatedDecodedBytes(image)
            if (cost > maxDecodedBytes) return image
            entries.remove(key)?.let { cachedDecodedBytes -= estimatedDecodedBytes(it) }
            entries[key] = image
            cachedDecodedBytes += cost
            while (entries.size > capacity || cachedDecodedBytes > maxDecodedBytes) {
                val oldest = entries.keys.firstOrNull() ?: break
                entries.remove(oldest)?.let { cachedDecodedBytes -= estimatedDecodedBytes(it) }
            }
            image
        }
    }

    fun invalidate() {
        epoch.update { it + 1 }
    }

    suspend fun clear() {
        invalidate()
        mutex.withLock {
            entries.clear()
            cachedDecodedBytes = 0
            entriesEpoch = epoch.value
        }
    }

    private companion object {
        const val DEFAULT_CAPACITY = 256
        const val DEFAULT_BYTES = 32L * 1024 * 1024
    }
}

private fun estimatedDecodedBytes(image: ImageBitmap): Long = image.width.toLong() * image.height *
    if (image.config == androidx.compose.ui.graphics.ImageBitmapConfig.F16) 8 else 4

private fun renderThumbnail(bytes: ByteArray, rendition: ThumbnailRendition): ImageBitmap? {
    val decoded = decodeThumbnail(bytes) ?: return null
    return when (rendition) {
        ThumbnailRendition.Plain -> decoded
        ThumbnailRendition.Mosaic -> thumbnailMosaic(decoded)
    }
}

internal expect fun decodeThumbnail(bytes: ByteArray): ImageBitmap?

internal expect fun decodeForDisplay(original: ChurBuffer, maxEdgePx: Int): ImageBitmap?
