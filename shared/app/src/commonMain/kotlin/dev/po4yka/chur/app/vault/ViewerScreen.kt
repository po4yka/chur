package dev.po4yka.chur.app.vault

import dev.po4yka.chur.app.publicshell.utilityText
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.po4yka.chur.app.ActiveOperation
import dev.po4yka.chur.app.Notice
import dev.po4yka.chur.app.theme.BackGlyph
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.DeleteGlyph
import dev.po4yka.chur.app.theme.DiagnosticTextStyle
import dev.po4yka.chur.app.theme.ExportGlyph
import dev.po4yka.chur.app.theme.FavoriteGlyph
import dev.po4yka.chur.app.theme.FavoriteFilledGlyph
import dev.po4yka.chur.app.theme.LocalChurMotion
import dev.po4yka.chur.app.theme.ViewerColors
import dev.po4yka.chur.ffi.ObjectDetail
import dev.po4yka.chur.ffi.ObjectProjection
import kotlin.math.min

@Composable
fun ViewerScreen(
    projection: ObjectProjection,
    pages: List<ObjectProjection>,
    thumbnails: Map<String, ImageBitmap>,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    onSettled: (ObjectProjection) -> Unit,
    detail: ObjectDetail?,
    preview: ImageBitmap?,
    showDetail: Boolean,
    chromeVisible: Boolean,
    onToggleChrome: () -> Unit,
    onTouch: () -> Unit = {},
    onBack: () -> Unit,
    onLock: () -> Unit,
    onPanic: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEditTags: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    trashOpen: Boolean = false,
    onRestore: () -> Unit = {},
    onToggleDetail: () -> Unit,
    player: (@Composable (Modifier, PaddingValues) -> Unit)? = null,
    document: (@Composable (Modifier, PaddingValues) -> Unit)? = null,
    waveform: ByteArray? = null,
    operation: ActiveOperation? = null,
    onCancelOperation: () -> Unit = {},
    notice: Notice? = null,
    onNoticeShown: (Long) -> Unit = {},
    stillState: ViewerStillState = if (preview != null) ViewerStillState.Ready else ViewerStillState.Loading,
    onVerifyStill: (() -> Unit)? = null,
    onZoomChanged: (Boolean) -> Unit = {},
    animation: (@Composable (Modifier) -> Unit)? = null,
    nativeControls: Boolean = false,
) {
    val topInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val bottomInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    val toggleChrome by rememberUpdatedState(onToggleChrome)
    val touch by rememberUpdatedState(onTouch)
    val zoom = remember(projection.id) { mutableStateOf(ViewerZoom()) }
    val zoomed by remember(zoom) { derivedStateOf { zoom.value.zoomed } }
    LaunchedEffect(zoomed) { onZoomChanged(zoomed) }
    val photo = projection.mediaKind == MEDIA_CLASS_IMAGE
    val documentMode = projection.mediaKind == MEDIA_CLASS_FILE && player == null
    val visibleChrome = chromeVisible || documentMode
    val chromeFadeMillis = LocalChurMotion.current.stateDurationMillis
    val mediaDurationMillis = LocalChurMotion.current.mediaDurationMillis
    val mediaOpacity = remember { Animatable(0f) }
    LaunchedEffect(mediaDurationMillis) {
        mediaOpacity.animateTo(1f, tween(mediaDurationMillis))
    }
    val still by rememberUpdatedState(preview ?: thumbnails[projection.id])
    var chromeTop by remember { mutableIntStateOf(0) }
    var chromeBottom by remember { mutableIntStateOf(0) }
    val controlsPadding = if (nativeControls) WindowInsets.safeDrawing.asPaddingValues() else
        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
            .add(WindowInsets(top = chromeTop, bottom = chromeBottom))
            .asPaddingValues()
    val detailTop = controlsPadding.calculateTopPadding()
    val detailBottom = controlsPadding.calculateBottomPadding()
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(ViewerColors.canvas)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touch()
                }
            }
            .then(if (documentMode) Modifier else Modifier.pointerInput(zoom, photo) {
                val zoomAt: (Offset) -> Unit = { tap ->
                    still?.let { zoom.value = zoom.value.doubleTapped(tap, it.size(), size.toSize()) }
                }
                detectTapGestures(onTap = { toggleChrome() }, onDoubleTap = zoomAt.takeIf { photo })
            }
            .pointerInput(Unit) { detectVerticalDragGestures { change, _ -> change.consume() } }),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = mediaOpacity.value }
                .then(if (documentMode) Modifier else Modifier.semantics {
                contentDescription = tileLabel(projection)
                onClick(label = if (chromeVisible) utilityText("Hide controls", "Скрыть элементы управления") else utilityText("Show controls", "Показать элементы управления")) {
                    toggleChrome()
                    true
                }
            }),
        ) {
            ViewerPager(
                pages = pages,
                viewing = projection,
                canLoadMore = canLoadMore,
                onLoadMore = onLoadMore,
                onSettled = onSettled,
                userScrollEnabled = !zoomed && !documentMode,
                modifier = Modifier.fillMaxSize(),
            ) { page, settled ->
                if (settled && documentMode) {
                    if (document != null) document(Modifier.fillMaxSize(), controlsPadding)
                    else DocumentFallback(page, detail, utilityText("This file has no internal preview.", "Предпросмотр этого файла недоступен."), Modifier.fillMaxSize(), controlsPadding)
                } else if (settled) {
                    ViewerMedia(preview ?: thumbnails[page.id], player, controlsPadding, waveform, zoom.takeIf { photo },
                        audio = page.mediaKind == MEDIA_CLASS_AUDIO, stillState = stillState, onVerifyStill = onVerifyStill,
                        onInteraction = { touch() }, animation = animation)
                } else {
                    thumbnails[page.id]?.let { ViewerMedia(it, player = null, controlsPadding = controlsPadding, waveform = null,
                        audio = page.mediaKind == MEDIA_CLASS_AUDIO) }
                }
            }
        }

        if (!nativeControls) AnimatedVisibility(
            visible = visibleChrome,
            modifier = Modifier.align(Alignment.TopStart),
            enter = fadeIn(tween(chromeFadeMillis)),
            exit = fadeOut(tween(chromeFadeMillis)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { chromeTop = it.height }
                    .background(ViewerColors.chromeScrim)
                    .windowInsetsPadding(topInsets)
                    .padding(ChurSpacing.two),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(BackGlyph, contentDescription = utilityText("Back", "Назад"), tint = ViewerColors.content)
                }
                Box(modifier = Modifier.weight(1f))
                TextButton(onClick = onToggleDetail, modifier = Modifier.padding(end = ChurSize.target)) {
                    Text(
                        if (showDetail) utilityText("Hide info", "Скрыть сведения") else utilityText("Info", "Сведения"),
                        color = ViewerColors.content,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        if (!nativeControls) Box(
            Modifier.align(Alignment.TopEnd).windowInsetsPadding(topInsets)
                .padding(ChurSpacing.two).background(ViewerColors.chromeScrim),
        ) {
            LockControl(onLock = onLock, onPanic = onPanic, tint = ViewerColors.content)
        }
        if (!nativeControls) AnimatedVisibility(
            visible = visibleChrome,
            modifier = Modifier.align(Alignment.BottomStart),
            enter = fadeIn(tween(chromeFadeMillis)),
            exit = fadeOut(tween(chromeFadeMillis)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { chromeBottom = it.height }
                    .background(ViewerColors.chromeScrim)
                    .windowInsetsPadding(bottomInsets)
                    .padding(ChurSpacing.two),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!trashOpen) IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (projection.favorite) FavoriteFilledGlyph else FavoriteGlyph,
                        contentDescription = if (projection.favorite) utilityText("Remove favourite", "Убрать из избранного") else utilityText("Favourite", "Добавить в избранное"),
                        tint = ViewerColors.content,
                    )
                }
                if (!trashOpen) TextButton(onClick = onEditTags) {
                    Text(utilityText("Tags", "Метки"), color = ViewerColors.content,
                        style = MaterialTheme.typography.labelLarge)
                }
                if (!trashOpen) IconButton(onClick = onExport, enabled = operation == null) {
                    Icon(ExportGlyph, contentDescription = utilityText("Export", "Экспорт"), tint = ViewerColors.content)
                }
                if (trashOpen) TextButton(onClick = onRestore) {
                    Text(utilityText("Restore", "Восстановить"), color = ViewerColors.content)
                }
                IconButton(onClick = onDelete) {
                    Icon(DeleteGlyph, contentDescription = if (trashOpen) utilityText("Delete permanently", "Удалить навсегда") else utilityText("Move to Trash", "Переместить в корзину"),
                        tint = ViewerColors.content)
                }
            }
        }

        if (showDetail && detail != null) {
            ViewerDetailContent(
                detail = detail,
                projection = projection,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(top = detailTop, bottom = detailBottom)
                    .heightIn(max = (maxHeight - detailTop - detailBottom).coerceAtLeast(0.dp)),
            )
        }
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottomInsets).widthIn(max = ChurSize.body)
                .padding(horizontal = ChurSpacing.gutter)
                .padding(bottom = if (nativeControls) ChurSpacing.two else ChurSize.field + ChurSpacing.gutterExpanded),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NoticeHost(notice, onNoticeShown)
            if (operation != null) {
                OperationProgressCard(operation = operation, onCancel = onCancelOperation)
            }
        }
    }
}

