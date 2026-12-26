@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.po4yka.chur.app.vault

import dev.po4yka.chur.ffi.ReaderHandle
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.viewinterop.UIKitView
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.vault.VaultRepository
import dev.po4yka.chur.vault.VaultState
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import platform.AVFoundation.AVErrorDecoderNotFound
import platform.AVFoundation.AVErrorFileFormatNotRecognized
import platform.AVFoundation.AVFoundationErrorDomain
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.error
import platform.AVFoundation.status
import platform.AVFoundation.playable
import platform.AVFoundation.AVAsset
import platform.AVFoundation.AVAssetResourceLoader
import platform.AVFoundation.AVAssetResourceLoaderDelegateProtocol
import platform.AVFoundation.AVAssetResourceLoadingRequest
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVMediaSelectionGroup
import platform.AVFoundation.AVMediaSelectionOption
import platform.AVFoundation.AVMediaCharacteristicAudible
import platform.AVFoundation.AVMediaCharacteristicLegible
import platform.AVFoundation.AVURLAssetReferenceRestrictionsKey
import platform.AVFoundation.AVAssetReferenceRestrictionForbidAll
import platform.AVFoundation.asset
import platform.AVFoundation.mediaSelectionGroupForMediaCharacteristic
import platform.AVFoundation.currentMediaSelection
import platform.AVFoundation.selectMediaOption
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentItem
import platform.AVFoundation.allowsExternalPlayback
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.rate
import platform.AVFoundation.timeControlStatus
import platform.AVFoundation.seekToTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.AVFoundation.resourceLoader
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSError
import platform.Foundation.NSLocalizedDescriptionKey
import platform.Foundation.NSNumber
import platform.Foundation.NSData
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.UIAccessibilityIsVoiceOverRunning
import platform.UIKit.UIAccessibilityVoiceOverStatusDidChangeNotification
import platform.UniformTypeIdentifiers.UTType
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_t

@Composable
actual fun VaultPlayer(
    source: PlaybackSource,
    modifier: Modifier,
    poster: ImageBitmap?,
    controlsVisible: Boolean,
    controlsPinned: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    controlsPadding: PaddingValues,
    touches: Int,
) {
    val timeline = rememberVideoPlaybackTimeline(source)
    VideoPlaybackTools(source, modifier, controlsVisible, controlsPadding) { effective, childModifier, onViewCopy ->
        NativeVaultPlayer(effective, childModifier, poster, controlsVisible, controlsPinned,
            onControlsVisibleChange, controlsPadding, touches, onViewCopy, timeline)
    }
}

