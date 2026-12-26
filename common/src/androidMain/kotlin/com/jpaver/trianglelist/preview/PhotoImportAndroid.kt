package com.jpaver.trianglelist.preview

import android.content.Context
import android.view.View
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView

fun createPhotoImportView(
    context: Context,
    state: PhotoImportState,
    strings: PhotoImportStrings,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit,
    onPasteAnswer: () -> Unit,
    onReplace: () -> Unit,
    onClose: () -> Unit,
    onStartOver: () -> Unit,
    onDiscard: () -> Unit,
    onPreview: (PhotoFigure) -> Unit,
    onCombineAll: (() -> Unit)? = null,
): View = ComposeView(context).apply {
    setContent {
        PhotoImportScreen(state, strings, onTakePhoto, onPickPhoto, onPasteAnswer, onReplace, onClose, onStartOver, onDiscard, onPreview, onCombineAll)
    }
}

/** できあがった紙面を図に付ける。 */
fun PhotoImportState.showPages(figure: PhotoFigure, bitmaps: List<android.graphics.Bitmap>) {
    if (figures.any { it.source === figure.source }) pages[figure.no] = bitmaps.map { it.asImageBitmap() }
}
