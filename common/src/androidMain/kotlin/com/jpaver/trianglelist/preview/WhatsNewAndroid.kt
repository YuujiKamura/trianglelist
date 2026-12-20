package com.jpaver.trianglelist.preview

import android.content.Context
import android.view.View
import androidx.compose.ui.platform.ComposeView

fun createWhatsNewView(
    context: Context,
    content: WhatsNewContent,
    onGuide: () -> Unit,
    onClose: () -> Unit,
): View = ComposeView(context).apply {
    setContent {
        WhatsNewScreen(content = content, onGuide = onGuide, onClose = onClose)
    }
}
