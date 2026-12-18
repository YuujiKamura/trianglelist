package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.DrawingFileWriter
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.SfcWriter
import com.jpaver.trianglelist.datamanager.saveTo
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.scale.TextSizePolicy
import com.jpaver.trianglelist.viewmodel.TitleParamStr
import java.io.OutputStream

internal class DrawingFormat<W : DrawingFileWriter>(
    val name: String,
    val createWriter: (DrawingSnapshot) -> W,
    val write: (W, OutputStream) -> Unit,
) {
    companion object {
        val DXF = DrawingFormat("DXF", { drawing ->
            DxfFileWriter(
                drawing.triangles,
                conventions = com.jpaver.trianglelist.datamanager.DrawingConventions.STANDARD.copy(
                    singleBandPerSheet = drawing.singleBandPerSheet
                )
            ).apply {
                // 個別指定がない場合は編集画面の「寸法 mm」を引き継ぐ。
                dimensionTextPaperMm = drawing.textSizeMm ?: TextSizePolicy.modelSizeToPaperMm(
                    drawing.textScale, printscale_ * 100f
                )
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
            drawing.triangles.arrangeLabelsForDrawing(drawing.textScale)
            SfcWriter(drawing.triangles, drawing.deductions, drawing.filename, drawing.startNumber, 47.6f)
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

    /** 紙面レイアウトの鍵。同じ鍵なら DXF の中身も配置も同じ (PaperLayout.keyOf)。 */
    val paperKey: String by lazy {
        val params = listOf(
            // filename は DXF の中身に出ないので含めない (形式ごとに名前が変わっても同じ紙面)
            project, route, contractor, number, startNumber, reverse, textScale, textSizeMm,
            debug, singleBandPerSheet, info, triangleTitle.describe(), deductionTitle.describe(),
        ).joinToString("\u001f")
        com.jpaver.trianglelist.datamanager.PaperLayout.keyOf(triangles, deductions, params)
    }
}
