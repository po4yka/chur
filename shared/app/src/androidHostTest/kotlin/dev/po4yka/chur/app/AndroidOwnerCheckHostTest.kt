package dev.po4yka.chur.app

import dev.po4yka.chur.notes.InMemoryNoteStore
import dev.po4yka.chur.vault.VaultState
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AndroidOwnerCheckHostTest {
    private val root = File(System.getProperty("java.io.tmpdir"), "chur-owner-${System.nanoTime()}")
    private lateinit var controller: ChurController

    private var asked = CompletableDeferred<Unit>()

    private var answer = CompletableDeferred<OwnerCheck>()

    private var takesScreen = false

    private val device = object : DeviceUnlock {
        override val available = true

        override suspend fun wrap(
            alias: ByteArray,
            aad: ByteArray,
            rootSecret: ByteArray,
        ): Pair<ByteArray, ByteArray> = throw UnsupportedOperationException("no device slot here")

        override suspend fun unwrap(
            alias: ByteArray,
            aad: ByteArray,
            gcmNonce: ByteArray,
            wrappedRootSecret: ByteArray,
        ): ByteArray? = null

        override fun ownerCheckTakesScreen(strict: Boolean): Boolean = takesScreen

        override suspend fun confirmOwner(strict: Boolean): OwnerCheck {
            asked.complete(Unit)
            return answer.await()
        }
    }

    @BeforeTest
    fun open(): Unit = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        root.mkdirs()
        controller = ChurController(
            storageRoot = root.absolutePath,
            privacy = NoPrivacyCover,
            exports = NoExports,
            deviceUnlock = device,
            clock = { System.currentTimeMillis() },
            notes = InMemoryNoteStore(),
        )
        controller.start()
        controller.openVaultEntry()
        controller.create(PASSWORD, offerRecovery = false)
        withTimeout(10_000) { controller.route.first { it == AppRoute.Vault } }
    }

    @AfterTest
    fun close(): Unit = runBlocking {
        controller.vault.shutdown()
        Dispatchers.resetMain()
        root.deleteRecursively()
    }

    @Test
    fun leaving_during_the_owner_check_on_api_30_locks_at_once(): Unit = runBlocking {
        askOwner()

        controller.background()
        assertIs<VaultState.Unlocked>(controller.vaultState.value)

        controller.enteredBackground()
        withTimeout(10_000) { controller.vaultState.first { it is VaultState.Locked } }

        answer.complete(OwnerCheck.CONFIRMED)
        assertEquals(null, controller.recoveryPhrase.value)
    }

    @Test
    fun a_completed_or_cancelled_check_ends_its_bracket_once(): Unit = runBlocking {
        for (screen in listOf(false, true)) {
            for (end in listOf(OwnerCheck.CONFIRMED, OwnerCheck.CANCELLED)) {
                val case = "API ${if (screen) 29 else 30}, $end"
                takesScreen = screen
                asked = CompletableDeferred()
                answer = CompletableDeferred()

                controller.beginHostActivity()
                askOwner()
                answer.complete(end)
                if (end == OwnerCheck.CONFIRMED) {
                    withTimeout(10_000) { controller.recoveryPhrase.first { it != null } }
                }
                controller.background()
                assertNull(
                    withTimeoutOrNull(1_000) { controller.vaultState.first { it is VaultState.Locked } },
                    "$case: the check ended the picker's bracket",
                )

                controller.endHostActivity()
                controller.background()
                withTimeout(10_000) { controller.route.first { it == AppRoute.PublicShell } }
                withTimeout(10_000) { controller.vaultState.first { it is VaultState.Locked } }
                assertIs<VaultState.Locked>(controller.vaultState.value, case)
                assertNull(controller.recoveryPhrase.value, "$case: the lock kept the phrase")

                controller.goTo(AppRoute.Unlock)
                controller.unlock(PASSWORD)
                withTimeout(10_000) { controller.route.first { it == AppRoute.Vault } }
            }
        }
    }

    private suspend fun askOwner() {
        withTimeout(10_000) {
            while (!asked.isCompleted) {
                controller.addRecoverySlot()
                delay(10)
            }
        }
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
        const val PASSWORD = "Owner-check-password"
    }
}
