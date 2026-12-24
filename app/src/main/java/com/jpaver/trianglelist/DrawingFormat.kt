package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.DrawingFileWriter
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.PaperOutputForm
import com.jpaver.trianglelist.datamanager.SfcWriter
import com.jpaver.trianglelist.datamanager.saveTo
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

/**
 * 紙面上の寸法文字サイズ (mm) と、未指定時に仮定した縮尺分母を返す。
 * 指定済みならその値をそのまま使い、縮尺は仮定しない ([assumedScaleDenominator] = null)。
 * 未指定なら画面の文字の大きさから求め、CAD 製図基準の段へ切り上げる。
 */
internal fun resolvePaperTextSize(
    specifiedMm: Float?,
    textScale: Float,
    triangles: TriangleList,
): PaperTextSizeInfo {
    if (specifiedMm != null && specifiedMm > 0f && specifiedMm.isFinite()) {
        return PaperTextSizeInfo(specifiedMm, assumedScaleDenominator = null)
    }
    if (triangles.size() <= 0) {
        return PaperTextSizeInfo(0f, assumedScaleDenominator = null)
    }
    val denominator = triangles.getPrintScale(1f) * 100f
    if (denominator <= 0f || !denominator.isFinite()) {
        return PaperTextSizeInfo(0f, assumedScaleDenominator = null)
    }
    val mm = TextSizePolicy.modelSizeToPaperMm(textScale, denominator)
    if (mm <= 0f || !mm.isFinite()) {
        return PaperTextSizeInfo(0f, assumedScaleDenominator = null)
    }
    return PaperTextSizeInfo(PaperOutputForm.roundUpTextSizeMm(mm), assumedScaleDenominator = denominator.roundToInt().coerceAtLeast(1))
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
                drawingLength = drawing.triangles.measureMostLongLine()
                dedlist_ = drawing.deductions
                isDebug = drawing.debug
            }
        }, { writer, out ->
            val buffer = out.bufferedWriter(charset("windows-31j"))
            writer.writer = buffer
            writer.save()
            buffer.flush()
        })

        val SFC = DrawingFormat("SFC", { drawing ->
            // 編集中の図面に配置結果を書き戻さない。
            // 寸法文字は DXF・PDF と同じ紙面の大きさで書き、配置もその大きさで決める。
            val textSize = TextSizePolicy.paperMmToModelSize(
                drawing.paperTextMm, drawing.triangles.getPrintScale(1f) * 100f,
            )
            drawing.triangles.arrangeLabelsForDrawing(textSize)
            SfcWriter(drawing.triangles, drawing.deductions, drawing.filename, drawing.startNumber, 47.6f)
                .apply { textscale_ = textSize }
        }, { writer, out ->
            val buffer = out.buffered()
            writer.saveTo(buffer)
            buffer.flush()
        })

        fun find(name: String): DrawingFormat<*>? = when (name.uppercase()) {
            DXF.name -> DXF
            SFC.name -> SFC
            else -> null
        }
    }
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
) {
    val triangles = triangles.clone()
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
        resolvePaperTextSize(textSizeMm, textScale, triangles).mm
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
            debug, singleBandPerSheet, info, triangleTitle.describe(), deductionTitle.describe(),
        ).joinToString("\u001f")
        com.jpaver.trianglelist.datamanager.PaperLayout.keyOf(triangles, deductions, params)
    }
}
