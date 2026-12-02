package dev.po4yka.chur.app.publicshell

/** One public state record. Only a timed nap needs an exact time. */
internal data class PetRest(val sleeping: Boolean = false, val wakeAtMs: Long? = null, val day: Long? = null) {
    init {
        require(wakeAtMs == null || sleeping && wakeAtMs > 0)
        require(day == null || day >= 0)
    }

    fun napEnded(nowMs: Long): Boolean = wakeAtMs != null && nowMs >= wakeAtMs

    fun longAbsence(nowMs: Long): Boolean = day != null && utcDay(nowMs) - day >= 7

    companion object {
        fun utcDay(nowMs: Long): Long = nowMs / 86_400_000L
    }
}
