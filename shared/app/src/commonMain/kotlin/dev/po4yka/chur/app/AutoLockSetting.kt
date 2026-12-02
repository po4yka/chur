package dev.po4yka.chur.app

import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.vault.LockPolicy

/**
 * The auto-lock choices of `DESIGN.md` §14.4.
 *
 * Each one counts idle time while Chur is in the foreground only. Leaving the
 * application still locks at once, `PLAINTEXT_LIFECYCLE.md` §7 and
 * `ANDROID.md` §19.3, so no choice keeps a session open in the background.
 *
 * There is no "Immediately": leaving already locks at once, and a zero limit
 * would lock the vault on the next idle tick, before the user could use it,
 * set a longer limit again, or let an import or export finish.
 */
enum class AutoLock(val idleTimeoutMs: Long, private val englishLabel: String, private val russianLabel: String) {
    AFTER_30_SECONDS(30_000, "After 30 seconds", "Через 30 секунд"),
    AFTER_1_MINUTE(60_000, "After 1 minute", "Через 1 минуту"),
    AFTER_2_MINUTES(LockPolicy.DEFAULT_IDLE_TIMEOUT_MS, "After 2 minutes (default)", "Через 2 минуты (по умолчанию)"),
    AFTER_5_MINUTES(300_000, "After 5 minutes", "Через 5 минут"),
    ;

    val label: String get() = utilityText(englishLabel, russianLabel)

    companion object {
        /** The §14.4 default. */
        val DEFAULT: AutoLock = AFTER_2_MINUTES
    }
}

/**
 * The device-wide auto-lock choice.
 *
 * It lives in the public shell beside [AppLockSetting], not in a vault
 * catalog, so it is the same in every identity, as `DECOY_VAULT.md` §10
 * requires of a setting. The stored form is the timeout in seconds. A missing
 * value reads as the default. A value that is present but unknown, an empty
 * one after a torn write included, reads as the shortest choice, so damage
 * never lengthens the time a vault stays open.
 */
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
