package com.jpaver.trianglelist.preview

import android.content.Context
import android.view.View
import androidx.compose.ui.platform.ComposeView
import com.jpaver.trianglelist.drawing.EditorSession

/** [session] は Compose の状態を読むこと。読んだ値が変わると画面が描き直される。 */
fun createEditorShellView(
    context: Context,
    session: () -> EditorSession,
    onSessionChange: (EditorSession) -> Unit,
): View = ComposeView(context).apply {
    setContent { EditorShellScreen(session(), onSessionChange) }
}
