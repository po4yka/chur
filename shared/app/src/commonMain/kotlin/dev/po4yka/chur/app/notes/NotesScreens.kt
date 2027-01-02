package dev.po4yka.chur.app.notes

import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.ExcludeWindowFromCapture
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import dev.po4yka.chur.app.publicshell.appleUtilities
import dev.po4yka.chur.app.publicshell.noteDateFormatter
import dev.po4yka.chur.app.theme.GridGlyph
import dev.po4yka.chur.app.theme.RowsGlyph
import dev.po4yka.chur.app.theme.ComposeGlyph
import dev.po4yka.chur.app.theme.SortGlyph
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import dev.po4yka.chur.app.publicshell.utilityText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.theme.BackGlyph
import dev.po4yka.chur.app.theme.ChurForm
import dev.po4yka.chur.app.theme.ChurPage
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.DestructiveButton
import dev.po4yka.chur.app.theme.LocalCardPadding
import dev.po4yka.chur.app.theme.PlusGlyph
import dev.po4yka.chur.app.theme.SettingsGlyph
import dev.po4yka.chur.app.theme.SearchGlyph
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.notes.Note
import dev.po4yka.chur.notes.NoteFormat
import dev.po4yka.chur.notes.NoteAttachment
import dev.po4yka.chur.notes.NoteAttachments
import dev.po4yka.chur.notes.Notes
import dev.po4yka.chur.notes.NoteOrganization
import dev.po4yka.chur.notes.NoteRevision
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart

private enum class NoteSort(val english: String, val russian: String) {
    RECENT("Recently edited", "Сначала новые"), OLDEST("Oldest first", "Сначала старые"), TITLE("Title", "По названию");
    val label get() = utilityText(english, russian)
}

@Composable
private fun notesCanvas(): Color = when {
    appleUtilities -> if (LocalChurColors.current.dark) Color.Black else Color(0xFFF2F2F7)
    LocalChurColors.current.dark -> Color(0xFF1B1B1F)
    else -> Color(0xFFFCFCFF)
}

