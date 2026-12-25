package com.jpaver.trianglelist

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.Paid798Screen.addDeduction
import com.jpaver.trianglelist.Paid798Screen.inDeductionMode
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.start
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class DeductionReverseUndoRobolectricTest {

    @Test
    fun undoAfterReversingDeductionsRestoresOrderAndHighlightsUndoButton() {
        start("1, 9.0, 9.0, 9.0, -1, -1\n")
        launched { act ->
            val c = act.trianglelist.getBy(1).centroid()
            act.addDeduction("１", 2.0, 1.0, PointXY(c.x - 0.5, c.y))
            act.addDeduction("２", 0.5, 0.5, PointXY(c.x + 0.5, c.y))

            fun snapshot(list: com.jpaver.trianglelist.editmodel.DeductionList) =
                (1..list.size()).map { n ->
                    val d = list.get(n)
                    "${d.num}:${d.name}:${d.lengthX}:${d.lengthY}"
                }

            val before = snapshot(act.myDeductionList)
            assertEquals(listOf("1:１:2.0:1.0", "2:２:0.5:0.5"), before)

            act.inDeductionMode {
                act.press(R.id.fab_numreverse)

                assertEquals(
                    listOf("1:２:0.5:0.5", "2:１:2.0:1.0"),
                    snapshot(act.myDeductionList)
                )
                assertEquals(
                    "逆順直後に fab_undo がライム色に点灯すること",
                    act.getColor(R.color.colorLime),
                    act.fab_undo.backgroundTintList?.defaultColor
                )

                act.press(R.id.fab_undo)

                assertEquals("Undo 後に控除の並びが元に戻ること", before, snapshot(act.myDeductionList))
                assertEquals(
                    "Undo 後に画面の控除一覧も元に戻ること",
                    before,
                    snapshot(act.findViewById<MyView>(R.id.my_view).myDeductionList)
                )
                assertEquals(
                    "Undo 後に fab_undo の色が通常色に戻ること",
                    act.getColor(R.color.colorPrimary),
                    act.fab_undo.backgroundTintList?.defaultColor
                )
            }
        }
    }
}
