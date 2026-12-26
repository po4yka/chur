package dev.po4yka.chur.app.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.ExcludeWindowFromCapture
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing

val LocalPrivatePanic = staticCompositionLocalOf<(() -> Unit)?> { null }

enum class PrivateModalPresentation { Dialog, Sheet, Popover }
enum class PrivateModalAnchor { Automatic, Info, Export }

val LocalPrivateModalGuard = staticCompositionLocalOf<() -> Boolean> { { true } }

internal interface PrivateModalPresenter {
    @Composable
    fun Present(
        onDismissRequest: () -> Unit,
        confirmButton: @Composable () -> Unit,
        modifier: Modifier,
        dismissButton: (@Composable () -> Unit)?,
        title: (@Composable () -> Unit)?,
        text: (@Composable () -> Unit)?,
        presentation: PrivateModalPresentation,
        anchor: PrivateModalAnchor,
    )
}

internal val LocalPrivateModalPresenter = staticCompositionLocalOf<PrivateModalPresenter?> { null }
internal val LocalPrivateModalActionDispatcher = staticCompositionLocalOf<((() -> Unit) -> Unit)?> { null }

@Composable
fun privateModalAction(action: () -> Unit): () -> Unit {
    val dispatch = LocalPrivateModalActionDispatcher.current
    return if (dispatch == null) action else ({ dispatch(action) })
}

@Composable
fun PrivateAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    presentation: PrivateModalPresentation = PrivateModalPresentation.Dialog,
    anchor: PrivateModalAnchor = PrivateModalAnchor.Automatic,
) {
    val presenter = LocalPrivateModalPresenter.current
    if (presentation != PrivateModalPresentation.Dialog && presenter != null && LocalPrivatePanic.current != null) {
        presenter.Present(onDismissRequest, confirmButton, modifier, dismissButton, title, text, presentation, anchor)
        return
    }
    val panic = LocalPrivatePanic.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.widthIn(max = ChurSize.dialog),
        dismissButton = dismissButton,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                ExcludeWindowFromCapture()
                panic?.let { hide ->
                    TextButton(onClick = hide, modifier = Modifier.fillMaxWidth()) { Text(utilityText("Lock and hide", "Заблокировать и скрыть")) }
                }
                title?.invoke()
            }
        },
        text = text,
    )
}

@Composable
fun PrivateDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val panic = LocalPrivatePanic.current
    if (panic == null) {
        DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest, content = content)
        return
    }
    val density = LocalDensity.current
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val safeInsets = WindowInsets.safeDrawing
    val maxHeight = with(density) {
        (windowHeight - safeInsets.getTop(density) - safeInsets.getBottom(density)).toDp()
    }.minus(112.dp).coerceAtLeast(ChurSize.target)
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        Column(Modifier.width(IntrinsicSize.Max).heightIn(max = maxHeight)) {
            ExcludeWindowFromCapture()
            TextButton(onClick = panic, modifier = Modifier.fillMaxWidth()) { Text(utilityText("Lock and hide", "Заблокировать и скрыть")) }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content)
        }
    }
}
