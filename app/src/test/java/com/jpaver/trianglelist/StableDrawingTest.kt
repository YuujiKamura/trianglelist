package com.jpaver.trianglelist

import com.jpaver.trianglelist.Paid798Screen.corners
import com.jpaver.trianglelist.Paid798Screen.fromView
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.Paid798Screen.viewscale
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * 実際の図面 (route-cases) を画面で開いた結果が、公開済みの 7.98 で開いた時 (stable-drawings/) と同じで、
 * 題名と面積計算書の面積が合い、保存して開き直しても変わらない。更新した人の図面が変わらないことの確認。
 * 基準で 7.98 と違うのは case2 の題名だけ (2131.67 → 2126.93)。7.98 は接続先 0 の控除 4.74 ㎡を題名で引き忘れていた。
 * 基準を変える時は、違いが正しい理由を確かめてから TL_RECORD_STABLE=1 で書き直す。
 */
@RunWith(Paid798PoiRunner::class)
@Config(qualifiers = "ja-rJP")
class StableDrawingTest {
    @Test fun case1() = check("case1")
    @Test fun case2() = check("case2")
    @Test fun case3() = check("case3")
    @Test fun case4() = check("case4")
    @Test fun case5() = check("case5")

    private data class Seen(val title: Double, val workbook: Double, val points: Map<String, Pair<Double, Double>>)

    private fun look(act: MainActivity): Seen {
        act.setTitles()
        val title = Regex("([0-9.]+) m").find(act.title)!!.groupValues[1].toDouble()
        MainActivity::class.java.getDeclaredMethod("saveToPrivate", String::class.java).apply { isAccessible = true }.invoke(act, "check.xlsx")
        val workbook = XSSFWorkbook(File(act.filesDir, "check.xlsx").inputStream()).use { wb ->
            wb.creationHelper.createFormulaEvaluator().evaluateAll()
            wb.getSheetAt(0).map { r -> r.map { if (it.cellType == CellType.STRING) it.stringCellValue else it.numericCellValue } }
                .last { row -> listOf("合計", "小計").any { "${row.firstOrNull()}".startsWith(it) } }.last() as Double
        }
        // 図面の置き場所は問わない。1 番の角からの位置で比べる
        val o = act.trianglelist.getBy(1).point[0]
        val points = LinkedHashMap<String, Pair<Double, Double>>()
        for (n in 1..act.trianglelist.size()) act.trianglelist.getBy(n).corners().forEachIndexed { i, p ->
            points["三角形$n-$i"] = (p.x - o.x).toDouble() to (p.y - o.y).toDouble()
        }
        for (n in 1..act.myDeductionList.size()) act.myDeductionList.get(n).point.fromView(act.viewscale).let {
            points["控除$n"] = (it.x - o.x).toDouble() to (it.y - o.y).toDouble()
        }
        return Seen(title, workbook, points)
    }

    private fun moved(a: Seen, b: Seen) = a.points.keys.union(b.points.keys).mapNotNull { k ->
        val p = a.points[k]; val q = b.points[k]
        if (p != null && q != null && abs(p.first - q.first) < 0.02 && abs(p.second - q.second) < 0.02) null else "$k $p → $q"
    }

    private fun check(name: String) {
        start()
        Paid798Screen.autosave.writeBytes(File("../common/src/desktopTest/resources/route-cases/$name.csv").readBytes())
        val opened = launched { act -> look(act).also { act.flushAutosave() } }
        val reopened = launched(::look)
        val golden = File("src/test/resources/stable-drawings/$name.tsv")
        if (System.getenv("TL_RECORD_STABLE") == "1") {
            golden.parentFile!!.mkdirs()
            golden.writeText("面積\t${opened.title}\t${opened.workbook}\n" +
                opened.points.entries.joinToString("") { (k, p) -> String.format(Locale.ROOT, "%s\t%.3f\t%.3f\n", k, p.first, p.second) })
        }
        val rows = golden.readLines().map { it.split("\t") }
        val stable = Seen(rows[0][1].toDouble(), rows[0][2].toDouble(), rows.drop(1).associate { it[0] to (it[1].toDouble() to it[2].toDouble()) })
        val problems = mutableListOf<String>()
        fun same(what: String, a: Double, b: Double) { if (abs(a - b) > 0.011) problems += "$what: $a → $b" }
        same("7.98 からの題名の面積", stable.title, opened.title)
        same("7.98 からの計算書の面積", stable.workbook, opened.workbook)
        same("題名と計算書", opened.title, opened.workbook)
        same("開き直した題名", opened.title, reopened.title)
        same("開き直した計算書", opened.workbook, reopened.workbook)
        moved(stable, opened).let { if (it.isNotEmpty()) problems += "7.98 から動いた ${it.size} 点: ${it.take(3)}" }
        moved(opened, reopened).let { if (it.isNotEmpty()) problems += "開き直すと動いた ${it.size} 点: ${it.take(3)}" }
        assertTrue("図面が空", opened.points.size > 3)
        assertEquals("$name\n" + problems.joinToString("\n") + "\n", 0, problems.size)
    }
}
