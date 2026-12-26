package dev.po4yka.chur.app.vault

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import dev.po4yka.chur.app.onboarding.guideTarget
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.IntegrityGlyph
import dev.po4yka.chur.app.theme.FileGlyph
import dev.po4yka.chur.app.theme.AudioGlyph
import dev.po4yka.chur.app.theme.ChurPage
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.LocalChurMotion
import dev.po4yka.chur.app.theme.PrimaryAction
import dev.po4yka.chur.app.theme.PrivateBoundaryMark
import dev.po4yka.chur.app.theme.gridGeometry
import dev.po4yka.chur.app.theme.pageGrid
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.ObjectProjection

data class LibraryTile(
    val projection: ObjectProjection,
    val thumbnail: ImageBitmap?,
    val selected: Boolean = false,
    val thumbnailConcealed: Boolean = false,
)

enum class PresentedState(private val englishLabel: String, private val russianLabel: String) {
    ORDINARY("", ""),

    VERIFICATION_RECOMMENDED("Verification recommended", "Рекомендуется проверка"),

    VERIFYING("Verifying", "Проверяется"),

    VERIFIED("Verified", "Проверено"),

    INCOMPLETE("Incomplete", "Неполные данные"),

    QUARANTINED("Quarantined", "В карантине"),

    UNSUPPORTED("Unsupported format", "Неподдерживаемый формат"),

    MIGRATION_REQUIRED("Migration required", "Требуется обновление формата"),

    CORRUPT("Corrupt", "Повреждено"),
    ;

    val label: String get() = utilityText(englishLabel, russianLabel)

    companion object {
        fun of(projection: ObjectProjection): PresentedState = when (projection.state) {
            STATE_CORRUPT -> CORRUPT
            STATE_ACTIVE, STATE_TRASHED -> when (projection.integritySummary) {
                INTEGRITY_UNVERIFIED, INTEGRITY_RANGE_VERIFIED -> VERIFICATION_RECOMMENDED
                INTEGRITY_VERIFYING -> VERIFYING
                INTEGRITY_COMPLETE_VERIFIED -> ORDINARY
                INTEGRITY_INCOMPLETE -> INCOMPLETE
                INTEGRITY_QUARANTINED -> QUARANTINED
                INTEGRITY_UNSUPPORTED -> UNSUPPORTED
                INTEGRITY_MIGRATION_REQUIRED -> MIGRATION_REQUIRED
                else -> ORDINARY
            }
            else -> CORRUPT
        }

        private const val STATE_ACTIVE = 1
        private const val STATE_CORRUPT = 4
        private const val STATE_TRASHED = 6
        private const val INTEGRITY_UNVERIFIED = 1
        private const val INTEGRITY_VERIFYING = 2
        private const val INTEGRITY_RANGE_VERIFIED = 3
        private const val INTEGRITY_COMPLETE_VERIFIED = 4
        private const val INTEGRITY_INCOMPLETE = 5
        private const val INTEGRITY_QUARANTINED = 6
        private const val INTEGRITY_UNSUPPORTED = 7
        private const val INTEGRITY_MIGRATION_REQUIRED = 8
    }
}

enum class StateSeverity {
    NONE,

    WARNING,

    ERROR,
}

fun severityOf(state: PresentedState): StateSeverity = when (state) {
    PresentedState.ORDINARY -> StateSeverity.NONE
    PresentedState.CORRUPT -> StateSeverity.ERROR
    else -> StateSeverity.WARNING
}

enum class ContentView { GRID, LIST }

@Composable
fun ContentViewToggle(view: ContentView, onChange: (ContentView) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth().padding(horizontal = ChurSpacing.gutter)) {
    val colors = LocalChurColors.current
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
        ContentView.entries.forEach { choice ->
            val active = view == choice
            TextButton(onClick = { onChange(choice) }, modifier = Modifier.semantics { selected = active },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (active) colors.accent else colors.inkMuted)) {
                Text(utilityText(
                    "${if (active) "✓ " else ""}${if (choice == ContentView.GRID) "Grid" else "List"}",
                    "${if (active) "✓ " else ""}${if (choice == ContentView.GRID) "Сетка" else "Список"}",
                ))
            }
        }
    }
}

