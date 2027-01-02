package dev.po4yka.chur.app.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import dev.po4yka.chur.app.onboarding.guideTarget
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.secretKeyboardOptions
import dev.po4yka.chur.app.theme.ChurForm
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.PrimaryAction
import dev.po4yka.chur.app.theme.PrivateBoundaryMark
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors

@Composable
fun UnlockScreen(
    busy: Boolean,
    error: String?,
    onUnlock: (String) -> Unit,
    onUseRecovery: () -> Unit,
    deviceUnlockOffered: Boolean = false,
    onUseDevice: () -> Unit = {},
    appGate: Boolean = false,
    onReturnToPublic: (() -> Unit)? = null,
) {
    var password by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { password = "" } }
    var usePin by remember { mutableStateOf(false) }
    val canUnlock = !busy && password.isNotEmpty() && (!usePin || isValidVaultPin(password))
    val submit = {
        val entered = password
        password = ""
        onUnlock(entered)
    }
    val message = error.takeUnless { busy }
    val colors = LocalChurColors.current
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!deviceUnlockOffered) field.requestFocus() }
    Surface(color = colors.canvas, modifier = Modifier.fillMaxSize()) {
        ChurForm(Modifier.safeDrawingPadding(), centered = true) {
            if (!appGate && onReturnToPublic != null) {
                TextButton(onClick = onReturnToPublic) { Text(utilityText("Return to public screen", "Вернуться на публичный экран")) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                PrivateBoundaryMark(size = 56.dp)
                Text(utilityText("Chur", "Чур"), style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (appGate) {
                        utilityText("Enter your password or PIN to open Chur.", "Введите пароль или ПИН-код для входа в Чур.")
                    } else {
                        utilityText("Enter your password or PIN to open the vault.", "Введите пароль или ПИН-код хранилища.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkMuted,
                )
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    onClick = {
                        usePin = !usePin
                        password = ""
                    },
                    enabled = !busy,
                ) {
                    Text(if (usePin) utilityText("Use a password instead", "Использовать пароль") else utilityText("Use a PIN instead", "Использовать ПИН-код"))
                }
                TextButton(onClick = onUseRecovery, enabled = !busy) {
                    Text(utilityText("Use recovery phrase", "Ввести фразу восстановления"))
                }
            }
            OutlinedTextField(
                colors = churOutlinedTextFieldColors(),
                value = password,
                onValueChange = {
                    if (!usePin || (it.length <= 20 && it.all { digit -> digit in '0'..'9' })) {
                        password = it
                    }
                },
                singleLine = true,
                enabled = !busy,
                label = { Text(if (usePin) utilityText("PIN", "ПИН-код") else utilityText("Password", "Пароль")) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = secretKeyboardOptions(pin = usePin, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (canUnlock) submit() }),
                isError = message != null,
                modifier = Modifier.fillMaxWidth().focusRequester(field).semantics { if (message != null) error(message) },
            )
            FormMessage(message)
            PrimaryAction(
                onClick = { submit() },
                enabled = canUnlock,
                modifier = Modifier.guideTarget("restore-unlock", canUnlock),
            ) {
                Text(if (busy) utilityText("Opening", "Открытие…") else utilityText("Unlock", "Разблокировать"))
            }
            if (deviceUnlockOffered) {
                TextButton(onClick = onUseDevice, enabled = !busy) {
                    Text(utilityText("Use device authentication", "Использовать защиту устройства"))
                }
            }
        }
    }
}

@Composable
fun RecoveryScreen(
    busy: Boolean,
    error: String?,
    onRecover: (String) -> Unit,
    onBack: () -> Unit,
    onReturnToPublic: (() -> Unit)? = null,
) {
    var phrase by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { phrase = "" } }
    val canRecover = !busy && phrase.isNotBlank()
    val submit = {
        val entered = phrase
        phrase = ""
        onRecover(entered)
    }
    val message = error.takeUnless { busy }
    val colors = LocalChurColors.current
    Surface(color = colors.canvas, modifier = Modifier.fillMaxSize()) {
        ChurForm(Modifier.safeDrawingPadding(), centered = true) {
            onReturnToPublic?.let { leave ->
                TextButton(onClick = leave) { Text(utilityText("Return to public screen", "Вернуться на публичный экран")) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                Text(utilityText("Recovery phrase", "Фраза восстановления"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    utilityText(
                        "Enter the 24 words in order. Chur has no copy of them and no " +
                            "support path can recover a vault without them.",
                        "Введите 24 слова по порядку. У Чура нет копии фразы. " +
                            "Без этих слов служба поддержки не сможет восстановить хранилище.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkMuted,
                )
            }
            OutlinedTextField(
                colors = churOutlinedTextFieldColors(),
                value = phrase,
                onValueChange = { phrase = it },
                enabled = !busy,
                label = { Text(utilityText("Recovery phrase", "Фраза восстановления")) },
                keyboardOptions = secretKeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (canRecover) submit() }),
                isError = message != null,
                modifier = Modifier.fillMaxWidth().semantics { if (message != null) error(message) },
            )
            FormMessage(message)
            PrimaryAction(
                onClick = { submit() },
                enabled = canRecover,
            ) {
                Text(if (busy) utilityText("Opening", "Открытие…") else utilityText("Recover", "Восстановить"))
            }
            TextButton(onClick = onBack, enabled = !busy || onReturnToPublic == null) { Text(utilityText("Back", "Назад")) }
        }
    }
}

@Composable
internal fun FormMessage(text: String?, color: Color = LocalChurColors.current.error) {
    Text(
        text = text ?: " ",
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
