package dev.po4yka.chur.app.publicshell

import kotlin.test.*

class PublicUtilityStoreTest {
    @Test fun entryIsExplicitAndPersistsOnlyADigest() {
        val files = mutableMapOf<String, String>()
        val store = PublicUtilityStore(files::get, files::put)
        assertFalse(store.discreet.value)
        assertFalse(store.matches("01234567"))
        store.configure("01234567")
        assertTrue(store.matches("01234567"))
        assertFalse(store.matches("1234567"))
        assertFalse(store.matches("01234568"))
        assertFalse(files.values.any { "01234567" in it })
        val restored = PublicUtilityStore(files::get, files::put)
        assertTrue(restored.matches("01234567"))
        restored.disable()
        assertFalse(restored.matches("01234567"))
    }
    @Test fun historyRoundTripAndLimits() {
        val files = mutableMapOf<String, String>()
        val store = PublicUtilityStore(files::get, files::put)
        val rows = (1..500).map { Calculation("$it + 1", (it+1).toString()) }
        store.saveHistory(rows)
        assertEquals(rows, PublicUtilityStore(files::get, files::put).history())
        assertFailsWith<IllegalArgumentException> { store.saveHistory(rows + rows.first()) }
        assertEquals(rows, store.history())
    }
    @Test fun petRestSurvivesReopeningAndHonorsTheWakeTime() {
        val files = mutableMapOf<String, String>()
        fun reopen() = PublicUtilityStore(files::get, files::put)
        assertEquals(PetRest(), reopen().petRest())
        assertTrue(files.isEmpty())
        val bedtime = 21_000L * 86_400_000L
        val deadline = bedtime + 600_000L
        val rest = PetRest(sleeping = true, wakeAtMs = deadline, day = 21_000L)
        reopen().savePetRest(rest)
        val restored = reopen().petRest()
        assertEquals(rest, restored)
        assertFalse(restored.napEnded(deadline - 1))
        assertTrue(restored.napEnded(deadline))
        assertFalse(restored.longAbsence(bedtime + 6 * 86_400_000L))
        assertTrue(restored.longAbsence(bedtime + 7 * 86_400_000L))
        reopen().savePetRest(rest.copy(wakeAtMs = null))
        assertFalse(reopen().petRest().napEnded(deadline))
        reopen().savePetRest(PetRest(day = 21_001))
        assertEquals(PetRest(day = 21_001), reopen().petRest())
        assertEquals(setOf("pet"), files.keys)
        assertFalse("wakeAtMs" in files.getValue("pet"))
    }

    @Test fun unknownFormatsAreNotOverwrittenAndDoNotRevealEntry() {
        val files = mutableMapOf("entry" to "{\"version\":99}", "calculator" to "{\"version\":99}", "pet" to "{\"version\":99}")
        val original = files.toMap()
        val store = PublicUtilityStore(files::get, files::put)
        assertTrue(store.discreet.value)
        assertFalse(store.matches("12345678"))
        assertFailsWith<IllegalArgumentException> { store.configure("12345678") }
        assertFailsWith<IllegalArgumentException> { store.saveHistory(emptyList()) }
        assertFailsWith<IllegalArgumentException> { store.savePetRest(PetRest(day = 1)) }
        assertEquals(original, files)
    }
    @Test fun failedWritesNeverChangePublishedState() {
        val store = PublicUtilityStore(write = { _, _ -> error("disk full") })
        assertFails { store.configure("12345678") }
        assertFalse(store.discreet.value)
        assertFails { store.setAppearance("dark") }
        assertEquals("system", store.appearance.value)
    }
}
