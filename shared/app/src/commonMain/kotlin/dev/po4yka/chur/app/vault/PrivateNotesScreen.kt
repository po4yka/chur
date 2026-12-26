package dev.po4yka.chur.app.vault

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.ActiveOperation
import dev.po4yka.chur.app.Notice
import dev.po4yka.chur.app.PrivateNoteConfirmation
import dev.po4yka.chur.app.PrivateNoteEditorState
import dev.po4yka.chur.app.PrivateNotesActions
import dev.po4yka.chur.app.PrivateNoteInputPolicy
import dev.po4yka.chur.app.PrivateNotesUiState
import dev.po4yka.chur.app.privateKeyboardOptions
import dev.po4yka.chur.app.privateNoteTextFieldPolicy
import dev.po4yka.chur.app.notes.MarkdownEditor
import dev.po4yka.chur.app.notes.NoteImportAction
import dev.po4yka.chur.app.notes.NoteBinaryImportAction
import dev.po4yka.chur.app.notes.NoteAttachmentImage
import dev.po4yka.chur.app.notes.NoteOrganizationFields
import dev.po4yka.chur.app.notes.NoteFilterFields
import dev.po4yka.chur.app.notes.NoteFilterSummary
import dev.po4yka.chur.app.notes.attachmentMarkdownReference
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.notes.NoteAttachments
import dev.po4yka.chur.ffi.PrivateNoteFormat
import dev.po4yka.chur.app.theme.BackGlyph
import dev.po4yka.chur.app.theme.ChurPage
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.LocalCardPadding
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.PlusGlyph
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors

