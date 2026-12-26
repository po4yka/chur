package dev.po4yka.chur.app.vault

import dev.po4yka.chur.ffi.ReaderHandle
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.DefaultTrackNameProvider
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TimeBar
import kotlinx.coroutines.delay
import dev.po4yka.chur.app.R
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.ViewerColors
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.vault.VaultRepository
import kotlinx.coroutines.runBlocking

@androidx.annotation.OptIn(UnstableApi::class)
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

@androidx.annotation.OptIn(UnstableApi::class)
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
    val context = LocalContext.current
    val audio = source.contentType.startsWith("audio/")
    val accessibility = remember(context) { checkNotNull(context.getSystemService(AccessibilityManager::class.java)) }
    var exploring by remember(accessibility) { mutableStateOf(accessibility.isTouchExplorationEnabled) }
    DisposableEffect(accessibility) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { exploring = it }
        accessibility.addTouchExplorationStateChangeListener(listener)
        onDispose { accessibility.removeTouchExplorationStateChangeListener(listener) }
    }
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val showTimeoutMs = if (controlsPinned || exploring || keyboard) {
        0
    } else {
        accessibility.getRecommendedTimeoutMillis(
            PlayerControlView.DEFAULT_SHOW_TIMEOUT_MS,
            AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_ICONS,
        )
    }
    var attempt by remember(source.objectId, source.kind, source.offset) { mutableIntStateOf(0) }
    val player = remember(source.objectId, source.kind, source.plaintextSize, source.offset, source.length, attempt) {
        val factory = ChurDataSource.Factory(source)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(ProgressiveMediaSource.Factory(factory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(
                        if (source.contentType.startsWith("video/")) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC,
                    )
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setMediaItem(
                    MediaItem.Builder()
                        .setMimeType(mimeTypeOf(source.contentType))
                        .setUri(ChurDataSource.URI)
                        .build(),
                )
                prepare()
            }
    }
    var resumeApplied by remember(player) { mutableStateOf(false) }
    LaunchedEffect(player, timeline.initialPositionMs) {
        val saved = timeline.resumePositionMs() ?: return@LaunchedEffect
        while (player.playbackState != Player.STATE_READY && player.playerError == null) delay(100)
        val resume = videoResumePosition(saved, player.duration)
        if (player.playerError == null && resume > 0 && player.duration > 0) {
            player.seekTo(resume)
            repeat(100) { if (kotlin.math.abs(player.currentPosition - resume) > 750) delay(100) }
        }
        resumeApplied = true
    }
    LaunchedEffect(player, resumeApplied) {
        if (!resumeApplied) return@LaunchedEffect
        while (true) {
            timeline.sample(player.currentPosition, player.duration)
            delay(500)
        }
    }
    var diagnostic by remember(player) { mutableStateOf(androidPlaybackDiagnostic(player.playerError, player.currentTracks)) }
    val problem = diagnostic?.problem
    val failed = problem != null
    var buffering by remember(player) { mutableStateOf(player.playbackState == Player.STATE_BUFFERING) }
    var requested by remember(player) { mutableStateOf(player.playWhenReady) }
    val waiting = buffering && requested && !failed
    var covered by remember(player) { mutableStateOf(true) }
    val posterShown = !audio && covered && poster != null && !failed
    var started by remember(player) { mutableStateOf(false) }
    val autoShow = controlsVisible || started || failed
    var controllerShown by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        val frames = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                covered = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (resumeApplied && playbackState == Player.STATE_ENDED) { timeline.sample(player.currentPosition, player.duration); timeline.flush() }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                requested = playWhenReady
                if (resumeApplied && !playWhenReady) { timeline.sample(player.currentPosition, player.duration); timeline.flush() }
                if (playWhenReady) {
                    covered = false
                    started = true
                }
            }

            override fun onPlayerErrorChanged(error: PlaybackException?) {
                diagnostic = androidPlaybackDiagnostic(error, player.currentTracks)
            }

            override fun onTracksChanged(tracks: Tracks) {
                diagnostic = androidPlaybackDiagnostic(player.playerError, tracks)
            }
        }
        player.addListener(frames)
        onDispose {
            player.removeListener(frames)
            if (resumeApplied) { timeline.sample(player.currentPosition, player.duration); timeline.flush() }
            player.release()
        }
    }
    val reportControls by rememberUpdatedState(onControlsVisibleChange)
    var options by remember(player) { mutableStateOf<PlaybackOptions?>(null) }
    val openOptions by rememberUpdatedState<(PlaybackOptions) -> Unit> { menu ->
        options = menu
        onControlsVisibleChange(true)
    }
    LaunchedEffect(problem, waiting) {
        if (problem != null) player.pause()
        if (problem != null || waiting) reportControls(true)
    }
    val shown = controllerShown
    val seenTouches = remember(player) { intArrayOf(touches) }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    Box(modifier = modifier) {
        if (audio) AudioArtwork(poster, Modifier.fillMaxSize(), controlsPadding)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                (LayoutInflater.from(it).inflate(
                    if (audio) R.layout.chur_audio_player else R.layout.chur_video_player, null,
                ) as PlayerView).apply {
                    if (audio) {
                        artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_OFF
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    setShowPreviousButton(false)
                    setShowNextButton(false)
                    setShowSubtitleButton(true)
                    controllerAutoShow = autoShow
                    setControllerAnimationEnabled(false)
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility ->
                            controllerShown = visibility == View.VISIBLE
                            if (useController) reportControls(controllerShown)
                        },
                    )
                    this.player = player
                    (findViewById<View>(androidx.media3.ui.R.id.exo_progress) as? TimeBar)?.addListener(object : TimeBar.OnScrubListener {
                        override fun onScrubStart(timeBar: TimeBar, position: Long) { timeline.scrub(position, player.duration, true) }
                        override fun onScrubMove(timeBar: TimeBar, position: Long) { timeline.scrub(position, player.duration, true) }
                        override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) { timeline.scrub(position, player.duration, false) }
                    })
                    listOf(
                        androidx.media3.ui.R.id.exo_settings to PlaybackOptions.SETTINGS,
                        androidx.media3.ui.R.id.exo_playback_speed to PlaybackOptions.SPEED,
                        androidx.media3.ui.R.id.exo_audio_track to PlaybackOptions.AUDIO,
                        androidx.media3.ui.R.id.exo_subtitle to PlaybackOptions.TEXT,
                    ).forEach { (id, menu) ->
                        findViewById<View>(id)?.setOnClickListener { openOptions(menu) }
                    }
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                val controls = (0 until view.childCount).map(view::getChildAt).filterIsInstance<PlayerControlView>()
                with(density) {
                    controls.firstOrNull()?.setPadding(
                        controlsPadding.calculateLeftPadding(direction).roundToPx(),
                        controlsPadding.calculateTopPadding().roundToPx(),
                        controlsPadding.calculateRightPadding(direction).roundToPx(),
                        controlsPadding.calculateBottomPadding().roundToPx(),
                    )
                }
                val couldShow = view.useController && view.controllerAutoShow
                view.useController = !posterShown && !failed
                view.importantForAccessibility = if (posterShown || failed) {
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                } else {
                    View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                }
                val timeout = if (waiting || options != null) 0 else showTimeoutMs
                val changed = view.controllerAutoShow != autoShow || view.controllerShowTimeoutMs != timeout
                val touched = seenTouches[0] != touches
                seenTouches[0] = touches
                view.controllerAutoShow = autoShow
                if (view.controllerShowTimeoutMs != timeout) view.controllerShowTimeoutMs = timeout
                val stopped = player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED
                if (controlsVisible && (changed || !shown || touched)) {
                    view.showController()
                } else if (!controlsVisible && shown) {
                    view.hideController()
                } else if (!controlsVisible && !couldShow && view.useController && autoShow && stopped) {
                    view.showController()
                }
            },
            onRelease = {
                it.setControllerVisibilityListener(null as PlayerView.ControllerVisibilityListener?)
                it.player = null
            },
        )
        options?.let { menu ->
            Box(Modifier.align(Alignment.BottomEnd).padding(controlsPadding)) {
                PlaybackOptionsMenu(player, menu, onMenu = { options = it }, onDismiss = { options = null })
            }
        }
        if (posterShown && poster != null) PlayerPoster(poster, onPlay = { player.play() })
        if (waiting) {
            Text("Loading playback…", color = ViewerColors.content,
                modifier = Modifier.align(Alignment.TopCenter).padding(controlsPadding).padding(ChurSpacing.gutter)
                    .background(ViewerColors.chromeScrim).semantics { liveRegion = LiveRegionMode.Polite })
        }
        TimelinePreview(timeline, Modifier.align(Alignment.Center).padding(controlsPadding))
        diagnostic?.let {
            PlaybackProblemPanel(it, source.onVerify,
                Modifier.align(Alignment.Center).padding(controlsPadding), onExport = source.onExport,
                onRetry = { attempt += 1 }, onViewCopy = onViewCopy)
        }
    }
}

