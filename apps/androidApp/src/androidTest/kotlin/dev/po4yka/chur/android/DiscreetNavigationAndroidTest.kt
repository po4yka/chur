package dev.po4yka.chur.android

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.chur.app.AppRoute
import dev.po4yka.chur.app.ChurApp
import dev.po4yka.chur.app.ChurController
import dev.po4yka.chur.app.ExportSink
import dev.po4yka.chur.app.ExportTarget
import dev.po4yka.chur.app.GateResult
import dev.po4yka.chur.app.NoPrivacyCover
import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.notes.Disclosure
import dev.po4yka.chur.vault.VaultState
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiscreetNavigationAndroidTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test
    fun every_public_shell_reaches_the_vault_gate_and_cancels_unlock_and_recovery_directly_back() {
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val root = File(activity.noBackupFilesDir, "discreet-navigation-${System.nanoTime()}").apply { mkdirs() }
        val vaultRoot = File(root, "vault").apply { mkdirs() }
        val controller = ChurController(vaultRoot.absolutePath, NoPrivacyCover, UnusedExports,
            publicUtilities = dev.po4yka.chur.app.publicshell.publicUtilityStore(
                File(root, "utilities").path, File(root, "settings").path),
            clock = { System.currentTimeMillis() })
        var view: ComposeView? = null
        try {
            val verdict = runGate(activity)
            assertTrue("the real JNI ABI gate must pass", verdict is GateResult.Compatible)
            runBlocking {
                withContext(Dispatchers.Main) {
                    controller.start()
                    controller.create(PASSWORD, offerRecovery = false)
                }
                withTimeout(15_000) { controller.route.first { it == AppRoute.Vault } }
                val generation = (controller.vaultState.value as VaultState.Unlocked).generation
                controller.vault.savePrivateNote(generation, title = PRIVATE_TITLE, body = PRIVATE_BODY)
                withContext(Dispatchers.Main) { controller.lock() }
                withTimeout(15_000) { controller.vaultState.first { it is VaultState.Locked } }
                withTimeout(15_000) { controller.route.first { it == AppRoute.PublicShell } }
            }
            val isolatedContext = object : ContextWrapper(activity) {
                override fun getApplicationContext(): Context = this
                override fun getFilesDir(): File = File(root, "public-files").apply { mkdirs() }
                override fun getCacheDir(): File = File(root, "public-cache").apply { mkdirs() }
            }
            val f = Fixture(activity, controller)
            f.main {
                val compose = ComposeView(activity).apply {
                    setContent {
                        val route by controller.route.collectAsState()
                        val state by controller.vaultState.collectAsState()
                        CompositionLocalProvider(LocalContext provides isolatedContext) {
                            ChurApp(verdict, route) { ChurRoutes(controller, route, state) }
                        }
                    }
                }
                view = compose
                f.view = compose
                activity.setContentView(FrameLayout(activity).apply { addView(compose) })
            }
            for (shell in PublicShell.entries) {
                f.click("Settings", AppRoute.PublicSettings)
                f.click(Disclosure.VAULT_ENTRY, AppRoute.Unlock)
                f.authenticate()
                f.main { controller.setPublicShell(shell) }
                assertTrue("public screen preference must finish saving", f.await { controller.publicShell.value == shell })
                assertEquals(shell, controller.preferredPublicShell.value)
                f.lock()
                f.assertPublic(shell)
                f.capture("${shell.storedValue}-public.png")

                f.click("Settings", AppRoute.PublicSettings)
                f.click(Disclosure.VAULT_ENTRY, AppRoute.Unlock)
                assertTrue(f.await { f.has("Enter your password or PIN to open the vault.") })
                f.assertPrivateContentAbsent()
                f.capture("${shell.storedValue}-unlock.png")
                f.click("Return to public screen", AppRoute.PublicShell)
                f.assertPublic(shell)
                f.capture("${shell.storedValue}-returned.png")

                f.click("Settings", AppRoute.PublicSettings)
                f.click(Disclosure.VAULT_ENTRY, AppRoute.Unlock)
                f.click("Use recovery phrase", AppRoute.Recover)
                assertTrue(f.await { f.has("Recovery phrase") })
                f.click("Return to public screen", AppRoute.PublicShell)
                f.assertPublic(shell)
                assertEquals(shell, controller.publicShell.value)

                f.click("Settings", AppRoute.PublicSettings)
                f.click(Disclosure.VAULT_ENTRY, AppRoute.Unlock)
                f.authenticate()
                f.main { controller.beginDiscreetSetup(CODE) }
                f.assertPublic(shell)
                f.submit(shell)
                f.rejectWrongPassword()
                f.authenticate()
                assertTrue(controller.publicUtilities.discreet.value)
                f.lock()
                f.assertPublic(shell)
                f.interruptEntry(shell)
                f.submit(shell)
                f.click("Return to public screen", AppRoute.PublicShell)
                f.assertPublic(shell)
                f.submit(shell)
                f.click("Use recovery phrase", AppRoute.Recover)
                f.click("Return to public screen", AppRoute.PublicShell)
                f.assertPublic(shell)
                f.click("Settings", AppRoute.PublicSettings)
                assertFalse(f.has(Disclosure.VAULT_ENTRY))
                f.click("About", AppRoute.PublicSettings)
                f.hold("Version " + dev.po4yka.chur.app.publicshell.PublicPresentation.version)
                f.authenticate()
                f.main { controller.disableDiscreetMode() }
                f.lock()
            }
        } finally {
            instrumentation.runOnMainSync { view?.disposeComposition(); activity.finish() }
            runBlocking { controller.shutdown() }
            root.deleteRecursively()
        }
    }

    private inner class Fixture(val activity: MainActivity, val controller: ChurController) {
        lateinit var view: ComposeView
        fun main(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) action() else instrumentation.runOnMainSync(action)
        }
        fun nodes(): List<SemanticsNode> {
            var result = emptyList<SemanticsNode>()
            main { result = WindowInspector.getGlobalWindowViews().flatMap { it.roots() }
                .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) } }
            return result
        }
        fun has(label: String) = nodes().any { label in it.labels }
        fun click(label: String, expected: AppRoute) {
            assertTrue("missing or disabled route action: $label", await {
                nodes().any { label in it.labels && SemanticsActions.OnClick in it.config && SemanticsProperties.Disabled !in it.config }
            })
            main {
                val button = nodes().single { label in it.labels && SemanticsActions.OnClick in it.config }
                assertFalse("route action must be enabled: $label", SemanticsProperties.Disabled in button.config)
                assertTrue(button.config[SemanticsActions.OnClick].action?.invoke() == true)
                assertEquals("$label must change route synchronously", expected, controller.route.value)
            }
        }
        fun hold(label: String) {
            assertTrue("missing long press: $label", await { nodes().any { label in it.labels && SemanticsActions.OnLongClick in it.config } })
            main {
                val target = nodes().single { label in it.labels && SemanticsActions.OnLongClick in it.config }
                assertTrue(target.config[SemanticsActions.OnLongClick].action?.invoke() == true)
            }
        }
        fun fill(label: String, value: String) {
            assertTrue("missing field: $label", await { nodes().any { label in it.labels && SemanticsActions.SetText in it.config } })
            main {
                val field = nodes().single { label in it.labels && SemanticsActions.SetText in it.config }
                assertTrue(field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(value)) == true)
            }
            instrumentation.waitForIdleSync()
        }
        private fun enterPassword(value: String) {
            assertTrue(await { controller.route.value == AppRoute.Unlock })
            fill("Password", value)
            assertTrue(await { nodes().any { "Unlock" in it.labels && SemanticsProperties.Disabled !in it.config } })
            main {
                val unlock = nodes().single { "Unlock" in it.labels && SemanticsActions.OnClick in it.config }
                assertTrue(unlock.config[SemanticsActions.OnClick].action?.invoke() == true)
            }
        }
        fun rejectWrongPassword() {
            enterPassword("wrong-$PASSWORD")
            assertTrue("wrong password must fail visibly", await { has("Unable to unlock. Try again or use recovery.") })
            assertEquals(AppRoute.Unlock, controller.route.value)
            assertTrue(controller.vaultState.value is VaultState.Locked)
            assertPrivateContentAbsent()
        }
        fun authenticate() {
            enterPassword(PASSWORD)
            assertTrue("password must open the library", await { controller.route.value == AppRoute.Vault && has("Library") })
        }
        fun lock() {
            main { controller.lock() }
            assertTrue(await { controller.vaultState.value is VaultState.Locked && controller.route.value == AppRoute.PublicShell })
        }
        private fun typeCode(shell: PublicShell) {
            when (shell) {
                PublicShell.NOTES -> fill("Search notes", CODE)
                PublicShell.CALCULATOR -> for (digit in CODE) click(digit.toString(), AppRoute.PublicShell)
                PublicShell.CAMERA -> {
                    hold("Gallery")
                    fill("Date (YYYYMMDD)", CODE)
                }
                PublicShell.PET -> {
                    hold("Sleep")
                    fill("Minutes", CODE)
                }
            }
        }
        fun interruptEntry(shell: PublicShell) {
            typeCode(shell)
            fun hasInput(value: String) = nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == value }
            assertTrue("the complete input must render before interruption", await {
                if (shell == PublicShell.CALCULATOR) has("Calculator result: 1234567") else hasInput(CODE)
            })
            assertEquals(AppRoute.PublicShell, controller.route.value)
            main { controller.background(); controller.foreground() }
            assertTrue("returning must clear unsubmitted digits", await {
                when (shell) {
                    PublicShell.NOTES -> has("Search notes") && hasInput("") && !hasInput(CODE)
                    PublicShell.CALCULATOR -> has("Calculator result: 0")
                    PublicShell.CAMERA -> !has("Date (YYYYMMDD)") && !hasInput(CODE)
                    PublicShell.PET -> !has("Minutes") && !hasInput(CODE)
                }
            })
            assertPublic(shell)
        }
        fun submit(shell: PublicShell) {
            typeCode(shell)
            click(when (shell) {
                PublicShell.NOTES -> "Search"
                PublicShell.CALCULATOR -> "Equals"
                PublicShell.CAMERA -> "Find"
                PublicShell.PET -> "Start"
            }, AppRoute.Unlock)
            assertTrue(await { has("Enter your password or PIN to open the vault.") })
            assertPrivateContentAbsent()
        }
        fun assertPublic(shell: PublicShell) {
            assertTrue("selected public shell must render after cancellation", await {
                has(if (shell == PublicShell.PET) "Chur companion" else shell.label) && !has("Return to public screen") && !has("Recovery phrase") &&
                    !has("Enter your password or PIN to open the vault.")
            })
            assertEquals(AppRoute.PublicShell, controller.route.value)
            assertPrivateContentAbsent()
            main {
                assertFalse("credential controls must leave public semantics", nodes().any {
                    SemanticsProperties.Password in it.config || "Lock now" in it.labels ||
                        "Use recovery phrase" in it.labels || "Private notes" in it.labels || "Library" in it.labels
                })
            }
        }
        fun assertPrivateContentAbsent() {
            val labels = nodes().flatMap { it.labels }
            assertFalse(labels.any { PRIVATE_TITLE in it || PRIVATE_BODY in it })
        }
        fun await(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 10_000
            while (SystemClock.uptimeMillis() < deadline) {
                instrumentation.waitForIdleSync()
                if (condition()) return true
                SystemClock.sleep(40)
            }
            return condition()
        }
        fun capture(name: String) {
            val drawn = CountDownLatch(1)
            main { view.postOnAnimation { view.postOnAnimation { drawn.countDown() } } }
            assertTrue("route must draw before capture", drawn.await(5, TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
            val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                val output = File(requireNotNull(activity.getExternalFilesDir("discreet-navigation")), name)
                output.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
        }
    }

    private val SemanticsNode.labels get() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    private fun View.roots(): List<ViewRootForTest> = buildList {
        if (this@roots is ViewRootForTest) add(this@roots)
        if (this@roots is ViewGroup) for (index in 0 until childCount) addAll(getChildAt(index).roots())
    }
    private object UnusedExports : ExportSink {
        override fun cancelPending() = true
        override fun create(displayName: String, contentType: String): ExportSink.Destination? = error("No export in navigation test")
        override fun create(displayName: String, contentType: String, target: ExportTarget, uri: String?): ExportSink.Destination? =
            error("No export in navigation test")
    }
    private companion object {
        const val PASSWORD = "Synthetic navigation test password"
        const val CODE = "01234567"
        const val PRIVATE_TITLE = "Synthetic private navigation title"
        const val PRIVATE_BODY = "Synthetic encrypted content must never enter a public shell"
    }
}
