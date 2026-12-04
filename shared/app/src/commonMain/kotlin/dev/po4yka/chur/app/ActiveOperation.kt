package dev.po4yka.chur.app

import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.vault.humanSize

/** Non-private progress for the operation currently owned by the user. */
data class ActiveOperation(
    val id: Long,
    /**
     * The kind of work: "import", "export", "backup", "restore" or
     * "verification" or "album-export". It is a key, not copy: the card reads [title].
     */
    val name: String,
    val processed: Long = 0,
    val total: Long = 0,
    val stage: Int = 1,
    val cancelling: Boolean = false,
    val cancellable: Boolean = true,
    /**
     * The item a batch import or album export is on, from 1, and the
     * batch count; 0 for work that does not count individual items.
     */
    val item: Int = 0,
    val items: Int = 0,
) {
    val fraction: Float? get() {
        val part = total.takeIf { it > 0 }?.let { processed.coerceIn(0, it).toDouble() / it }
        // A batch import reports each item from zero; the bar fills across the batch and never moves back.
        return if (name == "import" && items > 1 && item > 0) ((item - 1 + (part ?: 0.0)) / items).toFloat() else part?.toFloat()
    }

    /**
     * What the progress card reads: the work in the user's words and where it
     * is, as in "Exporting · 1.0 MB of 5.2 MB".
     *
     * An import names its item and its phase in the words of `DESIGN.md`
     * §15.2, "Importing item 3 of 12 · Encrypting", and leaves the bytes to
     * the bar: a count of bytes is not a unit the user picked. Other work
     * counts in coarse sizes, or in items for a check, so the card keeps its
     * progress readable as text, §22.3.
     */
    val description: String get() = status?.let { "$title · $it" } ?: "$title…"

    /**
     * What a screen reader hears, `DESIGN.md` §23.2.
     *
     * [description] can count bytes, and the count changes on every poll, so
     * a live region that read it would never stop talking. This says the same
     * in steps of ten percent, which change a few times in an operation, as in
     * "Importing item 3 of 12, 40 percent" or "Exporting, 40 percent". It names
     * the kind of work and nothing it works on, as [description] does.
     */
    val spoken: String get() = when {
        !cancelling && stage == 2 && total > 0 -> utilityText("$title, $percent percent", "$title, $percent %")
        else -> status?.let { "$title, $it" } ?: title
    }

    /**
     * The work in the user's words. [name] is a key the controller chose, and
     * a reader hearing "verification, 40 percent" heard the key.
     */
    private val title: String get() = when (name) {
        "import" -> if (items > 1) utilityText("Importing item $item of $items", "Импорт объекта $item из $items") else utilityText("Importing", "Импорт")
        "export" -> utilityText("Exporting", "Экспорт")
        "album-export" -> if (items > 0) utilityText("Exporting item $item of $items", "Экспорт объекта $item из $items") else utilityText("Preparing album export", "Подготовка экспорта альбома")
        "archive-export", "external-archive" -> utilityText("Creating encrypted archive", "Создание зашифрованного архива")
        "archive-import" -> utilityText("Importing encrypted archive", "Импорт зашифрованного архива")
        "backup" -> utilityText("Writing backup", "Запись резервной копии")
        "restore" -> utilityText("Restoring", "Восстановление")
        "verification" -> utilityText("Checking items", "Проверка объектов")
        else -> utilityText("Working", "Обработка")
    }

    /** Where the work is, or `null` while it runs with no count. */
    private val status: String? get() = when {
        cancelling -> utilityText("Cancelling", "Отмена")
        items > 0 && name == "import" -> phase
        items > 0 && name == "album-export" -> when {
            stage >= 3 -> utilityText("Finishing", "Завершение")
            stage == 2 -> utilityText("Writing", "Запись")
            else -> utilityText("Preparing", "Подготовка")
        }
        stage >= 3 -> utilityText("Finishing", "Завершение")
        stage == 1 -> utilityText("Preparing", "Подготовка")
        total <= 0 -> null
        name == "verification" -> utilityText("$processed of $total", "$processed из $total")
        name == "archive-export" || name == "archive-import" -> utilityText("$processed of $total items", "Объектов: $processed из $total")
        else -> utilityText("${humanSize(processed)} of ${humanSize(total)}", "${humanSize(processed)} из ${humanSize(total)}")
    }

    /** The native stage in the phase words of `DESIGN.md` §15.2. */
    private val phase: String get() = when {
        stage >= 3 -> utilityText("Adding to library", "Добавление в библиотеку")
        stage == 2 -> utilityText("Encrypting", "Шифрование")
        else -> utilityText("Preparing", "Подготовка")
    }

    private val percent: Long get() = processed.coerceIn(0, total) * 10 / total * 10
}
