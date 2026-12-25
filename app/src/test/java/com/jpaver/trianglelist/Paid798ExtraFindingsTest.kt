package com.jpaver.trianglelist

import androidx.test.core.app.ActivityScenario
import kotlin.random.Random
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.Paid798Screen.addDeduction
import com.jpaver.trianglelist.Paid798Screen.addTriangle
import com.jpaver.trianglelist.Paid798Screen.corners
import com.jpaver.trianglelist.Paid798Screen.fromView
import com.jpaver.trianglelist.Paid798Screen.inDeductionMode
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.Paid798Screen.touch
import com.jpaver.trianglelist.Paid798Screen.type
import com.jpaver.trianglelist.Paid798Screen.typeTriangle
import com.jpaver.trianglelist.Paid798Screen.viewscale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Locale

/** 7.99.1 でも直っていない見込みの物。控除の直し、離した図形だけの回転、続けて編集した後の開き直し。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class Paid798ExtraFindingsTest {
    /** 円は 1 番、四角は 2 番に置く。 */
    private fun draw(act: MainActivity, connection: Int) {
        val first = act.trianglelist.getBy(1)
        val a = when (connection) { 1 -> first.lengthB_; 2 -> first.lengthC_; else -> 4f }
        act.addTriangle(a, 6, 5, 1, connection)
        act.addDeduction("人孔", 0.6, 0, act.trianglelist.getBy(1).centroid())
        act.addDeduction("桝", 0.8, 0.5, act.trianglelist.getBy(2).centroid())
    }

    /** 図面と画面それぞれで、控除・旗から、置いた三角形の 3 つの角までの距離。 */
    private fun seats(act: MainActivity): List<Double> {
        val k = act.viewscale
        check(act.myDeductionList.size() == 2) { "控除が ${act.myDeductionList.size()} 個になった (2 個のはず)" }
        return listOf(act.myDeductionList, act.findViewById<MyView>(R.id.my_view).myDeductionList).flatMap { list ->
            (1..2).flatMap { n ->
                val d = list.get(n)
                listOf(d.point, d.pointFlag).flatMap { p -> act.trianglelist.getBy(n).corners().map { it.lengthTo(p.fromView(k)).toDouble() } }
            }
        }
    }

    private fun difference(before: List<Double>, after: List<Double>): String? {
        val worst = before.indices.maxBy { kotlin.math.abs(before[it] - after[it]) }
        val by = kotlin.math.abs(before[worst] - after[worst])
        if (by <= 0.02) return null
        val where = if (worst < 12) "図面" else "画面"
        val what = "${if (worst % 12 < 6) "1 番の円" else "2 番の四角"}の${if (worst % 6 < 3) "位置" else "旗"}"
        return String.format(Locale.ROOT, "%s の%s が三角形から %.2f m ずれる", where, what, by)
    }

    /** 2 番の向きだけを変えたら、1 番の控除は 1 番に、2 番の控除は 2 番に残る。 */
    @Test fun turningOnlyTheSeparatePartLeavesTheOtherDeductions() {
        for (connection in 9..10) {
            start("1, 6.0, 5.0, 5.0, -1, -1\n")
            launched { act ->
                draw(act, connection)
                val before = seats(act)
                act.trianglelist.lastTapNumber = 2
                repeat(4) { act.press(R.id.fab_rot_l) }
                assertEquals("つなぎ $connection", null, difference(before, seats(act)))
            }
        }
    }

    /** 暗い表示への切り替えなどで画面だけが作り直されても、控除と面積、文字の大きさの指定が残る。 */
    @Test fun recreatingTheScreenKeepsTheDeductions() {
        for (connection in 1..10) {
            start("1, 6.0, 5.0, 5.0, -1, -1\nTextSizeMm, 5.0\n")
            fun area(a: MainActivity) = Regex("([0-9.]+) m").find(a.title)?.value
            fun rows() = Paid798Screen.autosave.readText(Paid798Screen.sjis).lines().filter { it.startsWith("Deduction") || it.startsWith("TextSizeMm") }
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                val before = s.see { draw(it, connection); it.setTitles(); check(it.flushAutosave()); Triple(it.myDeductionList.size(), area(it), rows()) }
                check(before.first == 2 && before.third.size == 3) { "$before" }
                s.recreate()
                val after = s.see { it.setTitles(); it.flushAutosave(); Triple(it.myDeductionList.size(), area(it), rows()) }
                assertEquals("つなぎ $connection: 控除の数・題名の面積・保存された行", before, after)
            }
        }
    }

    /** 既にある控除を表で直すと、その控除だけが変わる。 */
    @Test fun editingADeductionChangesOnlyThatOne() {
        val failures = mutableListOf<String>()
        for (count in 1..3) for (edited in 1..count) {
            start("1, 9.0, 9.0, 9.0, -1, -1\n")
            launched { act ->
                val c = act.trianglelist.getBy(1).centroid()
                for (n in 1..count) act.addDeduction("桝$n", 0.5, 0.4, PointXY(c.x + n * 0.3, c.y))
                fun shown() = (1..act.myDeductionList.size()).map { act.myDeductionList.get(it).let { d -> "${d.num}:${d.name}:${d.lengthX}" } }
                val want = shown().toMutableList().also { it[edited - 1] = "$edited:直した桝:0.9" }
                act.inDeductionMode {
                    repeat(count - edited) { act.press(R.id.fab_up) }
                    act.touch(act.myDeductionList.get(edited).point.fromView(act.viewscale))
                    act.type(R.id.editLengthA1, "")
                    assertEquals("$edited", act.findViewById<android.widget.EditText>(R.id.editNumber2).text.toString())
                    act.type(R.id.editName2, "直した桝"); act.type(R.id.editLengthA2, "0.9")
                    act.press(R.id.fab_replace)
                }
                if (shown() != want) failures += "$count 個のうち $edited 番を直す: ${shown()} (正しくは $want)"
            }
        }
        assertEquals(failures.joinToString("\n") + "\n", 0, failures.size)
    }

    private data class Figure(val rows: List<String>, val corners: List<Double>, val area: Float)
    private fun figure(a: MainActivity) = Figure(
        (1..a.trianglelist.size()).map { a.trianglelist.getBy(it).let { t -> "${t.mynumber}:${t.lengthA_},${t.lengthB_},${t.lengthC_} 親${maxOf(t.parentnumber, 0)}-${maxOf(t.connectionSide, 0)}" } },
        (1..a.trianglelist.size()).flatMap { a.trianglelist.getBy(it).corners() }.flatMap { listOf(it.x.toDouble(), it.y.toDouble()) },
        a.trianglelist.getArea())

    /** 足す・長さを直す・つなぎ先を変える・最後を消す・回すを続けた図面が、開き直しても同じ形。 */
    @Test fun reopeningAfterManyEditsShowsTheSameFigure() {
        val failures = mutableListOf<String>()
        for (seed in 1..30) {
            start("1, 6.0, 5.0, 5.0, -1, -1\n")
            val random = Random(seed)
            val log = mutableListOf<String>()
            val before = launched { act ->
                repeat(6) {
                    val list = act.trianglelist
                    fun len() = 4 + random.nextInt(4)
                    when (val op = random.nextInt(6)) {
                        0, 1, 2 -> {
                            // まだ何も付いていない辺に足す
                            val used = (1..list.size()).map { n -> list.getBy(n).let { t -> t.parentnumber to if (t.connectionSide in listOf(1, 3, 4, 7, 9)) 1 else 2 } }
                            val free = (1..list.size()).flatMap { p -> listOf(1, 2).map { p to it } }.filter { it !in used }
                            val (p, side) = free.random(random)
                            val code = (if (side == 1) listOf(1, 1, 3, 4, 7, 9) else listOf(2, 2, 5, 6, 8, 10)).random(random)
                            val a: Number = if (code > 2) len() else list.getBy(p).let { t -> if (side == 1) t.lengthB_ else t.lengthC_ }
                            val (b, c) = len() to len()
                            log += "足す $a,$b,$c 親$p-$code"
                            act.typeTriangle(a, b, c, p, code); act.press(R.id.fab_replace)
                        }
                        3 -> {
                            val c = len()
                            log += "最後の C を $c に"
                            act.type(R.id.editLengthB1, ""); act.type(R.id.editLengthC2, "$c"); act.press(R.id.fab_replace)
                        }
                        4 -> { log += "回す"; act.press(R.id.fab_rot_l) }
                        5 -> if (list.size() > 1) { log += "最後を消す"; list.lastTapNumber = list.size(); repeat(2) { act.press(R.id.fab_minus) } }
                        else -> error("$op")
                    }
                }
                figure(act)
            }
            val after = launched(::figure)
            val moved = if (before.rows.size != after.rows.size) 99.0 else before.corners.zip(after.corners).maxOf { (x, y) -> kotlin.math.abs(x - y) }
            if (before.rows != after.rows || moved > 0.02) failures += "$log\n   前 ${before.rows} ${before.area}\n   後 ${after.rows} ${after.area} ずれ ${"%.2f".format(moved)} m"
        }
        assertEquals("${failures.size}/30\n" + failures.joinToString("\n") + "\n", 0, failures.size)
    }

    /** 控除を消して「戻す」を押したら、控除が戻る。 */
    @Test fun undoBringsBackADeletedDeduction() {
        start("1, 9.0, 9.0, 9.0, -1, -1\n")
        launched { act ->
            act.addDeduction("桝", 0.5, 0.4, act.trianglelist.getBy(1).centroid())
            act.inDeductionMode { repeat(2) { act.press(R.id.fab_minus) }; check(act.myDeductionList.size() == 0); act.press(R.id.fab_undo) }
            assertEquals(1, act.myDeductionList.size())
        }
    }
}
