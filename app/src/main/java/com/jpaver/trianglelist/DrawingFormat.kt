package com.jpaver.trianglelist

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.DrawingFileWriter
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.PaperOutputForm
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.scale.TextSizePolicy
import com.jpaver.trianglelist.viewmodel.TitleParamStr
import java.io.OutputStream
import kotlin.math.roundToInt

internal data class PaperTextSizeInfo(
    val mm: Float,
    val assumedScaleDenominator: Int?,
)

/** 図面全体が 1 枚に入る縮尺の分母。[mixed] の台形も数える。画面の文字と紙面の mm の換算はどちらもこれで行う。 */
internal fun drawingScaleDenominator(triangles: TriangleList, mixed: MixedShapes): Float =
    (if (mixed.isEmpty) triangles.getPrintScale(1f)
    // 台形の道は図面では長い方を横にして置くので、画面で縦に見ていても同じ縮尺になる
    else drawingExtent(triangles, mixed).let { triangles.printScaleFor(PointXY(maxOf(it.x, it.y), minOf(it.x, it.y))) }) * 100f

/**
 * 紙面上の寸法文字サイズ (mm) と、未指定時に仮定した縮尺分母を返す。
 * 指定済みならその値をそのまま使い、縮尺は仮定しない ([assumedScaleDenominator] = null)。
 * 未指定なら画面の文字の大きさから求め、CAD 製図基準の段へ切り上げる。縮尺は [mixed] の台形まで入る大きさで決める。
 */
internal fun resolvePaperTextSize(
    specifiedMm: Float?,
    textScale: Float,
    triangles: TriangleList,
    mixed: MixedShapes = MixedShapes.EMPTY,
): PaperTextSizeInfo {
    if (specifiedMm != null && specifiedMm > 0f && specifiedMm.isFinite()) {
        return PaperTextSizeInfo(specifiedMm, assumedScaleDenominator = null)
    }
    if (triangles.size() <= 0 && mixed.isEmpty) {
        return PaperTextSizeInfo(0f, assumedScaleDenominator = null)
    }
    val denominator = drawingScaleDenominator(triangles, mixed)
    if (denominator <= 0f || !denominator.isFinite()) {
        return PaperTextSizeInfo(0f, assumedScaleDenominator = null)
    }
    val mm = TextSizePolicy.modelSizeToPaperMm(textScale, denominator)
    if (mm <= 0f || !mm.isFinite()) {
        return PaperTextSizeInfo(0f, assumedScaleDenominator = null)
    }
    return PaperTextSizeInfo(PaperOutputForm.roundUpTextSizeMm(mm), assumedScaleDenominator = denominator.roundToInt().coerceAtLeast(1))
}

/** 台形まで入れた図面の幅と高さ (m)。 */
internal fun drawingExtent(triangles: TriangleList, mixed: MixedShapes): PointXY {
    val points = triangles.trilist.flatMap { it.vertices() } + mixed.vertices()
    return PointXY(points.maxOf { it.x } - points.minOf { it.x }, points.maxOf { it.y } - points.minOf { it.y })
}

internal class DrawingFormat<W : DrawingFileWriter>(
    val name: String,
    val createWriter: (DrawingSnapshot) -> W,
    val write: (W, OutputStream) -> Unit,
) {
    companion object {
        val DXF = DrawingFormat("DXF", { drawing ->
            val baseConv = com.jpaver.trianglelist.datamanager.DrawingConventions.STANDARD
            DxfFileWriter(
                drawing.triangles,
                conventions = baseConv.copy(
                    singleBandPerSheet = drawing.singleBandPerSheet,
                    preferredDetailBandTextMm = if (drawing.autoDetailText) {
                        baseConv.preferredDetailBandTextMm
                    } else null,
                    scaleMinDen = drawing.scaleMinDen,
                    scaleMaxDen = drawing.scaleMaxDen,
                    routeScaleLimit = drawing.scaleMaxDen?.let { maxOf(it, drawing.scaleMinDen ?: it) }
                        ?: drawing.scaleMinDen?.let { maxOf(it, baseConv.routeScaleLimit) }
                        ?: baseConv.routeScaleLimit,
                )
            ).apply {
                // 個別指定がない場合は編集画面の「寸法 mm」を引き継ぐ。
                dimensionTextPaperMm = drawing.paperTextMm
                drawingLength = if (drawing.mixed.isEmpty) drawing.triangles.measureMostLongLine()
                    else drawingExtent(drawing.triangles, drawing.mixed)
                traps_ = drawing.mixed.rectangles
                trapTris_ = drawing.mixed.triangles
                dedlist_ = drawing.deductions
                isDebug = drawing.debug
                areaTablePages = drawing.areaTable
            }
        }, { writer, out ->
            val text = StringBuilder()
            writer.writer = text
            writer.save()
            out.write(com.jpaver.trianglelist.datamanager.Cp932Text.forDrawing(text.toString()).toByteArray(charset("windows-31j")))
            out.flush()
        })

        /** SFC は DXF と同じ割り付けの紙面から書く (SfcSheetWriter)。 */
        val SFC = DrawingFormat("SFC", DXF.createWriter, { writer, out ->
            val layout = com.jpaver.trianglelist.datamanager.PaperLayout.compute("", writer)
            writeSfc(layout, layout.titles.route.ifBlank { "drawing" } + ".sfc", out)
        })

        fun find(name: String): DrawingFormat<*>? = when (name.uppercase()) {
            DXF.name -> DXF
            SFC.name -> SFC
            else -> null
        }
    }
}

