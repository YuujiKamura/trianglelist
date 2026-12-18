package com.jpaver.trianglelist.preview

import android.content.Context
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView

fun createShareFileTypesView(
    context: Context,
    initialSelection: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onCancel: () -> Unit,
): View = ComposeView(context).apply {
    setContent {
        var selected by remember { mutableStateOf(initialSelection) }
        ShareFileTypes(selected, { selected = it }, { onConfirm(selected) }, onCancel)
    }
}
