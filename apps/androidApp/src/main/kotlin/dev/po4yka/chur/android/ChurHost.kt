package dev.po4yka.chur.android

import android.content.Context
import android.util.AtomicFile
import androidx.fragment.app.FragmentActivity
import dev.po4yka.chur.app.AndroidPrivacyCover
import dev.po4yka.chur.app.AppLockSetting
import dev.po4yka.chur.app.AutoLockSetting
import dev.po4yka.chur.app.ChurController
import dev.po4yka.chur.app.DeviceSlotPolicySetting
import dev.po4yka.chur.app.PublicShellSetting
import dev.po4yka.chur.app.RepositorySyncBoundary
import dev.po4yka.chur.app.SettingText
import dev.po4yka.chur.core.platformkeys.DeviceSlotPolicy
import dev.po4yka.chur.notes.FileNoteStore
import dev.po4yka.chur.sync.PeerSyncCoordinator
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal class ChurHost private constructor(context: Context) {
    private val guide = dev.po4yka.chur.app.onboarding.GuideCoordinator(
        dev.po4yka.chur.app.onboarding.platformGuideStore(context.noBackupFilesDir.resolve("guide").path),
        freshInstall = runCatching {
            val files = context.filesDir.list() ?: error("Cannot inspect existing files")
            val settings = context.noBackupFilesDir.list() ?: error("Cannot inspect existing settings")
            files.isEmpty() && settings.isEmpty() && !File(context.applicationInfo.dataDir, "shared_prefs").exists()
        }.getOrDefault(false),
    )
    var activity: FragmentActivity? = null

    val privacy = AndroidPrivacyCover { activity }

    val sync = PeerSyncCoordinator(clock = { System.currentTimeMillis() })

    private val deviceSlotPolicy =
        DeviceSlotPolicySetting(
            reader = { SettingText.strictPolicy(context.readSecuritySetting("device-slot-policy.txt")) },
            writer = { strict ->
                context.writeSecuritySetting("device-slot-policy.txt", SettingText.policyWord(strict))
            },
        )

    private val appLockSetting = AppLockSetting(
        reader = { SettingText.wholeAppLock(context.readSecuritySetting("app-lock.txt")) },
        writer = { enabled ->
            context.writeSecuritySetting("app-lock.txt", SettingText.appLockWord(enabled))
        },
    )

    private val autoLockSetting = AutoLockSetting(
        reader = { context.readSecuritySetting("auto-lock.txt") },
        writer = { context.writeSecuritySetting("auto-lock.txt", it) },
    )

    private var shareHostActivity = false

    private fun beginShareActivity() {
        if (!shareHostActivity) {
            shareHostActivity = true
            controller.beginHostActivity()
        }
    }

    fun endShareActivity() {
        if (shareHostActivity) {
            shareHostActivity = false
            exports.completePendingShares()
            controller.endHostActivity()
        }
    }

    private val exports = ExportDestinations(context, ::beginShareActivity, ::endShareActivity)

    val incomingShares = dev.po4yka.chur.app.IncomingShareInbox()

    val controller = ChurController(
        storageRoot = context.storageRoot(),
        privacy = privacy,
        exports = exports,
        clock = { System.currentTimeMillis() },
        notes = FileNoteStore(context.publicShellFile("notes.json")),
        deviceUnlock =
            AndroidDeviceUnlock(
                host = { activity },
                policy = {
                    if (deviceSlotPolicy.read()) {
                        DeviceSlotPolicy.STRICT
                    } else {
                        DeviceSlotPolicy.CONVENIENT
                    }
                },
            ),
        deviceSlotPolicy = deviceSlotPolicy,
        appLockSetting = appLockSetting,
        publicUtilities = dev.po4yka.chur.app.publicshell.publicUtilityStore(
            File(context.publicShellFile("notes.json")).parent!!, context.noBackupFilesDir.resolve("public-utility-settings").path),
        guide = guide,
        publicShellSetting = PublicShellSetting(
            reader = {
                File(context.publicShellFile("shell.txt")).takeIf { it.isFile && it.length() <= 32 }?.readText()
            },
            writer = { File(context.publicShellFile("shell.txt")).writeText(it) },
        ),
        autoLockSetting = autoLockSetting,
        sync = sync,
        contentExtractor = dev.po4yka.chur.app.vault.AndroidContentTextExtractor(context.applicationContext),
    )

    val deviceControl = DeviceControlBridge(context.applicationContext, controller)

    internal fun lockFromSystemControl() {
        try {
            privacy.setEnabled(true)
            try {
                deviceControl.stop()
            } catch (_: IOException) {
            }
        } finally {
            controller.panic()
        }
    }

    init {
        for (name in listOf("chur-sync.json", "chur-sync.json.tmp")) {
            val obsolete = File(context.noBackupFilesDir, name)
            if (obsolete.exists() && !obsolete.delete()) throw IOException("obsolete network state could not be removed")
        }
        sync.bind(RepositorySyncBoundary(controller.vault))
    }

    companion object {
        private var instance: ChurHost? = null

        @Synchronized
        internal fun existing(): ChurHost? = instance

        internal fun lockExistingFromSystemControl(): Boolean {
            val host = existing() ?: return false
            host.lockFromSystemControl()
            return true
        }

        @Synchronized
        fun of(context: Context): ChurHost =
            instance ?: ChurHost(context.applicationContext).also { instance = it }
    }
}

private fun Context.storageRoot(): String =
    File(filesDir, "chur").apply { mkdirs() }.absolutePath

private fun Context.publicShellFile(name: String): String =
    File(filesDir, "public").apply { mkdirs() }.resolve(name).path

private val SETTINGS_LOCK = Any()

internal fun Context.readSecuritySetting(name: String): String? =
    synchronized(SETTINGS_LOCK) { readSetting(securitySettingFile(name)) }

internal fun Context.writeSecuritySetting(name: String, value: String) {
    synchronized(SETTINGS_LOCK) { writeSetting(securitySettingFile(name), value) }
}

internal fun Context.securitySettingFile(name: String): String = synchronized(SETTINGS_LOCK) {
    val target = File(noBackupFilesDir, "settings").apply { mkdirs() }.resolve(name)
    val legacy = File(publicShellFile(name))
    if (legacy.exists() || File("${legacy.path}.bak").exists()) {
        if (!target.exists()) {
            readSetting(legacy.path)?.let { writeSetting(target.path, it) }
        }
        AtomicFile(legacy).delete()
    }
    target.path
}

private fun readSetting(path: String): String? = try {
    val file = AtomicFile(File(path))
    if (!file.baseFile.exists() && !File("$path.bak").exists()) return null
    val bytes = file.readFully()
    if (bytes.size > MAX_SETTING_BYTES) "" else bytes.decodeToString()
} catch (_: FileNotFoundException) {
    null
}

private fun writeSetting(path: String, value: String) {
    val file = AtomicFile(File(path))
    val stream = file.startWrite()
    try {
        stream.write(value.encodeToByteArray())
        file.finishWrite(stream)
    } catch (failure: IOException) {
        file.failWrite(stream)
        throw failure
    }
}

private const val MAX_SETTING_BYTES = 64