@Composable
private fun NativeVaultPlayer(
    source: PlaybackSource,
    modifier: Modifier,
    poster: ImageBitmap?,
    controlsVisible: Boolean,
    controlsPinned: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    controlsPadding: PaddingValues,
    touches: Int,
    onViewCopy: (() -> Unit)?,
    timeline: VideoPlaybackTimeline,
) {
    val audio = source.contentType.startsWith("audio/")
    var voiceOver by remember { mutableStateOf(UIAccessibilityIsVoiceOverRunning()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            name = UIAccessibilityVoiceOverStatusDidChangeNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { voiceOver = UIAccessibilityIsVoiceOverRunning() }
        voiceOver = UIAccessibilityIsVoiceOverRunning()
        onDispose { center.removeObserver(observer) }
    }
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val scrubInteractions = remember { MutableInteractionSource() }
    val dragging by scrubInteractions.collectIsDraggedAsState()
    var controlsFocused by remember { mutableStateOf(false) }
    var attempt by remember(source.objectId, source.kind, source.offset) { mutableIntStateOf(0) }
    val loader = remember(source.objectId, source.kind, source.offset, source.length, attempt) { ChurResourceLoader(source) }
    val player = remember(loader) { privatePlayer(privatePlayerItem(loader)) }
    val readerProblem by loader.problem.collectAsState()
    var nativeDiagnostic by remember(player) { mutableStateOf<PlaybackDiagnostic?>(null) }
    var containerFacts by remember(player) { mutableStateOf<PlaybackContainerFacts?>(null) }
    LaunchedEffect(player) {
        if (source.contentType in setOf("video/mp4", "video/quicktime", "audio/mp4")) {
            try { containerFacts = inspectPlaybackContainer(source) }
            catch (failure: CancellationException) { throw failure }
            catch (failure: ChurFailure) { nativeDiagnostic = PlaybackDiagnostic(playbackProblem(failure.status)) }
        }
    }
    val diagnostic = playbackDiagnostic(readerProblem, nativeDiagnostic)
    val problem = diagnostic?.problem
    val layer = remember(player, audio) { if (audio) null else AVPlayerLayer.playerLayerWithPlayer(player) }
    var started by remember(player) { mutableStateOf(false) }
    var covered by remember(layer) { mutableStateOf(!audio) }
    var phase by remember(player) { mutableStateOf(IosPlaybackPhase.INITIAL) }
    val playing = phase == IosPlaybackPhase.PLAYING
    val buffering = phase == IosPlaybackPhase.BUFFERING
    var resumeApplied by remember(player) { mutableStateOf(false) }
    var resumePending by remember(player) { mutableStateOf(false) }
    var position by remember(player) { mutableStateOf(0f) }
    var duration by remember(player) { mutableStateOf(0f) }
    var audioGroup by remember(player) { mutableStateOf<AVMediaSelectionGroup?>(null) }
    var subtitleGroup by remember(player) { mutableStateOf<AVMediaSelectionGroup?>(null) }
    var selectedAudio by remember(player) { mutableStateOf<AVMediaSelectionOption?>(null) }
    var selectedSubtitle by remember(player) { mutableStateOf<AVMediaSelectionOption?>(null) }
    var groupsLoaded by remember(player) { mutableStateOf(false) }
    var scrub by remember(player) { mutableStateOf(IosPlaybackScrub()) }
    val controlsHeld = iosPlaybackControlsHeld(
        controlsPinned, voiceOver, keyboard, controlsFocused, dragging || scrub.active,
    )
    val displayedPosition = scrub.displayedPosition(position)
    LaunchedEffect(player) {
        while (true) {
            val item = player.currentItem
            if (item?.status == AVPlayerItemStatusReadyToPlay) {
                if (!resumeApplied && !resumePending && timeline.initialPositionMs != null && duration > 0) {
                    val resume = videoResumePosition(checkNotNull(timeline.resumePositionMs()), (duration * 1000).toLong())
                    if (resume > 0) {
                        resumePending = true
                        player.seekToTime(CMTimeMakeWithSeconds(resume / 1000.0, 600)) { completed ->
                            position = CMTimeGetSeconds(player.currentTime()).takeIf { it.isFinite() }?.toFloat() ?: 0f
                            resumeApplied = completed
                            resumePending = false
                        }
                    } else resumeApplied = true
                }
                if (nativeDiagnostic == null) {
                    nativeDiagnostic = iosAssetUnsupportedDiagnostic(item.asset, containerFacts)
                }
                if (!groupsLoaded) {
                    audioGroup = item.asset.mediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicAudible)
                    subtitleGroup = item.asset.mediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicLegible)
                    groupsLoaded = true
                }
                selectedAudio = audioGroup?.let { item.currentMediaSelection.selectedMediaOptionInMediaSelectionGroup(it) }
                selectedSubtitle = subtitleGroup?.let { item.currentMediaSelection.selectedMediaOptionInMediaSelectionGroup(it) }
            }
            position = CMTimeGetSeconds(player.currentTime()).takeIf { it.isFinite() }?.toFloat() ?: 0f
            duration = player.currentItem?.let { CMTimeGetSeconds(it.duration) }
                ?.takeIf { it.isFinite() && it > 0 }?.toFloat() ?: 0f
            phase = iosPlaybackPhase(
                started = started,
                advancing = player.timeControlStatus == AVPlayerTimeControlStatusPlaying,
                waiting = player.timeControlStatus == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate,
                position = position,
                duration = duration,
            )
            if (player.currentItem?.status == AVPlayerItemStatusFailed && nativeDiagnostic == null) {
                nativeDiagnostic = iosPlaybackDiagnostic(player.currentItem?.error,
                    video = player.currentItem?.asset?.let(::iosAssetVideoDetails),
                    audio = player.currentItem?.asset?.let(::iosAssetAudioFormat))
            }
            covered = !audio && (!started || layer?.readyForDisplay != true)
            if (resumeApplied && scrub.target == null) timeline.sample((position * 1000).toLong(), (duration * 1000).toLong())
            if (phase == IosPlaybackPhase.PLAYING) source.vault.noteActivity()
            delay(250)
        }
    }
    LaunchedEffect(problem) {
        if (problem != null) {
            player.pause()
            player.replaceCurrentItemWithPlayerItem(null)
            loader.release()
            onControlsVisibleChange(true)
        }
    }
    LaunchedEffect(phase, started, controlsHeld) {
        if (iosPlaybackShouldReveal(started, phase, controlsHeld)) onControlsVisibleChange(true)
    }
    LaunchedEffect(playing, controlsHeld, controlsVisible, touches) {
        if (playing && !controlsHeld && controlsVisible) {
            delay(3_000)
            onControlsVisibleChange(false)
        }
    }
    val play = {
        started = true
        if (duration > 0 && position >= duration) player.seekToTime(CMTimeMakeWithSeconds(0.0, 600))
        player.play()
        phase = IosPlaybackPhase.BUFFERING
        onControlsVisibleChange(true)
    }
    DisposableEffect(player) {
        onDispose {
            if (resumeApplied) { timeline.sample((position * 1000).toLong(), (duration * 1000).toLong()); timeline.flush() }
            player.pause()
            player.replaceCurrentItemWithPlayerItem(null)
            loader.release()
        }
    }
    Box(modifier = modifier) {
        if (audio) AudioArtwork(poster, Modifier.fillMaxSize(), controlsPadding)
        else key(player) { UIKitView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                val view = UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0))
                layer?.let { view.layer.addSublayer(it) }
                view
            },
            update = { view ->
                (view.layer.sublayers?.firstOrNull() as? AVPlayerLayer)?.setFrame(view.bounds)
            },
        ) }
        val posterShown = !audio && covered && poster != null && problem == null
        val posterOffersPlay = posterShown && !started
        if (posterShown) PlayerPoster(checkNotNull(poster), onPlay = if (posterOffersPlay) play else null)
        TimelinePreview(timeline, Modifier.align(Alignment.Center).padding(controlsPadding))
        if (diagnostic != null) {
            PlaybackProblemPanel(
                diagnostic = diagnostic,
                onVerify = source.onVerify,
                modifier = Modifier.align(Alignment.Center).padding(controlsPadding),
                onExport = source.onExport,
                onRetry = { attempt += 1 },
                onViewCopy = onViewCopy,
            )
        }
        if ((controlsVisible || controlsHeld) && !posterOffersPlay && problem == null) {
            Column(
                Modifier.align(Alignment.BottomCenter).onFocusChanged { controlsFocused = it.hasFocus }.padding(controlsPadding)
                    .fillMaxWidth().background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = ChurSpacing.gutter),
            ) {
                if (buffering) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        CircularProgressIndicator(Modifier.padding(ChurSpacing.two), color = Color.White)
                        Text("Loading playback…", color = Color.White)
                    }
                }
                Slider(
                    modifier = Modifier.semantics {
                        contentDescription = "Playback position"
                        stateDescription = iosPlaybackTimeDescription(displayedPosition, duration)
                    },
                    value = displayedPosition.coerceIn(0f, duration.coerceAtLeast(0f)),
                    onValueChange = {
                        scrub = scrub.previewAt(it)
                        timeline.scrub((it * 1000).toLong(), (duration * 1000).toLong(), true)
                        onControlsVisibleChange(true)
                    },
                    onValueChangeFinished = {
                        timeline.scrub((displayedPosition * 1000).toLong(), (duration * 1000).toLong(), false)
                        scrub = scrub.commit()
                        scrub.target?.let { target ->
                            val revision = scrub.revision
                            player.seekToTime(CMTimeMakeWithSeconds(target.toDouble(), 600)) { _ ->
                                position = CMTimeGetSeconds(player.currentTime())
                                    .takeIf { it.isFinite() }?.toFloat() ?: position
                                scrub = scrub.complete(revision)
                            }
                        }
                    },
                    valueRange = 0f..duration.coerceAtLeast(1f),
                    enabled = started && duration > 0,
                    interactionSource = scrubInteractions,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        if (playing || buffering) {
                            player.pause()
                            if (resumeApplied) { timeline.sample((position * 1000).toLong(), (duration * 1000).toLong()); timeline.flush() }
                            phase = IosPlaybackPhase.PAUSED
                            onControlsVisibleChange(true)
                        } else play()
                    }) {
                        Text(if (playing || buffering) "Pause" else "Play", color = Color.White)
                    }
                    TextButton(onClick = {
                        player.seekToTime(CMTimeMakeWithSeconds(0.0, 600))
                        play()
                    }, enabled = started) { Text("Replay", color = Color.White) }
                }
                Text(
                    iosPlaybackTimeDescription(displayedPosition, duration),
                    color = Color.White,
                    modifier = Modifier.padding(bottom = ChurSpacing.two),
                )
                player.currentItem?.let { item ->
                    audioGroup?.takeIf { it.options.size > 1 }?.let { group ->
                        MediaTrackMenu(item, group, "Audio", selectedAudio, allowOff = false)
                    }
                    subtitleGroup?.takeIf { it.options.isNotEmpty() }?.let { group ->
                        MediaTrackMenu(item, group, "Subtitles", selectedSubtitle, allowOff = group.allowsEmptySelection)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaTrackMenu(
    item: AVPlayerItem,
    group: AVMediaSelectionGroup,
    label: String,
    selected: AVMediaSelectionOption?,
    allowOff: Boolean,
) {
    var expanded by remember(group) { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text("$label: ${selected?.displayName ?: if (allowOff) "Off" else "Automatic"}", color = Color.White)
        }
        PrivateDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (allowOff) DropdownMenuItem(
                text = { Text("Off") },
                onClick = { selectMediaTrack(item, group, null); expanded = false },
            )
            group.options.filterIsInstance<AVMediaSelectionOption>().forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.displayName) },
                    enabled = option.playable,
                    onClick = { selectMediaTrack(item, group, option); expanded = false },
                )
            }
        }
    }
}

