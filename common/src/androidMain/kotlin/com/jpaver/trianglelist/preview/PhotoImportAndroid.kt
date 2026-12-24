package com.jpaver.trianglelist.preview

import android.content.Context
import android.view.View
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
): View = ComposeView(context).apply {
    setContent {
        PhotoImportScreen(state, strings, onTakePhoto, onPickPhoto, onPasteAnswer, onReplace, onClose)
    }
}
