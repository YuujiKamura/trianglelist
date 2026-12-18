package com.jpaver.trianglelist.preview

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView

fun createPaperOutputView(
    context: Context,
    pages: List<Bitmap>,
    initialSelection: Set<String>,
    strings: PaperOutputStrings,
    onChangeSettings: () -> Unit,
    onTextSize: () -> Unit,
    onView: (String) -> Unit,
    onShare: (Set<String>) -> Unit,
    onSave: (Set<String>) -> Unit,
    onCancel: () -> Unit,
): View = ComposeView(context).apply {
    val images = pages.map { it.asImageBitmap() }
    setContent {
        PaperOutputScreen(images, initialSelection, strings, onChangeSettings, onTextSize, onView, onShare, onSave, onCancel)
    }
}
