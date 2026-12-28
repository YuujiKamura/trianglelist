package com.jpaver.trianglelist.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jpaver.trianglelist.datamanager.CombineDirection
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.SketchFigure
import com.jpaver.trianglelist.datamanager.SketchIssueSeverity
import com.jpaver.trianglelist.datamanager.SketchParseResult
import com.jpaver.trianglelist.datamanager.SketchText
import kotlin.math.round

data class PhotoPreviewTri(val pts: List<Pair<Float, Float>>)

data class SavedPhoto(
    val id: String,
    val label: String,
    val thumbnail: ImageBitmap? = null,
)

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
    val figureLabel: (Int, Int) -> String = { i, n -> "図 $i / $n" },
    val figureApplied: String = "反映済み",
    val discard: String = "この図を捨てる",
    val rotateFigure: (Int) -> String = { deg -> "向き ${deg}° ↻" },
    val combineAll: (Int) -> String = { n -> "全 $n 図を 1 枚にまとめる" },
    val directionLabel: (CombineDirection) -> String = { dir ->
        when (dir) {
            CombineDirection.LEFT_TO_RIGHT -> "左→右"
            CombineDirection.RIGHT_TO_LEFT -> "右→左"
            CombineDirection.TOP_TO_BOTTOM -> "上→下"
            CombineDirection.BOTTOM_TO_TOP -> "下→上"
        }
    },
    val pageLabel: (Int, Int) -> String = { i, n -> "$i / $n" },
    val zoomLabel: (Int) -> String = { "拡大率 $it%" },
    val savedPhotosTitle: (Int) -> String = { n -> "登録済みの写真 ($n)" },
    val savedPhotosHint: String = "タップすると再撮影なしで AI へ送れます",
    val savedPhotoDelete: String = "削除",
)

/** 答えの中の図 1 つ。画面に出したもの ([applied]) も、全部片付くまでは選び直せる。 */
class PhotoFigure(val source: SketchFigure, val applied: Boolean = false) {
    val no get() = source.no
    val name get() = source.routeName.ifEmpty { source.name }
    val result get() = source.result
    /** 紙面ができるまで見せる輪郭。 */
    val previewTris: List<PhotoPreviewTri> by lazy {
        runCatching {
            val doc = CsvCodec.parse(result.csvText)
            val list = CsvCodec.build(doc)
            val shapes = (1..list.size()).map { list.getBy(it) } + MixedShapes.of(doc, list).all
            shapes.map { s -> PhotoPreviewTri(s.vertices().map { it.x.toFloat() to it.y.toFloat() }) }
        }.getOrDefault(emptyList())
    }
}

class PhotoImportState(photoSent: Boolean = false) {
    /** 写真を AI アプリに渡した後。次にすることは答えの貼り付け。 */
    var photoSent by mutableStateOf(photoSent)
    var figures by mutableStateOf<List<PhotoFigure>>(emptyList())
        private set
    var shown by mutableStateOf(0)
    val figure: PhotoFigure? get() = figures.getOrNull(shown)
    val result: SketchParseResult? get() = figure?.result
    /** まだ画面に出していない、使える図の数。 */
    val left: Int get() = figures.count { !it.applied && it.result.canReplace }
    /** 図の番号 → 紙面のページ。図面出力のプレビューと同じ絵。 */
    val pages = mutableStateMapOf<Int, List<ImageBitmap>>()
    /** 図の番号 → 個別の回転角 (0 / 90 / 180 / 270 度)。 */
    val rotations = mutableStateMapOf<Int, Int>()
    /** 複数図を 1 枚にまとめる時の並べ方向。既定は若番が左の LEFT_TO_RIGHT。 */
    var combineDirection by mutableStateOf(CombineDirection.LEFT_TO_RIGHT)
    /** 貼り付けた答え。続きを後でできるように残す。 */
    var answer = ""
        private set
    /** 貼り付けた時の路線名。図を 1 つ画面に出すと路線名が変わるので、残りの図の番号付けに使う。 */
    var route = ""
        private set
    var pastedEmpty by mutableStateOf(false)
    var pastedOther by mutableStateOf(false)
    /** 写真を AI 共有用に準備している間は true（連打・多重起動防止）。 */
    var isPreparingPhoto by mutableStateOf(false)
    /** アプリ内に登録済みの写真一覧（新しい順）。 */
    var savedPhotos by mutableStateOf<List<SavedPhoto>>(emptyList())

    /** 写真を選ぶ所まで戻る。 */
    fun startOver() {
        photoSent = false
        clearFigures()
        pastedEmpty = false
        pastedOther = false
    }

