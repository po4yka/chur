package dev.po4yka.chur.app.vault

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import dev.po4yka.chur.app.MediaImporter
import dev.po4yka.chur.app.publicshell.utilityText

/**
 * The copy of the source-deletion step, `DESIGN.md` §15.3.
 *
 * The step follows an import that committed and says what the import did not
 * do: the original is still where the user picked it. The operating system
 * deletes it, so nothing here says that an original is erased, and the copies
 * it does not reach are named, §27. The two labels are the section's own.
 */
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

    /**
     * What a review ended in: of [picked] originals, the host found [found]
     * where the system can delete them, and the system deleted [deleted] after
     * it asked the user. [place] is where the user deletes the rest.
     */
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

    /** A source that fails the complete-copy check must never get manual deletion advice. */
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

/**
 * The choice that follows an import, `DESIGN.md` §15.3 and `ANDROID.md` §14.5.
 *
 * A dialog, the §26 surface for a short decision whose consequence is outside
 * Chur. Keeping is the default: the scrim and Back keep, and keeping asks for
 * nothing. Reviewing is where the host asks for access to the library, and
 * the system then shows the items and asks before it deletes them.
 */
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

/**
 * The picked items whose originals the step may offer to delete.
 *
 * `SECURITY_INVARIANTS.md` SEC-022 keeps a source until its encrypted import
 * is durably committed, and [MediaImporter.Outcome.Imported] is the only
 * outcome that says so. [outcomes] are in pick order and end where the pick
 * stopped, so an item past their end was never imported.
 */
fun <T> importedOriginals(picked: List<T>, outcomes: List<MediaImporter.Outcome>): List<T> =
    picked.filterIndexed { index, _ -> outcomes.getOrNull(index) is MediaImporter.Outcome.Imported }
