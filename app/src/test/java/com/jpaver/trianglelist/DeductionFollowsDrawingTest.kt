package com.jpaver.trianglelist

import android.content.Context
import android.os.Looper
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.viewmodel.InputParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 控除は、開き直しても、回して戻しても、置いた図形の中に居続ける。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class DeductionFollowsDrawingTest {
    private val files get() = ApplicationProvider.getApplicationContext<Context>().filesDir
    private fun field(act: MainActivity) =
        MainActivity::class.java.getDeclaredField("viewscale").apply { isAccessible = true }.getFloat(act)

    private fun launch(test: (MainActivity) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { s ->
        shadowOf(Looper.getMainLooper()).idle()
        s.onActivity(test)
    }

    private fun place(act: MainActivity, connection: Int = 1) {
        act.fabReplace(InputParameter("", "", 2, 5f, 6f, 6f, 1, connection))
        val k = field(act)
        val c = act.trianglelist.getBy(1).centroid()
        act.findViewById<MyView>(R.id.my_view).pressedInModel = PointXY(c.x * k, -c.y * k)
        MainActivity::class.java.getDeclaredMethod("addDeductionBy", InputParameter::class.java).apply { isAccessible = true }
            .invoke(act, InputParameter("MH", "", 1, 0.6f, 0f, 0f, 0, 1, PointXY(0f, 0f), PointXY(0f, 0f)))
        assertInside(act, "置いた直後")
    }

    private fun assertInside(act: MainActivity, at: String) {
        val k = field(act)
        for ((where, list) in listOf("図面" to act.myDeductionList, "画面" to act.findViewById<MyView>(R.id.my_view).myDeductionList)) {
            val d = list.get(1).point
            assertTrue("$at: $where の控除が 1 番の外", act.trianglelist.getBy(1).containsPoint(PointXY(d.x / k, -d.y / k)))
        }
    }

    private fun corners(act: MainActivity) = (1..act.trianglelist.size()).flatMap { n ->
        act.trianglelist.getBy(n).let { listOf(it.point[0], it.pointAB, it.pointBC) }.flatMap { listOf(it.x.toDouble(), it.y.toDouble()) }
    }

    @Test fun reopeningKeepsTheDrawing() {
        for (connection in listOf(1, 2, 9, 10)) for (degrees in listOf(0f, -20f, 100f, 180f)) {
            File(files, "privateTrilist.csv").delete()
            File(files, "autosave_history").deleteRecursively()
            var before = emptyList<Double>()
            launch { act ->
                place(act, connection)
                if (degrees != 0f) act.fabRotate(degrees, false)
                assertInside(act, "$degrees 度")
                before = corners(act)
                act.flushAutosave()
            }
            launch { act ->
                assertInside(act, "$degrees 度で開き直し")
                corners(act).zip(before).forEach { (a, b) -> assertEquals("つなぎ $connection、$degrees 度", b, a, 0.01) }
            }
        }
    }

    @Test fun undoAfterRotatingBringsTheDeductionBack() {
        File(files, "privateTrilist.csv").delete()
        launch { act ->
            place(act)
            act.fabReplace(InputParameter("", "", 3, 6f, 5f, 5f, 2, 1)) // 戻す先ができる
            repeat(3) { act.fabRotate(-20f, true) }
            assertInside(act, "回した後")
            act.findViewById<View>(R.id.fab_undo).performClick()
            assertInside(act, "戻した後")
        }
    }
}