    /** ダイアログ終了時に保持中のサムネイル・紙面 Bitmap 参照を解放する。 */
    fun releaseBitmaps() {
        savedPhotos = emptyList()
        pages.clear()
    }

    private fun clearFigures() {
        answer = ""
        figures = emptyList()
        shown = 0
        pages.clear()
        rotations.clear()
        combineDirection = CombineDirection.LEFT_TO_RIGHT
    }

    fun rotationOf(no: Int): Int = rotations[no] ?: 0

    fun rotationSnapshot(): Map<Int, Int> = rotations.toMap()

    fun rotateShown() {
        val fig = figure ?: return
        rotations[fig.no] = (rotationOf(fig.no) + 90) % 360
        pages.remove(fig.no)
    }

    fun csvFor(fig: PhotoFigure): String {
        val rot = rotationOf(fig.no)
        if (rot == 0) return fig.result.csvText
        return CsvCodec.serialize(SketchText.applyFigureRotation(CsvCodec.parse(fig.result.csvText), rot))
    }

    fun markApplied(no: Int) {
        figures = figures.map { if (it.no == no) PhotoFigure(it.source, applied = true) else it }
    }

    fun discardShown() {
        figures = figures.filterIndexed { i, _ -> i != shown }
        shown = shown.coerceIn(0, figures.lastIndex.coerceAtLeast(0))
    }

    /** 前に残した答えの続き。まだ画面に出していない図から見せる。 */
    fun restore(raw: String, kept: Set<Int>, applied: Set<Int>, route: String) {
        applyPastedText(raw, "", route, "", "1/1")
        figures = figures.filter { it.no in kept }.map { PhotoFigure(it.source, it.no in applied) }
        shown = figures.indexOfFirst { !it.applied && it.result.canReplace }.coerceAtLeast(0)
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
        clearFigures()
        if (pastedEmpty || pastedOther) return
        answer = raw
        route = routeName
        figures = SketchText.parseFigures(raw, projectName, routeName, contractor, drawingNumber).map { PhotoFigure(it) }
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
    onStartOver: () -> Unit = state::startOver,
    onDiscard: () -> Unit = state::discardShown,
    onPreview: (PhotoFigure) -> Unit = {},
    onCombineAll: (() -> Unit)? = null,
    onSelectSavedPhoto: (SavedPhoto) -> Unit = {},
    onDeleteSavedPhoto: (SavedPhoto) -> Unit = {},
) {
    val figure = state.figure
    val res = figure?.result
    val usableCount = state.figures.count { it.result.canReplace }
    val shownRotation = figure?.let { state.rotationOf(it.no) } ?: 0
    LaunchedEffect(figure?.source, shownRotation) { if (figure != null && figure.no !in state.pages) onPreview(figure) }
    val canReplace = res?.canReplace == true

    AppMaterialTheme {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
            // 注意書きが長くても、下のボタンはいつも見える所に置く
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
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
                        SourceButton("\uD83D\uDCF7", strings.takePhoto, onTakePhoto, Modifier.weight(1f), enabled = !state.isPreparingPhoto)
                        SourceButton("\uD83D\uDDBC\uFE0F", strings.pickPhoto, onPickPhoto, Modifier.weight(1f), enabled = !state.isPreparingPhoto)
                    }
                    if (state.savedPhotos.isNotEmpty()) {
                        SavedPhotoStrip(
                            photos = state.savedPhotos,
                            strings = strings,
                            enabled = !state.isPreparingPhoto,
                            onSelect = onSelectSavedPhoto,
                            onDelete = onDeleteSavedPhoto,
                        )
                    }
                    Steps(strings.steps, current = 0)
                    Text(strings.photoTip, color = Color(0xFF666666), style = MaterialTheme.typography.bodySmall)
                } else if (res == null) {
                    Steps(strings.steps, current = 1)
                    Button(onClick = onPasteAnswer, modifier = Modifier.fillMaxWidth()) { Text(strings.pasteAnswer) }
                }

                if (figure != null && state.figures.size > 1) {
                    FigureChooser(state, figure, strings)
                }

