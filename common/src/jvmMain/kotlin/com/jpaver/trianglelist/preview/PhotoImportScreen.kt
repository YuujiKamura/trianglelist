package com.jpaver.trianglelist.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.SketchIssueSeverity
import com.jpaver.trianglelist.datamanager.SketchParseResult
import com.jpaver.trianglelist.datamanager.SketchText
import kotlin.math.round

data class PhotoPreviewTri(val pts: List<Pair<Float, Float>>)

data class PhotoImportStrings(
    val title: String = "写真から作る",
    val takePhoto: String = "カメラで撮影",
    val pickPhoto: String = "写真を選ぶ",
    val steps: List<String> = listOf(
        "手書きの展開図を撮るか、写真を選ぶ",
        "Gemini などの AI アプリを選んで、そのまま送信",
        "答えが出たら（2〜3分）コピーして、この画面に戻る",
        "「答えを貼り付け」を押すと、図になる",
    ),
    val photoTip: String = "真上から、数字が読めるように撮ってください。AI への指示文は写真に自動で書き込みます。写真は選んだアプリに送られます。",
    val anotherPhoto: String = "やり直す",
    val pasteAnswer: String = "答えを貼り付け",
    val clipboardEmpty: String = "クリップボードが空です",
    val notAnAnswer: String = "AI の答えが見つかりません。答えをコピーしてから、もう一度押してください",
    val trapezoidCountLabel: String = "台形",
    val triangleCountLabel: String = "三角形",
    val areaLabel: String = "面積",
    val replace: String = "置き換える",
    val close: String = "閉じる",
)

class PhotoImportState(photoSent: Boolean = false) {
    /** 写真を AI アプリに渡した後。次にすることは答えの貼り付け。 */
    var photoSent by mutableStateOf(photoSent)
    var result by mutableStateOf<SketchParseResult?>(null)
    var previewTris by mutableStateOf<List<PhotoPreviewTri>>(emptyList())
    var pastedEmpty by mutableStateOf(false)
    var pastedOther by mutableStateOf(false)

    /** 写真を選ぶ所まで戻る。 */
    fun startOver() {
        photoSent = false
        result = null
        previewTris = emptyList()
        pastedEmpty = false
        pastedOther = false
    }

    fun applyPastedText(
        raw: String,
        projectName: String,
        routeName: String,
        contractor: String,
        drawingNumber: String,
    ) {
        pastedEmpty = raw.isBlank()
        pastedOther = !pastedEmpty && !SketchText.looksLikeAnswer(raw)
        if (pastedEmpty || pastedOther) {
            result = null
            previewTris = emptyList()
            return
        }
        val parsed = SketchText.parseToCsv(raw, projectName, routeName, contractor, drawingNumber)
        result = parsed
        previewTris = if (parsed.triangleCount + parsed.rectangleCount > 0) {
            runCatching {
                val doc = CsvCodec.parse(parsed.csvText)
                val list = CsvCodec.build(doc)
                val shapes = (1..list.size()).map { list.getBy(it) } + MixedShapes.of(doc, list).all
                shapes.map { s -> PhotoPreviewTri(s.vertices().map { it.x.toFloat() to it.y.toFloat() }) }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }
}

@Composable
fun PhotoImportScreen(
    state: PhotoImportState,
    strings: PhotoImportStrings,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit,
    onPasteAnswer: () -> Unit,
    onReplace: () -> Unit,
    onClose: () -> Unit,
) {
    val res = state.result
    val canReplace = res?.canReplace == true

    AppMaterialTheme {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = strings.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                if (res == null && !state.photoSent) {
                    // その場で撮るのも、撮っておいた写真を後で選ぶのも普通の使い方なので、同じ扱いにする
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SourceButton("\uD83D\uDCF7", strings.takePhoto, onTakePhoto, Modifier.weight(1f))
                        SourceButton("\uD83D\uDDBC\uFE0F", strings.pickPhoto, onPickPhoto, Modifier.weight(1f))
                    }
                    Steps(strings.steps, current = 0)
                    Text(strings.photoTip, color = Color(0xFF666666), style = MaterialTheme.typography.bodySmall)
                } else if (res == null) {
                    Steps(strings.steps, current = 1)
                    Button(onClick = onPasteAnswer, modifier = Modifier.fillMaxWidth()) { Text(strings.pasteAnswer) }
                } else if (state.previewTris.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .background(Color(0xFFF7F7F7), RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0xFFDDDDDD), RoundedCornerShape(8.dp)),
                    ) {
                        PhotoSketchPreviewCanvas(
                            tris = state.previewTris,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                        )
                    }
                }

