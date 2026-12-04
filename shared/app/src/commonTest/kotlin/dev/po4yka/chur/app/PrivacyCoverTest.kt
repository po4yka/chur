package dev.po4yka.chur.app

import dev.po4yka.chur.vault.VaultState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrivacyCoverTest {
    @Test
    fun the_session_and_the_gate_are_covered_and_the_public_shell_is_not() {
        assertTrue(needsPrivacyCover(VaultState.Unlocked(generation = 1), AppRoute.Vault))
        val gates = listOf(
            AppRoute.Unlock,
            AppRoute.Recover,
            AppRoute.AppUnlock,
            AppRoute.AppRecover,
            AppRoute.RestoreBackup,
        )
        for (gate in gates) {
            assertTrue(needsPrivacyCover(VaultState.Locked(), gate), "$gate")
        }
        assertFalse(needsPrivacyCover(VaultState.Locked(), AppRoute.PublicShell))
        assertFalse(needsPrivacyCover(VaultState.NoVault, AppRoute.PublicShell))
        assertTrue(needsPrivacyCover(VaultState.NoVault, AppRoute.CreateVault))
        assertTrue(needsPrivacyCover(VaultState.Creating, AppRoute.CreateVault))
        assertTrue(needsPrivacyCover(VaultState.Creating, AppRoute.CreateVault, phraseShown = true))
    }
}
