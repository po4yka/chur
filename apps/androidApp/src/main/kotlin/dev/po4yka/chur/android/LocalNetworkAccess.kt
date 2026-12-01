package dev.po4yka.chur.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.po4yka.chur.app.ChurController

private class PendingNetworkRequest(val prompt: Long, val action: () -> Unit)

/** Request local peer access only when the user starts a direct foreground connection. */
@Composable
internal fun rememberLocalNetworkAccess(controller: ChurController): (then: () -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember(controller) { mutableStateOf<PendingNetworkRequest?>(null) }
    val permission = Manifest.permission.ACCESS_LOCAL_NETWORK
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (!controller.endPrompt(request.prompt)) return@rememberLauncherForActivityResult
        if (granted) request.action()
        else controller.report("Allow local network access in app Settings to connect directly to your other device.")
    }
    DisposableEffect(controller) {
        onDispose {
            pending?.let { controller.endPrompt(it.prompt) }
            pending = null
        }
    }
    return { then ->
        if (Build.VERSION.SDK_INT < 37 || ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) then()
        else if (pending == null) {
            val prompt = controller.beginPrompt()
            pending = PendingNetworkRequest(prompt, then)
            try { launcher.launch(permission) } catch (_: Exception) {
                pending = null
                if (controller.endPrompt(prompt)) {
                    controller.report("The local network permission prompt could not be opened.")
                }
            }
        }
    }
}