@Composable
internal fun notesAccent(): Color = when {
    appleUtilities -> if (LocalChurColors.current.dark) Color(0xFFFFD426) else Color(0xFF946600)
    LocalChurColors.current.dark -> Color(0xFFB3CAFF)
    else -> Color(0xFF315DA8)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    notes: List<Note>,
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit = {},
    onBulkAction: suspend (List<Note>, Boolean?) -> Unit = { _, _ -> },
    onOpen: (Note) -> Unit,
    onCreate: () -> Unit,
    onOpenSettings: () -> Unit,
    showFirstWriteDisclosure: Boolean = false,
    onAcknowledgeDisclosure: () -> Unit = {},
    onImport: (String, String) -> Unit = { _, _ -> },
    onImportPackage: suspend (ByteArray) -> Unit = { error("package import unavailable") },
    trashedNotes: List<Note> = emptyList(),
    onRefreshTrash: () -> Unit = {},
    onRestore: suspend (String) -> Unit = { error("restore unavailable") },
    onPurge: suspend (String) -> Unit = { error("purge unavailable") },
    systemBack: @Composable (onBack: () -> Unit) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var gallery by rememberSaveable { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(NoteSort.RECENT.name) }
    val date = remember(androidx.compose.ui.text.intl.Locale.current) { noteDateFormatter() }
    val canvas = notesCanvas()
    val accent = notesAccent()
    var tools by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(setOf<String>()) }
    var packageBusy by remember { mutableStateOf(false) }
    var packageFailed by remember { mutableStateOf(false) }
    var importFailed by remember { mutableStateOf(false) }
    var trash by remember { mutableStateOf(false) }
    var filters by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("") }
    var pendingPurge by remember { mutableStateOf<Note?>(null) }
    if (trash) systemBack { trash = false }
    if (filters) AlertDialog(onDismissRequest = { filters = false },
        title = { ExcludeWindowFromCapture(); Text(utilityText("Folders and tags", "Папки и теги")) },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            val source = if (trash) trashedNotes else notes
            val folders = source.mapNotNull { it.folder }.distinct().sorted()
            val tags = source.flatMap { it.tags }.distinct().sorted()
            if (folders.isNotEmpty() || tags.isNotEmpty()) {
                FlowRow {
                    folders.take(16).forEach { name ->
                        TextButton(enabled = !packageBusy, onClick = { folder = name; filters = false }) { Text(name) }
                    }
                    tags.take(16).forEach { name ->
                        TextButton(enabled = !packageBusy, onClick = { tag = name; filters = false },
                            modifier = Modifier.semantics { contentDescription = utilityText("Filter by tag $name", "Показать по тегу $name") }) {
                            Text("#$name")
                        }
                    }
                }
            }
            NoteFilterFields(folder, tag, !packageBusy, onApply = { f, t -> folder = f; tag = t; filters = false })
        } },
        confirmButton = { TextButton(onClick = { filters = false }) { Text(utilityText("Close", "Закрыть")) } })

    pendingPurge?.let { note ->
        NoteTrashConfirmation(
            title = utilityText("Delete this note permanently?", "Удалить заметку навсегда?"),
            message = utilityText("The note, its retained versions and all their files will be removed. You cannot undo this.",
                "Заметка, её версии и вложения будут удалены. Это действие нельзя отменить."),
            action = utilityText("Delete permanently", "Удалить навсегда"),
            enabled = !packageBusy,
            onDismiss = { pendingPurge = null },
            onConfirm = {
                packageBusy = true
                scope.launch {
                    try { onPurge(note.id); pendingPurge = null; packageFailed = false }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { packageFailed = true }
                    finally { packageBusy = false }
                }
            },
        )
    }
    if (tools) ModalBottomSheet(onDismissRequest = { tools = false }) {
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(ChurSpacing.gutter)) {
            if (showFirstWriteDisclosure) FirstWriteDisclosure(onAcknowledgeDisclosure)
            NoteImportAction(enabled = !showFirstWriteDisclosure, onImported = onImport, onFailure = { importFailed = true })
            if (!trash) {
                TextButton(onClick = { selecting = !selecting; selection = emptySet(); tools = false }) {
                    Text(utilityText("Select notes", "Выбрать заметки"))
                }
                TextButton(enabled = !packageBusy, onClick = {
                    selecting = false
                    selection = emptySet()
                    tools = false
                    trash = true
                    onRefreshTrash()
                }) { Text(utilityText("Trash", "Корзина")) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                NoteBinaryImportAction(utilityText("Import note package", "Импортировать пакет заметки"), NoteAttachments.MAX_PACKAGE_BYTES, enabled = !packageBusy && !showFirstWriteDisclosure,
                    onImported = { _, bytes ->
                        packageBusy = true
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                onImportPackage(bytes)
                                packageFailed = false
                            } catch (cancelled: CancellationException) { throw cancelled
                            } catch (_: Exception) { packageFailed = true
                            } finally { bytes.fill(0); packageBusy = false }
                        }
                    }, onFailure = { packageFailed = true })
                if (packageBusy) Text(utilityText("Importing…", "Импорт…"))
            }
        }
    }
    val colors = LocalChurColors.current
    Scaffold(
        containerColor = canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = canvas, actionIconContentColor = accent),
                title = {
                    Text(if (trash) utilityText("Trash", "Корзина") else utilityText("Notes", "Заметки"),
                        style = if (appleUtilities) MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold)
                            else MaterialTheme.typography.titleLarge)
                },
                navigationIcon = {
                    if (trash) IconButton(onClick = { trash = false }) {
                        Icon(BackGlyph, contentDescription = utilityText("Back", "Назад"))
                    }
                },
                actions = {
                    TextButton(onClick = { tools = !tools }) { Text(utilityText("More", "Ещё"), color = accent) }
                    IconButton(onClick = onOpenSettings) {
                        Icon(SettingsGlyph, contentDescription = utilityText("Settings", "Настройки"))
                    }
                },
            )
        },
        floatingActionButton = {
            if (!trash && !selecting) {
                FloatingActionButton(onClick = onCreate,
                    containerColor = if (appleUtilities) Color(0xFFFFD336) else if (colors.dark) Color(0xFF304A75) else Color(0xFFD6E4FF),
                    contentColor = if (appleUtilities) Color.Black else colors.ink,
                    shape = RoundedCornerShape(if (appleUtilities) 50 else 32)) {
                    Icon(if (appleUtilities) ComposeGlyph else PlusGlyph, contentDescription = utilityText("New note", "Новая заметка"))
                }
            }
        },
    ) { padding ->
        ChurPage(Modifier.fillMaxSize().padding(padding)) {
            val headerHeight = maxHeight / 2
            Column(modifier = Modifier.fillMaxSize()) {
                val source = if (trash) trashedNotes else notes
                val visible = remember(source, query, folder, tag, order) {
                    val filtered = NoteOrganization.filter(Notes.search(source, query), folder.takeIf { it.isNotEmpty() }, tag.takeIf { it.isNotEmpty() })
                    val pinnedFirst = compareByDescending<Note> { it.pinned }
                    when (NoteSort.valueOf(order)) {
                        NoteSort.RECENT -> filtered
                        NoteSort.OLDEST -> filtered.sortedWith(pinnedFirst.thenBy { it.updatedMs })
                        NoteSort.TITLE -> filtered.sortedWith(pinnedFirst.thenBy { it.displayTitle.lowercase() })
                    }
                }
                Column(Modifier.heightIn(max = headerHeight).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                    if (importFailed) Text(utilityText("The Markdown file could not be imported. Use UTF-8 text up to 256 KiB.", "Не удалось импортировать файл Markdown. Выберите текстовый файл в кодировке UTF-8 размером до 256 КиБ."), color = colors.error)
                    if (packageFailed) Text(utilityText("The action could not be completed. Check your notes and try again.", "Не удалось завершить действие. Проверьте заметки и повторите попытку."), color = colors.error)
                    val focus = androidx.compose.ui.platform.LocalFocusManager.current
                    val submit = { focus.clearFocus(); onSubmitSearch() }
                    OutlinedTextField(value = query, onValueChange = onQueryChange, singleLine = true,
                        label = { Text(utilityText("Search notes", "Поиск заметок")) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit() }),
                        trailingIcon = {
                            IconButton(onClick = submit) { Icon(SearchGlyph, utilityText("Search", "Найти")) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(if (appleUtilities) 14.dp else 32.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = if (colors.dark) Color(0xFF303136) else Color(0xFFE9ECF3),
                            focusedContainerColor = if (colors.dark) Color(0xFF303136) else Color(0xFFE9ECF3),
                            focusedLabelColor = accent, focusedBorderColor = accent, cursorColor = accent,
                            unfocusedBorderColor = Color.Transparent))
                    if (showFirstWriteDisclosure) {
                        FirstWriteDisclosure(onAcknowledge = onAcknowledgeDisclosure)
                    }
                    if (!selecting) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !packageBusy && !filters, onClick = { filters = true }, modifier = Modifier.weight(1f)) {
                            Text(utilityText("Folders and tags", "Папки и теги"), color = accent, modifier = Modifier.fillMaxWidth())
                        }
                        Box {
                            IconButton(onClick = { sorting = true }) { Icon(SortGlyph, utilityText("Sort notes", "Сортировка"), tint = accent) }
                            DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                                NoteSort.entries.forEach { option ->
                                    DropdownMenuItem(text = { Text(option.label) }, trailingIcon = { if (order == option.name) Text("✓") },
                                        onClick = { order = option.name; sorting = false })
                                }
                            }
                        }
                        if (!trash) IconButton(onClick = { gallery = !gallery }) {
                            Icon(if (gallery) RowsGlyph else GridGlyph,
                                if (gallery) utilityText("List view", "Список") else utilityText("Grid view", "Сетка"), tint = accent)
                        }
                    }
                    NoteFilterSummary(folder, tag, !packageBusy && !filters) { folder = ""; tag = "" }
                    if (selecting && !trash) {
                        val selectedNotes = visible.filter { it.id in selection }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                            TextButton(onClick = { selection = visible.map { it.id }.toSet() }) { Text(utilityText("Select all", "Выбрать все")) }
                            listOf(
                                true to utilityText("Pin", "Закрепить"),
                                false to utilityText("Unpin", "Открепить"),
                                null to utilityText("Trash", "В корзину"),
                            ).forEach { (pin, label) ->
                                TextButton(enabled = selectedNotes.isNotEmpty() && !packageBusy, onClick = {
                                    packageBusy = true
                                    scope.launch {
                                        try { onBulkAction(selectedNotes, pin); selection = emptySet(); selecting = false; packageFailed = false }
                                        catch (cancelled: CancellationException) { throw cancelled }
                                        catch (_: Exception) { packageFailed = true }
                                        finally { packageBusy = false }
                                    }
                                }) { Text(label) }
                            }
                            TextButton(onClick = { selecting = false; selection = emptySet() }) { Text(utilityText("Done", "Готово")) }
                        }
                    }
                }
                if (source.isEmpty() && !trash) {
                    EmptyNotes(hasQuery = false, onCreate = {
                        onQueryChange("")
                        onCreate()
                    })
                } else {
                    if (visible.isEmpty()) {
                        if (trash) Text(utilityText("Trash is empty or no notes match these filters.", "Корзина пуста или нет заметок по этим фильтрам."), modifier = Modifier.padding(ChurSpacing.gutter))
                        else EmptyNotes(hasQuery = true)
                    } else {
                        val columns = if (gallery && !trash && !selecting && LocalDensity.current.fontScale <= 1.4f) 2 else 1
                        val split = visible.indexOfFirst { !it.pinned }.let { if (it < 0) visible.size else it }
                        LazyVerticalGrid(columns = GridCells.Fixed(columns),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (pinned in listOf(true, false)) {
                                val group = if (pinned) visible.subList(0, split) else visible.subList(split, visible.size)
                                if (group.isEmpty()) continue
                                if (!trash && split > 0) item(span = { GridItemSpan(maxLineSpan) }) {
                                    Text(if (pinned) utilityText("Pinned", "Закреплённые") else utilityText("Other notes", "Другие заметки"),
                                        style = MaterialTheme.typography.titleSmall, color = colors.inkMuted, modifier = Modifier.padding(6.dp))
                                }
                                items(group, key = { it.id }) { note ->
                                    if (!trash) Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (selecting) Checkbox(note.id in selection, onCheckedChange = { selected -> selection = if (selected) selection + note.id else selection - note.id })
                                        Box(Modifier.weight(1f)) { NoteRow(note = note, date = date(note.updatedMs), gallery = columns > 1, onClick = {
                                            if (selecting) selection = if (note.id in selection) selection - note.id else selection + note.id else onOpen(note)
                                        }, onLongClick = { selecting = true; selection = selection + note.id }) }
                                    }
                                    else Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(LocalCardPadding.current), verticalArrangement = Arrangement.spacedBy(ChurSpacing.one)) {
                                        Text(note.displayTitle.ifBlank { utilityText("Untitled", "Без названия") }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(note.preview, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                                            TextButton(enabled = !packageBusy, onClick = {
                                                packageBusy = true
                                                scope.launch { try { onRestore(note.id); packageFailed = false
                                                } catch (cancelled: CancellationException) { throw cancelled
                                                } catch (_: Exception) { packageFailed = true
                                                } finally { packageBusy = false } }
                                            }) { Text(utilityText("Restore note", "Восстановить")) }
                                            TextButton(enabled = !packageBusy, onClick = { pendingPurge = note }) { Text(utilityText("Delete permanently", "Удалить навсегда")) }
                                        }
                                    } }
                                }
                            }
                        }
                    }
                }
            }

        }
    }
}

