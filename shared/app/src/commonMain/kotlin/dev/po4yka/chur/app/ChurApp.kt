package dev.po4yka.chur.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.ChurTheme
import dev.po4yka.chur.app.theme.LocalChurColors

@Composable
public fun ChurApp(gate: GateResult, route: AppRoute, content: @Composable () -> Unit) {
    ChurTheme {
        Box(Modifier.fillMaxSize().imePadding()) {
            when (gate) {
                is GateResult.Incompatible -> IncompatibleLibrary(gate)
                is GateResult.Compatible -> {
                    val privateRoute = route != AppRoute.PublicShell && route != AppRoute.PublicSettings
                    PrivateTextInput(enabled = privateRoute, content = content)
                }
            }
        }
    }
}

public sealed interface AppRoute {
    public data object PublicShell : AppRoute

    public data object PublicSettings : AppRoute

    public data object EncryptFiles : AppRoute

    public data object CreateVault : AppRoute

    public data object RestoreBackup : AppRoute

    public data object Unlock : AppRoute

    public data object AppUnlock : AppRoute

    public data object Recover : AppRoute

    public data object AppRecover : AppRoute

    public data object Vault : AppRoute
}

@Composable
private fun IncompatibleLibrary(result: GateResult.Incompatible) {
    val colors = LocalChurColors.current
    Surface(color = colors.canvas, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Chur cannot start", style = MaterialTheme.typography.headlineSmall)
            Text(
                gateSummary(result),
                modifier = Modifier.widthIn(max = ChurSize.form),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkMuted,
            )
        }
    }
}

internal fun gateSummary(result: GateResult): String =
    when (result) {
        is GateResult.Compatible ->
            "The native library is compatible. Capabilities: ${result.capabilities}."
        is GateResult.Incompatible ->
            when (result.reason) {
                GateResult.Reason.MAJOR_VERSION ->
                    "This version of Chur cannot use the installed native library. Update the application."
                GateResult.Reason.MINOR_VERSION ->
                    "The installed native library is older than this version of Chur. Reinstall the application."
                GateResult.Reason.EMPTY_FORMAT_RANGE ->
                    "The native library reports no readable format version. Update the application."
                GateResult.Reason.BUILD_FLAVOR ->
                    "The native library is not a build this application accepts."
            }
    }
