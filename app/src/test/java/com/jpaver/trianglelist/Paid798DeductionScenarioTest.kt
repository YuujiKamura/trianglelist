package com.jpaver.trianglelist

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.Paid798Screen.addDeduction
import com.jpaver.trianglelist.Paid798Screen.addTriangle
import com.jpaver.trianglelist.Paid798Screen.corners
import com.jpaver.trianglelist.Paid798Screen.fromView
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.receive
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.Paid798Screen.viewscale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * 現場で三角形を続けて打ち、桝や人孔を控除に置いた後の操作 (回す・戻す・開き直す・保存して開く) で、
 * 控除と旗が置いた三角形に対して動かないこと。
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class Paid798DeductionScenarioTest {
    /** 円は 1 番、四角は 2 番に置く。 */
    private fun draw(act: MainActivity, connection: Int) {
        val first = act.trianglelist.getBy(1)
        val a = when (connection) { 1 -> first.lengthB_; 2 -> first.lengthC_; else -> 4f }
        act.addTriangle(a, 6, 5, 1, connection)
        act.addDeduction("人孔", 0.6, 0, act.trianglelist.getBy(1).centroid())
        act.addDeduction("桝", 0.8, 0.5, act.trianglelist.getBy(2).centroid())
        act.trianglelist.lastTapNumber = 1 // ボタンの回転を図面全体に掛ける (離した図形だけの回転は Paid798ExtraFindingsTest)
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

    // つなぎ 1〜10 × 11 操作 × 3 図の 330 通りは 7.98 で一度通して見た。ここは落ち方の違う物だけを残す
    private val operations = linkedMapOf<String, (ActivityScenario<MainActivity>) -> ActivityScenario<MainActivity>>(
        "何もせず開き直す" to { s -> reopen(s) },
        "回して開き直す" to { s -> s.see { a -> repeat(4) { a.press(R.id.fab_rot_l) } }; reopen(s) },
        "指で回して開き直す" to { s -> s.see { a -> a.fabRotate(37f, false, false, true) }; reopen(s) },
        "回して戻す" to { s -> s.see { a -> repeat(4) { a.press(R.id.fab_rot_l) }; a.press(R.id.fab_undo) }; s },
        "3 番を足して回して戻す" to { s -> s.see { a -> a.addTriangle(6, 5, 5, 2, 1); a.trianglelist.lastTapNumber = 1; repeat(4) { a.press(R.id.fab_rot_l) }; a.press(R.id.fab_undo) }; s },
        "3 番を足して開き直す" to { s -> s.see { a -> a.addTriangle(6, 5, 5, 2, 1) }; reopen(s) },
        "保存した CSV を開く" to { s -> s.see { a -> check(a.flushAutosave()); a.receive(Paid798Screen.autosave.readBytes()) }; s },
    )

    private fun reopen(s: ActivityScenario<MainActivity>): ActivityScenario<MainActivity> {
        s.close()
        return ActivityScenario.launch(MainActivity::class.java)
    }

    private fun walk(body: String?, turnFirst: Boolean = false, connections: List<Int> = listOf(1, 2, 3, 6, 9, 10)) {
        val failures = mutableListOf<String>()
        var cases = 0
        for (connection in connections) for ((name, operate) in operations) {
            cases++
            start(body)
            var s = ActivityScenario.launch(MainActivity::class.java)
            try {
                val before = s.see { if (turnFirst) it.fabRotate(50f, false); draw(it, connection); seats(it) }
                s = operate(s)
                difference(before, s.see(::seats))?.let { failures += "つなぎ $connection・$name: $it" }
            } catch (e: Throwable) {
                failures += "つなぎ $connection・$name: $e"
            } finally { s.close() }
        }
        assertEquals("$cases 通り中 ${failures.size}:\n" + failures.joinToString("\n") + "\n", 0, failures.size)
    }

    @Test fun onANewDrawing() = walk(null)
    @Test fun onAnOpenedDrawing() = walk("1, 6.0, 5.0, 5.0, -1, -1\n")
    @Test fun onADrawingTurnedBeforeAdding() = walk("1, 6.0, 5.0, 5.0, -1, -1\n", turnFirst = true, connections = listOf(1, 9))
}
