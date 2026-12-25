package com.jpaver.trianglelist

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.start
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class ConnectionSlideUndoRobolectricTest {

    @Test
    fun undoAfterSlidingConnectionRestoresAlignmentAndHighlightsUndoButton() {
        start("1, 6.0, 5.0, 5.0, -1, -1\n2, 3.0, 4.0, 4.0, 1, 3\n")
        launched { act ->
            act.trianglelist.lastTapNumber = 2
            val beforeLcr = act.trianglelist.getBy(2).cParam_.lcr
            val beforeCentroid = act.trianglelist.getBy(2).centroid()
            assertEquals(
                "前提: スライド前は fab_undo が通常色であること",
                act.getColor(R.color.colorPrimary),
                act.fab_undo.backgroundTintList?.defaultColor
            )

            act.press(R.id.fab_nijyuualign)

            val afterLcr = act.trianglelist.getBy(2).cParam_.lcr
            assertNotEquals("接続スライド後に lcr が変化すること", beforeLcr, afterLcr)
            assertEquals(
                "接続スライド直後に fab_undo がライム色に点灯すること",
                act.getColor(R.color.colorLime),
                act.fab_undo.backgroundTintList?.defaultColor
            )

            act.press(R.id.fab_undo)

            assertEquals(
                "Undo 後に接続スライド前の lcr へ戻ること",
                beforeLcr,
                act.trianglelist.getBy(2).cParam_.lcr
            )
            assertEquals(
                "Undo 後に画面の三角形リストも接続スライド前へ戻ること",
                beforeLcr,
                act.findViewById<MyView>(R.id.my_view).trianglelist.getBy(2).cParam_.lcr
            )
            val restoredCentroid = act.trianglelist.getBy(2).centroid()
            assertEquals(beforeCentroid.x, restoredCentroid.x, 1e-4)
            assertEquals(beforeCentroid.y, restoredCentroid.y, 1e-4)
            assertEquals(
                "Undo 後に fab_undo の色が通常色に戻ること",
                act.getColor(R.color.colorPrimary),
                act.fab_undo.backgroundTintList?.defaultColor
            )
        }
    }
}
