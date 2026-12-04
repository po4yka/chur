package dev.po4yka.chur.vault

import dev.po4yka.chur.core.model.ChurStatus

sealed interface VaultState {
    data object Starting : VaultState

    data object NoVault : VaultState

    data class Locked(val lastFailure: ChurStatus? = null) : VaultState

    data object Creating : VaultState

    data class Unlocked(val generation: Long) : VaultState
}

data class LockPolicy(
    val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    val lockOnBackground: Boolean = true,
) {
    init {
        require(idleTimeoutMs >= 0) { "an idle timeout is not negative" }
    }

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_MS: Long = 120_000

        const val RECOVERY_PHRASE_TIMEOUT_MS: Long = 600_000

        val IMMEDIATE = LockPolicy(idleTimeoutMs = 0)
    }
}

enum class LockDecision {
    KEEP,

    LOCK,
}

fun idleDecision(policy: LockPolicy, lastUsedMs: Long, nowMs: Long): LockDecision {
    val idle = nowMs - lastUsedMs
    return if (idle >= policy.idleTimeoutMs) LockDecision.LOCK else LockDecision.KEEP
}
