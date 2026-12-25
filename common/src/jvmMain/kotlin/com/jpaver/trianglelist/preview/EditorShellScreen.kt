package com.jpaver.trianglelist.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jpaver.trianglelist.drawing.EditorMode
import com.jpaver.trianglelist.drawing.EditorSession
import com.jpaver.trianglelist.drawing.Hole
import com.jpaver.trianglelist.drawing.Refusal
import com.jpaver.trianglelist.drawing.SessionResult
import com.jpaver.trianglelist.drawing.StationRoad
import com.jpaver.trianglelist.drawing.StationSpan

/** 幅員区間の入力欄 (draft のキー → 表示名)。 */
private val SPAN_FIELDS = listOf(
    "span_length" to "延長",
    "span_left_start" to "左幅(L) 始",
    "span_left_end" to "左幅(L) 終",
    "span_right_start" to "右幅(R) 始",
    "span_right_end" to "右幅(R) 終",
)

/**
 * [EditorSession] を動かす編集画面。状態は呼び出し側が持ち、変わるたびに [onSessionChange] で渡す。
 * キャンバスはまだ無いので、控除の位置は呼び出し側が [EditorSession.tap] で入れる。
 */
@Composable
fun EditorShellScreen(session: EditorSession, onSessionChange: (EditorSession) -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    fun change(next: EditorSession) {
        error = null
        onSessionChange(next)
    }

    /** 辺Bが空なら円 (辺A = 直径)、あれば長方形。数でない入力は 0 にして、図面の側で断らせる。 */
    fun addDeduction() {
        val a = session.draft["a"].orEmpty()
        val b = session.draft["b"].orEmpty()
        val width = a.toFloatOrNull() ?: 0f
        val hole = if (b.isBlank()) Hole.Circle(width) else Hole.Box(width, b.toFloatOrNull() ?: 0f)
        when (val result = session.addDeduction(session.draft["name"].orEmpty(), hole)) {
            is SessionResult.Ok -> change(result.session)
            is SessionResult.NoCanvasTap -> error = result.message
            is SessionResult.Refused -> error = when (result.reason) {
                Refusal.NoName -> "名称を入れてください"
                Refusal.BadSize -> "寸法を正しく入れてください"
                else -> "追加できません"
            }
        }
    }

    /**
     * 入力した 1 区間の図面に置き換える。前の図面には Undo で戻れる。
     * 右の幅員が両方とも空なら左右に分けない (左の幅が全幅)。
     */
    fun applySpan() {
        fun number(field: String) = session.draft[field].orEmpty().toFloatOrNull()?.takeIf { it.isFinite() } ?: -1f
        val noRight = session.draft["span_right_start"].isNullOrBlank() && session.draft["span_right_end"].isNullOrBlank()
        val span = try {
            StationSpan(
                name = "",
                length = number("span_length"),
                leftStart = number("span_left_start"),
                leftEnd = number("span_left_end"),
                rightStart = if (noRight) 0f else number("span_right_start"),
                rightEnd = if (noRight) 0f else number("span_right_end"),
            )
        } catch (e: IllegalArgumentException) {
            error = "延長と幅員は正の数で入れてください"
            return
        }
        val built = EditorSession.fromStationRoad(StationRoad(listOf(span))).drawing
        change(
            session.copy(
                history = session.history.record(built),
                selectedFigure = null,
                selectedDeduction = null,
                pendingCanvasTap = null,
            ),
        )
    }

    AppMaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "合計面積 %.2f ㎡".format(session.solved().area),
                    Modifier.testTag("editor_area"),
                    style = MaterialTheme.typography.h6,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((mode, label, tag) in listOf(
                        Triple(EditorMode.FIGURE, "図形", "editor_mode_figure"),
                        Triple(EditorMode.DEDUCTION, "控除", "editor_mode_deduction"),
                    )) {
                        val select = { change(session.withMode(mode)) }
                        if (session.mode == mode) Button(select, Modifier.testTag(tag)) { Text(label) }
                        else OutlinedButton(select, Modifier.testTag(tag)) { Text(label) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { change(session.undo()) },
                        enabled = session.canUndo,
                        modifier = Modifier.testTag("editor_undo"),
                    ) { Text("Undo") }
                    OutlinedButton(
                        onClick = { change(session.redo()) },
                        enabled = session.canRedo,
                        modifier = Modifier.testTag("editor_redo"),
                    ) { Text("Redo") }
                }
                for ((field, label) in listOf("name" to "名称", "a" to "辺A", "b" to "辺B")) {
                    OutlinedTextField(
                        value = session.draft[field].orEmpty(),
                        onValueChange = { change(session.withDraft(field, it)) },
                        label = { Text(label) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (field == "name") KeyboardType.Text else KeyboardType.Decimal,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("editor_$field"),
                    )
                }
                if (session.mode == EditorMode.DEDUCTION) {
                    Button(::addDeduction, Modifier.testTag("editor_add_deduction")) { Text("控除を追加") }
                }
                Text("幅員区間を追加", style = MaterialTheme.typography.subtitle1)
                for ((field, label) in SPAN_FIELDS) {
                    OutlinedTextField(
                        value = session.draft[field].orEmpty(),
                        onValueChange = { change(session.withDraft(field, it)) },
                        label = { Text(label) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().testTag("editor_$field"),
                    )
                }
                Button(::applySpan, Modifier.testTag("editor_apply_span")) { Text("適用") }
                error?.let { Text(it, Modifier.testTag("editor_error"), color = MaterialTheme.colors.error) }
            }
        }
    }
}
