@file:OptIn(ExperimentalForeignApi::class)

package dev.po4yka.chur.app

import dev.po4yka.chur.app.theme.ChurDarkColors
import dev.po4yka.chur.app.theme.ChurLightColors
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIWindow

class IosPrivacyCover : PrivacyCover {
    private var cover: UIView? = null
    internal var onStateChange: ((Boolean) -> Unit)? = null

    override fun setEnabled(enabled: Boolean) {
        onStateChange?.invoke(enabled)
    }

    fun attach() {
        if (cover != null) return
        val window = keyWindow() ?: return
        val dark = window.traitCollection.userInterfaceStyle ==
            UIUserInterfaceStyle.UIUserInterfaceStyleDark
        val canvas = if (dark) ChurDarkColors.canvas else ChurLightColors.canvas
        val view = UIView()
        view.setBackgroundColor(
            UIColor(
                red = canvas.red.toDouble(),
                green = canvas.green.toDouble(),
                blue = canvas.blue.toDouble(),
                alpha = 1.0,
            ),
        )
        view.setFrame(window.bounds)
        view.setAutoresizingMask(
            UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight,
        )
        window.addSubview(view)
        cover = view
    }

    fun detach() {
        cover?.removeFromSuperview()
        cover = null
    }

    private fun keyWindow(): UIWindow? =
        UIApplication.sharedApplication.windows
            .filterIsInstance<UIWindow>()
            .firstOrNull { it.isKeyWindow() }
}