@Composable
fun MediaBrowser(
    tiles: List<LibraryTile>,
    view: ContentView,
    onOpen: (ObjectProjection) -> Unit,
    onToggleSelection: (ObjectProjection) -> Unit,
    onMove: ((ObjectProjection, ObjectProjection?) -> Unit)? = null,
    albumTargets: List<AlbumSummary> = emptyList(),
    onDropIntoAlbum: ((List<ObjectProjection>, AlbumSummary?) -> Unit)? = null,
    onLoadMore: (() -> Unit)? = null,
    onVisibleMediaChanged: (Set<String>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalChurColors.current
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    val albumTargetBounds = remember { mutableStateMapOf<String, Rect>() }
    var dragged by remember { mutableStateOf<String?>(null) }
    var dropPoint by remember { mutableStateOf(Offset.Zero) }
    var travelled by remember { mutableStateOf(false) }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var albumDropBounds by remember { mutableStateOf(Rect.Zero) }
    var albumTrayViewport by remember { mutableStateOf(Rect.Zero) }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val albumTrayState = rememberLazyListState()
    val currentTiles by rememberUpdatedState(tiles)
    val currentAlbumTargets by rememberUpdatedState(albumTargets)
    val currentMove by rememberUpdatedState(onMove)
    val currentDropIntoAlbum by rememberUpdatedState(onDropIntoAlbum)
    val currentHasMore by rememberUpdatedState(onLoadMore != null)
    val currentView by rememberUpdatedState(view)
    val visibleMediaChanged by rememberUpdatedState(onVisibleMediaChanged)
    LaunchedEffect(view, gridState, listState) {
        androidx.compose.runtime.snapshotFlow {
            if (view == ContentView.GRID) gridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet()
            else listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet()
        }.collect { visibleMediaChanged(it) }
    }
    val currentToggle by rememberUpdatedState(onToggleSelection)
    val haptics = LocalHapticFeedback.current
    val selecting = tiles.any { it.selected }
    val draggedTile = tiles.firstOrNull { it.projection.id == dragged }
    val draggedItems = if (draggedTile?.selected == true) tiles.filter { it.selected }
    else listOfNotNull(draggedTile)
    val hoveredAlbum = albumTargets.firstOrNull { albumTargetBounds[it.id]?.contains(dropPoint) == true }
    val hovered = tiles.takeUnless { albumDropBounds.contains(dropPoint) }?.firstOrNull { it.projection.id != dragged &&
        bounds[it.projection.id]?.contains(dropPoint) == true }
    val after = hovered?.let { target ->
        val rect = bounds[target.projection.id]!!
        if (view == ContentView.GRID) dropPoint.x >= rect.center.x else dropPoint.y >= rect.center.y
    } ?: false
    val placement = if (onMove != null && dragged != null && travelled && hovered != null)
        memberDrop(tiles.map { it.projection.id }, dragged!!, hovered.projection.id,
            after, onLoadMore != null) else null
    DragEdgeScroll(dragged != null && travelled, dropPoint, viewport,
        if (view == ContentView.GRID) gridState else listState,
        if (dragged != null) albumDropBounds else null)
    DragEdgeScroll(dragged != null && travelled && onDropIntoAlbum != null, dropPoint,
        albumTrayViewport, albumTrayState)
    fun toggleSelection(projection: ObjectProjection) {
        if (dragged == null && currentTiles.none { it.selected }) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        currentToggle(projection)
    }
    fun click(tile: LibraryTile) {
        if (dragged == null) onOpen(tile.projection)
        else if (dragged == tile.projection.id) toggleSelection(tile.projection)
    }
    fun reorderActions(tile: LibraryTile): Modifier {
        if (onMove == null) return Modifier
        val index = tiles.indexOfFirst { it.projection.id == tile.projection.id }
        return Modifier.semantics {
            customActions = buildList {
                if (index > 0) add(CustomAccessibilityAction(utilityText("Move earlier", "Переместить ближе к началу")) {
                    onMove(tile.projection, tiles[index - 1].projection)
                    true
                })
                if (index >= 0 && index < tiles.lastIndex &&
                    (index < tiles.lastIndex - 1 || onLoadMore == null)) {
                    add(CustomAccessibilityAction(utilityText("Move later", "Переместить ближе к концу")) {
                        onMove(tile.projection, tiles.getOrNull(index + 2)?.projection)
                        true
                    })
                }
            }
        }
    }
    fun dragModifier(tile: LibraryTile): Modifier =
        Modifier.onGloballyPositioned { bounds[tile.projection.id] = it.boundsInWindow() }
    val dragGestureModifier = Modifier
        .pointerInput(onMove != null, onDropIntoAlbum != null, view) {
            var start = Offset.Zero
            detectDragGesturesAfterLongPress(
                onDragStart = { offset ->
                    val point = viewport.topLeft + offset
                    val source = currentTiles.firstOrNull {
                        bounds[it.projection.id]?.contains(point) == true
                    }
                    if (source != null) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        dragged = source.projection.id
                        dropPoint = point
                        start = point
                        travelled = false
                        albumDropBounds = Rect.Zero
                    }
                },
                onDragEnd = {
                    val visibleTiles = currentTiles
                    val source = visibleTiles.firstOrNull { it.projection.id == dragged }
                    if (source != null && !travelled) {
                        toggleSelection(source.projection)
                    } else if (source != null && currentDropIntoAlbum != null &&
                        albumDropBounds.contains(dropPoint)) {
                        val moved = if (source.selected) visibleTiles.filter { it.selected } else listOf(source)
                        val target = currentAlbumTargets.firstOrNull {
                            albumTargetBounds[it.id]?.contains(dropPoint) == true
                        }
                        currentDropIntoAlbum?.invoke(moved.map { it.projection }, target)
                    } else if (source != null && currentMove != null) {
                        val target = visibleTiles.firstOrNull { it.projection.id != source.projection.id &&
                            bounds[it.projection.id]?.contains(dropPoint) == true }
                        if (target != null) {
                            val rect = bounds[target.projection.id]!!
                            val afterTarget = if (currentView == ContentView.GRID)
                                dropPoint.x >= rect.center.x else dropPoint.y >= rect.center.y
                            val move = memberDrop(visibleTiles.map { it.projection.id }, source.projection.id,
                                target.projection.id, afterTarget, currentHasMore)
                            if (move != null) currentMove?.invoke(source.projection,
                                visibleTiles.firstOrNull { it.projection.id == move.beforeId }?.projection)
                        }
                    }
                    dragged = null
                    albumDropBounds = Rect.Zero
                },
                onDragCancel = { dragged = null; albumDropBounds = Rect.Zero },
                onDrag = { change, amount ->
                    if (dragged != null) {
                        change.consume()
                        dropPoint += amount
                        if ((dropPoint - start).getDistance() > viewConfiguration.touchSlop) travelled = true
                    }
                },
            )
        }
    BoxWithConstraints(modifier = modifier.fillMaxSize()
        .onGloballyPositioned { viewport = it.boundsInWindow() }
        .then(dragGestureModifier)) {
        if (view == ContentView.GRID) {
            ObserveVaultScroll(gridState)
            val geometry = gridGeometry(maxWidth.value.toInt())
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(geometry.columns),
                horizontalArrangement = Arrangement.spacedBy(geometry.gap),
                verticalArrangement = Arrangement.spacedBy(geometry.gap),
                contentPadding = PaddingValues(start = geometry.gap, top = geometry.gap, end = geometry.gap,
                    bottom = geometry.gap + LocalVaultBottomInset.current),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(tiles, key = { _, tile -> tile.projection.id }) { index, tile ->
                    DisposableEffect(tile.projection.id) { onDispose { bounds.remove(tile.projection.id) } }
                    MediaTile(tile, index + 1, selecting, { click(tile) }, { toggleSelection(tile.projection) },
                        dragModifier(tile).then(reorderActions(tile)).then(if (tile == tiles.firstOrNull()) Modifier.guideTarget("open", !selecting) else Modifier).graphicsLayer {
                            if (dragged == tile.projection.id) { scaleX = 1.04f; scaleY = 1.04f; alpha = 0.8f }
                        }, if (hovered?.projection?.id == tile.projection.id && placement != null)
                            if (after) utilityText("Place after", "Поместить после") else utilityText("Place before", "Поместить перед") else null)
                }
                if (onLoadMore != null) item(key = "load-more") {
                    LaunchedEffect(tiles.size) { onLoadMore() }
                    Box(modifier = Modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
                        Text(utilityText("Loading…", "Загрузка…"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
        ObserveVaultScroll(listState)
        val inset = (maxWidth - pageGrid(maxWidth, ChurSize.body).width) / 2
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = inset, top = ChurSpacing.gutter, end = inset,
                    bottom = ChurSpacing.gutter + LocalVaultBottomInset.current),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
        ) {
            listItemsIndexed(tiles, key = { _, tile -> tile.projection.id }) { index, tile ->
                DisposableEffect(tile.projection.id) { onDispose { bounds.remove(tile.projection.id) } }
                MediaRow(tile, index + 1, selecting, { click(tile) }, { toggleSelection(tile.projection) },
                    dragModifier(tile).then(reorderActions(tile)).then(if (tile == tiles.firstOrNull()) Modifier.guideTarget("open", !selecting) else Modifier).graphicsLayer {
                        if (dragged == tile.projection.id) { scaleX = 1.02f; scaleY = 1.02f; alpha = 0.8f }
                    }, if (hovered?.projection?.id == tile.projection.id && placement != null)
                        if (after) utilityText("Place after", "Поместить после") else utilityText("Place before", "Поместить перед") else null)
            }
            if (onLoadMore != null) item(key = "load-more") {
                LaunchedEffect(tiles.size) { onLoadMore() }
                Box(modifier = Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
                    Text(utilityText("Loading…", "Загрузка…"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        }
        if (dragged != null && travelled && onDropIntoAlbum != null) {
            Box(
                modifier = Modifier.align(Alignment.BottomEnd).fillMaxWidth(0.55f)
                    .padding(end = ChurSpacing.gutter, bottom = ChurSpacing.one + LocalVaultBottomInset.current)
                    .onGloballyPositioned { albumDropBounds = it.boundsInWindow() }
                    .background(if (albumDropBounds.contains(dropPoint)) colors.accentSoft else colors.surface)
                    .border(2.dp, colors.accent, RoundedCornerShape(ChurSize.rowRadius))
                    .heightIn(max = 240.dp),
            ) {
                Column {
                    Text(utilityText(
                        "${draggedItems.size} item${if (draggedItems.size == 1) "" else "s"} · Choose album…",
                        "Выбрано: ${draggedItems.size} · Выбрать альбом…",
                    ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = ChurSize.field)
                            .padding(ChurSpacing.two), color = colors.accent)
                    if (albumTargets.isNotEmpty()) LazyColumn(
                        state = albumTrayState,
                        modifier = Modifier.heightIn(max = 184.dp)
                            .onGloballyPositioned { albumTrayViewport = it.boundsInWindow() },
                    ) {
                        listItems(albumRows(albumTargets), key = { it.first.id }) { (album, depth) ->
                            DisposableEffect(album.id) {
                                onDispose { albumTargetBounds.remove(album.id) }
                            }
                            Text(album.name,
                                modifier = Modifier.fillMaxWidth().heightIn(min = ChurSize.target)
                                    .onGloballyPositioned { albumTargetBounds[album.id] = it.boundsInWindow() }
                                    .background(if (hoveredAlbum?.id == album.id) colors.accentSoft else colors.surface)
                                    .padding(start = ChurSpacing.three * depth.coerceAtMost(4), top = ChurSpacing.two),
                                color = if (hoveredAlbum?.id == album.id) colors.accent else colors.ink,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaRow(tile: LibraryTile, position: Int, selecting: Boolean, onOpen: () -> Unit, onToggleSelection: () -> Unit,
    modifier: Modifier = Modifier, dropHint: String? = null) {
    val colors = LocalChurColors.current
    val projection = tile.projection
    val state = PresentedState.of(projection)
    val selectionProgress by animateFloatAsState(
        targetValue = if (tile.selected) 1f else 0f,
        animationSpec = tween(LocalChurMotion.current.stateDurationMillis),
        label = utilityText("Row selection", "Выделение строки"),
    )
    val rowRadius = ChurSize.rowRadius
    val inset = ChurSpacing.two
    Row(
        modifier = modifier.fillMaxWidth()
            .clip(RoundedCornerShape(rowRadius))
            .background(lerp(colors.surfaceSunken, colors.accentSoft, selectionProgress))
            .border(2.dp, colors.accent.copy(alpha = if (dropHint != null) 1f else selectionProgress),
                RoundedCornerShape(rowRadius))
            .then(selectionSemantics(tile, listOfNotNull(rowLabel(projection, position), dropHint).joinToString(", "),
                onToggleSelection))
            .clickable(onClickLabel = clickLabel(tile, selecting), onClick = onOpen)
            .padding(inset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two),
    ) {
        Box(modifier = Modifier.size(64.dp).clip(RoundedCornerShape((rowRadius - inset).coerceAtLeast(0.dp)))
            .background(colors.surface), contentAlignment = Alignment.Center) {
            tile.thumbnail?.let {
                androidx.compose.foundation.Image(bitmap = it, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    filterQuality = if (tile.thumbnailConcealed) FilterQuality.None else FilterQuality.Low)
            } ?: Icon(when (projection.mediaKind) {
                MEDIA_CLASS_FILE -> FileGlyph
                MEDIA_CLASS_AUDIO -> AudioGlyph
                else -> IntegrityGlyph
            },
                contentDescription = null, tint = colors.inkMuted)
        }
        Column(modifier = Modifier.weight(1f).clearAndSetSemantics {}) {
            Text(kindLabel(projection.mediaKind), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(mediaDetails(projection), style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state != PresentedState.ORDINARY) {
                Text(state.label, style = MaterialTheme.typography.labelSmall,
                    color = if (severityOf(state) == StateSeverity.ERROR) colors.error else colors.warning)
            }
            if (dropHint != null) Text(dropHint, color = colors.accent,
                style = MaterialTheme.typography.labelSmall)
        }
        SelectionCheck(selected = tile.selected, progress = selectionProgress,
            modifier = Modifier, onClick = onToggleSelection)
    }
}

internal fun mediaDetails(projection: ObjectProjection): String {
    val details = buildList {
        if (projection.durationMs > 0) add(durationLabel(projection.durationMs))
        if (projection.width > 0 && projection.height > 0) {
            add("${projection.width}×${projection.height}")
        }
        add(sizeLabel(projection.plaintextSize))
        if (projection.favorite) add(utilityText("Favorite", "В избранном"))
    }
    return details.joinToString(" · ")
}

internal fun tileLabel(projection: ObjectProjection, position: Int? = null): String = buildList {
    add(kindLabel(projection.mediaKind))
    if (projection.mediaKind == MEDIA_CLASS_FILE && position != null) {
        add(utilityText("item $position", "элемент $position"))
    }
    if (projection.durationMs > 0) add(spokenDuration(projection.durationMs))
    if (projection.favorite) add(utilityText("Favorite", "В избранном"))
    val state = PresentedState.of(projection)
    if (state != PresentedState.ORDINARY) add(state.label)
}.joinToString(", ")

internal fun rowLabel(projection: ObjectProjection, position: Int): String = buildList {
    add(tileLabel(projection, position))
    if (projection.width > 0 && projection.height > 0) add(utilityText("${projection.width} by ${projection.height}", "${projection.width} на ${projection.height}"))
    add(sizeLabel(projection.plaintextSize))
}.joinToString(", ")

private fun kindLabel(mediaKind: Int): String = when (mediaKind) {
    MEDIA_CLASS_IMAGE -> utilityText("Photo", "Фото")
    MEDIA_CLASS_VIDEO -> utilityText("Video", "Видео")
    MEDIA_CLASS_AUDIO -> utilityText("Audio", "Аудио")
    else -> utilityText("File", "Файл")
}

private fun sizeLabel(size: Long): String = when {
    size >= 1_048_576 -> utilityText("${size / 1_048_576} MB", "${size / 1_048_576} МБ")
    size >= 1_024 -> utilityText("${size / 1_024} KB", "${size / 1_024} КБ")
    else -> utilityText("$size B", "$size Б")
}

private fun spokenDuration(durationMs: Long): String {
    val seconds = durationMs / 1_000
    if (seconds == 0L) return utilityText("less than 1 second", "менее 1 секунды")
    fun count(n: Long, englishUnit: String, russianUnit: String) =
        utilityText("$n $englishUnit${if (n == 1L) "" else "s"}", "$n $russianUnit")
    return buildList {
        if (seconds >= 60) add(count(seconds / 60, "minute", "мин"))
        if (seconds % 60 > 0 || seconds < 60) add(count(seconds % 60, "second", "с"))
    }.joinToString(" ")
}

internal fun durationLabel(durationMs: Long): String {
    val seconds = durationMs / 1_000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
private fun MediaTile(
    tile: LibraryTile,
    position: Int,
    selecting: Boolean,
    onOpen: () -> Unit,
    onToggleSelection: () -> Unit,
    modifier: Modifier = Modifier,
    dropHint: String? = null,
) {
    val colors = LocalChurColors.current
    val state = PresentedState.of(tile.projection)
    val severity = severityOf(state)
    val selectionProgress by animateFloatAsState(
        targetValue = if (tile.selected) 1f else 0f,
        animationSpec = tween(LocalChurMotion.current.stateDurationMillis),
        label = utilityText("Tile selection", "Выделение плитки"),
    )
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(ChurSpacing.one))
            .background(colors.surfaceSunken)
            .border(2.dp, colors.accent.copy(alpha = if (dropHint != null) 1f else selectionProgress),
                RoundedCornerShape(ChurSpacing.one))
            .then(selectionSemantics(tile, tileLabel(tile.projection, position), onToggleSelection))
            .clickable(onClickLabel = clickLabel(tile, selecting), onClick = onOpen),
    ) {
        val bitmap = tile.thumbnail
        if (bitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = if (tile.thumbnailConcealed) FilterQuality.None else FilterQuality.Low,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    when (tile.projection.mediaKind) {
                        MEDIA_CLASS_FILE -> FileGlyph
                        MEDIA_CLASS_AUDIO -> AudioGlyph
                        else -> IntegrityGlyph
                    },
                    contentDescription = null,
                    tint = colors.inkMuted,
                )
            }
        }
        Box(modifier = Modifier.fillMaxSize().background(colors.accent.copy(alpha = 0.08f * selectionProgress)))
        if (severity != StateSeverity.NONE) {
            StateBadge(severity = severity, modifier = Modifier.align(Alignment.TopStart))
        }
        if (tile.projection.mediaKind == MEDIA_CLASS_AUDIO && bitmap != null) {
            Icon(AudioGlyph, contentDescription = null,
                modifier = Modifier.align(Alignment.BottomStart).padding(ChurSpacing.one)
                    .testTag("audio-tile-kind")
                    .clip(RoundedCornerShape(ChurSpacing.one)).background(colors.surface)
                    .size(24.dp).padding(ChurSpacing.one), tint = colors.ink)
        }
        if (tile.projection.mediaKind == MEDIA_CLASS_FILE) {
            Text(utilityText("File", "Файл"), modifier = Modifier.align(Alignment.BottomStart).padding(ChurSpacing.one)
                .clip(RoundedCornerShape(ChurSpacing.one)).background(colors.surface)
                .padding(horizontal = ChurSpacing.one), color = colors.ink,
                style = MaterialTheme.typography.labelSmall)
        }
        if (tile.projection.durationMs > 0) {
            Text(
                durationLabel(tile.projection.durationMs),
                modifier = Modifier.align(Alignment.BottomEnd).clearAndSetSemantics {}.padding(ChurSpacing.one)
                    .clip(RoundedCornerShape(ChurSpacing.one))
                    .background(colors.surface).padding(horizontal = ChurSpacing.one),
                color = colors.ink,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        SelectionCheck(selected = tile.selected, progress = selectionProgress,
            modifier = Modifier.align(Alignment.TopEnd), onClick = onToggleSelection)
        if (dropHint != null) {
            Text(dropHint, modifier = Modifier.align(Alignment.BottomStart).padding(ChurSpacing.one)
                .clip(RoundedCornerShape(ChurSpacing.one)).background(colors.surface)
                .padding(horizontal = ChurSpacing.one), color = colors.accent,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun selectionSemantics(tile: LibraryTile, label: String, onToggleSelection: () -> Unit): Modifier =
    Modifier.semantics {
        contentDescription = label
        if (tile.thumbnailConcealed) stateDescription =
            if (tile.selected) utilityText("Selected, thumbnail hidden", "Выбрано, миниатюра скрыта") else utilityText("Thumbnail hidden", "Миниатюра скрыта")
        selected = tile.selected
        onLongClick(label = if (tile.selected) utilityText("Deselect", "Снять выделение") else utilityText("Select", "Выбрать")) { onToggleSelection(); true }
    }

private fun clickLabel(tile: LibraryTile, selecting: Boolean): String = when {
    !selecting -> utilityText("Open", "Открыть")
    tile.selected -> utilityText("Deselect", "Снять выделение")
    else -> utilityText("Select", "Выбрать")
}

@Composable
private fun StateBadge(severity: StateSeverity, modifier: Modifier) {
    val colors = LocalChurColors.current
    val tint = when (severity) {
        StateSeverity.ERROR -> colors.error
        else -> colors.warning
    }
    Row(
        modifier = modifier
            .padding(ChurSpacing.one)
            .clip(RoundedCornerShape(50))
            .background(colors.surface)
            .padding(ChurSpacing.one),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ChurSpacing.one),
    ) {
        Icon(IntegrityGlyph, contentDescription = null, tint = tint)
    }
}

@Composable
private fun SelectionCheck(selected: Boolean, progress: Float, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalChurColors.current
    val reducedMotion = LocalChurMotion.current.reducedMotion
    Box(
        modifier = modifier
            .clearAndSetSemantics {}
            .graphicsLayer {
                alpha = progress
                val scale = if (reducedMotion) 1f else 0.86f + 0.14f * progress
                scaleX = scale
                scaleY = scale
            }
            .padding(ChurSpacing.one)
            .clip(RoundedCornerShape(50))
            .background(colors.accent)
            .then(if (selected) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(ChurSpacing.one),
    ) {
        Text("✓", color = colors.onInk, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun EmptyLibrary(onImport: (() -> Unit)?, albumName: String?, modifier: Modifier = Modifier) {
    val colors = LocalChurColors.current
    ChurPage(modifier.fillMaxSize().padding(bottom = LocalVaultBottomInset.current), limit = ChurSize.form) {
        val showMark = maxHeight >= 240.dp
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two, Alignment.CenterVertically),
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = ChurSpacing.gutter),
        ) {
            if (showMark) PrivateBoundaryMark(size = 72.dp, media = true)
            Text(
                if (albumName == null) utilityText("Your private library is empty", "Ваша приватная библиотека пуста")
                else utilityText("No items in “$albumName”", "В альбоме «$albumName» нет объектов"),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Text(
                if (albumName == null) utilityText("Import photos, videos, or audio stored on this device.",
                    "Импортируйте фотографии, видео или аудио с этого устройства.")
                else utilityText("Select items in Library and choose Add to album, or import files here.",
                    "Выберите объекты в библиотеке и нажмите «Добавить в альбом» или импортируйте файлы сюда."),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkMuted,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            if (onImport != null) PrimaryAction(onClick = onImport, modifier = Modifier.guideTarget("import")) { Text(utilityText("Import", "Импорт")) }
        }
    }
}

enum class TimeGroup(private val englishLabel: String, private val russianLabel: String) {
    TODAY("Today", "Сегодня"),

    YESTERDAY("Yesterday", "Вчера"),

    THIS_MONTH("This month", "В этом месяце"),

    EARLIER("Earlier", "Ранее"),
    ;

    val label: String get() = utilityText(englishLabel, russianLabel)
}

fun timeGroupOf(captureMs: Long, todayStartMs: Long, dayMs: Long = 86_400_000L): TimeGroup = when {
    captureMs >= todayStartMs -> TimeGroup.TODAY
    captureMs >= todayStartMs - dayMs -> TimeGroup.YESTERDAY
    captureMs >= todayStartMs - 30 * dayMs -> TimeGroup.THIS_MONTH
    else -> TimeGroup.EARLIER
}
