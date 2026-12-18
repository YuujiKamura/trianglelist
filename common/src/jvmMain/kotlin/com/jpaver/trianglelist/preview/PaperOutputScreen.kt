package com.jpaver.trianglelist.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Checkbox
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * 図面出力のダイアログ (2026-12-18 ユーザー「図面出力ダイアログを新設して、出力関係のメニュー項目を収める」)。
 * 上に関門で作った紙面 (タップでページ送り) と決めた値、下で形式を選んで 閲覧・共有・保存 を押す。
 * 出力の入口はこの 1 つにまとめる (3 点メニューの各形式の保存と、画面左の共有・メール・閲覧ボタンを置き換える)。
 */
object PaperOutput {
    /** 選べる形式。紙面を使うのは DXF・SFC・PDF、XLSX と CSV は表と元データ。 */
    val formats = listOf("DXF", "SFC", "PDF", "XLSX", "CSV")

    /** アプリの中で開ける形式 (閲覧できる形式)。 */
    val viewable = setOf("DXF", "PDF", "XLSX")

    /** 閲覧は 1 つの形式だけ選んでいて、それが開ける形式の時。 */
    fun canView(selected: Set<String>) = selected.size == 1 && selected.single() in viewable

    fun canShare(selected: Set<String>) = selected.isNotEmpty()

    fun canSave(selected: Set<String>) = selected.isNotEmpty()
}

data class PaperOutputStrings(
    val title: String = "図面出力",
    val summary: String = "",
    val pageLabel: (Int, Int) -> String = { i, n -> "$i / $n (タップで次のページ)" },
    val changeSettings: String = "番号・図面名を変更",
    val textSize: String = "文字サイズ",
    val formatsLabel: String = "形式",
    val view: String = "閲覧",
    val share: String = "共有",
    val save: String = "保存",
    val cancel: String = "閉じる",
)

@Composable
fun PaperOutputScreen(
    pages: List<ImageBitmap>,
    initialSelection: Set<String>,
    strings: PaperOutputStrings,
    onChangeSettings: () -> Unit,
    onTextSize: () -> Unit,
    onView: (String) -> Unit,
    onShare: (Set<String>) -> Unit,
    onSave: (Set<String>) -> Unit,
    onCancel: () -> Unit,
) {
    var selected by remember { mutableStateOf(initialSelection.filter { it in PaperOutput.formats }.toSet()) }
    var page by remember { mutableStateOf(0) }
    MaterialTheme {
        Surface {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                // 紙面と形式は縦に流し、閲覧・共有・保存のボタンは小さい画面でも常に見える下端に置く
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(strings.title, style = MaterialTheme.typography.h6)
                Spacer(Modifier.height(8.dp))
                if (pages.isNotEmpty()) {
                    val shown = page.coerceIn(0, pages.lastIndex)
                    Box(
                        Modifier.fillMaxWidth()
                            .border(BorderStroke(1.dp, Color(0xFFCCCCCC)))
                            .clickable { page = (shown + 1) % pages.size }
                            .testTag("paper_output_page"),
                    ) {
                        Image(pages[shown], contentDescription = null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    }
                    Text(strings.pageLabel(shown + 1, pages.size), style = MaterialTheme.typography.caption)
                }
                if (strings.summary.isNotEmpty()) {
                    Text(strings.summary, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.body2)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onChangeSettings) { Text(strings.changeSettings) }
                    TextButton(onClick = onTextSize) { Text(strings.textSize) }
                }
                Spacer(Modifier.height(4.dp))
                Text(strings.formatsLabel, style = MaterialTheme.typography.subtitle2)
                PaperOutput.formats.forEach { format ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(
                            value = format in selected,
                            role = Role.Checkbox,
                        ) { checked -> selected = if (checked) selected + format else selected - format },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(format in selected, onCheckedChange = null)
                        Text(format, Modifier.padding(start = 12.dp))
                    }
                }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCancel) { Text(strings.cancel) }
                    Spacer(Modifier.width(4.dp))
                    OutlinedButton(onClick = { onView(selected.single()) }, enabled = PaperOutput.canView(selected)) { Text(strings.view) }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { onShare(selected) }, enabled = PaperOutput.canShare(selected)) { Text(strings.share) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onSave(selected) }, enabled = PaperOutput.canSave(selected)) { Text(strings.save) }
                }
            }
        }
    }
}
