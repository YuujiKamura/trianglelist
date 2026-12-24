package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.XlsxWriter
import com.jpaver.trianglelist.editmodel.CycleShape
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Random
import kotlin.math.abs

/** 面積計算書 (XLSX) の式を計算した値が、図面の表に書く面積と 1 行ずつ同じになる。 */
class WorkbookAreaTest {
    private fun rows(csv: String): Pair<List<CycleShape>, List<List<Any>>> {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        val out = ByteArrayOutputStream()
        XlsxWriter().write(out, list, CsvCodec.buildDeductions(doc), "路線", mixed)
        val sheet = XSSFWorkbook(out.toByteArray().inputStream()).use { wb ->
            wb.creationHelper.createFormulaEvaluator().evaluateAll()
            wb.getSheetAt(0).map { row -> row.map { c -> if (c.cellType == CellType.STRING) c.stringCellValue else c.numericCellValue } }
        }
        return (list.trilist + mixed.rectangles + mixed.triangles) to sheet
    }

    private fun assertSame(csv: String, count: Int) {
        val (shapes, sheet) = rows(csv)
        val lines = sheet.filter { it.firstOrNull() is Double }
        assertEquals(count, shapes.size)
        assertEquals(count, lines.size)
        val bad = shapes.zip(lines).filter { (s, line) -> abs(s.getArea() - line.last() as Double) > 0.004 }
        assertTrue("${bad.size}/$count " + bad.take(4).map { (s, line) -> "図面 ${s.getArea()} 計算書 $line" }, bad.isEmpty())
        val total = sheet.last { "${it.first()}".let { t -> t.startsWith("合計") || t.startsWith("小計(1)") } }.last() as Double
        assertEquals(total, shapes.sumOf { it.getArea().toDouble() }, 0.004)
    }

    private val random = Random(4)
    private fun length(from: Int, to: Int) = "%.2f".format((from + random.nextInt(to - from)) / 100.0)

    @Test
    fun trapezoids() = assertSame((1..1500).joinToString("") { "Rectangle,$it,${length(100, 2000)},${length(200, 1000)},${length(200, 1000)},-1,0,1,0,0\n" }, 1500)
}
