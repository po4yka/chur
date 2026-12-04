package dev.po4yka.chur.android

import android.content.Context
import dev.po4yka.chur.app.publicshell.utilityText
import androidx.security.state.SecurityPatchState
import androidx.security.state.SecurityPatchState.Companion.COMPONENT_SYSTEM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class SystemPatchLevels(val installed: String, val ready: String?)

internal sealed interface PublishedCheck {
    data object NotChecked : PublishedCheck

    data object Checking : PublishedCheck

    data object Failed : PublishedCheck

    data class Done(val latest: String, val covered: Boolean) : PublishedCheck
}

internal suspend fun readSystemPatchLevels(context: Context): SystemPatchLevels? =
    try {
        val state = SecurityPatchState(context)
        val installed = state.getDeviceSecurityPatchLevel(COMPONENT_SYSTEM)
        val available = state.fetchAvailableSecurityPatchLevel(COMPONENT_SYSTEM)
        SystemPatchLevels(installed.toString(), available.takeIf { it > installed }?.toString())
    } catch (_: IllegalStateException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

internal suspend fun checkPublishedSystemPatchLevel(context: Context): PublishedCheck =
    withContext(Dispatchers.IO) {
        try {
            val url = URL(SecurityPatchState.createVulnerabilityReportUrl().toString())
            val connection = url.openConnection() as HttpsURLConnection
            val report =
                try {
                    connection.connectTimeout = REPORT_TIMEOUT_MS
                    connection.readTimeout = REPORT_TIMEOUT_MS
                    connection.instanceFollowRedirects = false
                    connection.useCaches = false
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext PublishedCheck.Failed
                    connection.inputStream.use { it.readAtMost(MAX_REPORT_BYTES) }
                } finally {
                    connection.disconnect()
                } ?: return@withContext PublishedCheck.Failed
            val state = SecurityPatchState(context)
            state.loadVulnerabilityReport(report.decodeToString())
            val device = state.getDeviceSecurityPatchLevel(COMPONENT_SYSTEM)
            val latest =
                state.getPublishedSecurityPatchLevel(COMPONENT_SYSTEM).maxOrNull()
                    ?: return@withContext PublishedCheck.Failed
            PublishedCheck.Done(latest.toString(), covered = device >= latest)
        } catch (_: IOException) {
            PublishedCheck.Failed
        } catch (_: IllegalStateException) {
            PublishedCheck.Failed
        } catch (_: IllegalArgumentException) {
            PublishedCheck.Failed
        }
    }

internal fun systemSecurityLine(levels: SystemPatchLevels?, check: PublishedCheck): String? {
    levels ?: return null
    val installed =
        levels.ready?.let { utilityText("Installed: ${levels.installed}. Update to $it is ready in system settings.", "Установлено обновление от ${levels.installed}. В настройках системы доступно обновление от $it.") }
            ?: utilityText("Installed: ${levels.installed}.", "Установлено обновление от ${levels.installed}.")
    val published =
        when (check) {
            PublishedCheck.NotChecked -> utilityText("Tap to compare with the Android Security Bulletin on osv.dev.", "Нажмите, чтобы сравнить с бюллетенем безопасности Android на osv.dev.")
            PublishedCheck.Checking -> utilityText("Checking osv.dev…", "Проверка на osv.dev…")
            PublishedCheck.Failed -> utilityText("Couldn't reach osv.dev. Tap to try again.", "Не удалось подключиться к osv.dev. Нажмите, чтобы повторить.")
            is PublishedCheck.Done ->
                if (check.covered) utilityText("This has every fix published up to ${check.latest}.", "Установлены все исправления, опубликованные до ${check.latest} включительно.") else utilityText("Latest published: ${check.latest}.", "Последнее опубликованное обновление — от ${check.latest}.")
        }
    return "$installed $published"
}

internal fun InputStream.readAtMost(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val read = read(buffer)
        if (read < 0) return out.toByteArray()
        if (out.size() + read > limit) return null
        out.write(buffer, 0, read)
    }
}

private const val MAX_REPORT_BYTES = 1024 * 1024
private const val REPORT_TIMEOUT_MS = 10_000
