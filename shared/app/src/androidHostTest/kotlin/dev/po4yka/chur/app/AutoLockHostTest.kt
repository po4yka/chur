package dev.po4yka.chur.app

import dev.po4yka.chur.notes.InMemoryNoteStore
import dev.po4yka.chur.vault.VaultRepository
import dev.po4yka.chur.vault.VaultState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AutoLockHostTest {
    private val root = File(System.getProperty("java.io.tmpdir"), "chur-auto-lock-${System.nanoTime()}")

    @Volatile
    private var now = 1_700_000_000_000L

    private var stored: String? = null
    private val setting = AutoLockSetting({ stored }, { stored = it })

    private val made = mutableListOf<ChurController>()

    private fun controller() = ChurController(
        storageRoot = root.absolutePath,
        privacy = NoPrivacyCover,
        exports = NoExports,
        autoLockSetting = setting,
        clock = { now },
        notes = InMemoryNoteStore(),
    ).also { made += it }

    @BeforeTest
    fun open() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        root.mkdirs()
    }

    @AfterTest
    fun close(): Unit = runBlocking {
        made.forEach { it.vault.shutdown() }
        Dispatchers.resetMain()
        root.deleteRecursively()
    }

    @Test
    fun the_setting_round_trips_and_reads_anything_unknown_as_the_shortest() {
        assertEquals(AutoLock.AFTER_2_MINUTES, setting.read())
        for (choice in AutoLock.entries) {
            setting.write(choice)
            assertEquals(choice, setting.read())
        }
        setting.write(AutoLock.AFTER_30_SECONDS)
        assertEquals("30", stored)
        stored = "When device locks"
        assertEquals(AutoLock.AFTER_30_SECONDS, setting.read())
        stored = "0"
        assertEquals(AutoLock.AFTER_30_SECONDS, setting.read())
    }

    @Test
    fun every_choice_keeps_a_vault_idle_for_ten_seconds_open(): Unit = runBlocking {
        val controller = open(PASSWORD)
        for (choice in AutoLock.entries) {
            controller.setAutoLock(choice)
            withTimeout(10_000) { controller.autoLock.first { it == choice } }

            now += 10_000
            controller.checkIdle()
            assertIs<VaultState.Unlocked>(controller.vaultState.value, "${choice.label} locked too soon")
        }
    }

    @Test
    fun thirty_seconds_locks_a_vault_idle_for_31_seconds_and_survives_relaunch(): Unit = runBlocking {
        val first = open(PASSWORD)
        assertEquals(AutoLock.DEFAULT, first.autoLock.value)

        now += 40_000
        first.setAutoLock(AutoLock.AFTER_30_SECONDS)
        withTimeout(10_000) { first.autoLock.first { it == AutoLock.AFTER_30_SECONDS } }
        assertEquals("30", stored)
        first.checkIdle()
        assertIs<VaultState.Unlocked>(first.vaultState.value)

        now += 31_000
        first.checkIdle()
        assertIs<VaultState.Locked>(first.vaultState.value)
        withTimeout(10_000) { first.route.first { it == AppRoute.PublicShell } }
        first.vault.shutdown()

        val relaunched = controller()
        assertEquals(AutoLock.AFTER_30_SECONDS, relaunched.autoLock.value)
        unlocked(relaunched, PASSWORD)
        now += 31_000
        relaunched.checkIdle()
        assertIs<VaultState.Locked>(relaunched.vaultState.value)
    }

    @Test
    fun one_minute_keeps_a_vault_idle_for_31_seconds_open(): Unit = runBlocking {
        val controller = open(PASSWORD)
        controller.setAutoLock(AutoLock.AFTER_1_MINUTE)
        withTimeout(10_000) { controller.autoLock.first { it == AutoLock.AFTER_1_MINUTE } }

        now += 31_000
        controller.checkIdle()
        assertIs<VaultState.Unlocked>(controller.vaultState.value)

        now += 30_000
        controller.checkIdle()
        assertIs<VaultState.Locked>(controller.vaultState.value)
    }

    private suspend fun open(password: String): ChurController {
        val setup = VaultRepository(root.absolutePath, { now })
        try {
            setup.start()
            setup.create(password.encodeToByteArray(), offerRecovery = false)
        } finally {
            setup.shutdown()
        }
        return unlocked(controller(), password)
    }

    private suspend fun unlocked(controller: ChurController, password: String): ChurController {
        controller.start()
        controller.openVaultEntry()
        controller.unlock(password)
        withTimeout(10_000) { controller.unlocking.first { !it } }
        assertEquals(AppRoute.Vault, controller.route.value)
        return controller
    }

    private object NoExports : ExportSink {
        override fun cancelPending() = Unit
        override fun create(displayName: String, contentType: String): ExportSink.Destination? = null
        override fun create(
            displayName: String,
            contentType: String,
            target: ExportTarget,
            uri: String?,
        ): ExportSink.Destination? = null
    }

    private companion object {
        const val PASSWORD = "Auto-lock-password"
    }
}