                val pages = figure?.let { state.pages[it.no] }.orEmpty()
                if (figure != null && pages.isNotEmpty()) {
                    key(figure.source) {
                        var page by remember { mutableStateOf(0) }
                        ZoomablePaperPage(
                            image = pages[page],
                            page = page,
                            zoomLabel = strings.zoomLabel,
                            onNext = if (pages.size > 1) ({ page = (page + 1) % pages.size }) else null,
                        )
                        Text(strings.pageLabel(page + 1, pages.size), style = MaterialTheme.typography.bodySmall)
                    }
                } else if (figure != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(420f / 297f) // 紙面と同じ形。できあがっても下の物が動かない
                            .background(Color(0xFFF7F7F7), RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0xFFDDDDDD), RoundedCornerShape(8.dp)),
                    ) {
                        PhotoSketchPreviewCanvas(
                            tris = figure.previewTris,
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${strings.trapezoidCountLabel}: ${res.rectangleCount} / ${strings.triangleCountLabel}: ${res.triangleCount} / ${strings.areaLabel}: $areaRounded m^2",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (canReplace) {
                            TextButton(
                                onClick = { state.rotateShown() },
                                modifier = Modifier.testTag("photo_figure_rotate"),
                            ) {
                                Text(strings.rotateFigure(shownRotation), maxLines = 1)
                            }
                        }
                    }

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

                if (state.figures.size > 1) {
                    TextButton(onClick = onDiscard) { Text(strings.discard, color = Color(0xFFD32F2F)) }
                }

            }
                Spacer(modifier = Modifier.height(8.dp))

                if (usableCount >= 2 && onCombineAll != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CombineDirection.entries.forEach { dir ->
                            val selected = state.combineDirection == dir
                            OutlinedButton(
                                onClick = { state.combineDirection = dir },
                                modifier = Modifier.weight(1f).testTag("combine_dir_${dir.name}"),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                colors = if (selected) {
                                    ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                } else {
                                    ButtonDefaults.outlinedButtonColors()
                                },
                            ) {
                                Text(strings.directionLabel(dir), fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = onCombineAll,
                        modifier = Modifier.fillMaxWidth().testTag("photo_figure_combine_all"),
                    ) {
                        Text(strings.combineAll(usableCount), maxLines = 1)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (res != null || state.photoSent) {
                        TextButton(onClick = onStartOver) { Text(strings.anotherPhoto) }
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

/** 答えに図が 2 つ以上ある時の送り。 */
@Composable
private fun FigureChooser(state: PhotoImportState, figure: PhotoFigure, strings: PhotoImportStrings) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val last = state.figures.lastIndex
        TextButton(onClick = { state.shown-- }, enabled = state.shown > 0, modifier = Modifier.testTag("photo_figure_previous")) {
            Text("◀", fontSize = 22.sp)
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(strings.figureLabel(state.shown + 1, last + 1), fontWeight = FontWeight.Bold)
            if (figure.name.isNotEmpty()) Text(figure.name)
            if (figure.applied) Text("✓ ${strings.figureApplied}", color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = { state.shown++ }, enabled = state.shown < last, modifier = Modifier.testTag("photo_figure_next")) {
            Text("▶", fontSize = 22.sp)
        }
    }
}

/** アプリ内に登録済みの写真サムネイル横スクロール一覧。タップで再撮影せずに AI 送信できる。 */
@Composable
private fun SavedPhotoStrip(
    photos: List<SavedPhoto>,
    strings: PhotoImportStrings,
    enabled: Boolean = true,
    onSelect: (SavedPhoto) -> Unit,
    onDelete: (SavedPhoto) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = strings.savedPhotosTitle(photos.size),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = strings.savedPhotosHint,
            color = Color(0xFF666666),
            style = MaterialTheme.typography.bodySmall,
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(photos, key = { it.id }) { photo ->
                Column(
                    modifier = Modifier
                        .width(116.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFFAFAFA))
                        .border(1.dp, Color(0xFFDDDDDD), RoundedCornerShape(8.dp)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("saved_photo_${photo.id}")
                            .clickable(enabled = enabled) { onSelect(photo) },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(84.dp)
                                .background(Color(0xFFEEEEEE)),
                        ) {
                            if (photo.thumbnail != null) {
                                Image(
                                    bitmap = photo.thumbnail,
                                    contentDescription = photo.label,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Text(
                            text = photo.label,
                            fontSize = 11.sp,
                            color = Color(0xFF333333),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .background(Color(0xFFF3F3F3))
                            .semantics { contentDescription = "${photo.label} ${strings.savedPhotoDelete}" }
                            .testTag("saved_photo_delete_${photo.id}")
                            .clickable(enabled = enabled) { onDelete(photo) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.savedPhotoDelete,
                            color = Color(0xFFD32F2F),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

/** 主画面のカメラボタンと同じ黄色。 */
@Composable
private fun SourceButton(icon: String, label: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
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
