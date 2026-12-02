package dev.po4yka.chur.app

import dev.po4yka.chur.app.notes.Disclosure
import kotlin.test.*

class DisclosureTest {
    @Test fun publicDisclosureStatesStorageAndBackupWithoutRevealingPrivateFeatures() {
        for (text in PublicShell.entries.map(Disclosure::storage)) {
            assertTrue("not encrypted" in text)
            assertTrue("A system backup can include" in text)
            assertFalse("vault" in text.lowercase())
            assertFalse("chur" in text.lowercase())
            assertFalse("only you" in text.lowercase())
        }
    }
    @Test fun eachShellNamesOnlyItsOwnData() {
        val categories = mapOf(PublicShell.NOTES to "Notes", PublicShell.CALCULATOR to "Calculation history",
            PublicShell.CAMERA to "Photos and videos", PublicShell.PET to "Appearance settings")
        for ((shell, category) in categories) {
            val text = Disclosure.storage(shell)
            assertTrue(category in text)
            for (other in categories.values - category) assertFalse(text.contains(other, ignoreCase = true))
        }
    }
}