private enum class PlaybackOptions { SETTINGS, SPEED, AUDIO, TEXT }

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlaybackOptionsMenu(player: Player, menu: PlaybackOptions, onMenu: (PlaybackOptions) -> Unit, onDismiss: () -> Unit) {
    var revision by remember(player) { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { revision++ }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val resources = LocalContext.current.resources
    val names = remember(resources) { DefaultTrackNameProvider(resources) }
    val tracks = remember(player, revision) { player.currentTracks }
    val parameters = remember(player, revision) { player.trackSelectionParameters }
    fun choices(type: Int) = tracks.groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { index -> group.isTrackSupported(index) &&
            group.getTrackFormat(index).selectionFlags and C.SELECTION_FLAG_FORCED == 0 }
            .map { index -> Triple(group, index, names.getTrackName(group.getTrackFormat(index))) }
    }
    androidx.compose.runtime.key(menu) {
        PrivateDropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            when (menu) {
                PlaybackOptions.SETTINGS -> {
                    DropdownMenuItem(text = { Text("Playback speed") }, onClick = { onMenu(PlaybackOptions.SPEED) })
                    DropdownMenuItem(text = { Text("Audio tracks") }, onClick = { onMenu(PlaybackOptions.AUDIO) })
                    DropdownMenuItem(text = { Text("Subtitles") }, onClick = { onMenu(PlaybackOptions.TEXT) })
                }
                PlaybackOptions.SPEED -> {
                    val labels = resources.getStringArray(androidx.media3.ui.R.array.exo_controls_playback_speeds)
                    val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                    speeds.forEachIndexed { index, speed ->
                        DropdownMenuItem(text = { Text(labels[index]) },
                            modifier = Modifier.testTag("playback-speed-${(speed * 100).toInt()}")
                                .semantics { selected = player.playbackParameters.speed == speed },
                            onClick = { player.setPlaybackSpeed(speed); onDismiss() })
                    }
                }
                PlaybackOptions.AUDIO, PlaybackOptions.TEXT -> {
                    val type = if (menu == PlaybackOptions.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
                    val choices = choices(type)
                    val automatic = resources.getString(if (type == C.TRACK_TYPE_AUDIO)
                        androidx.media3.ui.R.string.exo_track_selection_auto else androidx.media3.ui.R.string.exo_track_selection_none)
                    DropdownMenuItem(text = { Text(automatic) },
                        modifier = Modifier.testTag(if (type == C.TRACK_TYPE_AUDIO) "playback-audio-auto" else "playback-text-none")
                            .semantics { selected = if (type == C.TRACK_TYPE_AUDIO)
                                choices.none { parameters.overrides.containsKey(it.first.mediaTrackGroup) }
                                else choices.none { it.first.isTrackSelected(it.second) } },
                        onClick = {
                            val builder = parameters.buildUpon().clearOverridesOfType(type)
                            if (type == C.TRACK_TYPE_AUDIO) builder.setTrackTypeDisabled(type, false)
                            else builder.setIgnoredTextSelectionFlags(C.SELECTION_FLAG_FORCED.inv())
                                .setPreferredTextLanguage(null).setPreferredTextRoleFlags(0)
                            player.trackSelectionParameters = builder.build()
                            onDismiss()
                        })
                    choices.forEachIndexed { index, (group, track, label) ->
                        DropdownMenuItem(text = { Text(label) },
                            modifier = Modifier.testTag("playback-${if (type == C.TRACK_TYPE_AUDIO) "audio" else "text"}-track-$index")
                                .semantics { selected = parameters.overrides.containsKey(group.mediaTrackGroup) && group.isTrackSelected(track) },
                            onClick = {
                                player.trackSelectionParameters = parameters.buildUpon()
                                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track))
                                    .setTrackTypeDisabled(type, false).build()
                                onDismiss()
                            })
                    }
                }
            }
            if (menu != PlaybackOptions.SETTINGS) {
                DropdownMenuItem(text = { Text("Back to playback settings") }, onClick = { onMenu(PlaybackOptions.SETTINGS) })
            }
        }
    }
}

