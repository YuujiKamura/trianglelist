package com.jpaver.trianglelist

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.view.Window
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jpaver.trianglelist.preview.WhatsNewContent
import com.jpaver.trianglelist.preview.createWhatsNewView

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
