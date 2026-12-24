package com.jpaver.trianglelist

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.XlsxWriter
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.viewmodel.InputParameter
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

/** 面積計算書 (XLSX) の控除の形と面積が、画面・図面の表 (type と getArea) と同じになる。 */
class DeductionWorkbookTest {
    private val triangle = "1, 8.0, 9.0, 10.0, -1, -1\n"
    private val shapes = listOf("Box", "Circle")
    private fun second(type: String) = if (type == "Box") 0.8f else 0f
    private fun row(type: String) = "Deduction,1,桝,0.5,${second(type)},1,$type,0,1.0,-1.0,1.5,-1.5,0\n"

    /** 控除の行の [寸法1, 寸法2, 形状, 面積]。 */
    private fun written(triangles: TriangleList, deductions: DeductionList, mixed: MixedShapes = MixedShapes.EMPTY): List<Any> {
        val out = ByteArrayOutputStream()
        XlsxWriter().write(out, triangles, deductions, "路線", mixed)
        return XSSFWorkbook(out.toByteArray().inputStream()).use { wb ->
            wb.creationHelper.createFormulaEvaluator().evaluateAll()
            wb.getSheetAt(0).map { r -> r.map { if (it.cellType == CellType.STRING) it.stringCellValue else it.numericCellValue } }
                .first { "${it.first()}".startsWith("1.桝") }.drop(1)
        }
    }

    private fun expected(type: String): List<Any> =
        if (type == "Box") listOf(0.5, 0.8, "長方形", -0.4) else listOf(0.5, 0.0, "円", -0.2)

    @Test
    fun theWorkbookWritesTheShapeOfTheDeduction() {
        fun edit(l: DeductionList, to: String) = l.apply {
            replace(InputParameter("桝", to, 1, 0.5f, second(to), 0f, 1, 0, PointXY(1.0, 1.0), PointXY(1.5, 1.5)))
        }
        val changes = mapOf<String, Pair<Boolean, (DeductionList, String) -> DeductionList>>(
            "開いたまま" to (false to { l, _ -> l }),
            "写し (計算書の閲覧)" to (false to { l, _ -> l.clone() }),
            "直した後" to (true to { l, to -> edit(l, to) }),
            "写してから直す" to (true to { l, to -> edit(l.clone(), to) }),
            "直してから写す" to (true to { l, to -> edit(l, to).clone() }),
        )
        val bad = mutableListOf<String>()
        for (trapezoid in listOf("", "Rectangle, 2, 10.0, 6.0, 6.0, -1, -1\n")) {
            for (from in shapes) for (to in shapes) for ((name, entry) in changes) {
                val (edited, change) = entry
                val doc = CsvCodec.parse(triangle + trapezoid + row(from))
                val list = CsvCodec.build(doc)
                val result = if (edited) to else from
                val actual = written(list, change(CsvCodec.buildDeductions(doc), to), MixedShapes.of(doc, list))
                val wanted = expected(result)
                if (actual != wanted) bad += "$name $from→$to ${if (trapezoid.isEmpty()) "三角形のみ" else "台形混在"}: $actual"
            }
        }
        assertEquals(emptyList<String>(), bad)
    }
}
