package com.jpaver.trianglelist

import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.viewmodel.InputParameter
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 画面から足した控除と、計算書の閲覧に渡る写しで形 (type / typestring / typenum) が保たれる。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class DeductionScreenShapeTest {
    private val triangle = "1, 8.0, 9.0, 10.0, -1, -1\n"
    private val shapes = listOf("Box", "Circle")
    private fun second(type: String) = if (type == "Box") 0.8f else 0f

    @Test
    fun aDeductionEnteredOnTheScreenKeepsItsShapeAndCopy() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        File(context.filesDir, "privateTrilist.csv").writeBytes(
            ("koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n$triangle").toByteArray(charset("windows-31j"))
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { act ->
                val v = act.trianglelist.getBy(1).vertices()
                val scale = MainActivity::class.java.getDeclaredField("viewscale").apply { isAccessible = true }.getFloat(act)
                fun add(type: String) {
                    act.findViewById<MyView>(R.id.my_view).pressedInModel = PointXY(v.map { it.x }.average() * scale, -v.map { it.y }.average() * scale)
                    val p = InputParameter("桝", "", 1, 0.5f, second(type), 0f, 0, 0, PointXY(0f, 0f), PointXY(0f, 0f))
                    assertEquals(
                        true,
                        MainActivity::class.java.getDeclaredMethod("addDeductionBy", InputParameter::class.java)
                            .apply { isAccessible = true }.invoke(act, p)
                    )
                }
                fun check(at: String, type: String, d: com.jpaver.trianglelist.editmodel.Deduction) {
                    val wanted = if (type == "Box") listOf("Box", "長方形", 0) else listOf("Circle", "円", 1)
                    val wantedArea = if (type == "Box") 0.4f else 0.2f
                    assertEquals(at, 1, d.overlap_to)
                    assertEquals(at, wanted, listOf(d.type, d.typestring, d.typenum))
                    assertEquals(at, wantedArea, d.getArea(), 0.001f)
                }
                for (type in shapes) {
                    act.myDeductionList.clear()
                    add(type)
                    check("足す $type", type, act.myDeductionList.get(1))
                    check("足す $type 写し", type, act.myDeductionList.clone().get(1))
                }
            }
        }
    }
}
