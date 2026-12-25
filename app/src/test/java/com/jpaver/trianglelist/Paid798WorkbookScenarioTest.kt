package com.jpaver.trianglelist

import com.jpaver.trianglelist.Paid798Screen.addDeduction
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.start
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** 画面で控除を置いてすぐに出した面積計算書 (XLSX) の合計が、題名の面積と、開き直して出した計算書に合う。 */
@RunWith(Paid798PoiRunner::class)
@Config(qualifiers = "ja-rJP")
class Paid798WorkbookScenarioTest {
    private fun total(act: MainActivity): Double {
        MainActivity::class.java.getDeclaredMethod("saveToPrivate", String::class.java).apply { isAccessible = true }.invoke(act, "check.xlsx")
        return XSSFWorkbook(File(act.filesDir, "check.xlsx").inputStream()).use { wb ->
            wb.creationHelper.createFormulaEvaluator().evaluateAll()
            wb.getSheetAt(0).map { r -> r.map { if (it.cellType == CellType.STRING) it.stringCellValue else it.numericCellValue } }
                .last { "${it.firstOrNull()}".startsWith("合計") }.last() as Double
        }
    }
    private fun title(act: MainActivity) = act.run { setTitles(); Regex("([0-9.]+) m").find(title)!!.groupValues[1].toDouble() }

    @Test fun theWorkbookSubtractsWhatTheScreenSubtracts() {
        val failures = mutableListOf<String>()
        for ((kind, size) in listOf("四角" to (2.0 to 1.0), "円" to (1.0 to 0))) {
            start("1, 8.0, 9.0, 10.0, -1, -1\n")
            val (shown, now) = launched { act ->
                act.addDeduction("桝", size.first, size.second, act.trianglelist.getBy(1).centroid())
                (title(act) to total(act)).also { act.flushAutosave() }
            }
            val reopened = launched(::total)
            if (kotlin.math.abs(shown - now) > 0.011) failures += "$kind: 題名 $shown、置いた直後の計算書 $now、開き直した計算書 $reopened"
        }
        assertEquals(failures.joinToString("\n") + "\n", 0, failures.size)
    }
}