@Composable
private fun ViewerMedia(
    preview: ImageBitmap?,
    player: (@Composable (Modifier, PaddingValues) -> Unit)?,
    controlsPadding: PaddingValues,
    waveform: ByteArray?,
    zoom: MutableState<ViewerZoom>? = null,
    audio: Boolean = false,
    stillState: ViewerStillState = ViewerStillState.Ready,
    onVerifyStill: (() -> Unit)? = null,
    onInteraction: () -> Unit = {},
    animation: (@Composable (Modifier) -> Unit)? = null,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (player != null) {
            player(Modifier.fillMaxSize(), controlsPadding)
            if (audio && waveform != null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(controlsPadding).padding(top = ChurSpacing.two),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    WaveformStrip(record = waveform, color = ViewerColors.content,
                        modifier = Modifier.background(ViewerColors.chromeScrim))
                }
            }
        } else if (audio) {
            AudioArtwork(preview, Modifier.fillMaxSize(), controlsPadding)
        } else if (preview != null && zoom != null) {
            ZoomableStill(preview, zoom, onInteraction, animation)
        } else if (preview != null) {
            Image(
                bitmap = preview,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (stillState == ViewerStillState.Loading) utilityText("Decrypting", "Расшифровка…") else utilityText("Preview unavailable", "Предпросмотр недоступен"),
                        color = ViewerColors.content,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (stillState == ViewerStillState.Unavailable && onVerifyStill != null) {
                        TextButton(onClick = onVerifyStill) {
                            Text(utilityText("Verify files", "Проверить файлы"), color = ViewerColors.content)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableStill(
    still: ImageBitmap,
    zoom: MutableState<ViewerZoom>,
    onInteraction: () -> Unit,
    animation: (@Composable (Modifier) -> Unit)? = null,
) {
    var viewer by remember { mutableStateOf(Size.Zero) }
    LaunchedEffect(still) {
        zoom.value = zoom.value.normalized(still.size(), viewer)
    }
    fun update(next: ViewerZoom): Boolean {
        if (next == zoom.value) return false
        zoom.value = next
        onInteraction()
        return true
    }
    fun scaleTo(scale: Float): Boolean = update(zoom.value.transformed(
        viewer.center, scale.coerceIn(1f, MAX_ZOOM) / zoom.value.scale, Offset.Zero, still.size(), viewer))
    fun pan(direction: Offset): Boolean = update(zoom.value.transformed(
        viewer.center, 1f, Offset(direction.x * viewer.width / 4, direction.y * viewer.height / 4), still.size(), viewer))
    val transform = rememberTransformableState { centroid, zoomChange, pan, _ ->
        zoom.value = zoom.value.transformed(centroid, zoomChange, pan, still.size(), viewer)
    }
    val imageModifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                viewer = it.toSize()
                zoom.value = zoom.value.normalized(still.size(), viewer)
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.Equals, Key.Plus -> scaleTo(zoom.value.scale + 0.5f)
                    Key.Minus -> scaleTo(zoom.value.scale - 0.5f)
                    Key.Zero, Key.MoveHome -> update(ViewerZoom())
                    Key.DirectionLeft -> pan(Offset(1f, 0f))
                    Key.DirectionRight -> pan(Offset(-1f, 0f))
                    Key.DirectionUp -> pan(Offset(0f, 1f))
                    Key.DirectionDown -> pan(Offset(0f, -1f))
                    else -> false
                }
            }
            .focusable()
            .semantics {
                contentDescription = utilityText("Photo", "Фото")
                val percentage = (zoom.value.scale * 100).toInt()
                stateDescription = utilityText("Zoom $percentage%", "Масштаб $percentage%")
                progressBarRangeInfo = ProgressBarRangeInfo(zoom.value.scale, 1f..MAX_ZOOM)
                setProgress { scaleTo(it) }
                customActions = buildList {
                    if (zoom.value.scale < MAX_ZOOM) add(CustomAccessibilityAction(utilityText("Zoom in", "Увеличить")) { scaleTo(zoom.value.scale + 0.5f) })
                    if (zoom.value.zoomed) {
                        add(CustomAccessibilityAction(utilityText("Zoom out", "Уменьшить")) { scaleTo(zoom.value.scale - 0.5f) })
                        add(CustomAccessibilityAction(utilityText("Reset zoom", "Сбросить масштаб")) { update(ViewerZoom()) })
                        add(CustomAccessibilityAction(utilityText("Pan left", "Сдвинуть влево")) { pan(Offset(1f, 0f)) })
                        add(CustomAccessibilityAction(utilityText("Pan right", "Сдвинуть вправо")) { pan(Offset(-1f, 0f)) })
                        add(CustomAccessibilityAction(utilityText("Pan up", "Сдвинуть вверх")) { pan(Offset(0f, 1f)) })
                        add(CustomAccessibilityAction(utilityText("Pan down", "Сдвинуть вниз")) { pan(Offset(0f, -1f)) })
                    }
                }
            }
            .transformable(transform, canPan = { zoom.value.zoomed })
            .graphicsLayer {
                val now = zoom.value
                scaleX = now.scale
                scaleY = now.scale
                translationX = now.offset.x
                translationY = now.offset.y
            }
    if (animation != null) animation(imageModifier)
    else Image(bitmap = still, contentDescription = null, contentScale = ContentScale.Fit, modifier = imageModifier)
}

private fun ImageBitmap.size() = Size(width.toFloat(), height.toFloat())

@Immutable
internal data class ViewerZoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    val zoomed: Boolean get() = scale > 1f

    fun transformed(centroid: Offset, zoomChange: Float, pan: Offset, still: Size, viewer: Size): ViewerZoom {
        val next = (scale * zoomChange).coerceIn(1f, MAX_ZOOM)
        val focus = centroid - viewer.center
        val moved = (offset - focus) * (next / scale) + focus + pan
        return ViewerZoom(next, moved).normalized(still, viewer)
    }

    fun normalized(still: Size, viewer: Size): ViewerZoom {
        if (still.width <= 0f || still.height <= 0f || viewer.width <= 0f || viewer.height <= 0f ||
            !scale.isFinite() || !offset.x.isFinite() || !offset.y.isFinite()
        ) return ViewerZoom()
        val next = scale.coerceIn(1f, MAX_ZOOM)
        if (next == 1f) return ViewerZoom()
        val fit = min(viewer.width / still.width, viewer.height / still.height)
        val slackX = ((still.width * fit * next - viewer.width) / 2).coerceAtLeast(0f)
        val slackY = ((still.height * fit * next - viewer.height) / 2).coerceAtLeast(0f)
        return ViewerZoom(next, Offset(offset.x.coerceIn(-slackX, slackX), offset.y.coerceIn(-slackY, slackY)))
    }

    fun doubleTapped(tap: Offset, still: Size, viewer: Size): ViewerZoom =
        if (zoomed) ViewerZoom() else transformed(tap, DOUBLE_TAP_ZOOM, Offset.Zero, still, viewer)
}

internal const val MAX_ZOOM = 5f
internal const val DOUBLE_TAP_ZOOM = 2.5f

@Stable
class ViewerChrome {
    private var hidden by mutableStateOf(false)

    fun visible(pinned: Boolean): Boolean = pinned || !hidden

    fun toggle(pinned: Boolean) {
        if (!pinned) hidden = !hidden
    }

    fun follow(visible: Boolean, pinned: Boolean) {
        if (!pinned) hidden = !visible
    }

    var touches by mutableIntStateOf(0)
        private set

    fun touched() {
        touches++
    }
}

@Composable
fun ViewerDetailContent(
    detail: ObjectDetail,
    projection: ObjectProjection,
    modifier: Modifier = Modifier,
    containerColor: Color = ViewerColors.canvas,
    contentColor: Color = ViewerColors.content,
) {
    Column(
        modifier = modifier
            .fillMaxWidth().wrapContentWidth().widthIn(max = ChurSize.body).fillMaxWidth()
            .background(containerColor)
            .verticalScroll(rememberScrollState())
            .padding(ChurSpacing.gutter),
        verticalArrangement = Arrangement.spacedBy(ChurSpacing.one),
    ) {
        Text(
            text = detail.filename.ifBlank { utilityText("No filename", "Имя файла не указано") },
            color = contentColor,
            style = MaterialTheme.typography.titleMedium,
        )
        if (detail.caption.isNotBlank()) {
            Text(
                detail.caption,
                color = contentColor,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            text = detailFacts(detail),
            color = contentColor,
            style = DiagnosticTextStyle,
        )
        Text(
            text = captureLine(detail),
            color = contentColor,
            style = MaterialTheme.typography.bodySmall,
        )
        val state = PresentedState.of(projection)
        if (state != PresentedState.ORDINARY) {
            Text(state.label, color = contentColor, style = MaterialTheme.typography.bodySmall)
        }
        if (detail.tags.isNotEmpty()) {
            Text(
                detail.tags.joinToString(", ") { it.second },
                color = contentColor,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

internal fun detailFacts(detail: ObjectDetail): String = buildList {
    add(detail.contentType)
    if (detail.width > 0 && detail.height > 0) add("${detail.width} × ${detail.height}")
    if (detail.durationMs > 0) add(durationLabel(detail.durationMs))
    add(humanSize(detail.plaintextSize))
}.joinToString("  ·  ")

internal fun captureLine(detail: ObjectDetail, format: (Long) -> String = ::formatCaptureDate): String =
    if (detail.captureTimeSubstituted) utilityText("No capture date recorded", "Дата съёмки не указана") else {
        val date = format(detail.captureTimeMs)
        utilityText("Captured $date", "Дата съёмки: $date")
    }

internal expect fun formatCaptureDate(epochMs: Long): String

fun humanSize(bytes: Long): String {
    val units = listOf(utilityText("B", "Б"), utilityText("kB", "кБ"), utilityText("MB", "МБ"),
        utilityText("GB", "ГБ"), utilityText("TB", "ТБ"))
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1000 && unit < units.lastIndex) {
        value /= 1000
        unit += 1
    }
    return if (unit == 0) {
        "${bytes} ${units[0]}"
    } else {
        val rounded = ((value * 10).toLong()) / 10.0
        val number = rounded.toString()
        "${utilityText(number, number.replace('.', ','))} ${units[unit]}"
    }
}