internal fun selectMediaTrack(item: AVPlayerItem, group: AVMediaSelectionGroup, option: AVMediaSelectionOption?): Boolean {
    if (option == null && !group.allowsEmptySelection) return false
    if (option != null && (option !in group.options || !option.playable)) return false
    item.selectMediaOption(option, inMediaSelectionGroup = group)
    return true
}

internal fun privatePlaybackAsset(url: NSURL): AVURLAsset = AVURLAsset(
    url,
    options = mapOf(AVURLAssetReferenceRestrictionsKey to NSNumber(unsignedLongLong = AVAssetReferenceRestrictionForbidAll)),
)

internal fun privatePlayerItem(loader: ChurResourceLoader): AVPlayerItem {
    val asset = privatePlaybackAsset(NSURL(string = "chur://vault/object"))
    asset.resourceLoader.setDelegate(loader, loaderQueue)
    return AVPlayerItem(
        asset as AVAsset,
        automaticallyLoadedAssetKeys = listOf("playable", "availableMediaCharacteristicsWithMediaSelectionOptions"),
    )
}

internal fun privatePlayer(item: AVPlayerItem): AVPlayer = AVPlayer().apply {
    allowsExternalPlayback = false
    replaceCurrentItemWithPlayerItem(item)
}

internal class ChurResourceLoader(private val source: PlaybackSource) :
    NSObject(), AVAssetResourceLoaderDelegateProtocol {

    private val vault: VaultRepository get() = source.vault
    val problem = MutableStateFlow<PlaybackProblem?>(null)
    private var reader = ReaderHandle.None
    private var size = 0L
    private val generation = (vault.state.value as? VaultState.Unlocked)?.generation
    private var cachedOffset = -1L
    private var cachedBytes = ByteArray(0)
    private val retirement = IosPlaybackReaderRetirement(loaderQueue) { releaseReader() }
    private var lockWatcher: Job? = null
    init {
        lockWatcher = CoroutineScope(Dispatchers.Default).launch {
            vault.state.first { state -> (state as? VaultState.Unlocked)?.generation != generation || generation == null }
            retirement.retire()
        }
    }

    override fun resourceLoader(
        resourceLoader: AVAssetResourceLoader,
        shouldWaitForLoadingOfRequestedResource: AVAssetResourceLoadingRequest,
    ): Boolean {
        val request = shouldWaitForLoadingOfRequestedResource
        try {
            if (retirement.terminal) return finishRetired(request)
            ensureReader()
            if (retirement.terminal) return finishRetired(request)

            request.contentInformationRequest?.let { information ->
                information.setContentLength(size)
                information.setByteRangeAccessSupported(true)
                information.setContentType(utTypeOf(source.contentType))
                information.setEntireLengthAvailableOnDemand(true)
            }
            val data = request.dataRequest
            if (data == null) {
                request.finishLoading()
                return true
            }
            if (data.requestedOffset < 0 || data.currentOffset < 0 || data.requestedLength < 0) return fail(request, ChurStatus.INVALID_INPUT)
            val offset = maxOf(data.requestedOffset, data.currentOffset)
            if (offset >= size) {
                request.finishLoading()
                return true
            }
            val alreadyDelivered = offset - data.requestedOffset
            val wanted = if (data.requestsAllDataToEndOfResource) size - offset else
                minOf((data.requestedLength.toLong() - alreadyDelivered).coerceAtLeast(0L), size - offset)
            var delivered = 0L
            while (delivered < wanted) {
                if (retirement.terminal) return finishRetired(request)
                val take = minOf(65_536L, wanted - delivered).toInt()
                val bytes = readCached(offset + delivered, take)
                try {
                    if (retirement.terminal) return finishRetired(request)
                    checkGeneration()
                    if (bytes.isEmpty()) return fail(request, ChurStatus.OBJECT_INCOMPLETE)
                    data.respondWithData(bytes.toNSData())
                    delivered += bytes.size
                } finally { bytes.fill(0) }
            }
            request.finishLoading()
            return true
        } catch (failure: ChurFailure) {
            return if (retirement.terminal) finishRetired(request) else fail(request, failure.status)
        }
    }

    fun release() = retirement.retire()

    private fun finishRetired(request: AVAssetResourceLoadingRequest): Boolean {
        request.finishLoadingWithError(iosReaderPlaybackError(ChurStatus.SESSION_EXPIRED))
        return true
    }

    private fun releaseReader() {
        cachedBytes.fill(0)
        cachedBytes = ByteArray(0)
        cachedOffset = -1L
        size = 0L
        lockWatcher?.cancel()
        if (reader != ReaderHandle.None) {
            vault.releaseReader(reader)
            reader = ReaderHandle.None
        }
    }

    private fun fail(request: AVAssetResourceLoadingRequest, status: ChurStatus): Boolean {
        retirement.retire()
        if (problem.value == null) problem.value = playbackProblem(status)
        request.finishLoadingWithError(iosReaderPlaybackError(status))
        return true
    }

    private fun ensureReader() {
        if (retirement.terminal) throw ChurFailure(ChurStatus.SESSION_EXPIRED, "private playback retired")
        checkGeneration()
        if (reader != ReaderHandle.None) return
        reader = runBlocking { vault.leaseReader(source.objectId, source.kind, generation) }
        val info = vault.readerContentInfo(reader)
        if (!info.complete) throw ChurFailure(ChurStatus.OBJECT_INCOMPLETE, "private playback")
        if (!info.byteRangeSupported || info.plaintextSize < 0) {
            throw ChurFailure(ChurStatus.INVALID_INPUT, "private playback ranges")
        }
        if (source.offset < 0 || source.length < 0 || source.offset > info.plaintextSize ||
            source.length > info.plaintextSize - source.offset) {
            throw ChurFailure(ChurStatus.INVALID_INPUT, "private playback resource bounds")
        }
        size = source.length
    }

    private fun checkGeneration() {
        if (generation == null || (vault.state.value as? VaultState.Unlocked)?.generation != generation) {
            retirement.retire()
            throw ChurFailure(ChurStatus.SESSION_EXPIRED, "private playback session")
        }
    }

    private fun readCached(offset: Long, length: Int): ByteArray {
        checkGeneration()
        if (cachedOffset < 0 || offset < cachedOffset || offset >= cachedOffset + cachedBytes.size) {
            cachedBytes.fill(0)
            cachedBytes = ByteArray(0)
            cachedOffset = -1L
            val aligned = offset / 1_048_576L * 1_048_576L
            val bytes = vault.readLeased(reader, source.offset + aligned, minOf(1_048_576L, size - aligned).toInt())
            try { checkGeneration() } catch (failure: Throwable) { bytes.fill(0); throw failure }
            cachedOffset = aligned
            cachedBytes = bytes
        }
        val start = (offset - cachedOffset).toInt()
        if (start !in cachedBytes.indices) throw ChurFailure(ChurStatus.OBJECT_INCOMPLETE, "private playback cached range")
        return cachedBytes.copyOfRange(start, minOf(cachedBytes.size, start + length))
    }

}

