package com.jpaver.trianglelist

import android.os.Looper
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.DrawPrim
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.PaperLayout
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.viewmodel.InputParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 画面から置いた控除が、三角形・台形・図形の外のどこでも、画面の題名・図面で同じだけ引かれる。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class DeductionOnFiguresRobolectricTest {
    private val figures = listOf(
        "1, 8.0, 9.0, 10.0, -1, -1\n",
        "Rectangle, 1, 10.0, 6.0, 5.0, -1, 0\n",
        "1, 8.0, 9.0, 10.0, -1, -1\nRectangle, 2, 6, 10, 7, 1, 2, 0, 0, 0\n3, 7.0, 6.0, 6.0, 2, 2\n",
    )

    private fun launched(body: String, check: (MainActivity) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        File(app.filesDir, "privateTrilist.csv").writeBytes(
            ("koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n$body").toByteArray(charset("windows-31j")))
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean("experimental_features", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            shadowOf(Looper.getMainLooper()).idle()
            s.onActivity(check)
        }
    }

    private fun shapes(act: MainActivity): List<CycleShape> = act.trianglelist.trilist + act.mixedShapes().all
    private fun scaleOf(act: MainActivity) = MainActivity::class.java.getDeclaredField("viewscale").apply { isAccessible = true }.getFloat(act)

    private fun add(act: MainActivity, at: PointXY, box: Boolean = true) {
        val scale = scaleOf(act)
        act.findViewById<MyView>(R.id.my_view).pressedInModel = PointXY(at.x * scale, -at.y * scale)
        val n = act.myDeductionList.size() + 1
        val p = InputParameter("桝$n", "", n, 0.5f, if (box) 0.8f else 0f, 0f, 0, 1, PointXY(0f, 0f), PointXY(0f, 0f))
        assertEquals(true, MainActivity::class.java.getDeclaredMethod("addDeductionBy", InputParameter::class.java)
            .apply { isAccessible = true }.invoke(act, p))
        act.setTitles()
    }

    private fun totalInDrawing(act: MainActivity): Double {
        val mixed = act.mixedShapes()
        val layout = PaperLayout.compute("k", DxfFileWriter(act.trianglelist).apply {
            traps_ = mixed.rectangles
            trapTris_ = mixed.triangles
            dedlist_ = act.myDeductionList
            viewscale_ = scaleOf(act)
            setNames("工事", "路線", "業者", "1")
        })
        return layout.paperSheets.last().parts.flatMap { it.prims }.filterIsInstance<DrawPrim.Text>()
            .map { it.text }.let { it[it.indexOf("合計") + 1] }.toDouble()
    }

    @Test
    fun aDeductionReducesEveryTotalWhereverItIsPlaced() {
        for (body in figures) launched(body) { act ->
            var expected = shapes(act).sumOf { it.getArea().toDouble() }
            val spots = shapes(act).map { it to it.centroid() } + (null to PointXY(-9.0, -9.0))
            for (box in listOf(true, false)) for ((shape, p) in spots) {
                add(act, p, box)
                expected -= if (box) 0.4 else 0.2
                val ded = act.myDeductionList.get(act.myDeductionList.size())
                val name = "$body ${shape?.mynumber} $box"
                assertEquals(name, shape?.mynumber ?: 0, ded.overlap_to)
                val total = "%.2f".format(expected)
                // 題名は末尾の 0 を省く
                val shown = Regex("([0-9.]+) m\\^2").find(act.title)!!.groupValues[1].toDouble()
                assertEquals("$name 題名 ${act.title}", expected, shown, 0.006)
                assertEquals("$name 図面", total, "%.2f".format(totalInDrawing(act)))
            }
        }
    }

    /** 旗は乗っている図形の外に出て、長方形は図形の縁に沿う。 */
    @Test
    fun theFlagAndTheBoxFollowTheFigure() {
        for (body in figures) launched(body) { act ->
            val scale = scaleOf(act)
            for (shape in shapes(act)) {
                add(act, shape.centroid())
                val ded = act.myDeductionList.get(act.myDeductionList.size())
                val flag = PointXY(ded.pointFlag.x / scale, -ded.pointFlag.y / scale)
                assertTrue("$body ${shape.mynumber} 旗 $flag", !shape.containsPoint(flag) && flag.lengthTo(shape.centroid()) < 15)
                val off = shape.edges().minOf { e -> (((e.getAngle() + ded.shapeAngle) % 180 + 180) % 180).let { minOf(it, 180 - it) } }
                assertEquals("$body ${shape.mynumber} 向き ${ded.shapeAngle}", 0.0, off, 0.01)
            }
        }
    }

    /** 回しておいた長方形の向きは、次の控除を足しても変わらない。 */
    @Test
    fun addingADeductionLeavesTheOthersAsTheyWere() = launched(figures[2]) { act ->
        val c = act.trianglelist.getBy(1).centroid()
        add(act, c)
        val first = act.myDeductionList.get(1)
        first.rotateShape(first.point, 30.0)
        val angle = first.shapeAngle
        add(act, act.mixedShapes().rectangles.single().centroid())
        assertEquals(angle, act.myDeductionList.get(1).shapeAngle, 1e-6)
    }
}
