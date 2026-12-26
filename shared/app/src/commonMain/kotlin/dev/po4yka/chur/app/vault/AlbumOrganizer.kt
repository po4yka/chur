package dev.po4yka.chur.app.vault

import dev.po4yka.chur.app.theme.PrivateBoundaryMark
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.privateKeyboardOptions
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.theme.ChurPage
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.DestructiveButton
import dev.po4yka.chur.app.theme.LocalCardPadding
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.PrimaryAction
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.toHex

enum class AlbumOrder(private val englishLabel: String, private val russianLabel: String) {
    MANUAL("Manual order", "Вручную"),
    NAME_ASC("Name A–Z", "Название А–Я"),
    NAME_DESC("Name Z–A", "Название Я–А"),
    COUNT_DESC("Most items", "Больше объектов"),
    COUNT_ASC("Fewest items", "Меньше объектов"),
    ;

    val label: String get() = utilityText(englishLabel, russianLabel)
}

internal fun albumRows(albums: List<AlbumSummary>, order: AlbumOrder = AlbumOrder.MANUAL,
    filter: String = ""): List<Pair<AlbumSummary, Int>> {
    val result = ArrayList<Pair<AlbumSummary, Int>>(albums.size)
    val visited = HashSet<String>()
    val comparator = when (order) {
        AlbumOrder.MANUAL -> compareBy<AlbumSummary> { it.position }.thenBy { it.id }
        AlbumOrder.NAME_ASC -> compareBy<AlbumSummary> { it.name.lowercase() }.thenBy { it.id }
        AlbumOrder.NAME_DESC -> compareByDescending<AlbumSummary> { it.name.lowercase() }.thenBy { it.id }
        AlbumOrder.COUNT_DESC -> compareByDescending<AlbumSummary> { it.memberCount }.thenBy { it.id }
        AlbumOrder.COUNT_ASC -> compareBy<AlbumSummary> { it.memberCount }.thenBy { it.id }
    }
    val children = albums.groupBy { it.parentId?.toHex() }
        .mapValues { (_, siblings) -> siblings.sortedWith(comparator) }
    val pending = ArrayDeque<Pair<AlbumSummary, Int>>()
    children[null].orEmpty().asReversed().forEach { pending.addLast(it to 0) }
    while (pending.isNotEmpty()) {
        val (album, depth) = pending.removeLast()
        if (visited.add(album.id)) {
            result += album to depth
            children[album.id].orEmpty().asReversed().forEach { pending.addLast(it to depth + 1) }
        }
    }
    albums.sortedWith(comparator)
        .filterNot { it.id in visited }
        .forEach { result += it to 0 }
    if (filter.isBlank()) return result
    val byId = albums.associateBy { it.id }
    val visible = HashSet<String>()
    result.filter { (album, _) -> album.name.contains(filter.trim(), ignoreCase = true) }
        .forEach { (album, _) ->
            var current: AlbumSummary? = album
            var steps = 0
            while (current != null && steps++ < albums.size) {
                if (!visible.add(current.id)) break
                current = current.parentId?.toHex()?.let(byId::get)
            }
        }
    return result.filter { (album, _) -> album.id in visible }
}

private fun siblingsOf(album: AlbumSummary, albums: List<AlbumSummary>): List<AlbumSummary> =
    albums.filter { child ->
        if (album.parentId == null) child.parentId == null
        else child.parentId?.contentEquals(album.parentId) == true
    }.sortedWith(compareBy<AlbumSummary> { it.position }.thenBy { it.id })