@Composable
fun PrivateNotesScreen(
    state: PrivateNotesUiState,
    actions: PrivateNotesActions,
    onLock: () -> Unit,
    onPanic: () -> Unit,
    operation: ActiveOperation? = null,
    onCancelOperation: () -> Unit = {},
    notice: Notice? = null,
    onNoticeShown: (Long) -> Unit = {},
    onImportActivity: (Boolean) -> Unit = {},
) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        PrivateNoteInputPolicy {
            PrivateNotesContent(state, actions, onLock, onPanic, operation, onCancelOperation, notice, onNoticeShown, onImportActivity)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrivateNotesContent(
    state: PrivateNotesUiState,
    actions: PrivateNotesActions,
    onLock: () -> Unit,
    onPanic: () -> Unit,
    operation: ActiveOperation?,
    onCancelOperation: () -> Unit,
    notice: Notice?,
    onNoticeShown: (Long) -> Unit,
    onImportActivity: (Boolean) -> Unit,
) {
    val colors = LocalChurColors.current
    val editor = state.editor
    val selecting = editor == null && state.selection.isNotEmpty()
    val busy = state.busy || operation != null
    Scaffold(
        containerColor = colors.canvas,
        topBar = {
            TopAppBar(
                title = { Text(if (selecting) utilityText("${state.selection.size} selected", "Выбрано: ${state.selection.size}") else if (editor == null) utilityText("Private notes", "Приватные заметки")
                    else if (editor.trashed) utilityText("Trashed note", "Заметка в корзине") else utilityText("Private note", "Приватная заметка"),
                    maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(enabled = !state.busy, onClick = actions::back) {
                    Icon(BackGlyph, contentDescription = if (selecting) utilityText("Clear selection", "Снять выделение") else utilityText("Back", "Назад"))
                } },
                actions = {
                    if (selecting) TextButton(onClick = actions::exportEncryptedSelection, enabled = !busy,
                        modifier = Modifier.semantics { contentDescription = utilityText("Create encrypted archive", "Создать зашифрованный архив") }) { Text(utilityText("Archive", "Архив")) }
                    if (editor != null && !editor.trashed) TextButton(onClick = actions::save,
                        enabled = editor.canSave && !busy, modifier = Modifier.testTag("private-note-save")) { Text(utilityText("Save", "Сохранить")) }
                    if (editor == null && !state.trash && !busy && !selecting) IconButton(onClick = actions::create) {
                        Icon(PlusGlyph, contentDescription = utilityText("New private note", "Новая приватная заметка"))
                    }
                    LockControl(onLock, onPanic)
                },
            )
        },
        snackbarHost = { NoticeHost(notice, onNoticeShown) },
    ) { padding ->
        ChurPage(Modifier.fillMaxSize().padding(padding).imePadding()) {
            val headerHeight = maxHeight / 2
            Column(Modifier.fillMaxSize()) {
                if (editor == null) {
                    PrivateNotesList(state, actions, busy, Modifier.weight(1f), onImportActivity, headerHeight)
                } else if (state.history != null) {
                    PrivateNoteHistory(state, actions, busy, Modifier.weight(1f))
                } else {
                    PrivateNoteEditor(editor, actions, busy, Modifier.weight(1f), onImportActivity)
                }
                state.error?.let {
                    Text(it, modifier = Modifier.padding(vertical = ChurSpacing.gutter).semantics { liveRegion = LiveRegionMode.Polite }, color = colors.error,
                        style = MaterialTheme.typography.bodyMedium)
                }
                operation?.let { OperationProgressCard(it, onCancelOperation,
                    Modifier.fillMaxWidth()) }
                if (state.busy) Text(utilityText("Saving or loading note…", "Сохранение или загрузка заметки…"), modifier = Modifier.padding(vertical = ChurSpacing.gutter),
                    color = colors.inkMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    state.confirmation?.let { confirmation ->
        val leave = confirmation == PrivateNoteConfirmation.LEAVE
        val export = confirmation == PrivateNoteConfirmation.EXPORT || confirmation == PrivateNoteConfirmation.ENCRYPTED_EXPORT
        PrivateAlertDialog(
            onDismissRequest = actions::dismissConfirmation,
            title = { Text(when (confirmation) {
                PrivateNoteConfirmation.LEAVE -> utilityText("Save changes before leaving?", "Сохранить изменения перед выходом?")
                PrivateNoteConfirmation.TRASH -> utilityText("Move note to Trash?", "Переместить заметку в корзину?")
                PrivateNoteConfirmation.PURGE -> utilityText("Delete this note permanently?", "Удалить эту заметку навсегда?")
                PrivateNoteConfirmation.EXPORT, PrivateNoteConfirmation.ENCRYPTED_EXPORT -> utilityText("Save changes before exporting?", "Сохранить изменения перед экспортом?")
            }) },
            text = { Text(when (confirmation) {
                PrivateNoteConfirmation.LEAVE -> utilityText(
                    "Keep editing, save your changes, or discard this unsaved text.",
                    "Продолжите редактирование, сохраните изменения или отмените их.",
                )
                PrivateNoteConfirmation.TRASH -> if (editor?.dirty == true) utilityText(
                    "The saved note moves to Trash. Unsaved changes are discarded.",
                    "Сохранённая заметка будет перемещена в корзину. Несохранённые изменения будут утрачены.",
                )
                    else utilityText("You can restore this note from Trash.", "Вы можете восстановить эту заметку из корзины.")
                PrivateNoteConfirmation.PURGE -> utilityText(
                    "This removes the note from this vault. You cannot undo this.",
                    "Заметка будет удалена из хранилища. Это действие необратимо.",
                )
                PrivateNoteConfirmation.EXPORT -> utilityText(
                    "Export uses the saved note. Save these changes first, then choose a destination.",
                    "Экспортируется сохранённая версия заметки. Сохраните изменения, затем выберите место назначения.",
                )
                PrivateNoteConfirmation.ENCRYPTED_EXPORT -> utilityText(
                    "The encrypted archive uses the saved note. Save these changes first, then set an archive password.",
                    "В зашифрованный архив попадёт сохранённая версия заметки. Сохраните изменения и задайте пароль архива.",
                )
            }) },
            confirmButton = {
                when {
                    leave -> TextButton(enabled = editor?.canSave == true && !busy, onClick = actions::saveAndBack) { Text(utilityText("Save and leave", "Сохранить и выйти")) }
                    export -> TextButton(enabled = editor?.canSave == true && !busy, onClick = actions::saveAndExport) { Text(utilityText("Save and export", "Сохранить и экспортировать")) }
                    else -> Button(enabled = !busy, colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error, contentColor = colors.onInk), onClick = {
                        if (confirmation == PrivateNoteConfirmation.TRASH) actions.trash() else actions.purge()
                    }) { Text(if (confirmation == PrivateNoteConfirmation.TRASH) utilityText("Move to Trash", "В корзину") else utilityText("Delete permanently", "Удалить навсегда")) }
                }
            },
            dismissButton = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                    if (leave) TextButton(enabled = !busy, onClick = actions::discardAndBack) { Text(utilityText("Discard", "Не сохранять")) }
                    TextButton(onClick = actions::dismissConfirmation) { Text(if (leave) utilityText("Keep editing", "Продолжить редактирование") else utilityText("Cancel", "Отмена")) }
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PrivateNotesList(state: PrivateNotesUiState, actions: PrivateNotesActions, busy: Boolean, modifier: Modifier, onImportActivity: (Boolean) -> Unit, headerHeight: Dp) {
    var importFailed by remember { mutableStateOf(false) }
    val colors = LocalChurColors.current
    val selecting = state.selection.isNotEmpty()
    if (state.filtersVisible) PrivateAlertDialog(onDismissRequest = { actions.showFilters(false) },
        title = { Text(utilityText("Folders and tags", "Папки и метки")) },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            NoteFilterFields(state.folderFilter, state.tagFilter, !busy, private = true,
                onActivity = actions::activity, onApply = actions::filter)
        } },
        confirmButton = { TextButton(onClick = { actions.showFilters(false) }) { Text(utilityText("Close", "Закрыть")) } })
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
        Column(Modifier.heightIn(max = headerHeight).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                if (!state.trash && !selecting) NoteImportAction(enabled = !busy,
                    onImported = actions::importMarkdown, onFailure = { importFailed = true }, onPickerActive = onImportActivity)
                if (!state.trash && !selecting) NoteBinaryImportAction(utilityText("Import package", "Импорт пакета"), NoteAttachments.MAX_PACKAGE_BYTES,
                    enabled = !busy, onPickerActive = onImportActivity,
                    onImported = { _, bytes -> actions.importPackage(bytes) }, onFailure = { importFailed = true })
                if (!selecting) TextButton(enabled = !busy, onClick = { actions.showTrash(!state.trash) }) {
                    Text(if (state.trash) utilityText("Active notes", "Активные заметки") else utilityText("Trash", "Корзина"))
                }
                if (!selecting) TextButton(enabled = !busy && !state.loading, onClick = actions::refresh) { Text(utilityText("Refresh", "Обновить")) }
                if (!selecting) TextButton(enabled = !busy && !state.filtersVisible, onClick = { actions.showFilters(true) }) { Text(utilityText("Folders and tags", "Папки и метки")) }
                if (!state.trash) TextButton(enabled = !busy && !state.loading && state.notes.isNotEmpty(),
                    onClick = actions::selectPage) { Text(utilityText("Select page", "Выбрать страницу")) }
            }
            if (importFailed) Text(utilityText(
                "Import failed. Use UTF-8 Markdown up to 256 KiB or a .churnote package up to 24 MiB.",
                "Не удалось импортировать файл. Выберите Markdown в UTF-8 до 256 КиБ или пакет .churnote до 24 МиБ.",
            ), color = colors.error)
            NoteFilterSummary(state.folderFilter, state.tagFilter, !busy && !state.filtersVisible) { actions.filter("", "") }
            OutlinedTextField(value = state.terms, onValueChange = actions::search, enabled = !busy, singleLine = true,
                label = { Text(if (state.trash) utilityText("Search Trash", "Поиск в корзине") else utilityText("Search private notes", "Поиск по приватным заметкам")) },
                keyboardOptions = privateKeyboardOptions().copy(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().privateNoteTextFieldPolicy().testTag("private-note-search"),
                colors = churOutlinedTextFieldColors())
            when {
                state.loading -> Text(utilityText("Loading private notes…", "Загрузка приватных заметок…"), color = colors.inkMuted)
                state.notes.isEmpty() && state.error == null -> Text(if (state.terms.isNotBlank() || state.folderFilter.isNotEmpty() || state.tagFilter.isNotEmpty()) utilityText("No matching private notes.", "Подходящих заметок нет.")
                    else if (state.trash) utilityText("Trash is empty.", "Корзина пуста.") else utilityText(
                        "No private notes yet. Create one to keep text in this vault.",
                        "Приватных заметок пока нет. Создайте заметку, чтобы сохранить текст в хранилище.",
                    ),
                    color = colors.inkMuted)
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
            items(state.notes, key = { it.id }) { note ->
                val selectedNote = note.id in state.selection
                Surface(color = if (selectedNote) colors.accentSoft else colors.surfaceSunken, modifier = Modifier.fillMaxWidth()
                    .semantics { selected = selectedNote }
                    .combinedClickable(enabled = !busy, onClickLabel = if (selecting) utilityText("Select private note", "Выбрать приватную заметку") else utilityText("Open private note", "Открыть приватную заметку"),
                        onClick = { if (selecting) actions.toggleSelection(note) else actions.open(note) },
                        onLongClickLabel = if (state.trash) null else utilityText("Select private note", "Выбрать приватную заметку"),
                        onLongClick = if (state.trash) null else ({ actions.toggleSelection(note) }))) {
                    Row(Modifier.padding(LocalCardPadding.current), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                        if (selecting) Checkbox(checked = selectedNote,
                            onCheckedChange = { actions.toggleSelection(note) }, enabled = !busy,
                            modifier = Modifier.semantics { contentDescription = utilityText("Select private note", "Выбрать приватную заметку") })
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ChurSpacing.one)) {
                            Text(note.title.ifBlank { utilityText("Untitled note", "Заметка без названия") }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = colors.ink, style = MaterialTheme.typography.titleSmall)
                            if (note.preview.isNotBlank()) Text(note.preview, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = colors.inkMuted, style = MaterialTheme.typography.bodyMedium)
                            if (note.pinned) Text(utilityText("Pinned", "Закреплено"), color = colors.inkMuted, style = MaterialTheme.typography.labelSmall)
                            state.organization[note.id]?.let { organization ->
                                if (organization.folder.isNotEmpty()) Text(utilityText("Folder: ${organization.folder}", "Папка: ${organization.folder}"), style = MaterialTheme.typography.labelSmall)
                                if (organization.tags.isNotEmpty()) Text(organization.tags.joinToString(" · ") { "#$it" }, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (!state.trash && !selecting) TextButton(enabled = !busy, onClick = { actions.pin(note) }) {
                            Text(if (note.pinned) utilityText("Unpin", "Открепить") else utilityText("Pin", "Закрепить"))
                        }
                    }
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = state.hasPrevious && !state.loading && !busy, onClick = actions::previousPage) { Text(utilityText("Previous", "Назад")) }
            Text(utilityText("Page ${state.page}", "Страница ${state.page}"), color = colors.inkMuted, style = MaterialTheme.typography.bodySmall)
            TextButton(enabled = state.hasNext && !state.loading && !busy, onClick = actions::nextPage) { Text(utilityText("Next", "Далее")) }
        }
    }
}

@Composable
private fun PrivateNoteEditor(editor: PrivateNoteEditorState, actions: PrivateNotesActions, busy: Boolean, modifier: Modifier,
    onImportActivity: (Boolean) -> Unit) {
    var attachmentFailed by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    val readAttachment: suspend (String) -> ByteArray = { actions.readAttachment(it) }
    val attachmentIds = editor.attachments.map { it.id }.toSet()
    removing?.let { id -> PrivateAlertDialog(
        onDismissRequest = { removing = null }, title = { Text(utilityText("Remove attachment?", "Удалить вложение?")) },
        text = { Text(utilityText(
            "The file is removed from the current version. Earlier versions may retain it until history expires or the note is permanently deleted. Source references remain.",
            "Файл будет удалён из текущей версии. Он может оставаться в старых версиях до истечения срока хранения или удаления заметки навсегда. Ссылки в тексте сохранятся.",
        )) },
        confirmButton = { TextButton(enabled = !busy && !editor.dirty, onClick = { removing = null; actions.removeAttachment(id) }) { Text(utilityText("Remove", "Удалить")) } },
        dismissButton = { TextButton(onClick = { removing = null }) { Text(utilityText("Cancel", "Отмена")) } }) }

    val colors = LocalChurColors.current
    BoxWithConstraints(modifier) {
        val editorHeight = maxOf(360.dp, maxHeight * 0.7f)
        Column(Modifier.fillMaxWidth().testTag("private-note-editor-scroll")
            .verticalScroll(rememberScrollState()).padding(vertical = ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.gutter)) {
            if (editor.trashed && editor.format == PrivateNoteFormat.MARKDOWN) {
                Text(editor.title.ifBlank { utilityText("Untitled note", "Заметка без названия") }, style = MaterialTheme.typography.titleLarge, color = colors.ink)
                dev.po4yka.chur.app.notes.MarkdownPreview(editor.body, Modifier.height(editorHeight).fillMaxWidth(), readAttachment = readAttachment, attachmentIds = attachmentIds)
            } else if (editor.trashed) {
                LazyColumn(Modifier.height(editorHeight), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                    item { Text(editor.title.ifBlank { utilityText("Untitled note", "Заметка без названия") }, style = MaterialTheme.typography.titleLarge, color = colors.ink) }
                    items(documentTextChunks(editor.body)) { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.ink) }
                }
            } else {
                OutlinedTextField(value = editor.title, onValueChange = actions::title, singleLine = true, enabled = !busy,
                    keyboardOptions = privateKeyboardOptions().copy(imeAction = ImeAction.Next), label = { Text(utilityText("Title", "Название")) },
                    modifier = Modifier.fillMaxWidth().privateNoteTextFieldPolicy().testTag("private-note-title"),
                    colors = churOutlinedTextFieldColors())
                MarkdownEditor(editor.body, actions::body, actions::currentBody, editor.format == PrivateNoteFormat.MARKDOWN,
                    { actions.format(if (it) PrivateNoteFormat.MARKDOWN else PrivateNoteFormat.PLAIN_TEXT) },
                    Modifier.fillMaxWidth().height(editorHeight), private = true, enabled = !busy, readAttachment = readAttachment, attachmentIds = attachmentIds)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = editor.pinned, onCheckedChange = actions::pinned, enabled = !busy)
                    Text(utilityText("Pinned", "Закреплено"), color = colors.ink)
                }
                Text(if (editor.dirty) utilityText(
                    "Lock saves unsaved changes. Lock and hide clears them.",
                    "Блокировка сохраняет изменения. Команда «Заблокировать и скрыть» удаляет несохранённый текст.",
                )
                    else if (editor.saved != null) utilityText("Saved in this vault.", "Сохранено в хранилище.") else utilityText("Save to keep this note in the vault.", "Сохраните заметку, чтобы оставить её в хранилище."),
                    style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            }
            if (!editor.trashed) NoteOrganizationFields(editor.organization.folder, editor.organization.tags,
                enabled = !busy && editor.saved != null && !editor.dirty, private = true, onActivity = actions::activity, onApply = actions::organize)
            if (editor.saved != null) TextButton(enabled = !busy && !editor.dirty, onClick = actions::showHistory) { Text(utilityText("Version history", "История версий")) }
            Text(utilityText("Attachments (${editor.attachments.size}/32)", "Вложения (${editor.attachments.size}/32)"), style = MaterialTheme.typography.titleSmall)
            if (!editor.trashed) {
                NoteBinaryImportAction(utilityText("Add image or file", "Добавить изображение или файл"), NoteAttachments.MAX_FILE_BYTES,
                    enabled = !busy && editor.saved != null && !editor.dirty,
                    onPickerActive = onImportActivity, onImported = actions::addAttachment,
                    onFailure = { attachmentFailed = true })
                if (editor.saved == null || editor.dirty) Text(utilityText("Save changes before adding or removing files.", "Сохраните изменения, чтобы добавить или удалить файлы."),
                    style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            }
            if (attachmentFailed) Text(utilityText(
                "Could not import the file. Each file may be up to 8 MiB; a note may hold up to 16 MiB.",
                "Не удалось импортировать файл. Ограничение — 8 МиБ на файл и 16 МиБ на заметку.",
            ), color = colors.error)
            editor.attachments.forEach { attachment ->
                Column(Modifier.fillMaxWidth().padding(vertical = ChurSpacing.one)) {
                    Text(attachment.name, style = MaterialTheme.typography.bodyMedium)
                    Text(utilityText("${attachment.size} bytes · ${attachment.mimeType}", "${attachment.size} Б · ${attachment.mimeType}"), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
                    if (attachment.mimeType.startsWith("image/")) NoteAttachmentImage(attachment.id, attachment.name,
                        read = { actions.readAttachment(attachment.id) })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                        TextButton(enabled = !busy && !editor.dirty, onClick = { actions.exportAttachment(attachment.id) }) { Text(utilityText("Save file", "Сохранить файл")) }
                    }
                    if (!editor.trashed) FlowRow(horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                        TextButton(enabled = !busy && editor.format == PrivateNoteFormat.MARKDOWN, onClick = {
                            actions.body(editor.body + (if (editor.body.isEmpty()) "" else "\n\n") +
                                attachmentMarkdownReference(attachment.name, attachment.id, attachment.mimeType.startsWith("image/")))
                        }) { Text(utilityText("Insert reference", "Вставить ссылку")) }
                        TextButton(enabled = !busy && !editor.dirty, onClick = { removing = attachment.id }) { Text(utilityText("Remove file", "Удалить файл")) }
                    }
                }
            }
            if (editor.attachments.isNotEmpty()) Text(utilityText(
                "Export includes all files in a portable .churnote package. Encrypted archives keep them encrypted.",
                "Все файлы экспортируются в переносимом пакете .churnote. В зашифрованном архиве они останутся зашифрованными.",
            ),
                style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                if (editor.trashed) {
                    TextButton(enabled = !busy, onClick = actions::restore) { Text(utilityText("Restore", "Восстановить")) }
                    TextButton(enabled = !busy, onClick = actions::requestPurge) { Text(utilityText("Delete permanently", "Удалить навсегда")) }
                } else if (editor.saved != null) {
                    TextButton(enabled = !busy, onClick = actions::requestTrash) { Text(utilityText("Move to Trash", "В корзину")) }
                }
                TextButton(enabled = !busy && (editor.saved != null || editor.canSave), onClick = actions::export) { Text(if (editor.attachments.isEmpty()) utilityText("Export", "Экспорт") else utilityText("Export package", "Экспорт пакета")) }
                if (!editor.trashed) TextButton(enabled = !busy && (editor.saved != null || editor.canSave),
                    onClick = actions::exportEncrypted) { Text(utilityText("Encrypted archive", "Зашифрованный архив")) }
            }
        }
    }
}

@Composable
private fun PrivateNoteHistory(state: PrivateNotesUiState, actions: PrivateNotesActions, busy: Boolean, modifier: Modifier) {
    var confirming by remember { mutableStateOf(false) }
    val detail = state.historical
    if (confirming && detail != null) PrivateAlertDialog(onDismissRequest = { if (!busy) confirming = false },
        title = { Text(utilityText("Restore this version?", "Восстановить эту версию?")) },
        text = { Text(utilityText(
            "Its saved text, folder, tags and original files become current. The current version remains in history within retention limits.",
            "Сохранённый текст, папка, метки и исходные файлы станут текущими. Нынешняя версия останется в истории в пределах лимитов хранения.",
        )) },
        confirmButton = { TextButton(enabled = !busy, onClick = { confirming = false; actions.restoreRevision() }) { Text(utilityText("Restore version", "Восстановить версию")) } },
        dismissButton = { TextButton(enabled = !busy, onClick = { confirming = false }) { Text(utilityText("Cancel", "Отмена")) } })
    LazyColumn(modifier.fillMaxWidth().padding(vertical = ChurSpacing.gutter), verticalArrangement = Arrangement.spacedBy(ChurSpacing.one)) {
        item {
            Text(utilityText("Version history", "История версий"), style = MaterialTheme.typography.titleLarge)
            Text(utilityText(
                "History is encrypted in this vault. Up to 20 previous versions and 64 MiB of historical files are retained.",
                "История зашифрована в этом хранилище. Сохраняется до 20 предыдущих версий и до 64 МиБ их файлов.",
            ))
            TextButton(enabled = !busy, onClick = actions::closeHistory) { Text(utilityText("Back to current note", "К текущей заметке")) }
        }
        if (state.history.orEmpty().isEmpty()) item { Text(utilityText("No previous versions yet.", "Предыдущих версий пока нет.")) }
        items(state.history.orEmpty(), key = { it.revision }) { version ->
            TextButton(enabled = !busy, onClick = { actions.previewRevision(version.revision) }) {
                Text(utilityText(
                    "Revision ${version.revision} · ${version.title.ifBlank { "Untitled" }} · ${version.attachmentCount} files",
                    "Версия ${version.revision} · ${version.title.ifBlank { "Без названия" }} · Файлов: ${version.attachmentCount}",
                ))
            }
        }
        detail?.let { selected ->
            item {
                Text(utilityText("Selected revision ${selected.note.revision}", "Выбрана версия ${selected.note.revision}"), style = MaterialTheme.typography.titleMedium)
                Text(selected.note.title)
                Text(utilityText(
                    "Folder: ${selected.organization.folder} · ${selected.organization.tags.joinToString(", ")}",
                    "Папка: ${selected.organization.folder} · ${selected.organization.tags.joinToString(", ")}",
                ))
                Text(utilityText("${selected.attachments.size} original files", "Исходных файлов: ${selected.attachments.size}"))
                if (state.editor?.trashed == false) TextButton(enabled = !busy, onClick = { confirming = true }) { Text(utilityText("Restore this version", "Восстановить эту версию")) }
                else Text(utilityText("Restore the note from Trash before restoring a previous version.", "Сначала восстановите заметку из корзины."))
            }
            items(documentTextChunks(selected.note.body)) { Text(it) }
        }
    }
}
