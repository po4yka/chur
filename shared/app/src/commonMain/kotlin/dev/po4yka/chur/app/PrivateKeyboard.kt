package dev.po4yka.chur.app

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType

internal fun privateKeyboardOptions(keyboardType: KeyboardType = KeyboardType.Unspecified): KeyboardOptions =
    KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboardType)

internal fun secretKeyboardOptions(pin: Boolean = false, imeAction: ImeAction = ImeAction.Unspecified): KeyboardOptions =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password,
        imeAction = imeAction,
    )

@Composable
internal expect fun PrivateTextInput(enabled: Boolean, content: @Composable () -> Unit)
