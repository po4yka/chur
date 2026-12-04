package dev.po4yka.chur.app

import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.vault.humanSize

data class ActiveOperation(
    val id: Long,
    val name: String,
    val processed: Long = 0,
    val total: Long = 0,
    val stage: Int = 1,
    val cancelling: Boolean = false,
    val cancellable: Boolean = true,
    val item: Int = 0,
    val items: Int = 0,
) {
    val fraction: Float? get() {
        val part = total.takeIf { it > 0 }?.let { processed.coerceIn(0, it).toDouble() / it }
        return if (name == "import" && items > 1 && item > 0) ((item - 1 + (part ?: 0.0)) / items).toFloat() else part?.toFloat()
    }

    val description: String get() = status?.let { "$title · $it" } ?: "$title…"

    val spoken: String get() = when {
        !cancelling && stage == 2 && total > 0 -> utilityText("$title, $percent percent", "$title, $percent %")
        else -> status?.let { "$title, $it" } ?: title
    }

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

    private val phase: String get() = when {
        stage >= 3 -> utilityText("Adding to library", "Добавление в библиотеку")
        stage == 2 -> utilityText("Encrypting", "Шифрование")
        else -> utilityText("Preparing", "Подготовка")
    }

    private val percent: Long get() = processed.coerceIn(0, total) * 10 / total * 10
}
