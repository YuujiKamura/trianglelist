package com.jpaver.trianglelist.preview

import android.content.Context
import android.view.View
import androidx.compose.ui.platform.ComposeView

fun createProjectSettingsView(
    context: Context,
    state: ProjectSettingsState,
    onApplyPreset: (ProjectPresetItem) -> Unit,
    onSavePreset: (name: String, prefix: String) -> String?,
    onDeletePreset: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
): View = ComposeView(context).apply {
    setContent {
        ProjectSettingsScreen(
            state = state,
            onApplyPreset = onApplyPreset,
            onSavePreset = onSavePreset,
            onDeletePreset = onDeletePreset,
            onConfirm = onConfirm,
            onCancel = onCancel,
        )
    }
}
