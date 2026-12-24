package com.jpaver.trianglelist

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.DrawPrim
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.PaperLayout
import com.jpaver.trianglelist.datamanager.XlsxWriter
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

/** 控除の合計が、三角形・台形・図形の外・接続先 0 のいずれでも図面と面積計算書 (XLSX) で一致する。 */
class DeductionWorkbookParityTest {
    private val figures = mapOf(
        "三角形" to "1,8.0,9.0,10.0,-1,-1\n",
        "台形" to "Rectangle,1,10.0,6.0,5.0,-1,0\n",
        "混在" to "1,8.0,9.0,10.0,-1,-1\nRectangle,2,6,10,7,1,2,0,0,0\n3,7.0,6.0,6.0,2,2\n",
    )

    private fun workbookTotal(csv: String): Double {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        val out = ByteArrayOutputStream()
        XlsxWriter().write(out, list, CsvCodec.buildDeductions(doc), "路線", mixed)
        return XSSFWorkbook(out.toByteArray().inputStream()).use { wb ->
            wb.creationHelper.createFormulaEvaluator().evaluateAll()
            val sheet = wb.getSheetAt(0)
            val rows = sheet.map { row ->
                row.map { c -> if (c.cellType == CellType.STRING) c.stringCellValue else c.numericCellValue }
            }
            rows.last { "${it.first()}".startsWith("合計") }.last() as Double
        }
    }

    private fun drawingTotal(csv: String): Double {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        val layout = PaperLayout.compute("k", DxfFileWriter(list).apply {
            traps_ = mixed.rectangles
            trapTris_ = mixed.triangles
            dedlist_ = CsvCodec.buildDeductions(doc)
            viewscale_ = 1f
            setNames("工事", "路線", "業者", "1")
        })
        return layout.paperSheets.last().parts.flatMap { it.prims }.filterIsInstance<DrawPrim.Text>()
            .map { it.text }.let { it[it.indexOf("合計") + 1] }.toDouble()
    }

    @Test
    fun drawingAndWorkbookTotalsMatchForEveryFigureAndParentNumber() {
        for ((name, body) in figures) {
            val doc = CsvCodec.parse(body)
            val list = CsvCodec.build(doc)
            val shapes = list.trilist + MixedShapes.of(doc, list).all
            val spots = shapes.map { "${it.mynumber} の上" to it.centroid() } + ("外" to PointXY(-9.0, -9.0))
            for ((spot, p) in spots) for (stored in listOf(0, 1, 99)) for ((type, size) in listOf("Box" to "0.5,0.8", "Circle" to "0.6,0.0")) {
                val csv = body + "Deduction,1,桝,$size,$stored,$type,0,${p.x},${p.y},${p.x + 1},${p.y + 1},0\n"
                val expected = shapes.sumOf { it.getArea().toDouble() } - (if (type == "Box") 0.40 else 0.28)
                val label = "$name $spot $type 接続先$stored"
                assertEquals("$label 計算書", "%.2f".format(expected), "%.2f".format(workbookTotal(csv)))
                assertEquals("$label 図面", "%.2f".format(expected), "%.2f".format(drawingTotal(csv)))
            }
        }
    }
}