internal fun playbackProblem(error: PlaybackException): PlaybackProblem {
    var cause: Throwable? = error
    while (cause != null) {
        if (cause is ChurFailure) return playbackProblem(cause.status)
        cause = cause.cause
    }
    return if (error.errorCode in 2000..2999) PlaybackProblem.UNAVAILABLE else PlaybackProblem.UNSUPPORTED
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun playbackProblem(error: PlaybackException?, tracks: Tracks): PlaybackProblem? {
    if (error != null) return playbackProblem(error)
    return if (listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO).any { type ->
        tracks.containsType(type) && !tracks.isTypeSupported(type, true)
    }) PlaybackProblem.UNSUPPORTED else null
}

private fun mimeTypeOf(contentType: String): String = when (contentType) {
    "audio/mp4", "audio/m4a" -> MimeTypes.AUDIO_MP4
    "audio/wav", "audio/x-wav" -> MimeTypes.AUDIO_WAV
    "video/quicktime" -> MimeTypes.VIDEO_MP4
    else -> contentType
}

@UnstableApi
private class ChurDataSource(private val source: PlaybackSource) : DataSource {

    private val vault: VaultRepository get() = source.vault
    private var reader = ReaderHandle.None
    private var position = 0L
    private var remaining = 0L
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) {
    }

    override fun open(dataSpec: DataSpec): Long {
        close()
        try {
            reader = runBlocking { vault.leaseReader(source.objectId, source.kind) }
            val info = vault.readerContentInfo(reader)
            if (!info.complete || !info.byteRangeSupported) {
                throw DataSourceException(
                    java.io.IOException("the object is not complete"),
                    DataSourceException.POSITION_OUT_OF_RANGE,
                )
            }
            if (source.offset < 0 || source.length < 0 || source.offset > info.plaintextSize ||
                source.length > info.plaintextSize - source.offset) {
                throw DataSourceException(DataSourceException.POSITION_OUT_OF_RANGE)
            }
            position = dataSpec.position
            val available = source.length - position
            if (available < 0) {
                throw DataSourceException(DataSourceException.POSITION_OUT_OF_RANGE)
            }
            remaining = if (dataSpec.length == androidx.media3.common.C.LENGTH_UNSET.toLong()) {
                available
            } else {
                minOf(dataSpec.length, available)
            }
            opened = true
            return remaining
        } catch (failure: ChurFailure) {
            release()
            throw DataSourceException(java.io.IOException(failure), failure.status.value)
        } catch (failure: Exception) {
            release()
            throw failure
        }
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return androidx.media3.common.C.RESULT_END_OF_INPUT
        val take = minOf(length.toLong(), remaining).toInt()
        val bytes = try {
            vault.readLeased(reader, source.offset + position, take)
        } catch (failure: ChurFailure) {
            throw DataSourceException(java.io.IOException(failure), failure.status.value)
        }
        if (bytes.isEmpty()) return androidx.media3.common.C.RESULT_END_OF_INPUT
        val count = bytes.size
        try {
            bytes.copyInto(target, offset)
        } finally {
            bytes.fill(0)
        }
        position += count
        remaining -= count
        return count
    }

    override fun getUri(): Uri? = if (opened) URI else null

    override fun close() {
        if (opened || reader != ReaderHandle.None) release()
    }

    private fun release() {
        if (reader != ReaderHandle.None) {
            vault.releaseReader(reader)
            reader = ReaderHandle.None
        }
        opened = false
        position = 0
        remaining = 0
    }

    class Factory(private val source: PlaybackSource) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChurDataSource(source)
    }

    companion object {
        val URI: Uri = Uri.parse("chur://vault/object")
    }
}
