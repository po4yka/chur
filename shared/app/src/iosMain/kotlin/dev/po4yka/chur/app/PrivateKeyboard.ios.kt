package dev.po4yka.chur.app

import androidx.compose.runtime.Composable

@Composable
internal actual fun PrivateTextInput(enabled: Boolean, content: @Composable () -> Unit) {
    content()
}
