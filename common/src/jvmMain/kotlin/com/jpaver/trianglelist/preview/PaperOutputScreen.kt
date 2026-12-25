package com.jpaver.trianglelist.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Checkbox
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.jpaver.trianglelist.datamanager.PaperOutputForm
import kotlin.math.roundToInt

/**
 * 図面出力のダイアログ (2026-12-18 ユーザー「図面出力ダイアログを新設して、出力関係のメニュー項目を収める」
 * 「図面出力時のインプットフォーム群も、一覧にまとめたい」)。
 * 上に紙面のページ (タップで送る)、その下に開始番号・逆順・図面名・寸法文字・形式を 1 枚に並べ、閲覧・共有・保存を押す。
 * 値を変えると呼び出し側が紙面を作り直して [PaperOutputState.pages] を差し替える。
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

enum class SnsTarget(val label: String, val shortLabel: String, val packageName: String, val tag: String) {
    LINE("LINE", "LINE", "jp.naver.line.android", "paper_output_sns_line"),
    X("X", "X", "com.twitter.android", "paper_output_sns_x"),
    INSTAGRAM("Instagram", "Insta", "com.instagram.android", "paper_output_sns_instagram"),
}

/** ダイアログの状態。入力と形式は画面が書き、ページと要約は呼び出し側が紙面を作り終えたら書く。 */
class PaperOutputState(form: PaperOutputForm, formats: Set<String>) {
    var form by mutableStateOf(form)
    var formats by mutableStateOf(formats.filter { it in PaperOutput.formats }.toSet())
    /** 紙面のページ。null は作成中。 */
    var pages by mutableStateOf<List<ImageBitmap>?>(null)
    var summary by mutableStateOf("")
    var filenamePrefix by mutableStateOf("")
}

data class PaperOutputStrings(
    val title: String = "図面出力",
    val preparing: String = "紙面を作成しています…",
    val pageLabel: (Int, Int) -> String = { i, n ->
        if (n == 1) "1 / 1（ピンチで拡大）" else "$i / $n（タップで次へ・ピンチで拡大）"
    },
    val zoomLabel: (Int) -> String = { "拡大率 $it%" },
    val startNumber: String = "開始番号",
    val reverse: String = "逆順",
    val project: String = "工事名",
    val route: String = "路線名",
    val contractor: String = "業者名",
    val number: String = "図面番号",
    val textSize: String = "寸法文字",
    val textSizeAuto: String = "自動",
    val scaleRange: String = "縮尺範囲",
    val startNumberError: String = "1 以上の数を入れてください",
    val areaTable: String = "面積計算表のページを付ける",
    val formatsLabel: String = "形式",
    val view: String = "閲覧",
    val share: String = "共有",
    val save: String = "保存",
    val cancel: String = "閉じる",
    val projectSettings: String = "現場設定",
)