@Composable
private fun FirstWriteDisclosure(onAcknowledge: () -> Unit) {
    val colors = LocalChurColors.current
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = ChurSpacing.gutter)) {
        Column(
            modifier = Modifier.padding(LocalCardPadding.current),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
        ) {
            Text(
                text = Disclosure.storage(PublicShell.NOTES),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
            )
            TextButton(
                onClick = onAcknowledge,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(utilityText("Got it", "Понятно"))
            }
        }
    }
}

@Composable
private fun NoteTrashConfirmation(
    title: String,
    message: String,
    action: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val density = LocalDensity.current
    val insets = WindowInsets.safeDrawing
    val availableHeight = LocalWindowInfo.current.containerSize.height - insets.getTop(density) - insets.getBottom(density)
    val fullScreen = density.fontScale >= 1.6f || availableHeight < with(density) { 360.dp.roundToPx() }
    val dismiss = { if (enabled) onDismiss() }
    val confirmButton: @Composable () -> Unit = { DestructiveButton(enabled = enabled, onClick = onConfirm) { Text(action) } }
    val cancelButton: @Composable () -> Unit = { TextButton(enabled = enabled, onClick = onDismiss) { Text(utilityText("Cancel", "Отмена")) } }
    if (fullScreen) {
        Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ExcludeWindowFromCapture()
            Surface(modifier = Modifier.fillMaxSize()) {
                ChurForm(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                    Text(message, style = MaterialTheme.typography.bodyLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                        confirmButton()
                        cancelButton()
                    }
                }
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { ExcludeWindowFromCapture(); Text(title) },
            text = { Text(message) },
            confirmButton = confirmButton,
            dismissButton = cancelButton,
        )
    }
}