                if (state.pastedEmpty || state.pastedOther) {
                    Text(
                        text = if (state.pastedEmpty) strings.clipboardEmpty else strings.notAnAnswer,
                        color = Color(0xFFD32F2F),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                if (res != null) {
                    val areaRounded = round(res.totalArea * 100.0) / 100.0
                    Text(
                        text = "${strings.trapezoidCountLabel}: ${res.rectangleCount} / ${strings.triangleCountLabel}: ${res.triangleCount} / ${strings.areaLabel}: $areaRounded m^2",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )

                    if (res.issues.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            res.issues.forEach { issue ->
                                val isError = issue.severity == SketchIssueSeverity.ERROR
                                val color = if (isError) Color(0xFFD32F2F) else Color(0xFFE65100)
                                val prefix = if (isError) "問題" else "不明/注意"
                                Text(
                                    text = "[$prefix] ${issue.message}",
                                    color = color,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (res != null || state.photoSent) {
                        TextButton(onClick = state::startOver) { Text(strings.anotherPhoto) }
                    } else {
                        TextButton(onClick = onPasteAnswer) { Text(strings.pasteAnswer) }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) {
                        Text(strings.close)
                    }
                    if (res != null) Button(
                        onClick = onReplace,
                        enabled = canReplace,
                    ) {
                        Text(strings.replace, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** 主画面のカメラボタンと同じ黄色。 */
@Composable
private fun SourceButton(icon: String, label: String, onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.height(120.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFFF99), contentColor = Color.Black),
        border = BorderStroke(1.dp, Color(0xFFCCCC55)),
        contentPadding = PaddingValues(8.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(icon, fontSize = 36.sp)
            Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** 手順。済んだ所は ✓、次にする所は太字。写真を渡した後は AI アプリの中のことなので、残り全部を太字にする。 */
@Composable
private fun Steps(steps: List<String>, current: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { i, step ->
            val done = i < current
            val now = if (current == 0) i == 0 else !done
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .background(if (now) Color(0xFF333333) else Color(0xFFE0E0E0), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (done) "✓" else "${i + 1}", color = if (now) Color.White else Color(0xFF555555), fontSize = 13.sp)
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = step,
                    color = if (done) Color(0xFF888888) else Color(0xFF1A1A1A),
                    fontWeight = if (now) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 15.sp,
                )
            }
        }
    }
}

@Composable
private fun PhotoSketchPreviewCanvas(
    tris: List<PhotoPreviewTri>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val allPts = tris.flatMap { it.pts }
        if (allPts.isEmpty()) return@Canvas
        val minX = allPts.minOf { it.first }
        val maxX = allPts.maxOf { it.first }
        val minY = allPts.minOf { it.second }
        val maxY = allPts.maxOf { it.second }
        val spanX = (maxX - minX).coerceAtLeast(0.01f)
        val spanY = (maxY - minY).coerceAtLeast(0.01f)
        val scale = minOf(size.width / spanX, size.height / spanY) * 0.92f
        val offsetX = (size.width - spanX * scale) / 2f - minX * scale
        val offsetY = (size.height - spanY * scale) / 2f - minY * scale

        for (tri in tris) {
            if (tri.pts.size < 3) continue
            val path = Path().apply {
                tri.pts.forEachIndexed { idx, (x, y) ->
                    val sx = x * scale + offsetX
                    val sy = size.height - (y * scale + offsetY)
                    if (idx == 0) moveTo(sx, sy) else lineTo(sx, sy)
                }
                close()
            }
            drawPath(path, Color(0x221976D2))
            drawPath(path, Color(0xFF1976D2), style = Stroke(width = 2f))
        }
    }
}
