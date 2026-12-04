package dev.po4yka.chur.app.notes

import androidx.compose.runtime.Composable
import dev.po4yka.chur.app.publicshell.utilityText

@Composable
expect fun NoteBinaryImportAction(
    label: String,
    maxBytes: Int,
    enabled: Boolean = true,
    onPickerActive: (Boolean) -> Unit = {},
    onImported: (name: String, bytes: ByteArray) -> Unit,
    onFailure: () -> Unit,
)

@Composable
expect fun PublicNoteBinaryExportAction(
    filename: String,
    mimeType: String,
    enabled: Boolean = true,
    label: String = utilityText("Save file", "Сохранить файл"),
    load: suspend () -> ByteArray,
    onFailure: () -> Unit,
)
