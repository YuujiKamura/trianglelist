package com.jpaver.trianglelist

import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.Paid798Screen.touch
import com.jpaver.trianglelist.Paid798Screen.type
import com.example.trilib.PointXY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class DeductionAddWithoutCanvasTapRobolectricTest {

    @Test
    fun addingDeductionWithoutCanvasTapDoesNotShowFakeSuccessOrClearInputs() {
        start("1, 6.0, 5.0, 4.0, -1, -1\n")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.see { act ->
                act.press(R.id.fab_deduction)
                assertTrue("前提: 控除モードになっていること", act.deductionMode)
                val myView = act.findViewById<MyView>(R.id.my_view)
                assertEquals("前提: キャンバス未タップ状態であること", PointXY(0f, 0f), myView.pressedInModel)
                assertEquals("前提: 控除は0件であること", 0, act.myDeductionList.size())

                act.type(R.id.editName1, "QA2")
                act.type(R.id.editLengthA1, "2.0")
                act.type(R.id.editLengthB1, "1.5")

                ShadowToast.reset()
                act.press(R.id.fab_replace)

                assertEquals("未タップ時は控除が追加されないこと", 0, act.myDeductionList.size())
                val toast = ShadowToast.getTextOfLatestToast()
                assertNotEquals("未タップ時に偽成功トーストが出ないこと", "Add Deduction", toast)
                assertEquals(
                    "位置タップを促す案内トーストが出ること",
                    act.getString(R.string.deduction_tap_position_first),
                    toast
                )
                assertEquals("控除名(editName1)の入力値が消えないこと", "QA2", act.findViewById<EditText>(R.id.editName1).text.toString())
                assertEquals("辺A(editLengthA1)の入力値が消えないこと", "2.0", act.findViewById<EditText>(R.id.editLengthA1).text.toString())
                assertEquals("辺B(editLengthB1)の入力値が消えないこと", "1.5", act.findViewById<EditText>(R.id.editLengthB1).text.toString())

                // そのままキャンバスをタップしてから再度追加すれば、残った入力値で正常に追加できること
                act.touch(act.trianglelist.getBy(1).centroid())
                ShadowToast.reset()
                act.press(R.id.fab_replace)

                assertEquals("キャンバスタップ後は残った入力値で控除が1件追加されること", 1, act.myDeductionList.size())
                assertEquals("追加成功時は Add Deduction トーストが出ること", "Add Deduction", ShadowToast.getTextOfLatestToast())
            }
        }
    }
}
