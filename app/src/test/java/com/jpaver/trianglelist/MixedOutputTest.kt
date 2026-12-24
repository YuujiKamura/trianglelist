package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.PaperLayout
import com.jpaver.trianglelist.datamanager.XlsxWriter
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.scale.TextSizePolicy
import com.jpaver.trianglelist.viewmodel.TitleParamStr
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/** 台形のある図面の DXF・SFC・プレビュー・面積計算書 (2026-12-24 ユーザー「台形の表示・保存・出力から始めてくれ」)。 */
class MixedOutputTest {
    private val road = File("../common/src/desktopTest/resources/mixed-cases/sketch-road.csv").readText(charset("windows-31j"))
    private val deduction = "Deduction,1,桝,0.5,0.5,1,Box,0,1.0,-1.0,1.5,-1.5,0\nDeduction,2,人孔,0.9,0.0,1,Circle,0,1.0,-5.0,1.5,-5.5,0\n"
    private val attached = "1,3.0,4.0,5.0,-1,-1\n2,5.0,4.0,4.0,1,2\nRectangle,3,6,4,3,1,1,0,0,0\n4,3.0,3.0,3.0,3,2\n"
    private val triangles = "1,3.0,4.0,5.0,-1,-1\n2,5.0,4.0,4.0,1,2\n"

    private fun snapshot(csv: String, textSizeMm: Float? = 2.5f, withDoc: Boolean = true): DrawingSnapshot {
        val doc = CsvCodec.parse(csv)
        return DrawingSnapshot(CsvCodec.build(doc), CsvCodec.buildDeductions(doc), ZumenInfo(), TitleParamStr(), TitleParamStr(),
            "舗装工事", "市道1号線", "施工会社", "1/1", 1, false, "a.dxf", 1f, textSizeMm, false, doc = if (withDoc) doc else null)
    }

    private fun bytes(format: DrawingFormat<*>, drawing: DrawingSnapshot): String {
        fun <W : com.jpaver.trianglelist.datamanager.DrawingFileWriter> run(f: DrawingFormat<W>) =
            ByteArrayOutputStream().also { f.write(drawing.writer(f), it) }.toByteArray().toString(charset("windows-31j"))
        return run(format)
    }

    @Test
    fun aDrawingWithNoListedTrianglesIsWrittenInEveryFormat() {
        val drawing = snapshot(road)
        assertEquals(0, drawing.triangles.size())
        val layout = PaperLayout.compute(drawing.paperKey, drawing.writer(DrawingFormat.DXF))
        assertEquals(2, layout.sheets.size)
        for ((name, text) in listOf("dxf" to bytes(DrawingFormat.DXF, drawing), "sfc" to bytes(DrawingFormat.SFC, drawing), "sheets" to layout.sheets.values.joinToString())) {
            for (word in listOf("No.3+9.1", "9.1", "6.63", "284.07")) assertTrue("$name に $word", word in text)
            assertTrue(name, "NaN" !in text)
        }
    }

    @Test
    fun theTextSizeIsDecidedFromTheWholeDrawing() {
        // 画面の文字の大きさから求める時も、一覧が空の図面で 0 にならない。縮尺は台形まで入る大きさで仮定する
        val list = TriangleList()
        val mixed = snapshot(road).mixed
        val info = resolvePaperTextSize(null, TextSizePolicy.paperMmToModelSize(2.5f, 200f), list, mixed)
        assertTrue("$info", info.mm > 0f && info.assumedScaleDenominator!! >= 200)
        assertEquals(0f, resolvePaperTextSize(null, 1f, list).mm)
        val small = snapshot(triangles)
        assertEquals(resolvePaperTextSize(null, 0.2f, small.triangles), resolvePaperTextSize(null, 0.2f, small.triangles, small.mixed))
    }

    @Test
    fun theKeyFollowsTheRectangles() {
        assertEquals(snapshot(road).paperKey, snapshot(road).paperKey)
        assertNotEquals(snapshot(road).paperKey, snapshot(road.replace("7.90,3.50", "7.90,3.40")).paperKey)
        assertEquals("三角形だけなら doc を渡しても同じ鍵", snapshot(triangles, withDoc = false).paperKey, snapshot(triangles).paperKey)
    }

    private fun sheet(csv: String): List<List<Any>> {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        list.trilist.forEachIndexed { i, t -> t.mynumber = i + 1 }
        val out = ByteArrayOutputStream()
        XlsxWriter().write(out, list, CsvCodec.buildDeductions(doc), "市道1号線", MixedShapes.of(doc, list))
        return XSSFWorkbook(out.toByteArray().inputStream()).use { wb ->
            wb.creationHelper.createFormulaEvaluator().evaluateAll()
            wb.getSheetAt(0).map { row -> row.map { c ->
                if (c.cellType == org.apache.poi.ss.usermodel.CellType.STRING) c.stringCellValue else c.numericCellValue } }
        }
    }

    private fun total(rows: List<List<Any>>) = rows.last { "${it.first()}".startsWith("合計") }.last() as Double

    @Test
    fun theWorkbookAddsUpEveryKindOfFigure() {
        val rows = sheet(road)
        assertEquals(284.07, total(rows), 0.001) // 1 つずつ小数 2 桁に丸めた面積の合計。図面の表と同じ
        assertEquals("表は種類ごと、番号は図の通し", (1..8) + 11 + 9 + 10, rows.mapNotNull { (it.first() as? Double)?.toInt() })
        assertEquals(listOf(listOf("番号", "下底", "上底", "高さ", "面積"), listOf("番号", "辺長A", "辺長B", "辺長C", "面積")), rows.filter { it.first() == "番号" })
        assertEquals(listOf(1.0, 7.9, 3.5, 2.4, 13.68), rows.first { it.first() == 1.0 })
        // 控除 0.25 と 0.45 × 0.45 × 3.14 = 0.64
        val withDeduction = sheet(road + deduction)
        assertEquals(284.07 - 0.25 - 0.64, total(withDeduction), 0.001)
        assertEquals(listOf("小計(1)", "小計(2)", "小計(3)", "合計(1)+(2)+(3)"), withDeduction.map { "${it.first()}" }.filter { "計(" in it })
        // 一覧の三角形・台形・その先の三角形・控除が全部ある
        for (csv in listOf(attached, attached + deduction)) {
            val drawing = snapshot(csv)
            assertEquals(drawing.triangles.getArea() + drawing.mixed.area() - drawing.deductions.getArea(), total(sheet(csv)).toFloat(), 0.011f)
        }
    }

    /** 三角形だけの時は、台形の口を付ける前と同じ表。 */
    @Test
    fun aWorkbookOfTrianglesOnlyIsLaidOutAsBefore() {
        val rows = sheet(triangles + deduction)
        assertEquals(listOf("面 積 計 算 書", "市道1号線", "番号", "1.0", "2.0", "小計(1)", "面積控除", "名称"), rows.take(8).map { "${it.first()}" })
        assertEquals("合計(1)+(2)", rows.last { "${it.first()}".startsWith("合計") }.first())
        assertEquals("番号 辺長A 辺長B 辺長C 面積", rows[2].joinToString(" "))
    }

    private fun DeductionList.getArea() = (1..size()).sumOf { get(it).getArea().toDouble() }.toFloat()
}
