package dev.po4yka.chur.app

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.autofill.AutofillManager
import android.view.contentcapture.ContentCaptureManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

class AndroidPrivacyCover(private val activity: () -> Activity?) : PrivacyCover {
    override fun setEnabled(enabled: Boolean) {
        val current = activity() ?: return
        current.runOnUiThread {
            val resumed = (current as? LifecycleOwner)?.lifecycle?.currentState == Lifecycle.State.RESUMED
            if (enabled || !resumed) {
                current.window.setFlags(
                    WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE,
                )
                exclude(current, true)
            } else {
                current.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                exclude(current, false)
            }
        }
    }

    private fun exclude(activity: Activity, private: Boolean) {
        val decor = activity.window.decorView
        decor.importantForAutofill = if (private) {
            View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        } else {
            View.IMPORTANT_FOR_AUTOFILL_AUTO
        }
        if (private) activity.getSystemService(AutofillManager::class.java)?.cancel()
        if (Build.VERSION.SDK_INT >= 30) {
            decor.importantForContentCapture = if (private) {
                View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            } else {
                View.IMPORTANT_FOR_CONTENT_CAPTURE_AUTO
            }
        } else {
            activity.getSystemService(ContentCaptureManager::class.java)?.setContentCaptureEnabled(!private)
        }
    }
}
