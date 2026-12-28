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
    onSelectSavedPhoto: (SavedPhoto) -> Unit = {},
    onDeleteSavedPhoto: (SavedPhoto) -> Unit = {},
): View = ComposeView(context).apply {
    setContent {
        PhotoImportScreen(
            state = state,
            strings = strings,
            onTakePhoto = onTakePhoto,
            onPickPhoto = onPickPhoto,
            onPasteAnswer = onPasteAnswer,
            onReplace = onReplace,
            onClose = onClose,
            onStartOver = onStartOver,
            onDiscard = onDiscard,
            onPreview = onPreview,
            onCombineAll = onCombineAll,
            onSelectSavedPhoto = onSelectSavedPhoto,
            onDeleteSavedPhoto = onDeleteSavedPhoto,
        )
    }
}

/** できあがった紙面を図に付ける。 */
fun PhotoImportState.showPages(figure: PhotoFigure, bitmaps: List<android.graphics.Bitmap>) {
    if (figures.any { it.source === figure.source }) pages[figure.no] = bitmaps.map { it.asImageBitmap() }
}

/** 登録済み写真一覧を状態に反映する。 */
fun PhotoImportState.showSavedPhotos(entries: List<Triple<String, String, android.graphics.Bitmap?>>) {
    savedPhotos = entries.map { (id, label, bmp) ->
        SavedPhoto(id = id, label = label, thumbnail = bmp?.asImageBitmap())
    }
}
