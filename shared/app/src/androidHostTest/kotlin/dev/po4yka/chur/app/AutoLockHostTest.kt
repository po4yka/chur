package dev.po4yka.chur.app

import dev.po4yka.chur.ffi.StreamKind
import dev.po4yka.chur.imports.Derivative
import dev.po4yka.chur.imports.MediaCodec
import dev.po4yka.chur.imports.PickedMedia
import dev.po4yka.chur.imports.ProbedMedia
import dev.po4yka.chur.notes.InMemoryNoteStore
import dev.po4yka.chur.vault.VaultRepository
import dev.po4yka.chur.vault.VaultState
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
import kotlin.test.assertTrue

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

    @Test
    fun an_operation_active_at_a_timer_tick_leaves_the_auto_lock_running(): Unit = runBlocking {
        val controller = open(PASSWORD)
        val release = CountDownLatch(1)
        val opened = AtomicInteger()
        controller.importPicked(MediaImporter(NoCodec), 1, null, generationOf(controller), {
            opened.incrementAndGet()
            release.await(10, TimeUnit.SECONDS)
            null
        })
        delay(2_500)
        assertEquals(1, opened.get())
        release.countDown()
        withTimeout(10_000) { controller.activeOperation.first { it == null } }

        now += 121_000
        withTimeout(10_000) { controller.vaultState.first { it is VaultState.Locked } }
    }

    @Test
    fun a_panic_lock_stops_an_import_before_its_next_item(): Unit = runBlocking {
        val controller = open(PASSWORD)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val opened = AtomicInteger()
        controller.importPicked(MediaImporter(NoCodec), 2, null, generationOf(controller), {
            opened.incrementAndGet()
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            null
        })
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        controller.panic()
        release.countDown()
        withTimeout(10_000) { controller.vaultState.first { it is VaultState.Locked } }
        unlocked(controller, PASSWORD)
        assertEquals(1, opened.get())
    }

    private fun generationOf(controller: ChurController) =
        (controller.vaultState.value as VaultState.Unlocked).generation

    private object NoCodec : MediaCodec {
        override fun probe(media: PickedMedia): ProbedMedia? = null
        override fun derive(
            media: PickedMedia,
            probe: ProbedMedia,
            kind: StreamKind,
            cancelRequested: () -> Boolean,
        ): Derivative? = null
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
        override fun cancelPending() = true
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
