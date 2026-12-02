package dev.po4yka.chur.app.vault

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.privateKeyboardOptions
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.theme.DestructiveButton
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.TagSummary

@Composable
fun NewAlbumDialog(onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    PrivateAlertDialog(
        presentation = PrivateModalPresentation.Sheet,
        onDismissRequest = onDismiss,
        title = { Text(utilityText("New album", "Новый альбом")) },
        text = {
            OutlinedTextField(
                colors = churOutlinedTextFieldColors(),
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                keyboardOptions = privateKeyboardOptions(),
                label = { Text(utilityText("Album name", "Название альбома")) },
            )
        },
        confirmButton = {
            TextButton(onClick = privateModalAction { onCreate(name.trim()) }, enabled = name.isNotBlank()) {
                Text(utilityText("Create", "Создать"))
            }
        },
        dismissButton = { TextButton(onClick = privateModalAction(onDismiss)) { Text(utilityText("Cancel", "Отмена")) } },
    )
}

@Composable
fun MoveAlbumDialog(
    albums: List<AlbumSummary>,
    album: AlbumSummary,
    onChoose: (AlbumSummary?) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember(album.id) { mutableStateOf("") }
    val destinations = remember(albums, album.id) { albumDestinations(albums, album.id) }
    val matches = remember(destinations, filter) {
        destinations.filter { it.path.contains(filter.trim(), ignoreCase = true) }
    }
    PrivateAlertDialog(
        presentation = PrivateModalPresentation.Sheet,
        onDismissRequest = onDismiss,
        title = { Text(utilityText("Move album", "Переместить альбом")) },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp)) {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it }, singleLine = true,
                    label = { Text(utilityText("Find destination", "Найти место назначения")) }, keyboardOptions = privateKeyboardOptions(),
                    colors = churOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth()
                        .testTag("album-move-filter"),
                )
                LazyColumn(modifier = Modifier.weight(1f, fill = false).fillMaxWidth()
                    .testTag("album-move-destinations")) {
                    item {
                        TextButton(onClick = privateModalAction { onChoose(null) }, modifier = Modifier.fillMaxWidth()
                            .semantics { contentDescription = utilityText("Move album to top level", "Переместить альбом на верхний уровень") }) {
                            Text(utilityText("Top level", "Верхний уровень"), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                        }
                    }
                    items(matches, key = { it.album.id }) { destination ->
                        TextButton(onClick = privateModalAction { onChoose(destination.album) },
                            modifier = Modifier.fillMaxWidth().testTag("album-move-${destination.album.id}")
                                .semantics { contentDescription = utilityText("Move album to ${destination.path}", "Переместить альбом в «${destination.path}»") }) {
                            Text(destination.path, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                        }
                    }
                    if (matches.isEmpty()) item { Text(utilityText("No matching albums", "Подходящих альбомов нет")) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = privateModalAction(onDismiss)) { Text(utilityText("Cancel", "Отмена")) } },
    )
}

