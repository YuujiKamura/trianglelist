package com.jpaver.trianglelist

import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.datamanager.DrawPrim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class PaperModeDeductionTapSelectionRobolectricTest {

    @Test
    fun tappingCanvasInDeductionModeDuringPaperPlacementKeepsTriangleSelectionAligned() {
        start("1, 6.0, 5.0, 5.0, -1, -1\n2, 4.0, 5.0, 5.0, 1, 2\n3, 4.0, 5.0, 5.0, 2, 2\n")
        launched { act ->
            val view = act.findViewById<MyView>(R.id.my_view)
            view.showPaperPlacement(
                listOf(DrawPrim.Circle(PointXY(4f, 7f), 0.1f, 5, triangle = 3))
            )
            assertTrue("前提: 紙面配置表示中であること", view.isPaperPlacementVisible)
            assertEquals("前提: 選択三角形が #3 であること", 3, view.trianglelist.selectedNumber)

            act.press(R.id.fab_deduction)
            assertTrue("控除モードへ切り替わること", act.deductionMode)

            val hiddenTri1Center = view.trianglelist.get(1).pointcenter
            view.pressedInModel = PointXY(hiddenTri1Center.x, -hiddenTri1Center.y)
            act.setTargetEditText(view.zoomSize * 0.5f)

            assertEquals(
                "紙面配置表示中の控除モードタップでキャンバス選択番号がズレないこと",
                3,
                view.trianglelist.selectedNumber
            )
            assertEquals(
                "紙面配置表示中の控除モードタップでモデル選択番号がズレないこと",
                3,
                act.trianglelist.selectedNumber
            )

            act.press(R.id.fab_deduction)
            assertFalse("三角形モードへ復帰すること", act.deductionMode)

            val tableNumber = act.findViewById<EditText>(R.id.editNumber2).text.toString().toInt()
            assertEquals("三角形モード復帰後のテーブル選択が #3 であること", 3, tableNumber)
            assertEquals(
                "三角形モード復帰後もキャンバス選択番号とテーブル番号が一致すること",
                tableNumber,
                view.trianglelist.selectedNumber
            )
        }
    }
}
