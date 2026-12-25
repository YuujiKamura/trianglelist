package com.jpaver.trianglelist.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

data class ProjectPresetItem(
    val name: String,
    val project: String,
    val route: String,
    val contractor: String,
    val formats: Set<String>,
    val filenamePrefix: String,
)

class ProjectSettingsState(
    project: String = "",
    route: String = "",
    contractor: String = "",
    number: String = "",
    filenamePrefix: String = "",
    projectHistory: List<String> = emptyList(),
    routeHistory: List<String> = emptyList(),
    contractorHistory: List<String> = emptyList(),
    presets: List<ProjectPresetItem> = emptyList(),
    val allowPresets: Boolean = true,
) {
    var project by mutableStateOf(project)
    var route by mutableStateOf(route)
    var contractor by mutableStateOf(contractor)
    var number by mutableStateOf(number)
    var filenamePrefix by mutableStateOf(filenamePrefix)
    var projectHistory by mutableStateOf(projectHistory)
    var routeHistory by mutableStateOf(routeHistory)
    var contractorHistory by mutableStateOf(contractorHistory)
    var presets by mutableStateOf(presets)
}

@Composable
fun ProjectSettingsScreen(
    state: ProjectSettingsState,
    onApplyPreset: (ProjectPresetItem) -> Unit,
    onSavePreset: (name: String, prefix: String) -> String?,
    onDeletePreset: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    var showSavePanel by remember { mutableStateOf(false) }
    var saveName by remember { mutableStateOf("") }
    var savePrefix by remember { mutableStateOf("") }
    var saveError by remember { mutableStateOf<String?>(null) }
    var pendingOverwrite by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingDeleteName by remember { mutableStateOf<String?>(null) }
    var presetMenuOpen by remember { mutableStateOf(false) }
    var deleteMenuOpen by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    AppMaterialTheme {
        Surface {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("現場設定", style = MaterialTheme.typography.h6)
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HistoryTextField(
                        label = "工事名",
                        value = state.project,
                        history = state.projectHistory,
                        tag = "project_input",
                        onValueChange = { state.project = it.take(50) },
                        onEmptyHistory = { notice = "工事名の履歴がまだありません" },
                    )
                    HistoryTextField(
                        label = "路線名",
                        value = state.route,
                        history = state.routeHistory,
                        tag = "route_input",
                        onValueChange = { state.route = it.take(50) },
                        onEmptyHistory = { notice = "路線名の履歴がまだありません" },
                    )
                    HistoryTextField(
                        label = "施工者名",
                        value = state.contractor,
                        history = state.contractorHistory,
                        tag = "contractor_input",
                        onValueChange = { state.contractor = it.take(50) },
                        onEmptyHistory = { notice = "施工者名の履歴がまだありません" },
                    )
                    OutlinedTextField(
                        value = state.number,
                        onValueChange = { state.number = it.take(50) },
                        label = { Text("図面番号") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().clipToBounds().testTag("number_input"),
                    )

                    if (state.allowPresets) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (state.presets.isEmpty()) {
                                        notice = "保存された設定がありません"
                                    } else {
                                        presetMenuOpen = !presetMenuOpen
                                        deleteMenuOpen = false
                                    }
                                },
                                modifier = Modifier.testTag("preset_load_btn"),
                            ) {
                                Text("プリセット(${state.presets.size}) ▼")
                            }
                            TextButton(onClick = {
                                saveName = state.project.trim()
                                savePrefix = state.filenamePrefix
                                saveError = null
                                pendingOverwrite = null
                                presetMenuOpen = false
                                deleteMenuOpen = false
                                showSavePanel = !showSavePanel
                            }) {
                                Text("辞書保存")
                            }
                            TextButton(
                                onClick = {
                                    deleteMenuOpen = !deleteMenuOpen
                                    presetMenuOpen = false
                                },
                                enabled = state.presets.isNotEmpty(),
                            ) {
                                Text("削除")
                            }
                        }
                        if (presetMenuOpen) {
                            Surface(
                                border = BorderStroke(1.dp, Color(0xFFB0BEC5)),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Column(Modifier.fillMaxWidth().padding(4.dp)) {
                                    for (preset in state.presets) {
                                        Text(
                                            preset.name,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    presetMenuOpen = false
                                                    state.project = preset.project
                                                    state.route = preset.route
                                                    state.contractor = preset.contractor
                                                    state.filenamePrefix = preset.filenamePrefix
                                                    onApplyPreset(preset)
                                                    notice = "「${preset.name}」を読み込みました"
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (deleteMenuOpen) {
                            Surface(
                                border = BorderStroke(1.dp, Color(0xFFE57373)),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Column(Modifier.fillMaxWidth().padding(4.dp)) {
                                    for (preset in state.presets) {
                                        Text(
                                            preset.name,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    deleteMenuOpen = false
                                                    pendingDeleteName = preset.name
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (showSavePanel) {
                        Surface(
                            border = BorderStroke(1.dp, Color(0xFFB0BEC5)),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("辞書に保存", style = MaterialTheme.typography.subtitle2)
                                OutlinedTextField(
                                    value = saveName,
                                    onValueChange = { saveName = it; saveError = null; pendingOverwrite = null },
                                    label = { Text("登録名") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = savePrefix,
                                    onValueChange = { savePrefix = it; saveError = null },
                                    label = { Text("ファイル名接頭辞（任意）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (saveError != null) {
                                    Text(saveError!!, color = MaterialTheme.colors.error, style = MaterialTheme.typography.caption)
                                }
                                if (pendingOverwrite != null) {
                                    val (n, p) = pendingOverwrite!!
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("「$n」を上書きしますか？", modifier = Modifier.weight(1f), style = MaterialTheme.typography.caption)
                                        TextButton(onClick = { pendingOverwrite = null }) { Text("いいえ") }
                                        Button(onClick = {
                                            val err = onSavePreset(n, p)
                                            if (err != null) {
                                                saveError = err
                                            } else {
                                                pendingOverwrite = null
                                                showSavePanel = false
                                                notice = "「$n」を保存しました"
                                            }
                                        }) { Text("上書き") }
                                    }
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = { showSavePanel = false }) { Text("閉じる") }
                                        Spacer(Modifier.width(8.dp))
                                        Button(onClick = {
                                            val n = saveName.trim()
                                            val p = savePrefix.trim()
                                            if (n.isEmpty() || n.length > 50) {
                                                saveError = "登録名は 1〜50 文字で入力してください"
                                                return@Button
                                            }
                                            if (p.length > 24 || p.any { it.isISOControl() || it in "/\\:*?\"<>|" } ||
                                                (p.isNotEmpty() && p.all { it == '.' })
                                            ) {
                                                saveError = "接頭辞に使えない文字または長さ超過があります"
                                                return@Button
                                            }
                                            if (state.presets.any { it.name == n }) {
                                                pendingOverwrite = n to p
                                            } else {
                                                val err = onSavePreset(n, p)
                                                if (err != null) {
                                                    saveError = err
                                                } else {
                                                    showSavePanel = false
                                                    notice = "「$n」を保存しました"
                                                }
                                            }
                                        }) { Text("登録") }
                                    }
                                }
                            }
                        }
                    }

                    if (pendingDeleteName != null) {
                        val target = pendingDeleteName!!
                        Surface(
                            border = BorderStroke(1.dp, Color(0xFFE57373)),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("「$target」を削除しますか？", modifier = Modifier.weight(1f), style = MaterialTheme.typography.body2)
                                TextButton(onClick = { pendingDeleteName = null }) { Text("取消") }
                                Button(onClick = {
                                    onDeletePreset(target)
                                    pendingDeleteName = null
                                    notice = "「$target」を削除しました"
                                }) { Text("削除") }
                            }
                        }
                    }

                    if (notice != null) {
                        Text(notice!!, style = MaterialTheme.typography.caption, color = Color(0xFF1565C0))
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("project_settings_cancel"),
                    ) {
                        Text("キャンセル")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onConfirm,
                        modifier = Modifier.testTag("project_settings_ok"),
                    ) {
                        Text("OK")
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTextField(
    label: String,
    value: String,
    history: List<String>,
    tag: String,
    onValueChange: (String) -> Unit,
    onEmptyHistory: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.weight(1f).clipToBounds().testTag(tag),
            )
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = {
                if (history.isEmpty()) onEmptyHistory() else open = !open
            }) {
                Text("▼(${history.size})")
            }
        }
        if (open && history.isNotEmpty()) {
            Surface(
                border = BorderStroke(1.dp, Color(0xFFB0BEC5)),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(4.dp)) {
                    for (item in history) {
                        Text(
                            item,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    open = false
                                    onValueChange(item)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}
