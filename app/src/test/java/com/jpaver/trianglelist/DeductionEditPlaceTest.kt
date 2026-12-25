package com.jpaver.trianglelist

import com.example.trilib.PointXY
import com.jpaver.trianglelist.Paid798Screen.addDeduction
import com.jpaver.trianglelist.Paid798Screen.fromView
import com.jpaver.trianglelist.Paid798Screen.idle
import com.jpaver.trianglelist.Paid798Screen.inDeductionMode
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.Paid798Screen.touch
import com.jpaver.trianglelist.Paid798Screen.type
import com.jpaver.trianglelist.Paid798Screen.viewscale
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.editmodel.DeductionList
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** 控除を表で直す・旗を動かす時の場所。触った所か元の場所になり、続きの操作をして開き直しても同じ。 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ja-rJP")
class DeductionEditPlaceTest {
    private data class Place(val at: PointXY, val flag: PointXY)

    private fun places(a: MainActivity) = (1..a.myDeductionList.size()).map { n ->
        a.myDeductionList.get(n).let { Place(it.point.fromView(a.viewscale), it.pointFlag.fromView(a.viewscale)) }
    }
    private fun near(p: PointXY, q: PointXY) = abs(p.x - q.x) < 0.01 && abs(p.y - q.y) < 0.01

    @Test fun anEditedDeductionStaysWhereItIsOrGoesWhereTheUserTapped() {
        val failures = mutableListOf<String>()
        start("1, 9.0, 9.0, 9.0, -1, -1\n")
        launched { act -> for (height in listOf(0, 0.4)) for (count in 1..3) {
            act.myDeductionList = DeductionList()
            act.setDeductionlist()
            val c = act.trianglelist.getBy(1).centroid()
            for (n in 1..count) act.addDeduction("桝$n", 0.5, height, PointXY(c.x + (n - 2) * 1.2, c.y))
            val placed = act.myDeductionList.clone()
            for (edited in 1..count) for (way in listOf("触らない", "本体を触る", "旗を触る", "離れた所を触る", "旗を動かす")) {
            act.myDeductionList = placed.clone()
            act.setDeductionlist()
            val case = "$count 個のうち $edited 番 (縦 $height)、$way"
            run {
                val before = places(act)
                val far = PointXY(c.x, c.y - 1.5)
                act.inDeductionMode {
                    repeat(count - edited) { act.press(R.id.fab_up) }
                    act.findViewById<MyView>(R.id.my_view).resetPointToZero()
                    act.type(R.id.editLengthA1, "")
                    act.type(R.id.editName2, "直した桝"); act.type(R.id.editLengthA2, "0.6")
                    when (way) {
                        "本体を触る" -> act.touch(before[edited - 1].at)
                        "旗を触る" -> act.touch(before[edited - 1].flag)
                        "離れた所を触る", "旗を動かす" -> act.touch(far)
                    }
                    act.press(if (way == "旗を動かす") R.id.fab_flag else R.id.fab_replace)
                }
                act.findViewById<MyView>(R.id.my_view).resetPointToZero() // 次の操作で呼ばれる
                idle(20)
                val now = places(act)
                for (n in 1..count) {
                    val at = if (n == edited && way == "離れた所を触る") far else before[n - 1].at
                    if (!near(now[n - 1].at, at)) failures += "$case: $n 番が ${now[n - 1].at} (正しくは $at)"
                    if (way == "旗を動かす" && n == edited && !near(now[n - 1].flag, far)) failures += "$case: 旗が ${now[n - 1].flag} (正しくは $far)"
                }
                if (way != "旗を動かす" && act.myDeductionList.get(edited).lengthX != 0.6f) failures += "$case: 大きさが直らない"
                act.flushAutosave()
                val saved = CsvCodec.buildDeductions(CsvCodec.parse(Paid798Screen.autosave.readText(Paid798Screen.sjis))).dedlist_
                    .map { Place(it.point.fromView(1f), it.pointFlag.fromView(1f)) }
                if (saved.size != count || !now.indices.all { near(now[it].at, saved[it].at) && near(now[it].flag, saved[it].flag) }) failures += "$case: 保存すると $now → $saved"
            }
        } } }
        assertEquals("${failures.size} 件\n" + failures.joinToString("\n") + "\n", 0, failures.size)
    }
}
