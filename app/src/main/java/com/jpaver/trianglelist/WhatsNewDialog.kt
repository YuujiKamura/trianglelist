package com.jpaver.trianglelist

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.view.Window
import androidx.core.content.edit
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.preference.PreferenceManager
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jpaver.trianglelist.preview.WhatsNewContent
import com.jpaver.trianglelist.preview.createWhatsNewView

internal const val PREF_WHATS_NEW_SHOWN_VERSION = "whats_new_shown_version_code"

/** 版が上がった後の最初の起動で 1 回だけ案内を出す。 */
internal fun MainActivity.showWhatsNewIfUpdated() {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    if (prefs.getInt(PREF_WHATS_NEW_SHOWN_VERSION, 0) >= BuildConfig.VERSION_CODE) return
    if (showWhatsNewDialog() != null) {
        prefs.edit { putInt(PREF_WHATS_NEW_SHOWN_VERSION, BuildConfig.VERSION_CODE) }
    }
}

internal fun MainActivity.showWhatsNewDialog(): Dialog? {
    if (isFinishing || isDestroyed) return null
    whatsNewDialog?.takeIf { it.isShowing }?.let { return it }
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
    whatsNewDialog = dialog
    val closeOnDestroy = object : androidx.lifecycle.DefaultLifecycleObserver {
        override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
            if (dialog.isShowing) dialog.dismiss()
            if (whatsNewDialog === dialog) whatsNewDialog = null
        }
    }
    lifecycle.addObserver(closeOnDestroy)
    dialog.setOnDismissListener {
        lifecycle.removeObserver(closeOnDestroy)
        if (whatsNewDialog === dialog) whatsNewDialog = null
    }
    dialog.window?.setLayout(
        (resources.displayMetrics.widthPixels * 0.92f).toInt(),
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )
    return dialog
}
