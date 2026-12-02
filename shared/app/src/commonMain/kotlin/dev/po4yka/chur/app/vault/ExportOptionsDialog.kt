package dev.po4yka.chur.app.vault

import dev.po4yka.chur.app.publicshell.utilityText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.po4yka.chur.app.ExportTarget

/** The only media classes Photos accepts from the vault catalog. */
fun canSaveToPhotos(mediaKind: Int): Boolean =
    mediaKind == MEDIA_CLASS_IMAGE || mediaKind == MEDIA_CLASS_VIDEO

/** The original leaves the vault only after the user chooses a destination. */
@Composable
fun ExportOptionsDialog(
    media: Boolean,
    files: Boolean,
    share: Boolean,
    downloads: Boolean = false,
    onChoose: (ExportTarget) -> Unit,
    onDismiss: () -> Unit,
    onRestoreLivePhoto: (() -> Unit)? = null,
    presentation: PrivateModalPresentation = PrivateModalPresentation.Popover,
) {
    PrivateAlertDialog(
        presentation = presentation,
        anchor = PrivateModalAnchor.Export,
        onDismissRequest = onDismiss,
        title = { Text(utilityText("Export original", "Экспорт оригинала")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(utilityText("The destination or recipient may keep an unencrypted copy.", "В месте сохранения или у получателя может остаться незашифрованная копия."))
                if (onRestoreLivePhoto != null) TextButton(onClick = privateModalAction(onRestoreLivePhoto)) {
                    Text(utilityText("Restore Live Photo resources", "Восстановить компоненты Live Photo"))
                }
                if (media) TextButton(onClick = privateModalAction { onChoose(ExportTarget.MEDIA_LIBRARY) }) {
                    Text(utilityText("Save to Photos", "Сохранить в «Фото»"))
                }
                if (downloads) TextButton(onClick = privateModalAction { onChoose(ExportTarget.DEFAULT) }) {
                    Text(utilityText("Save to Downloads", "Сохранить в загрузки"))
                }
                if (files) TextButton(onClick = privateModalAction { onChoose(ExportTarget.FILES) }) {
                    Text(utilityText("Save to Files", "Сохранить в файлы"))
                }
                if (share) TextButton(onClick = privateModalAction { onChoose(ExportTarget.SHARE) }) {
                    Text(utilityText("Share", "Поделиться"))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = privateModalAction(onDismiss)) { Text(utilityText("Cancel", "Отмена")) } },
    )
}
