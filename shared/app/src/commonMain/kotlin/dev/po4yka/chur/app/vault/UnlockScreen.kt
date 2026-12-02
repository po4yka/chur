package dev.po4yka.chur.app.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import dev.po4yka.chur.app.onboarding.guideTarget
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.secretKeyboardOptions
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.PrivateBoundaryMark
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors

/**
 * The session gate of `DESIGN.md` §14.1.
 *
 * §14.1 lists what the screen must not reveal, and the list is the design: no
 * private item count, no last opened album, no real-or-decoy identity, no
 * reason a candidate slot failed, and no hint that a different credential
 * exists. The error region therefore carries one sentence for every failure of
 * a credential, which is also what `KEY_SLOTS.md` §8 requires of the boundary
 * underneath it.
 *
 * [error] is the controller's sentence for the refusal on this screen, the
 * `userCopy` line of its status. Every credential failure, of any identity or
 * of none, reads "Unable to unlock. Try again or use recovery.", the §27
 * wording, so the region still tells no identity apart (`DECOY_VAULT.md` §11).
 * What the user can act on reads as its own line, and it is the same for
 * every identity: not enough free memory for the key derivation, a device
 * that must be unlocked first, or a device prompt the user cancelled. The
 * screen used to show "Unable to unlock." for all of them, so the user was
 * told the credential failed when it had not been tried.
 *
 * The locked state is neutral rather than red, §6.3.
 *
 * The form sits inside the safe area and scrolls in the space the keyboard
 * leaves, `DESIGN.md` §25.5, so Unlock can always be reached. The keyboard's
 * Go key submits as the button does and under the same condition, §23.4.
 *
 * A second refusal can leave the same sentence. The error is therefore blank
 * while [busy], so each refusal puts the sentence back and the live region of
 * [FormMessage] speaks it again, §23.2.
 */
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
    // The field state holds the credential as a String, which no code can
    // wipe. Dropping the reference at submit and at dispose shortens how long
    // it is reachable; `PLAINTEXT_LIFECYCLE.md` records what stays.
    DisposableEffect(Unit) { onDispose { password = "" } }
    var usePin by remember { mutableStateOf(false) }
    val canUnlock = !busy && password.isNotEmpty() && (!usePin || isValidVaultPin(password))
    val submit = {
        val entered = password
        password = ""
        onUnlock(entered)
    }
    // §14.1: one message for every credential failure. It names no slot, no
    // identity, and no count.
    val message = error.takeUnless { busy }
    val colors = LocalChurColors.current
    Surface(color = colors.canvas, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.three, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.three),
            ) {
                // Cancellation stays available during key derivation and a device prompt.
                // The whole-app gate has no public bypass.
                if (!appGate && onReturnToPublic != null) {
                    TextButton(onClick = onReturnToPublic) { Text(utilityText("Return to public screen", "Вернуться на публичный экран")) }
                }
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
                TextButton(
                    onClick = {
                        usePin = !usePin
                        password = ""
                    },
                    enabled = !busy,
                ) {
                    Text(if (usePin) utilityText("Use a password instead", "Использовать пароль") else utilityText("Use a PIN instead", "Использовать ПИН-код"))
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
                    modifier = Modifier.fillMaxWidth().semantics { if (message != null) error(message) },
                )
                FormMessage(message)
                Button(
                    onClick = { submit() },
                    enabled = canUnlock,
                    modifier = Modifier.fillMaxWidth().guideTarget("restore-unlock", canUnlock),
                ) {
                    Text(if (busy) utilityText("Opening", "Открытие…") else utilityText("Unlock", "Разблокировать"))
                }
                // §14.2: the platform draws its own prompt. This button says
                // what it will ask for and nothing about what the vault holds.
                if (deviceUnlockOffered) {
                    TextButton(onClick = onUseDevice, enabled = !busy) {
                        Text(utilityText("Use device authentication", "Использовать защиту устройства"))
                    }
                }
                TextButton(onClick = onUseRecovery, enabled = !busy) {
                    Text(utilityText("Use recovery phrase", "Ввести фразу восстановления"))
                }
            }
        }
    }
}

/**
 * The recovery route of `RECOVERY.md`.
 *
 * §10 there is what the copy has to survive: a forgotten password with no
 * recovery slot is unrecoverable and support cannot help. The screen says so
 * before the user types, rather than after the attempt fails.
 *
 * The phrase field is several lines tall, so the form scrolls above the
 * keyboard as the unlock form does, and Go submits it.
 *
 * [error] is the controller's sentence for the refusal on this screen, so a
 * phrase with a wrong word or checksum reads differently from one that opened
 * nothing, `RECOVERY.md` §2.2. A password the unlock form refused is not
 * carried over to this screen.
 */
@Composable
fun RecoveryScreen(
    busy: Boolean,
    error: String?,
    onRecover: (String) -> Unit,
    onBack: () -> Unit,
    onReturnToPublic: (() -> Unit)? = null,
) {
    var phrase by remember { mutableStateOf("") }
    // The phrase is a credential, so it is dropped at submit and at dispose
    // like the password of [UnlockScreen].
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
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.three, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.three),
            ) {
                onReturnToPublic?.let { leave ->
                    TextButton(onClick = leave) { Text(utilityText("Return to public screen", "Вернуться на публичный экран")) }
                }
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
                OutlinedTextField(
                    colors = churOutlinedTextFieldColors(),
                    value = phrase,
                    onValueChange = { phrase = it },
                    enabled = !busy,
                    label = { Text(utilityText("Recovery phrase", "Фраза восстановления")) },
                    // PASSWORD_PROFILE.md §2: the phrase opens the vault as a password does.
                    keyboardOptions = secretKeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (canRecover) submit() }),
                    isError = message != null,
                    modifier = Modifier.fillMaxWidth().semantics { if (message != null) error(message) },
                )
                FormMessage(message)
                Button(
                    onClick = { submit() },
                    enabled = canRecover,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (busy) utilityText("Opening", "Открытие…") else utilityText("Recover", "Восстановить"))
                }
                TextButton(onClick = onBack, enabled = !busy || onReturnToPublic == null) { Text(utilityText("Back", "Назад")) }
            }
        }
    }
}

/**
 * The one error region of a credential form, `DESIGN.md` §14.1.
 *
 * It stays in the layout as a blank line when there is nothing to say, so the
 * form does not move, and it is a polite live region, §23.2: a screen reader
 * speaks each new message, where it used to hear nothing after a refusal. A
 * live region speaks a change, so a form blanks it while an attempt runs.
 */
@Composable
internal fun FormMessage(text: String?, color: Color = LocalChurColors.current.error) {
    Text(
        text = text ?: " ",
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
