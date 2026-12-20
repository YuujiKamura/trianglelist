package com.jpaver.trianglelist

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.ViewGroup
import android.view.Window
import androidx.core.content.edit
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.preference.PreferenceManager
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jpaver.trianglelist.preview.WhatsNewContent
import com.jpaver.trianglelist.preview.createWhatsNewView

private const val PREF_WHATS_NEW_VERSION = "whats_new_seen_version"

internal fun MainActivity.showWhatsNewIfNeeded() {
    if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    val seen = prefs.getInt(PREF_WHATS_NEW_VERSION, 0)
    if (seen >= BuildConfig.VERSION_CODE) return
    prefs.edit { putInt(PREF_WHATS_NEW_VERSION, BuildConfig.VERSION_CODE) }
    showWhatsNewDialog()
}

internal fun MainActivity.showWhatsNewDialog(): Dialog? {
    if (isFinishing || isDestroyed) return null
    val dialog = Dialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    val view = createWhatsNewView(
        context = this,
        content = WhatsNewContent(versionName = BuildConfig.VERSION_NAME),
        onGuide = {
            dialog.dismiss()
            showQuickGuideDialog()
        },
        onClose = { dialog.dismiss() },
    )
    dialog.setContentView(view)
    dialog.window?.decorView?.let { decor ->
        decor.setViewTreeLifecycleOwner(this)
        decor.setViewTreeSavedStateRegistryOwner(this)
    }
    dialog.show()
    dialog.window?.setLayout(
        (resources.displayMetrics.widthPixels * 0.92f).toInt(),
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )
    return dialog
}
