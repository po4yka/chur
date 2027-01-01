package dev.po4yka.chur.app.publicshell

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.po4yka.chur.app.PrivateTextInput

@Composable
internal fun GalleryDateDialog(onSearch: (String) -> Boolean, onClose: () -> Unit) = PrivateTextInput(enabled = true) {
    var date by remember { mutableStateOf("") }
    var missing by remember { mutableStateOf(false) }
    fun submit() {
        if (date.length != 8) return
        val value = date
        date = ""
        if (onSearch(value)) onClose() else missing = true
    }
    val errorText = utilityText("No photos or videos on this date.", "В этот день нет фото или видео.")
    AlertDialog(onDismissRequest = onClose, title = { Text(utilityText("Find by date", "Найти по дате")) }, text = {
        OutlinedTextField(date, { if (it.length <= 8 && it.all { c -> c in '0'..'9' }) { date = it; missing = false } },
            label = { Text(utilityText("Date (YYYYMMDD)", "Дата (ГГГГММДД)")) }, singleLine = true, isError = missing,
            supportingText = if (missing) {
                { Text(errorText, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (date.length == 8) submit() }))
    }, confirmButton = { TextButton(enabled = date.length == 8, onClick = ::submit) { Text(utilityText("Find", "Найти")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(utilityText("Cancel", "Отмена")) } })
}
