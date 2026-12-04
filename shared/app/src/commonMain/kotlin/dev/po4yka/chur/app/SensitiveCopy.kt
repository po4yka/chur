package dev.po4yka.chur.app

import androidx.compose.runtime.Composable

@Composable
internal expect fun rememberSensitiveCopy(): (label: String, text: String) -> Unit