@Composable
fun PaperOutputScreen(
    state: PaperOutputState,
    strings: PaperOutputStrings,
    onFormChange: (PaperOutputForm) -> Unit,
    onView: (String) -> Unit,
    onShare: (Set<String>) -> Unit,
    onSave: (Set<String>) -> Unit,
    onCancel: () -> Unit,
    onProjectSettings: (() -> Unit)? = null,
    onShareSns: ((SnsTarget) -> Unit)? = null,
    snsIcons: Map<SnsTarget, ImageBitmap> = emptyMap(),
) {
    var page by remember { mutableStateOf(0) }
    fun update(f: PaperOutputForm) {
        if (f == state.form) return
        state.form = f
        onFormChange(f)
    }
    val form = state.form
    val valid = form.startNumberOrNull() != null
    AppMaterialTheme {
        Surface {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                // 入力は縦に流し、閲覧・共有・保存のボタンは小さい画面でも常に見える下端に置く
                val scrollState = rememberScrollState()
                Column(Modifier.weight(1f, fill = false).verticalScroll(scrollState)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(strings.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.h6)
                        if (onProjectSettings != null) {
                            TextButton(onClick = onProjectSettings) { Text(strings.projectSettings) }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(strings.textSize, style = MaterialTheme.typography.subtitle2)
                        Spacer(Modifier.width(12.dp))
                        fun label(mm: Float?) = if (mm == null) strings.textSizeAuto else "%.1f mm".format(mm)
                        OptionDropdown(
                            label = label(form.textSizeMm),
                            choices = PaperOutputForm.textSizeChoicesWith(form.textSizeMm),
                            choiceLabel = ::label,
                            tag = "paper_output_text_size",
                            onSelect = { update(form.copy(textSizeMm = it)) },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(strings.scaleRange, style = MaterialTheme.typography.subtitle2)
                        Spacer(Modifier.width(12.dp))
                        fun scaleLabel(den: Double?) = if (den == null) strings.textSizeAuto else "1:${den.toInt()}"
                        OptionDropdown(
                            label = scaleLabel(form.scaleMinDen),
                            choices = PaperOutputForm.scaleChoicesWith(form.scaleMinDen),
                            choiceLabel = ::scaleLabel,
                            tag = "paper_output_scale_min",
                            onSelect = { minDen ->
                                val maxDen = form.scaleMaxDen
                                val normalizedMax = if (minDen != null && maxDen != null && minDen > maxDen) minDen else maxDen
                                update(form.copy(scaleMinDen = minDen, scaleMaxDen = normalizedMax))
                            },
                        )
                        Text(" 〜 ", style = MaterialTheme.typography.body2)
                        OptionDropdown(
                            label = scaleLabel(form.scaleMaxDen),
                            choices = PaperOutputForm.scaleChoicesWith(form.scaleMaxDen),
                            choiceLabel = ::scaleLabel,
                            tag = "paper_output_scale_max",
                            onSelect = { maxDen ->
                                val minDen = form.scaleMinDen
                                val normalizedMin = if (minDen != null && maxDen != null && minDen > maxDen) maxDen else minDen
                                update(form.copy(scaleMinDen = normalizedMin, scaleMaxDen = maxDen))
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val pages = state.pages
                    if (pages == null) {
                        // 作成中はページと同じ大きさ (A3 横) の枠に回る印を出す。ページが出ても下の入力欄が動かない
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(420f / 297f)
                                .border(BorderStroke(1.dp, Color(0xFFCCCCCC)))
                                .testTag("paper_output_preparing"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(strings.preparing, style = MaterialTheme.typography.body2)
                            }
                        }
                    } else if (pages.isNotEmpty()) {
                        val shown = page.coerceIn(0, pages.lastIndex)
                        ZoomablePaperPage(
                            image = pages[shown],
                            page = shown,
                            zoomLabel = strings.zoomLabel,
                            onNext = if (pages.size > 1) ({ page = (shown + 1) % pages.size }) else null,
                        )
                        Text(strings.pageLabel(shown + 1, pages.size), style = MaterialTheme.typography.caption)
                    }
                    if (state.summary.isNotEmpty()) {
                        Text(state.summary, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.body2)
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(form.areaTable, role = Role.Checkbox) {
                            update(form.copy(areaTable = it))
                        }.testTag("paper_output_area_table"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(form.areaTable, onCheckedChange = null)
                        Text(strings.areaTable, Modifier.padding(start = 8.dp))
                    }
                    Text(strings.formatsLabel, style = MaterialTheme.typography.subtitle2)
                    for (rowFormats in PaperOutput.formats.chunked(3)) {
                        Row(Modifier.fillMaxWidth()) {
                            rowFormats.forEach { format ->
                                Row(
                                    Modifier.weight(1f).heightIn(min = 36.dp).toggleable(
                                        value = format in state.formats,
                                        role = Role.Checkbox,
                                    ) { checked -> state.formats = if (checked) state.formats + format else state.formats - format },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(format in state.formats, onCheckedChange = null)
                                    Text(format, Modifier.padding(start = 6.dp))
                                }
                            }
                            repeat(3 - rowFormats.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    // 入力欄のタッチ領域をこの行に収める。
                    Row(Modifier.clipToBounds(), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = form.startNumber,
                            onValueChange = { update(form.copy(startNumber = it.filter(Char::isDigit).take(3))) },
                            label = { Text(strings.startNumber) },
                            isError = !valid,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(140.dp).testTag("paper_output_start"),
                        )
                        Spacer(Modifier.width(12.dp))
                        Row(
                            Modifier.heightIn(min = 48.dp).toggleable(form.reverse, role = Role.Checkbox) {
                                update(form.copy(reverse = it))
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(form.reverse, onCheckedChange = null)
                            Text(strings.reverse, Modifier.padding(start = 8.dp))
                        }
                    }
                    if (!valid) Text(strings.startNumberError, color = MaterialTheme.colors.error, style = MaterialTheme.typography.caption)
                    val titleSummary = listOf(form.project, form.route, form.contractor, form.number)
                        .filter { it.isNotBlank() }
                        .joinToString(" / ")
                    if (titleSummary.isNotEmpty() || onProjectSettings != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (titleSummary.isNotEmpty()) titleSummary else "${strings.project}・${strings.route}未設定（${strings.projectSettings}）",
                            style = MaterialTheme.typography.caption,
                            color = MaterialTheme.colors.onSurface.copy(alpha = 0.72f),
                        )
                    }
                }
                if (scrollState.canScrollForward) {
                    Text(
                        "▼ 下に項目あり（スクロール）",
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        style = MaterialTheme.typography.caption,
                        color = MaterialTheme.colors.primary,
                    )
                }
                if (onShareSns != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val ready = !state.pages.isNullOrEmpty()
                        Text(
                            "SNS共有",
                            style = MaterialTheme.typography.caption,
                            color = MaterialTheme.colors.onSurface.copy(alpha = 0.72f),
                        )
                        for (target in SnsTarget.entries) {
                            OutlinedButton(
                                onClick = { onShareSns(target) },
                                enabled = ready,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 36.dp).testTag(target.tag),
                            ) {
                                val icon = snsIcons[target]
                                if (icon != null) {
                                    Image(
                                        bitmap = icon,
                                        contentDescription = target.label,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(target.shortLabel, maxLines = 1)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val selected = state.formats
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCancel) { Text(strings.cancel) }
                    Spacer(Modifier.width(4.dp))
                    OutlinedButton(
                        onClick = { onView(selected.single()) },
                        enabled = PaperOutput.canView(selected) && (valid || selected.single() == "XLSX"),
                    ) { Text(strings.view) }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { onShare(selected) }, enabled = valid && PaperOutput.canShare(selected)) { Text(strings.share) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onSave(selected) }, enabled = valid && PaperOutput.canSave(selected)) { Text(strings.save) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ZoomablePaperPage(
    image: ImageBitmap,
    page: Int,
    zoomLabel: (Int) -> String,
    onNext: (() -> Unit)?,
) {
    var zoom by remember(page) { mutableStateOf(1f) }
    var offset by remember(page) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    fun constrain(point: Offset, scale: Float, size: IntSize): Offset {
        val xLimit = size.width * (scale - 1f) / 2f
        val yLimit = size.height * (scale - 1f) / 2f
        return Offset(point.x.coerceIn(-xLimit, xLimit), point.y.coerceIn(-yLimit, yLimit))
    }
    val gesture = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (zoom * zoomChange).coerceIn(1f, 6f)
        offset = constrain(offset * (next / zoom) + panChange, next, viewport)
        zoom = next
    }
    val pageTap = if (onNext == null) Modifier else Modifier.clickable(onClick = onNext)
    Box(
        Modifier.fillMaxWidth()
            .clipToBounds()
            .border(BorderStroke(1.dp, Color(0xFFCCCCCC)))
            .onSizeChanged { size ->
                viewport = size
                offset = constrain(offset, zoom, size)
            }
            .transformable(gesture, canPan = { zoom > 1f }, lockRotationOnZoomPan = true)
            .then(pageTap)
            .semantics { stateDescription = zoomLabel((zoom * 100).roundToInt()) }
            .testTag("paper_output_page"),
    ) {
        Image(
            image, contentDescription = null,
            modifier = Modifier.fillMaxWidth().graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = offset.x
                translationY = offset.y
            },
            contentScale = ContentScale.FillWidth,
        )
    }
}

@Composable
private fun <T> OptionDropdown(
    label: String,
    choices: List<T>,
    choiceLabel: (T) -> String,
    tag: String,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag(tag)) {
            Text(label, maxLines = 1)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (choice in choices) {
                DropdownMenuItem(onClick = { open = false; onSelect(choice) }) {
                    Text(choiceLabel(choice))
                }
            }
        }
    }
}