@Composable
fun AlbumPickerDialog(
    albums: List<AlbumSummary>,
    currentAlbum: AlbumSummary?,
    move: Boolean,
    onChoose: (AlbumSummary) -> Unit,
    onCreate: (String, AlbumSummary?) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var parent by remember(currentAlbum?.id) { mutableStateOf(currentAlbum) }
    var parentExpanded by remember { mutableStateOf(false) }
    val destinations = remember(albums) { albumDestinations(albums) }
    val verb = if (move) utilityText("Move", "Переместить") else utilityText("Add", "Добавить")
    PrivateAlertDialog(
        presentation = PrivateModalPresentation.Sheet,
        onDismissRequest = onDismiss,
        title = { Text(utilityText("$verb to album", "$verb в альбом")) },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it }, singleLine = true,
                    label = { Text(utilityText("Find destination", "Найти место назначения")) }, keyboardOptions = privateKeyboardOptions(),
                    colors = churOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth(),
                )
                destinations.filter { it.album.id != currentAlbum?.id &&
                    it.path.contains(filter.trim(), ignoreCase = true) }.forEach { destination ->
                    TextButton(
                        onClick = privateModalAction { onChoose(destination.album) },
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = utilityText("$verb to ${destination.path}", "$verb в «${destination.path}»")
                        },
                    ) { Text(destination.path, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start) }
                }
                Text(utilityText("Create a new destination", "Создать новый альбом назначения"))
                OutlinedTextField(
                    colors = churOutlinedTextFieldColors(),
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    keyboardOptions = privateKeyboardOptions(),
                    label = { Text(utilityText("New album name", "Название нового альбома")) },
                )
                Box {
                    TextButton(onClick = { parentExpanded = true }) {
                        Text(utilityText(
                            "Inside: ${destinations.firstOrNull { it.album.id == parent?.id }?.path ?: "Top level"}",
                            "Внутри: ${destinations.firstOrNull { it.album.id == parent?.id }?.path ?: "Верхний уровень"}",
                        ))
                    }
                    PrivateDropdownMenu(expanded = parentExpanded, onDismissRequest = { parentExpanded = false }) {
                        DropdownMenuItem(text = { Text(utilityText("Top level", "Верхний уровень")) }, onClick = {
                            parent = null; parentExpanded = false
                        })
                        destinations.forEach { destination ->
                            DropdownMenuItem(
                                text = { Text(destination.path) },
                                onClick = { parent = destination.album; parentExpanded = false },
                            )
                        }
                    }
                }
                TextButton(onClick = privateModalAction { onCreate(name.trim(), parent) }, enabled = name.isNotBlank()) {
                    Text(utilityText("Create and ${verb.lowercase()}", "Создать и ${verb.lowercase()}"))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = privateModalAction(onDismiss)) { Text(utilityText("Cancel", "Отмена")) } },
    )
}

@Composable
fun TagPickerDialog(
    tags: List<TagSummary>,
    onAdd: (TagSummary) -> Unit,
    onRemove: (TagSummary) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    val existing = tags.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
    PrivateAlertDialog(
        presentation = PrivateModalPresentation.Sheet,
        onDismissRequest = onDismiss,
        title = { Text(utilityText("Tags", "Метки")) },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp)) {
                OutlinedTextField(colors = churOutlinedTextFieldColors(), value = filter,
                    onValueChange = { filter = it }, singleLine = true,
                    keyboardOptions = privateKeyboardOptions(), label = { Text(utilityText("Find tag", "Найти метку")) })
                LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                    items(tags.filter { it.name.contains(filter, ignoreCase = true) }, key = { it.id }) { tag ->
                    Column {
                        TextButton(onClick = privateModalAction { onAdd(tag) }) { Text(utilityText("Add ${tag.name}", "Добавить метку «${tag.name}»")) }
                        TextButton(onClick = privateModalAction { onRemove(tag) }) { Text(utilityText("Remove", "Удалить")) }
                    }
                    }
                }
                OutlinedTextField(
                    colors = churOutlinedTextFieldColors(),
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    keyboardOptions = privateKeyboardOptions(),
                    label = { Text(utilityText("New tag name", "Название новой метки")) },
                )
                TextButton(
                    onClick = privateModalAction { if (existing == null) onCreate(name.trim()) else onAdd(existing) },
                    enabled = name.isNotBlank(),
                ) {
                    Text(if (existing == null) utilityText("Create and add", "Создать и добавить") else utilityText("Add existing tag", "Добавить существующую метку"))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = privateModalAction(onDismiss)) { Text(utilityText("Cancel", "Отмена")) } },
    )
}

