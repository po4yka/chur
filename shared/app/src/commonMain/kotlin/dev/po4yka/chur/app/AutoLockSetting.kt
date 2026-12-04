package dev.po4yka.chur.app

import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.vault.LockPolicy

enum class AutoLock(val idleTimeoutMs: Long, private val englishLabel: String, private val russianLabel: String) {
    AFTER_30_SECONDS(30_000, "After 30 seconds", "Через 30 секунд"),
    AFTER_1_MINUTE(60_000, "After 1 minute", "Через 1 минуту"),
    AFTER_2_MINUTES(LockPolicy.DEFAULT_IDLE_TIMEOUT_MS, "After 2 minutes (default)", "Через 2 минуты (по умолчанию)"),
    AFTER_5_MINUTES(300_000, "After 5 minutes", "Через 5 минут"),
    ;

    val label: String get() = utilityText(englishLabel, russianLabel)

    companion object {
        val DEFAULT: AutoLock = AFTER_2_MINUTES
    }
}

class AutoLockSetting(
    private val reader: () -> String?,
    private val writer: (String) -> Unit,
) {
    fun read(): AutoLock {
        val stored = reader()?.trim() ?: return AutoLock.DEFAULT
        return AutoLock.entries.firstOrNull { it.stored == stored }
            ?: AutoLock.entries.minBy { it.idleTimeoutMs }
    }

    fun write(choice: AutoLock) = writer(choice.stored)

    private val AutoLock.stored: String get() = (idleTimeoutMs / 1_000).toString()

    companion object {
        fun unset(): AutoLockSetting = AutoLockSetting({ null }, {})
    }
}
