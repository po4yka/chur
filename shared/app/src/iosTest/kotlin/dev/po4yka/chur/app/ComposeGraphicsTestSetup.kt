package dev.po4yka.chur.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.LayoutDirection

@OptIn(ExperimentalComposeUiApi::class)
internal fun initializeComposeGraphicsForTest() {
    ImageComposeScene(width = 1, height = 1, layoutDirection = LayoutDirection.Ltr).close()
}