/** 割り付け済みの紙面を SFC として CP932 で書く。 */
internal fun writeSfc(layout: com.jpaver.trianglelist.datamanager.PaperLayout, fileName: String, out: OutputStream) {
    val now = java.time.LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
    out.write(layout.sfc(fileName, now.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)).toByteArray(charset("windows-31j")))
    out.flush()
}

internal class DrawingSnapshot(
    triangles: TriangleList,
    deductions: DeductionList,
    info: ZumenInfo,
    triangleTitle: TitleParamStr,
    deductionTitle: TitleParamStr,
    private val project: String,
    private val route: String,
    private val contractor: String,
    private val number: String,
    val startNumber: Int,
    private val reverse: Boolean,
    val filename: String,
    val textScale: Float,
    val textSizeMm: Float?,
    val debug: Boolean,
    val singleBandPerSheet: Boolean = false,
    val autoDetailText: Boolean = textSizeMm == null,
    val scaleMinDen: Double? = null,
    val scaleMaxDen: Double? = null,
    val areaTable: Boolean = true,
    /** 今の一覧を焼いた CSV。台形はここからだけ分かる。null なら三角形だけの図面。 */
    doc: com.jpaver.trianglelist.datamanager.CsvCodec.CsvDoc? = null,
) {
    val triangles = triangles.clone()

    /** 台形と、台形から先の三角形。写し ([triangles]) に接続し直してあるので、画面側の変更は届かない。 */
    val mixed: MixedShapes = doc?.let { MixedShapes.of(it, this.triangles) } ?: MixedShapes.EMPTY
    val deductions = deductions.clone()
    private val info = info.copy()
    private val triangleTitle = triangleTitle.duplicate()
    private val deductionTitle = deductionTitle.duplicate()

    fun <W : DrawingFileWriter> writer(format: DrawingFormat<W>): W =
        format.createWriter(this).also {
            it.zumeninfo = info
            it.titleTri_ = triangleTitle
            it.titleDed_ = deductionTitle
            it.setNames(project, route, contractor, number)
            it.setStartNumber(startNumber)
            it.isReverse_ = reverse
        }

    private fun TitleParamStr.duplicate() = TitleParamStr(type, n, name, a, b, c, pn, pl)

    private fun TitleParamStr.describe() = listOf(type, n, name, a, b, c, pn, pl).joinToString("|")

    /**
     * DXF の寸法文字の紙面 mm。指定が無ければ編集画面の文字サイズから求める。
     * DXF が画面の文字サイズを使うのはこの 1 か所だけなので、鍵にはこの mm を入れる
     * (関門のあと画面を紙面に合わせても、同じ mm なら同じ紙面のまま)。
     */
    val paperTextMm: Float by lazy {
        resolvePaperTextSize(textSizeMm, textScale, triangles, mixed).mm
    }

    /** 表題欄の図面名と開始番号。配置にも割り付けにも効かないので鍵に入れず、変えた時は書き出しだけをやり直す。 */
    val titles = com.jpaver.trianglelist.datamanager.PaperTitles(project, route, contractor, number, startNumber)

    /**
     * 紙面レイアウトの鍵。同じ鍵なら配置も割り付けも同じ (PaperLayout.keyOf)。図面名と開始番号 ([titles]) は入れない
     * (2026-12-18 ユーザー「表題部の変更は切り離して、全体を再構成しなくて済むようにすれば早くなる」
     * 「開始番号の変更も差分で速くできないか」)。
     */
    val paperKey: String by lazy {
        val params = listOf(
            // filename は DXF の中身に出ないので含めない (形式ごとに名前が変わっても同じ紙面)
            reverse, paperTextMm, autoDetailText, scaleMinDen, scaleMaxDen,
            debug, singleBandPerSheet, areaTable, info, triangleTitle.describe(), deductionTitle.describe(),
        ).joinToString("\u001f")
        com.jpaver.trianglelist.datamanager.PaperLayout.keyOf(triangles, deductions, params, mixed)
    }
}