@Composable
fun AlbumOrganizer(albums: List<AlbumSummary>, actions: VaultActions,
    view: ContentView, onViewChange: (ContentView) -> Unit,
    order: AlbumOrder, onOrderChange: (AlbumOrder) -> Unit,
    filter: String, onFilterChange: (String) -> Unit,
    onNavigationBusyChange: (Boolean) -> Unit = {}) {
    val colors = LocalChurColors.current
    var menuId by remember { mutableStateOf<String?>(null) }
    var sortExpanded by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<AlbumSummary?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<AlbumSummary?>(null) }
    var moving by remember { mutableStateOf<AlbumSummary?>(null) }
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    var dragged by remember { mutableStateOf<AlbumSummary?>(null) }
    NavigationBusyEffect(renaming != null || deleting != null || moving != null || dragged != null ||
        menuId != null || sortExpanded, onNavigationBusyChange)
    var dropPoint by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var rootDropBounds by remember { mutableStateOf(Rect.Zero) }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val rows = remember(albums, order, filter) { albumRows(albums, order, filter) }
    val canReorder = order == AlbumOrder.MANUAL && filter.isBlank()
    val hovered = dragged?.takeUnless { rootDropBounds.contains(dropPoint) }?.let { source -> rows.firstOrNull { (album, _) ->
        album.id != source.id && bounds[album.id]?.contains(dropPoint) == true
    }?.first }
    val hoverPlacement = hovered?.let { albumPlacement(dropPoint, bounds[it.id]!!) }
    val hoverMove = if (dragged != null && hovered != null && hoverPlacement != null)
        albumDrop(dragged!!, hovered, hoverPlacement, albums) else null
    DragEdgeScroll(dragged != null, dropPoint, viewport,
        if (view == ContentView.GRID) gridState else listState,
        if (dragged != null) rootDropBounds else null)
    val dragGestureModifier = if (!canReorder) Modifier else Modifier.pointerInput(albums, view) {
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                val point = viewport.topLeft + offset
                val source = rows.firstOrNull { (album, _) ->
                    bounds[album.id]?.contains(point) == true
                }?.first
                if (source != null) {
                    dragged = source
                    dropPoint = point
                    rootDropBounds = Rect.Zero
                }
            },
            onDragEnd = {
                val source = dragged
                if (source != null) {
                    val move = if (rootAlbumDrop(source, albums) != null &&
                        rootDropBounds.contains(dropPoint)) rootAlbumDrop(source, albums)
                    else rows.firstOrNull { (candidate, _) ->
                        candidate.id != source.id && bounds[candidate.id]?.contains(dropPoint) == true
                    }?.first?.let { target ->
                        albumDrop(source, target, albumPlacement(dropPoint, bounds[target.id]!!), albums)
                    }
                    if (move != null) actions.onMoveAlbum(source, move.parent, move.before)
                }
                dragged = null
                rootDropBounds = Rect.Zero
            },
            onDragCancel = { dragged = null; rootDropBounds = Rect.Zero },
            onDrag = { change, amount ->
                if (dragged != null) { change.consume(); dropPoint += amount }
            },
        )
    }

    val grid = view == ContentView.GRID
    val albumCard: @Composable (AlbumSummary, Int) -> Unit = { album, depth ->
        DisposableEffect(album.id) { onDispose {
            bounds.remove(album.id)
            if (menuId == album.id) menuId = null
        } }
        val siblings = siblingsOf(album, albums)
        val index = siblings.indexOfFirst { it.id == album.id }
        val parent = parentOf(album, albums)
        Card(
            onClick = { actions.onOpenAlbum(album) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (grid) 0.dp else ChurSpacing.gutter * depth.coerceAtMost(6))
                .zIndex(if (dragged?.id == album.id) 1f else 0f)
                .graphicsLayer {
                    if (dragged?.id == album.id) { scaleX = 1.03f; scaleY = 1.03f; alpha = 0.8f }
                }
                .then(if (hovered?.id == album.id && hoverMove != null)
                    Modifier.border(ChurSpacing.hairline, colors.accent, MaterialTheme.shapes.medium) else Modifier)
                .onGloballyPositioned { bounds[album.id] = it.boundsInWindow() },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(if (grid) ChurSpacing.gutter else LocalCardPadding.current),
                horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ChurSpacing.one)) {
                    Text(album.name, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (grid && parent != null) {
                        Text(utilityText("In ${parent.name}", "В альбоме «${parent.name}»"), style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        utilityText("${album.memberCount} item${if (album.memberCount == 1L) "" else "s"}", "Объектов: ${album.memberCount}") +
                            if (canReorder) utilityText(" · Hold to drag", " · Удерживайте для переноса") else "",
                        style = MaterialTheme.typography.bodySmall, color = colors.inkMuted,
                    )
                    if (hovered?.id == album.id && hoverMove != null) {
                        Text(when (hoverPlacement) {
                            AlbumPlacement.BEFORE -> utilityText("Place before", "Поместить перед")
                            AlbumPlacement.AFTER -> utilityText("Place after", "Поместить после")
                            else -> utilityText("Move inside", "Переместить внутрь")
                        }, color = colors.accent, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Box {
                    TextButton(onClick = { menuId = album.id }) { Text(utilityText("More", "Ещё")) }
                    PrivateDropdownMenu(expanded = menuId == album.id, onDismissRequest = { menuId = null }) {
                        DropdownMenuItem(text = { Text(utilityText("Rename", "Переименовать")) }, onClick = {
                            menuId = null; renameText = album.name; renaming = album
                        })
                        DropdownMenuItem(text = { Text(utilityText("Move to…", "Переместить в…")) }, onClick = {
                            menuId = null; moving = album
                        })
                        if (canReorder && index > 0) {
                            DropdownMenuItem(text = { Text(utilityText("Move up", "Выше")) }, onClick = {
                                menuId = null
                                actions.onMoveAlbum(album, parent, siblings[index - 1])
                            })
                        }
                        if (canReorder && index in 0 until siblings.lastIndex) {
                            DropdownMenuItem(text = { Text(utilityText("Move down", "Ниже")) }, onClick = {
                                menuId = null
                                actions.onMoveAlbum(album, parent, siblings.getOrNull(index + 2))
                            })
                        }
                        DropdownMenuItem(text = { Text(utilityText("Delete album", "Удалить альбом")) }, onClick = {
                            menuId = null; deleting = album
                        })
                    }
                }
            }
        }
    }

    ChurPage(Modifier.fillMaxSize(), limit = if (grid) ChurSize.page else ChurSize.body) { page ->
        val headerHeight = maxHeight / 2
        Column(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.heightIn(max = headerHeight).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                ContentViewToggle(view, onViewChange, Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box {
                        TextButton(onClick = { sortExpanded = true }, modifier = Modifier.heightIn(min = ChurSize.target)) {
                            Text(utilityText("Sort: ${order.label} ▾", "Сортировка: ${order.label} ▾"))
                        }
                        PrivateDropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                            AlbumOrder.entries.forEach { choice ->
                                DropdownMenuItem(text = { Text("${if (choice == order) "✓ " else ""}${choice.label}") },
                                    onClick = { sortExpanded = false; onOrderChange(choice) })
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = filter, onValueChange = onFilterChange,
                    label = { Text(utilityText("Find album", "Найти альбом")) }, singleLine = true,
                    keyboardOptions = privateKeyboardOptions(),
                    trailingIcon = if (filter.isNotEmpty()) {
                        { TextButton(onClick = { onFilterChange("") }) { Text(utilityText("Clear", "Очистить")) } }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                    colors = churOutlinedTextFieldColors(),
                )
            }
            if (albums.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = LocalVaultBottomInset.current), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
                        modifier = Modifier.widthIn(max = ChurSize.form).verticalScroll(rememberScrollState()).padding(vertical = ChurSpacing.gutter)) {
                        PrivateBoundaryMark(size = 72.dp, media = true)
                        Text(utilityText("No albums yet", "Альбомов пока нет"), style = MaterialTheme.typography.titleMedium)
                        Text(utilityText("Group items you want to find together.", "Объединяйте в альбомы материалы, которые хотите находить вместе."), color = colors.inkMuted, textAlign = TextAlign.Center)
                        PrimaryAction(onClick = actions.onCreateAlbum) { Text(utilityText("New album", "Новый альбом")) }
                    }
                }
            } else if (rows.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = LocalVaultBottomInset.current), contentAlignment = Alignment.Center) {
                    Text(utilityText("No matching albums", "Подходящих альбомов нет"), color = colors.inkMuted)
                }
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()
                    .onGloballyPositioned { viewport = it.boundsInWindow() }
                    .then(dragGestureModifier)) {
                if (grid) {
                    ObserveVaultScroll(gridState)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(page.albumColumns(LocalDensity.current.fontScale)),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = ChurSpacing.gutter, bottom = ChurSpacing.gutter + LocalVaultBottomInset.current),
                        horizontalArrangement = Arrangement.spacedBy(page.gap),
                        verticalArrangement = Arrangement.spacedBy(page.gap),
                    ) {
                        gridItems(rows, key = { it.first.id }) { (album, depth) ->
                            albumCard(album, depth)
                        }
                    }
                } else {
                    ObserveVaultScroll(listState)
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = ChurSpacing.gutter, bottom = ChurSpacing.gutter + LocalVaultBottomInset.current),
                        verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
                    ) {
                        items(rows, key = { it.first.id }) { (album, depth) ->
                            albumCard(album, depth)
                        }
                    }
                }
                if (dragged?.let { rootAlbumDrop(it, albums) } != null) {
                    Box(
                        modifier = Modifier.align(Alignment.BottomEnd).fillMaxWidth(0.55f)
                            .padding(end = ChurSpacing.gutter, bottom = ChurSpacing.one + LocalVaultBottomInset.current)
                            .onGloballyPositioned { rootDropBounds = it.boundsInWindow() }
                            .background(if (rootDropBounds.contains(dropPoint)) colors.accentSoft else colors.surface)
                            .border(2.dp, colors.accent, RoundedCornerShape(ChurSize.rowRadius))
                            .heightIn(min = 64.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(utilityText("Drop: top level", "Перенести на верхний уровень"), color = colors.accent)
                    }
                }
                }
            }
        }
    }

    renaming?.let { album ->
        PrivateAlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(utilityText("Rename album", "Переименовать альбом")) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text(utilityText("Album name", "Название альбома")) },
                    keyboardOptions = privateKeyboardOptions(),
                    colors = churOutlinedTextFieldColors(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    actions.onRenameAlbum(album, renameText.trim())
                    renaming = null
                }, enabled = renameText.isNotBlank()) { Text(utilityText("Save", "Сохранить")) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(utilityText("Cancel", "Отмена")) } },
        )
    }
    moving?.let { album ->
        MoveAlbumDialog(
            albums = albums,
            album = album,
            onChoose = { parent -> actions.onMoveAlbum(album, parent, null); moving = null },
            onDismiss = { moving = null },
        )
    }

    deleting?.let { album ->
        val descendants = albums.count { descendantOf(it, album, albums) }
        PrivateAlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(utilityText("Delete album?", "Удалить альбом?")) },
            text = {
                Text(
                    utilityText(
                        "Delete ${album.name} and $descendants nested album${if (descendants == 1) "" else "s"}? " +
                            "Their media will remain in the library.",
                        "Удалить альбом «${album.name}» вместе с вложенными альбомами ($descendants)? " +
                            "Материалы останутся в библиотеке.",
                    ),
                )
            },
            confirmButton = {
                DestructiveButton(onClick = { actions.onDeleteAlbum(album); deleting = null }) { Text(utilityText("Delete albums", "Удалить альбомы")) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(utilityText("Cancel", "Отмена")) } },
        )
    }
}