@Composable
private fun NoteRow(note: Note, date: String, gallery: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val colors = LocalChurColors.current
    val preview = remember(note.body, note.title, gallery, note.format) {
        val lines = note.body.lineSequence().filter { it.isNotBlank() }.drop(if (note.title.isBlank()) 1 else 0)
        lines.take(if (gallery) 6 else 2).joinToString("\n") { line ->
            val text = line.take(160)
            if (note.format == NoteFormat.PLAIN_TEXT) text else when {
                text.startsWith("- [ ] ") -> "○ " + text.drop(6)
                text.startsWith("- [x] ", ignoreCase = true) -> "✓ " + text.drop(6)
                else -> text
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick,
        onLongClickLabel = utilityText("Select note", "Выбрать заметку")),
        colors = CardDefaults.cardColors(containerColor = if (appleUtilities) {
            if (colors.dark) Color(0xFF1C1C1E) else Color.White
        } else notesCanvas()),
        border = if (appleUtilities) null else BorderStroke(1.dp, colors.ink.copy(alpha = .23f)),
        shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(if (gallery) 12.dp else LocalCardPadding.current), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(note.displayTitle.ifBlank { utilityText("Untitled", "Без названия") },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (preview.isNotBlank()) Text(preview, style = MaterialTheme.typography.bodyMedium, color = colors.inkMuted,
                maxLines = if (gallery) 6 else 2, overflow = TextOverflow.Ellipsis)
            val meta = buildList {
                add(date)
                note.folder?.let { add(it) }
                if (note.attachments.isNotEmpty()) add(utilityText("${note.attachments.size} attachments", "Вложений: ${note.attachments.size}"))
            }
            Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.labelMedium, color = colors.inkMuted,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note.tags.isNotEmpty()) Text(note.tags.joinToString("  ") { "#$it" }, style = MaterialTheme.typography.labelMedium,
                color = notesAccent(), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EmptyNotes(hasQuery: Boolean, onCreate: (() -> Unit)? = null) {
    val colors = LocalChurColors.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = ChurSpacing.gutterExpanded),
        ) {
            Icon(if (hasQuery) SearchGlyph else ComposeGlyph, null, Modifier.size(64.dp), tint = notesAccent())
            Text(
                text = if (hasQuery) utilityText("No notes match", "Заметки не найдены") else utilityText("No notes yet", "Пока нет заметок"),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (hasQuery) {
                    utilityText("Try a different word.", "Попробуйте другое слово.")
                } else {
                    utilityText(Disclosure.EMPTY_STATE, "Запишите что-нибудь.")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkMuted,
            )
            onCreate?.let { TextButton(onClick = it) { Text(utilityText("Create note", "Создать заметку"), color = notesAccent()) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(open: OpenNote, onSave: (Note) -> Unit, onRemove: (String) -> Unit, onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    showFirstWriteDisclosure: Boolean = false,
    onAcknowledgeDisclosure: () -> Unit = {},
    savedNote: Note? = null, writeFailed: Boolean = false,
    onAddAttachment: suspend (Note, String, ByteArray) -> NoteAttachment = { _, _, _ -> error("attachments unavailable") },
    onReadAttachment: suspend (String) -> ByteArray = { error("attachments unavailable") },
    onRemoveAttachment: suspend (String) -> Unit = { error("attachments unavailable") },
    onExportPackage: suspend (Note) -> ByteArray = { error("package export unavailable") },
    onOrganize: suspend (String?, List<String>) -> Unit = { _, _ -> error("organization unavailable") },
    onHistory: suspend () -> List<NoteRevision> = { error("history unavailable") },
    onRestoreRevision: suspend (String) -> Note = { error("history restore unavailable") },
    onTrash: suspend (Note) -> Unit = { error("trash unavailable") },
    systemBack: @Composable (onBack: () -> Unit) -> Unit = {}) {
    if (showFirstWriteDisclosure) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text(utilityText("Data storage", "Хранение данных")) },
            text = { Text(Disclosure.storage(PublicShell.NOTES)) },
            confirmButton = { TextButton(onClick = onAcknowledgeDisclosure) { Text(utilityText("Got it", "Понятно")) } },
            dismissButton = { TextButton(onClick = onBack) { Text(utilityText("Cancel", "Отмена")) } },
        )
        return
    }
    var pinned by rememberSaveable(open.note.id) { mutableStateOf(open.note.pinned) }
    var formatName by rememberSaveable(open.note.id) { mutableStateOf(open.note.format.name) }
    val format = NoteFormat.valueOf(formatName)
    val attachments = savedNote?.attachments ?: open.note.attachments
    var restoringHistory by remember { mutableStateOf(false) }
    val saveWithMetadata: (Note) -> Unit = {
        if (!restoringHistory) onSave(it.copy(pinned = pinned, format = NoteFormat.valueOf(formatName), attachments = attachments))
    }
    var draft by rememberNoteDraft(open, saveWithMetadata, onRemove, { attachments.isNotEmpty() })
    val scope = rememberCoroutineScope()
    var attachmentBusy by remember(open.note.id) { mutableStateOf(false) }
    var attachmentFailed by remember(open.note.id) { mutableStateOf(false) }
    var pendingRemoval by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf<List<NoteRevision>?>(null) }
    var selectedVersion by remember { mutableStateOf<NoteRevision?>(null) }
    var restoreConfirm by remember { mutableStateOf(false) }
    val (title, body) = draft ?: run {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var exportFailed by remember { mutableStateOf(false) }
    var panel by rememberSaveable(open.note.id) { mutableStateOf<NoteEditorPanel?>(null) }
    val exit = remember(open.note.id) { PublicNoteExitGuard() }
    fun currentDraftNote(): Note? = draft?.let { (currentTitle, currentBody) ->
        open.note.copy(title = currentTitle, body = currentBody, pinned = pinned,
            format = NoteFormat.valueOf(formatName), attachments = attachments,
            folder = savedNote?.folder, tags = savedNote?.tags.orEmpty(), revision = savedNote?.revision ?: open.note.revision)
    }
    val current = requireNotNull(currentDraftNote())
    var leavingForSettings by remember(open.note.id) { mutableStateOf(false) }
    val closeWithoutSave = { draft = null; if (leavingForSettings) onOpenSettings() else onBack() }
    fun requestLeave(settings: Boolean) {
        val latest = currentDraftNote() ?: return
        leavingForSettings = settings
        if (attachmentBusy) return
        if (open.isNew && latest.title.isBlank() && latest.body.isBlank() && latest.attachments.isEmpty()) {
            draft = null
            onRemove(open.note.id)
            closeWithoutSave()
        } else exit.request(latest, savedNote, onSave, closeWithoutSave)
    }
    val requestBack = { requestLeave(false) }
    systemBack(requestBack)
    LaunchedEffect(exit.requested, current, savedNote) { currentDraftNote()?.let { exit.acknowledge(it, savedNote, closeWithoutSave) } }
    LaunchedEffect(pinned, format) { currentDraftNote()?.let(onSave) }
    if (exit.requested) {
        AlertDialog(
            onDismissRequest = exit::keepEditing,
            title = { ExcludeWindowFromCapture(); Text(if (writeFailed) utilityText("Save failed", "Ошибка сохранения") else utilityText("Saving note", "Сохранение заметки")) },
            text = { Text(if (writeFailed) utilityText(
                "Your draft is still here. Retry saving before leaving, or discard unsaved changes.",
                "Черновик остался в редакторе. Перед выходом повторите сохранение или отбросьте изменения.",
            ) else utilityText("The editor will close after this note has been saved.", "Редактор закроется после сохранения заметки.")) },
            confirmButton = { TextButton(enabled = writeFailed, onClick = {
                currentDraftNote()?.let { exit.request(it, savedNote, onSave, closeWithoutSave) }
            }) { Text(if (writeFailed) utilityText("Retry", "Повторить") else utilityText("Saving…", "Сохранение…")) } },
            dismissButton = { Row {
                TextButton(onClick = exit::keepEditing) { Text(utilityText("Keep editing", "Продолжить редактирование")) }
                TextButton(onClick = { exit.discard(closeWithoutSave) }) { Text(utilityText("Discard", "Отбросить изменения")) }
            } },
        )
    }

    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    if (confirmingDelete) {
        NoteTrashConfirmation(
            title = utilityText("Move this note to Trash?", "Переместить заметку в корзину?"),
            message = utilityText("You can restore the note and its retained versions from Trash.",
                "Заметку и её сохранённые версии можно восстановить из корзины."),
            action = utilityText("Move to Trash", "Переместить в корзину"),
            enabled = !attachmentBusy,
            onDismiss = { confirmingDelete = false },
            onConfirm = {
                val latest = currentDraftNote() ?: return@NoteTrashConfirmation
                attachmentBusy = true
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        onTrash(latest)
                        confirmingDelete = false; draft = null; onBack()
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { attachmentFailed = true }
                    finally { attachmentBusy = false }
                }
            },
        )
    }

    history?.let { versions -> AlertDialog(onDismissRequest = { if (!attachmentBusy) history = null },
        title = { ExcludeWindowFromCapture(); Text(utilityText("Version history", "История версий")) },
        text = { LazyColumn(Modifier.height(360.dp)) {
            item { Text(utilityText("Up to 20 previous versions and 64 MiB of historical files are retained. Restoring creates a new current version.", "Хранятся до 20 предыдущих версий и до 64 МиБ их вложений. При восстановлении появится новая текущая версия.")) }
            if (versions.isEmpty()) item { Text(utilityText("No previous versions yet.", "Предыдущих версий пока нет.")) }
            items(versions, key = { it.id }) { version ->
                TextButton(enabled = !attachmentBusy, onClick = { selectedVersion = version }) {
                    val label = version.note.displayTitle.ifBlank { utilityText("Untitled", "Без названия") }
                    val files = version.note.attachments.size
                    Text(utilityText("Revision ${version.note.revision} · $label · $files files",
                        "Версия ${version.note.revision} · $label · файлов: $files"))
                }
            }
            selectedVersion?.let { version -> item {
                Text(utilityText("Selected revision ${version.note.revision}", "Выбрана версия ${version.note.revision}"), style = MaterialTheme.typography.titleSmall)
                Text(version.note.body.take(4000))
                if (version.note.body.length > 4000) Text(utilityText("Preview shows the first 4000 characters. Restore includes the complete note and files.", "Показаны первые 4000 символов. При восстановлении будут возвращены полный текст и файлы."))
                val folder = version.note.folder.orEmpty()
                val tags = version.note.tags.joinToString(", ")
                Text(utilityText("Folder: $folder · $tags", "Папка: $folder · $tags"))
                TextButton(enabled = !attachmentBusy, onClick = { restoreConfirm = true }) { Text(utilityText("Restore this version", "Восстановить эту версию")) }
            } }
        } },
        confirmButton = { TextButton(enabled = !attachmentBusy, onClick = { history = null; selectedVersion = null }) { Text(utilityText("Close", "Закрыть")) } }) }
    if (restoreConfirm) AlertDialog(onDismissRequest = { if (!attachmentBusy) restoreConfirm = false },
        title = { ExcludeWindowFromCapture(); Text(utilityText("Restore this version?", "Восстановить эту версию?")) },
        text = { Text(utilityText("Its text, folder, tags and files become current. The current version is retained within history limits.", "Текст, папка, теги и файлы выбранной версии станут текущими. Текущая версия сохранится в пределах лимита истории.")) },
        confirmButton = { TextButton(enabled = !attachmentBusy, onClick = {
            val version = selectedVersion ?: return@TextButton
            attachmentBusy = true; restoringHistory = true
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    onRestoreRevision(version.id)
                    draft = null; history = null; restoreConfirm = false; onBack()
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (_: Exception) { attachmentFailed = true
                } finally { attachmentBusy = false; restoringHistory = false }
            }
        }) { Text(utilityText("Restore version", "Восстановить версию")) } },
        dismissButton = { TextButton(enabled = !attachmentBusy, onClick = { restoreConfirm = false }) { Text(utilityText("Cancel", "Отмена")) } })

    pendingRemoval?.let { id ->
        AlertDialog(onDismissRequest = { if (!attachmentBusy) pendingRemoval = null },
            title = { ExcludeWindowFromCapture(); Text(utilityText("Remove this attachment?", "Удалить вложение?")) },
            text = { Text(utilityText("The file is removed from the current version. Earlier versions may retain it until history expires or the note is permanently deleted.", "Файл будет удалён из текущей версии. Он может остаться в предыдущих версиях до истечения срока их хранения или до окончательного удаления заметки.")) },
            confirmButton = { TextButton(enabled = !attachmentBusy, onClick = {
                attachmentBusy = true
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try { onRemoveAttachment(id); pendingRemoval = null; attachmentFailed = false
                    } catch (cancelled: CancellationException) { throw cancelled
                    } catch (_: Exception) { attachmentFailed = true
                    } finally { attachmentBusy = false }
                }
            }) { Text(utilityText("Remove", "Удалить")) } },
            dismissButton = { TextButton(enabled = !attachmentBusy, onClick = { pendingRemoval = null }) { Text(utilityText("Cancel", "Отмена")) } })
    }
    val colors = LocalChurColors.current
    Scaffold(
        containerColor = notesCanvas(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = notesCanvas(), navigationIconContentColor = notesAccent()),
                title = { Text(utilityText("Note", "Заметка"), style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(enabled = !attachmentBusy, onClick = requestBack) {
                        Icon(BackGlyph, contentDescription = utilityText("Back", "Назад"))
                    }
                },
                actions = {
                    IconButton(enabled = !exit.requested && !attachmentBusy, onClick = { requestLeave(true) }) { Icon(SettingsGlyph, contentDescription = utilityText("Settings", "Настройки")) }
                    TextButton(onClick = { panel = if (panel == NoteEditorPanel.MORE) null else NoteEditorPanel.MORE }) {
                        Text(utilityText("More", "Ещё"))
                    }
                },
            )
        },
    ) { padding ->
        ChurPage(Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = ChurSpacing.gutter),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { changed -> draft?.let { draft = changed to it.second } },
                    enabled = !exit.requested && !attachmentBusy,
                    singleLine = true,
                    label = { Text(utilityText("Title", "Заголовок")) },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                        cursorColor = notesAccent(), focusedLabelColor = notesAccent()),
                )
                val clean = samePublicNoteContent(current, savedNote)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (panel == NoteEditorPanel.MORE) Checkbox(pinned, onCheckedChange = { pinned = it }, enabled = !exit.requested && !attachmentBusy)
                    if (panel == NoteEditorPanel.MORE) Text(utilityText("Pinned", "Закреплено"))
                    val status = when {
                        writeFailed -> utilityText("Save failed", "Ошибка сохранения")
                        clean -> utilityText("Saved", "Сохранено")
                        open.isNew && savedNote == null && title.isBlank() && body.isBlank() && attachments.isEmpty() ->
                            utilityText("Draft", "Черновик")
                        else -> utilityText("Saving…", "Сохранение…")
                    }
                    Text(status, modifier = Modifier.weight(1f).padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium,
                        color = if (writeFailed) colors.error else colors.inkMuted)
                    if (writeFailed) TextButton(onClick = { currentDraftNote()?.let(onSave) }) { Text(utilityText("Retry", "Повторить")) }
                }
                if (exportFailed) Text(utilityText("The file could not be exported. Try again.", "Не удалось экспортировать файл. Повторите попытку."), color = colors.error)
                MarkdownEditor(body, { changed -> draft?.let { draft = it.first to changed } }, { draft?.second }, format == NoteFormat.MARKDOWN,
                    { formatName = if (it) NoteFormat.MARKDOWN.name else NoteFormat.PLAIN_TEXT.name }, Modifier.fillMaxWidth().height(400.dp), enabled = !exit.requested && !attachmentBusy,
                    attachmentIds = attachments.map { it.id }.toSet(),
                    readAttachment = { id ->
                        require(attachments.any { it.id == id }) { "attachment not found" }
                        onReadAttachment(id)
                    })
                TextButton(onClick = {
                    panel = if (panel == NoteEditorPanel.ATTACHMENTS) null else NoteEditorPanel.ATTACHMENTS
                }) { Text(utilityText("Images and attachments", "Изображения и файлы")) }
                if (panel == NoteEditorPanel.MORE) {
                    PublicNoteExportAction(title, body, format == NoteFormat.MARKDOWN, enabled = !exit.requested && !attachmentBusy, onFailure = { exportFailed = true })
                    PublicNoteBinaryExportAction(notePackageExportFilename(title),
                        "application/vnd.chur.note+json", enabled = !exit.requested && !attachmentBusy,
                        label = utilityText("Export note package", "Экспортировать пакет заметки"), load = { onExportPackage(requireNotNull(currentDraftNote())) },
                        onFailure = { attachmentFailed = true })
                    TextButton(enabled = !exit.requested && !attachmentBusy, onClick = { confirmingDelete = true }) { Text(utilityText("Trash", "Корзина")) }
                    NoteOrganizationFields(savedNote?.folder.orEmpty(), savedNote?.tags.orEmpty(), clean && !attachmentBusy && !exit.requested,
                        onApply = { folder, tags ->
                            attachmentBusy = true
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try { onOrganize(folder.takeIf { it.isNotEmpty() }, tags); attachmentFailed = false
                                } catch (cancelled: CancellationException) { throw cancelled
                                } catch (_: Exception) { attachmentFailed = true
                                } finally { attachmentBusy = false }
                            }
                        })
                    TextButton(enabled = clean && !attachmentBusy && !exit.requested, onClick = {
                        attachmentBusy = true
                        scope.launch { try { history = onHistory(); selectedVersion = null; attachmentFailed = false
                        } catch (cancelled: CancellationException) { throw cancelled
                        } catch (_: Exception) { attachmentFailed = true
                        } finally { attachmentBusy = false } }
                    }) { Text(utilityText("Version history", "История версий")) }
                }
                if (panel == NoteEditorPanel.ATTACHMENTS) {
                    NoteBinaryImportAction(utilityText("Add image or file", "Добавить изображение или файл"), NoteAttachments.MAX_FILE_BYTES,
                        enabled = !exit.requested && !attachmentBusy && attachments.size < NoteAttachments.MAX_ATTACHMENTS,
                        onImported = { name, bytes ->
                            attachmentBusy = true
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    val added = onAddAttachment(requireNotNull(currentDraftNote()), name, bytes)
                                    draft?.takeIf { NoteFormat.valueOf(formatName) == NoteFormat.MARKDOWN }?.let { text ->
                                        val reference = attachmentMarkdownReference(added.name, added.id, added.mimeType.startsWith("image/"))
                                        draft = text.first to (text.second + if (text.second.isEmpty()) reference else "\n\n$reference")
                                    }
                                    attachmentFailed = false
                                } catch (cancelled: CancellationException) { throw cancelled
                                } catch (_: Exception) { attachmentFailed = true
                                } finally { bytes.fill(0); attachmentBusy = false }
                            }
                        }, onFailure = { attachmentFailed = true })
                }
                if (attachmentBusy) Text(utilityText("Updating attachments…", "Обновление вложений…"))
                if (attachmentFailed) Text(utilityText("The attachment operation failed. Your note is still here. Try again.", "Не удалось обновить вложения. Заметка сохранена. Повторите попытку."), color = colors.error)
                if (panel == NoteEditorPanel.ATTACHMENTS) attachments.forEach { attachment ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(LocalCardPadding.current), verticalArrangement = Arrangement.spacedBy(ChurSpacing.one)) {
                            Text(attachment.name, style = MaterialTheme.typography.titleSmall)
                            Text(utilityText("${attachment.sizeBytes} bytes · ${attachment.mimeType}", "${attachment.sizeBytes} Б · ${attachment.mimeType}"), style = MaterialTheme.typography.bodySmall)
                            if (attachment.mimeType.startsWith("image/")) NoteAttachmentImage(attachment.id, attachment.name,
                                read = { onReadAttachment(attachment.id) })
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                                PublicNoteBinaryExportAction(attachment.name, attachment.mimeType,
                                    enabled = !exit.requested && !attachmentBusy, load = { onReadAttachment(attachment.id) },
                                    onFailure = { attachmentFailed = true })
                                TextButton(enabled = !exit.requested && !attachmentBusy, onClick = { pendingRemoval = attachment.id }) {
                                    Text(utilityText("Remove attachment", "Удалить вложение"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class NoteEditorPanel { MORE, ATTACHMENTS }

internal class PublicNoteExitGuard {
    var requested: Boolean by mutableStateOf(false)
        private set

    fun request(current: Note, saved: Note?, onSave: (Note) -> Unit, onClose: () -> Unit) {
        if (samePublicNoteContent(current, saved)) {
            requested = false
            onClose()
        } else {
            requested = true
            onSave(current)
        }
    }

    fun acknowledge(current: Note, saved: Note?, onClose: () -> Unit) {
        if (requested && samePublicNoteContent(current, saved)) {
            requested = false
            onClose()
        }
    }

    fun keepEditing() { requested = false }
    fun discard(onClose: () -> Unit) { requested = false; onClose() }
}

internal fun samePublicNoteContent(current: Note, saved: Note?): Boolean =
    saved != null && current.copy(updatedMs = saved.updatedMs) == saved

@Composable
internal fun rememberNoteDraft(
    open: OpenNote,
    onSave: (Note) -> Unit,
    onRemove: (String) -> Unit,
    hasAttachments: () -> Boolean = { false },
): MutableState<Pair<String, String>?> {
    val note = open.note
    val draft = rememberSaveable(note.id, saver = DraftSaver) {
        mutableStateOf<Pair<String, String>?>(if (open.restored) null else note.title to note.body)
    }
    val save by rememberUpdatedState(onSave)
    val remove by rememberUpdatedState(onRemove)
    val attachmentsPresent by rememberUpdatedState(hasAttachments)
    val text = draft.value ?: return draft

    LaunchedEffect(text) {
        delay(AUTOSAVE_DELAY_MS)
        save(note.copy(title = text.first, body = text.second))
    }
    DisposableEffect(note.id) {
        onDispose {
            val (title, body) = draft.value ?: return@onDispose
            if (open.isNew && title.isBlank() && body.isBlank() && !attachmentsPresent()) {
                remove(note.id)
            } else {
                save(note.copy(title = title, body = body))
            }
        }
    }
    return draft
}

private const val AUTOSAVE_DELAY_MS = 500L

// shortcut: a longer draft is not saved state, because the Android saved-state
// Bundle has a size ceiling that a note does not: past the binder's 1 MB
// transaction limit, onStop throws TransactionTooLargeException, and Android's
// guidance for saved state is under 50 KB, which 20,000 UTF-16 characters keep
// to. Above it a recreation or a process restart closes the editor, and the
// note opens again from the list, that is from the store. Keep drafts in the
// store by id if long notes must reopen in the editor.
internal const val DRAFT_STATE_LIMIT = 20_000

internal val DraftSaver: Saver<MutableState<Pair<String, String>?>, Any> = Saver(
    save = { draft ->
        draft.value?.takeIf { (title, body) -> title.length + body.length <= DRAFT_STATE_LIMIT }?.toList() ?: false
    },
    restore = { saved -> mutableStateOf((saved as? List<*>)?.let { it[0] as String to it[1] as String }) },
)

data class OpenNote(val note: Note, val isNew: Boolean, val restored: Boolean = false)

@Composable
fun rememberOpenNote(): MutableState<OpenNote?> =
    rememberSaveable(stateSaver = OpenNoteSaver) { mutableStateOf(null) }

internal val OpenNoteSaver: Saver<OpenNote?, Any> = Saver(
    save = { open -> open?.run { listOf(note.id, note.updatedMs, note.pinned, isNew, note.format.name, note.recoveryEpoch) } },
    restore = restoreNote@{ saved ->
        val fields = saved as? List<*> ?: return@restoreNote null
        if (fields.size != 6) return@restoreNote null
        val id = fields[0] as? String ?: return@restoreNote null
        val updatedMs = fields[1] as? Long ?: return@restoreNote null
        val pinned = fields[2] as? Boolean ?: return@restoreNote null
        val isNew = fields[3] as? Boolean ?: return@restoreNote null
        val format = NoteFormat.entries.firstOrNull { it.name == fields[4] } ?: return@restoreNote null
        val epoch = fields[5] as? Long ?: return@restoreNote null
        if (id.isBlank() || epoch < 0) return@restoreNote null
        OpenNote(Note(id, "", "", updatedMs, pinned, format, recoveryEpoch = epoch), isNew = isNew, restored = true)
    },
)