/** Browses tag scopes and manages their private names and memberships. */
@Composable
fun TagBrowserDialog(
    tags: List<TagSummary>,
    onOpen: (TagSummary) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (TagSummary, String) -> Unit,
    onDelete: (TagSummary) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<TagSummary?>(null) }
    var deleting by remember { mutableStateOf<TagSummary?>(null) }
    PrivateAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(utilityText("Tags", "Метки")) },
        text = {
            Column(modifier = Modifier.heightIn(max = 420.dp)) {
                OutlinedTextField(colors = churOutlinedTextFieldColors(), value = filter,
                    onValueChange = { filter = it }, singleLine = true,
                    keyboardOptions = privateKeyboardOptions(), label = { Text(utilityText("Find tag", "Найти метку")) })
                LazyColumn(modifier = Modifier.heightIn(max = 270.dp)) {
                    items(tags.filter { it.name.contains(filter, ignoreCase = true) }, key = { it.id }) { tag ->
                        Column {
                            TextButton(onClick = { onOpen(tag) }) { Text(tag.name) }
                            TextButton(onClick = { editing = tag; name = tag.name }) { Text(utilityText("Rename ${tag.name}", "Переименовать метку «${tag.name}»")) }
                            TextButton(onClick = { deleting = tag }) { Text(utilityText("Delete ${tag.name}", "Удалить метку «${tag.name}»")) }
                        }
                    }
                }
                OutlinedTextField(colors = churOutlinedTextFieldColors(), value = name,
                    onValueChange = { name = it }, singleLine = true,
                    keyboardOptions = privateKeyboardOptions(),
                    label = { Text(if (editing == null) utilityText("New tag", "Новая метка") else utilityText("Rename ${editing?.name}", "Переименовать «${editing?.name}»")) })
                TextButton(onClick = {
                    val value = name.trim()
                    val tag = editing
                    if (tag == null) onCreate(value) else onRename(tag, value)
                    editing = null
                    name = ""
                }, enabled = name.isNotBlank()) {
                    Text(if (editing == null) utilityText("Create tag", "Создать метку") else utilityText("Save name", "Сохранить название"))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(utilityText("Close", "Закрыть")) } },
    )
    deleting?.let { tag ->
        PrivateAlertDialog(onDismissRequest = { deleting = null }, title = { Text(utilityText("Delete ${tag.name}?", "Удалить метку «${tag.name}»?")) },
            text = { Text(utilityText(
                "This removes the tag from its media. The media stays in the vault.",
                "Метка будет снята со всех материалов. Материалы останутся в хранилище.",
            )) },
            confirmButton = { DestructiveButton(onClick = {
                deleting = null
                onDelete(tag)
            }) { Text(utilityText("Delete tag", "Удалить метку")) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(utilityText("Cancel", "Отмена")) } })
    }
}

/**
 * Confirms a move to Trash or a permanent deletion, in the words of
 * `DESIGN.md` §27.
 *
 * Only the permanent one gets the destructive button of §26: a move to Trash
 * can be taken back, from Trash or from the snackbar's undo.
 */
@Composable
fun DeleteSelectionDialog(count: Int, onDelete: () -> Unit, onDismiss: () -> Unit,
    permanent: Boolean = false, emptyTrash: Boolean = false) {
    PrivateAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (permanent) utilityText("Delete permanently?", "Удалить навсегда?") else utilityText("Move to Trash?", "Переместить в корзину?")) },
        text = { Text(when {
            emptyTrash -> utilityText(
                "This removes Chur's local keys and encrypted objects for everything in Trash. " +
                    "Copies exported elsewhere are not affected.",
                "Чур удалит локальные ключи и зашифрованные объекты для всего содержимого корзины. " +
                    "Экспортированные копии сохранятся.",
            )
            permanent && count == 1 -> utilityText(
                "This removes Chur's local key and encrypted object. " +
                    "Copies exported elsewhere are not affected.",
                "Чур удалит локальный ключ и зашифрованный объект. " +
                    "Экспортированные копии сохранятся.",
            )
            permanent -> utilityText(
                "This removes Chur's local keys and encrypted objects for these $count items. " +
                    "Copies exported elsewhere are not affected.",
                "Чур удалит локальные ключи и зашифрованные объекты. Выбрано объектов: $count. " +
                    "Экспортированные копии сохранятся.",
            )
            count == 1 -> utilityText(
                "Chur keeps this item for at least 30 days so you can restore it.",
                "Объект останется в корзине как минимум на 30 дней. Вы сможете его восстановить.",
            )
            else -> utilityText(
                "Chur keeps these $count items for at least 30 days so you can restore them.",
                "Объекты останутся в корзине как минимум на 30 дней. Вы сможете их восстановить. Объектов: $count.",
            )
        }) },
        confirmButton = {
            if (permanent) {
                DestructiveButton(onClick = onDelete) { Text(if (emptyTrash) utilityText("Empty trash", "Очистить корзину") else utilityText("Delete permanently", "Удалить навсегда")) }
            } else {
                TextButton(onClick = onDelete) { Text(utilityText("Move to Trash", "В корзину")) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(utilityText("Cancel", "Отмена")) } },
    )
}