internal class IosPlaybackReaderRetirement(
    private val queue: dispatch_queue_t,
    private val closeReader: () -> Unit,
) {
    private val retired = MutableStateFlow(false)
    val terminal: Boolean get() = retired.value

    fun retire() {
        if (retired.compareAndSet(expect = false, update = true)) {
            dispatch_async(queue) { closeReader() }
        }
    }
}

internal fun utTypeOf(contentType: String): String? =
    UTType.typeWithMIMEType(contentType)?.identifier

private val loaderQueue = dispatch_queue_create("dev.po4yka.chur.resource-loader", null)

private fun ByteArray.toNSData(): NSData = usePinned { pinned ->
    NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
}

internal fun iosVideoPlaybackSupportProblem(item: AVPlayerItem): PlaybackProblem? =
    if (item.status == AVPlayerItemStatusReadyToPlay && !item.asset.playable) PlaybackProblem.UNSUPPORTED else null

internal fun iosNativePlaybackProblem(error: NSError?): PlaybackProblem =
    if (error != null && error.domain == AVFoundationErrorDomain &&
        (error.code == AVErrorDecoderNotFound || error.code == AVErrorFileFormatNotRecognized)
    ) PlaybackProblem.UNSUPPORTED else PlaybackProblem.UNAVAILABLE

internal fun iosReaderPlaybackError(status: ChurStatus): NSError = NSError(
    domain = "dev.po4yka.chur.playback",
    code = status.value.toLong(),
    userInfo = mapOf(NSLocalizedDescriptionKey to "Private playback could not read the media."),
)
