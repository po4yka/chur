package dev.po4yka.chur.app.vault

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import dev.po4yka.chur.app.MediaImporter
import dev.po4yka.chur.app.publicshell.utilityText

object SourceDeletionCopy {
    fun keep(count: Int): String = if (count == 1) utilityText("Keep original", "Оставить оригинал")
        else utilityText("Keep originals", "Оставить оригиналы")

    val review: String get() = utilityText("Review source deletion", "Проверить перед удалением")

    fun title(count: Int): String = if (count == 1)
        utilityText("Original still on this device", "Оригинал остался на этом устройстве")
    else utilityText("Originals still on this device", "Оригиналы остались на этом устройстве")

    fun body(count: Int): String = (if (count == 1)
        utilityText("Chur has a protected copy. ", "Чур сохранил защищённую копию. ")
    else utilityText("Chur has protected copies. ", "Чур сохранил защищённые копии. ")) +
        utilityText(
            "Your system handles deletion, and copies can stay in Recently deleted, backups, or other apps.",
            "Удалением управляет система. Копии могут остаться в разделе «Недавно удалённые», резервных копиях или других приложениях.",
        )

    fun outcome(picked: Int, found: Int, deleted: Int, place: String): String {
        val rest = picked - deleted
        return when {
            found == 0 && picked == 1 -> utilityText(
                "Chur could not reach the original. Delete it in $place.",
                "У Чура нет доступа к оригиналу. Чтобы удалить его, откройте $place.",
            )
            found == 0 -> utilityText(
                "Chur could not reach the originals. Delete them in $place.",
                "У Чура нет доступа к оригиналам. Чтобы удалить их, откройте $place.",
            )
            deleted == 0 -> kept(picked)
            rest == 0 -> deletionCount(deleted)
            rest == 1 -> deletionCount(deleted) + utilityText(
                " Delete the last one in $place.", " Чтобы удалить оставшийся оригинал, откройте $place.",
            )
            else -> deletionCount(deleted) + utilityText(
                " Delete the other $rest in $place.", " Чтобы удалить остальные оригиналы ($rest), откройте $place.",
            )
        }
    }

    fun verifiedOutcome(picked: Int, found: Int, deleted: Int): String {
        if (found == 0) return if (picked == 1) utilityText(
            "Kept the original. Chur could not verify a complete copy or access the source.",
            "Оригинал сохранён. Чуру не удалось подтвердить полноту копии или получить доступ к оригиналу.",
        ) else utilityText(
            "Kept the originals. Chur could not verify complete copies or access the sources.",
            "Оригиналы сохранены. Чуру не удалось подтвердить полноту копий или получить доступ к оригиналам.",
        )
        if (deleted == 0) return kept(picked)
        return deletionCount(deleted) + if (picked > deleted) utilityText(
            " Kept the remaining originals; Chur could not verify complete copies or access all sources.",
            " Остальные оригиналы сохранены. Чуру не удалось подтвердить полноту копий или получить доступ ко всем оригиналам.",
        ) else ""
    }

    private fun kept(count: Int): String = if (count == 1) utilityText("Kept the original.", "Оригинал сохранён.")
        else utilityText("Kept the originals.", "Оригиналы сохранены.")

    private fun deletionCount(count: Int): String = if (count == 1) utilityText("Deleted 1 original.", "Оригинал удалён.")
        else utilityText("Deleted $count originals.", "Удалено оригиналов: $count.")
}

@Composable
fun SourceDeletionDialog(count: Int, onKeep: () -> Unit, onReview: () -> Unit) {
    PrivateAlertDialog(
        onDismissRequest = onKeep,
        title = { Text(SourceDeletionCopy.title(count)) },
        text = { Text(SourceDeletionCopy.body(count)) },
        confirmButton = { TextButton(onClick = onReview) { Text(SourceDeletionCopy.review) } },
        dismissButton = { TextButton(onClick = onKeep) { Text(SourceDeletionCopy.keep(count)) } },
    )
}

fun <T> importedOriginals(picked: List<T>, outcomes: List<MediaImporter.Outcome>): List<T> =
    picked.filterIndexed { index, _ -> outcomes.getOrNull(index) is MediaImporter.Outcome.Imported }
