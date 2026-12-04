@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.po4yka.chur.app

import platform.UIKit.UIBarButtonItem

object IosAdaptiveBars {
    var configureCustomItem: ((UIBarButtonItem) -> Unit)? = null
}
