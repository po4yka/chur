package dev.po4yka.chur.app

import dev.po4yka.chur.ffi.OperationHandle
import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.ffi.ImportRequest
import dev.po4yka.chur.ffi.OperationProgress
import dev.po4yka.chur.ffi.StreamKind
import dev.po4yka.chur.imports.LivePhotoBundle
import dev.po4yka.chur.imports.LivePhotoBundleException
import dev.po4yka.chur.imports.readLivePhotoBundle
import dev.po4yka.chur.imports.DecoderCleanupException
import dev.po4yka.chur.imports.MediaCodec
import dev.po4yka.chur.imports.PickedMedia
import dev.po4yka.chur.imports.MediaBounds
import dev.po4yka.chur.imports.requiredDerivatives
import dev.po4yka.chur.imports.fileImportProbe
import dev.po4yka.chur.vault.VaultRepository
import dev.po4yka.chur.vault.VaultState
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class MediaImporter(
    private val codec: MediaCodec,
    private val derivativeTimeout: Duration = 30.seconds,
    private val derivativeTimeSource: TimeSource = TimeSource.Monotonic,
) {
    enum class PreviewWarning { STORAGE_FAILED, TIMED_OUT, DECODER_CLEANUP_FAILED, DECODING_FAILED }

    sealed interface Outcome {
        data class Imported(
            val objectId: ByteArray,
            val derivatives: Int,
            val previewsSkipped: Boolean = false,
            val previewWarning: PreviewWarning? = null,
            val storedAsFile: Boolean = false,
        ) : Outcome {
            override fun equals(other: Any?): Boolean = other is Imported && objectId.contentEquals(other.objectId)

            override fun hashCode(): Int = objectId.contentHashCode()
        }

        data class TooLarge(
            val reason: String,
        ) : Outcome

        data object Unreadable : Outcome

        data class Refused(
            val status: ChurStatus,
        ) : Outcome
    }

    suspend fun import(
        repository: VaultRepository,
        source: PickedMedia?,
        expectedGeneration: Long? = null,
        requestedObjectId: ByteArray? = null,
        onProgress: (OperationProgress) -> Unit = {},
        cancelRequested: () -> Boolean = { false },
    ): Outcome {
        var media = source
            ?: return if (cancelRequested()) Outcome.Refused(ChurStatus.CANCELLED) else Outcome.Unreadable
        try {
            if (cancelRequested()) return Outcome.Refused(ChurStatus.CANCELLED)
            val generation = expectedGeneration ?: (repository.state.value as? VaultState.Unlocked)?.generation
                ?: return Outcome.Refused(ChurStatus.VAULT_LOCKED)
            if ((repository.state.value as? VaultState.Unlocked)?.generation != generation) {
                return Outcome.Refused(ChurStatus.VAULT_LOCKED)
            }
            val livePhoto = try {
                if (media.livePhoto == null && media.contentTypeHint != LivePhotoBundle.CONTENT_TYPE &&
                    media.originalFilename?.endsWith(".churlive", ignoreCase = true) != true) null
                else readLivePhotoBundle(media.descriptor, media.knownLength, cancelRequested = {
                    cancelRequested() || (repository.state.value as? VaultState.Unlocked)?.generation != generation
                })
            } catch (_: LivePhotoBundleException) {
                return Outcome.Refused(ChurStatus.OBJECT_CORRUPT)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return Outcome.Refused(when {
                    cancelRequested() -> ChurStatus.CANCELLED
                    (repository.state.value as? VaultState.Unlocked)?.generation != generation -> ChurStatus.VAULT_LOCKED
                    else -> ChurStatus.IO_FAILURE
                })
            }
            if (livePhoto == null && (media.livePhoto != null || media.contentTypeHint == LivePhotoBundle.CONTENT_TYPE ||
                    media.originalFilename?.endsWith(".churlive", ignoreCase = true) == true)) {
                return Outcome.Refused(ChurStatus.OBJECT_CORRUPT)
            }
            if (livePhoto != null) media = media.copy(livePhoto = livePhoto, importAsFile = false,
                contentTypeHint = LivePhotoBundle.CONTENT_TYPE, knownLength = livePhoto.totalLength,
                captureTimeMs = livePhoto.captureTimeMs)
            val detected = if (media.importAsFile) null else try {
                codec.probe(media)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ChurFailure) {
                throw failure
            } catch (_: Exception) {
                null
            }
            val probe = if (livePhoto != null) (detected ?: fileImportProbe(media)).copy(contentType = LivePhotoBundle.CONTENT_TYPE)
                else detected ?: fileImportProbe(media)
            val storedAsFile = media.mediaPreviewUnavailable ||
                (!media.importAsFile && probe.mediaClass == MediaBounds.CLASS_OPAQUE)
            MediaBounds.check(probe)?.let { return Outcome.TooLarge(it) }
            if (cancelRequested()) return Outcome.Refused(ChurStatus.CANCELLED)

            val operation =
                repository.beginImport(
                    sourceFd = media.nativeDescriptor,
                    expectedGeneration = generation,
                    request =
                        ImportRequest(
                            contentType = probe.contentType,
                            seekable = media.nativeSeekable,
                            mediaClass = probe.mediaClass,
                            width = probe.width,
                            height = probe.height,
                            durationMs = probe.durationMs,
                            knownLength = media.knownLength,
                            captureTimeMs = media.captureTimeMs,
                            originalFilename = media.originalFilename,
                            requestedObjectId = requestedObjectId,
                        ),
                )
            val terminal = try {
                drain(repository, operation, onProgress, cancelRequested)
            } finally {
                try {
                    repository.cancel(operation)
                } finally {
                    repository.closeOperation(operation)
                }
            }
            if (terminal.status != 0) {
                return Outcome.Refused(ChurStatus.fromValue(terminal.status))
            }

            val objectId =
                terminal.importedObjectId()
                    ?: return Outcome.Refused(ChurStatus.NOT_FOUND)

            var written = 0
            var decodingFailed = false
            val derivatives = requiredDerivatives(probe).let {
                if (livePhoto != null && probe.mediaClass == MediaBounds.CLASS_IMAGE) (it + StreamKind.SCREEN_PREVIEW).distinct() else it
            }
            for (kind in derivatives) {
                if (cancelRequested()) return Outcome.Imported(objectId, written, previewsSkipped = true, storedAsFile = storedAsFile)
                val started = derivativeTimeSource.markNow()
                val timedOut = { started.elapsedNow() >= derivativeTimeout }
                val derivative = try {
                    codec.deriveBounded(media, probe, kind) { cancelRequested() || timedOut() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: DecoderCleanupException) {
                    return Outcome.Imported(objectId, written, previewWarning = PreviewWarning.DECODER_CLEANUP_FAILED, storedAsFile = storedAsFile)
                } catch (_: Exception) {
                    null
                }
                if (cancelRequested()) {
                    derivative?.bytes?.fill(0)
                    return Outcome.Imported(objectId, written, previewsSkipped = true, storedAsFile = storedAsFile)
                }
                if (timedOut()) {
                    derivative?.bytes?.fill(0)
                    return Outcome.Imported(objectId, written, previewWarning = PreviewWarning.TIMED_OUT, storedAsFile = storedAsFile)
                }
                if (derivative == null) {
                    if (probe.mediaClass != MediaBounds.CLASS_AUDIO || kind == StreamKind.AUDIO_WAVEFORM) {
                        decodingFailed = true
                    }
                    continue
                }
                try {
                    repository.putDerived(
                        objectId = objectId,
                        kind = kind,
                        width = derivative.width,
                        height = derivative.height,
                        bytes = derivative.bytes,
                        expectedGeneration = generation,
                    )
                    written += 1
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return Outcome.Imported(objectId, written, previewWarning = PreviewWarning.STORAGE_FAILED, storedAsFile = storedAsFile)
                } finally {
                    derivative.bytes.fill(0)
                }
            }
            return Outcome.Imported(objectId, written,
                previewWarning = if (decodingFailed || storedAsFile) PreviewWarning.DECODING_FAILED else null,
                storedAsFile = storedAsFile)
        } catch (failure: ChurFailure) {
            return Outcome.Refused(failure.status)
        } finally {
            media.close()
        }
    }

    private suspend fun drain(
        repository: VaultRepository,
        operation: OperationHandle,
        onProgress: (OperationProgress) -> Unit,
        cancelRequested: () -> Boolean,
    ): OperationProgress {
        var signalled = false
        while (true) {
            if (!signalled && cancelRequested()) {
                repository.cancel(operation)
                signalled = true
            }
            val progress = repository.poll(operation)
            onProgress(progress)
            if (progress.terminal) return progress
            kotlinx.coroutines.delay(POLL_INTERVAL_MS)
        }
    }

    private companion object {
        const val POLL_INTERVAL_MS = 50L
    }
}
