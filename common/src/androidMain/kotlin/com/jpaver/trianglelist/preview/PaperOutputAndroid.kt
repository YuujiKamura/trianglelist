package com.jpaver.trianglelist.preview

import android.content.Context
import android.view.View
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import com.jpaver.trianglelist.datamanager.PaperOutputForm

fun createPaperOutputView(
    context: Context,
    state: PaperOutputState,
    strings: PaperOutputStrings,
    onFormChange: (PaperOutputForm) -> Unit,
    onView: (String) -> Unit,
    onShare: (Set<String>) -> Unit,
    onSave: (Set<String>) -> Unit,
    onCancel: () -> Unit,
    onProjectSettings: (() -> Unit)? = null,
    onSummaryCard: (() -> Unit)? = null,
): View = ComposeView(context).apply {
    setContent {
        PaperOutputScreen(state, strings, onFormChange, onView, onShare, onSave, onCancel, onProjectSettings, onSummaryCard)
    }
}

/** 紙面のページを差し替える。null は作成中。 */
fun PaperOutputState.showPages(bitmaps: List<android.graphics.Bitmap>?) {
    pages = bitmaps?.map { it.asImageBitmap() }
}
