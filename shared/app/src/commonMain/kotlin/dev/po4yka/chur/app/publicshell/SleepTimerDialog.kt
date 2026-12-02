package dev.po4yka.chur.app.publicshell

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.po4yka.chur.app.PrivateTextInput

@Composable
internal fun SleepTimerDialog(onSubmitCode: (String) -> Boolean, onStart: (Int) -> Unit, onClose: () -> Unit) =
    PrivateTextInput(enabled = true) {
        var input by remember { mutableStateOf("") }
        var invalidDuration by remember { mutableStateOf(false) }
        fun submit() {
            if (PublicUtilityStore.validCode(input) && onSubmitCode(input)) {
                input = ""
                onClose()
                return
            }
            val minutes = input.toIntOrNull()
            if (minutes == null || minutes !in 1..1440 || input.length > 4) {
                input = ""
                invalidDuration = true
                return
            }
            onStart(minutes)
            onClose()
        }
        AlertDialog(onDismissRequest = onClose, title = { Text(utilityText("Sleep timer", "Таймер сна")) },
            text = {
                OutlinedTextField(input, { input = it.filter { c -> c in '0'..'9' }.take(8); invalidDuration = false },
                    label = { Text(utilityText("Minutes", "Минуты")) },
                    supportingText = { Text(utilityText("Enter 1 to 1440 minutes.", "Введите от 1 до 1440 минут.")) },
                    singleLine = true, isError = invalidDuration,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (input.isNotEmpty()) submit() }))
            },
            confirmButton = { TextButton(enabled = input.isNotEmpty(), onClick = ::submit) { Text(utilityText("Start", "Запустить")) } },
            dismissButton = { TextButton(onClick = onClose) { Text(utilityText("Cancel", "Отмена")) } })
    }
