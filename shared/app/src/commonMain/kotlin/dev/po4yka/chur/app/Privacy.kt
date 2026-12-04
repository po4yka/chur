package dev.po4yka.chur.app

import dev.po4yka.chur.vault.VaultState

interface PrivacyCover {
    fun setEnabled(enabled: Boolean)
}

fun needsPrivacyCover(state: VaultState, route: AppRoute, phraseShown: Boolean = false): Boolean =
    phraseShown || state is VaultState.Unlocked || route == AppRoute.Unlock || route == AppRoute.Recover ||
        route == AppRoute.AppUnlock || route == AppRoute.AppRecover || route == AppRoute.RestoreBackup ||
        route == AppRoute.EncryptFiles || route == AppRoute.CreateVault

object NoPrivacyCover : PrivacyCover {
    override fun setEnabled(enabled: Boolean) {
    }
}
