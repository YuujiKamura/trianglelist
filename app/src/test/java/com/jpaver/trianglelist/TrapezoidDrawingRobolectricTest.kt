package com.jpaver.trianglelist

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.datamanager.CsvCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 台形だけ、または台形と三角形の図面が、画面・再起動・端末の回転・取り消しで失われないこと。 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class TrapezoidDrawingRobolectricTest {
    private val header = "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n"
    // 10x(7.9+3.5)/2=57, 5x(3.5+3.5)/2=17.5
    private val trapezoids = "Rectangle, 1, 10.0, 7.9, 3.5, -1, -1\nRectangle, 2, 5.0, 3.5, 3.5, 1, 2\n"
    private val rows = 2
    private val area = 74.5f

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun file() = File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "privateTrilist.csv")
    private fun put(body: String) = file().writeBytes((header + body).toByteArray(charset("windows-31j")))
    private fun rectRows(text: String) = text.lines().filter { it.startsWith("Rectangle") }

    private fun experimental(on: Boolean) = androidx.preference.PreferenceManager
        .getDefaultSharedPreferences(ApplicationProvider.getApplicationContext()).edit().putBoolean("experimental_features", on).commit()

    private fun launched(body: String, on: Boolean = true, check: (ActivityScenario<MainActivity>, () -> MainActivity) -> Unit) {
        put(body)
        experimental(on)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idle()
            check(scenario) { lateinit var a: MainActivity; scenario.onActivity { a = it }; a }
        }
    }

    private fun image(act: MainActivity, name: String): Bitmap {
        val v = act.findViewById<MyView>(R.id.my_view)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File("build/reports/$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return bmp
    }

    private fun drawnPixels(bmp: Bitmap): Int {
        val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
        val back = px.toList().groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
        return px.count { it != back }
    }

    @Test
    fun trapezoidOnlyDrawingIsShownAndSurvivesRestartAndRecreate() = launched(trapezoids) { scenario, act ->
        assertEquals(0, act().trianglelist.size())
        assertEquals(rows, act().mixedShapes().size)
        assertEquals(area, act().mixedShapes().area(), 0.01f)
        assertTrue("題名の面積に台形が入る: ${act().title}", act().title.contains("74.5"))
        assertTrue(drawnPixels(image(act(), "trapezoid-only")) > 2000)

        scenario.recreate()
        idle()
        assertEquals("端末を回しても残る", rows, act().mixedShapes().size)
        assertEquals(rows, act().findViewById<MyView>(R.id.my_view).mixedShapes.size)
        assertEquals("保存し直しても行が残る", rows, rectRows(file().readText(charset("windows-31j"))).size)
    }

    @Test
    fun mixedDrawingShowsBothKinds() = launched("1, 6.0, 5.0, 4.0, -1, -1\nRectangle, 2, 8.0, 5.0, 3.0, 1, 1\n") { _, act ->
        assertEquals(1, act().trianglelist.size())
        assertEquals(1, act().mixedShapes().size)
        image(act(), "trapezoid-mixed")
    }

    @Test
    fun rotationTurnsTrapezoidsAndIsSaved() = launched(trapezoids) { _, act ->
        fun direction() = act().mixedShapes().rectangles[0].vertices().let { (a, b) -> Math.toDegrees(Math.atan2(b.y - a.y, b.x - a.x)) }
        val before = direction()
        act().fabRotate(30f, false)
        idle()
        val turned = ((direction() - before) % 360 + 360) % 360
        assertEquals(30.0, turned, 0.1)
        val saved = CsvCodec.parse(file().readText(charset("windows-31j")).ifEmpty { "" })
        assertEquals(rows, saved.figureRows.size)
    }

    @Test
    fun replacingTrapezoidDrawingCanBeUndone() = launched(trapezoids) { _, act ->
        val other = header + "Rectangle, 1, 4.0, 2.0, 2.0, -1, -1\n"
        assertTrue(act().replaceDrawingFromSketch(other))
        idle()
        assertEquals(8f, act().mixedShapes().area(), 0.01f)
        assertEquals("前の台形が混ざらない", 1, act().mixedShapes().size)
        act().fab_undo.performClick()
        idle()
        assertEquals(rows, act().mixedShapes().size)
        assertEquals(area, act().findViewById<MyView>(R.id.my_view).mixedShapes.area(), 0.01f)
    }

    @Test
    fun triangleHoldingATrapezoidIsNotDeleted() = launched(
        "1, 6.0, 5.0, 4.0, -1, -1\n2, 5.0, 4.0, 3.0, 1, 1\nRectangle, 3, 8.0, 5.0, 3.0, 1, 2\n",
    ) { _, act ->
        act().trianglelist.lastTapNumber = 1
        act().performDelete()
        assertEquals(2, act().trianglelist.size())
        act().trianglelist.lastTapNumber = 2
        act().performDelete()
        assertEquals("つながりの無い三角形は消せる", 1, act().trianglelist.size())
        assertTrue(act().mixedShapes().isAttachedTo(act().trianglelist.getBy(1)))
    }

    @Test
    fun newDrawingCannotBeUndoneIntoTheOldOne() = launched(trapezoids) { _, act ->
        assertTrue(act().replaceDrawingFromSketch(header + "Rectangle, 1, 4.0, 2.0, 2.0, -1, -1\n"))
        act().replaceDrawing(MainActivity.REPLACE_WITH_NEW)
        act().fab_undo.performClick()
        idle()
        assertEquals(1, act().trianglelist.size())
        assertTrue(act().mixedShapes().isEmpty)
    }

    private fun line(act: MainActivity, vararg ids: Int) =
        ids.map { act.findViewById<android.widget.TextView>(it).text.toString().trim() }
    private fun current(act: MainActivity) =
        line(act, R.id.editNumber2, R.id.editLengthA2, R.id.editLengthB2, R.id.editLengthC2, R.id.editParentNumber2)
    private fun heads(act: MainActivity) = line(act, R.id.TV_NUM, R.id.TV_A, R.id.TV_B, R.id.TV_C)

    @Test
    fun tableShowsTheSelectedTrapezoid() = launched(trapezoids) { _, act ->
        assertEquals(listOf("2", "3.5", "5.0", "3.5", "1"), current(act()))
        assertEquals(listOf("□", "幅 ↻", "延長 ⇄", "幅"), heads(act()))
        act().fab_up.performClick()
        assertEquals(listOf("1", "7.9", "10.0", "3.5", ""), current(act()))
        act().fab_up.performClick()
        assertEquals("先頭で止まる", "1", current(act())[0])
        act().fab_down.performClick()
        act().fab_down.performClick()
        assertEquals("最後で止まる", "2", current(act())[0])
        // 触っただけでは中身が変わらない
        act().fab_replace.performClick()
        assertEquals(area, act().mixedShapes().area(), 0.01f)
    }

    @Test
    fun selectionRunsThroughTrianglesAndTrapezoids() = launched(
        "1, 6.0, 5.0, 4.0, -1, -1\n2, 5.0, 4.0, 3.0, 1, 1\nRectangle, 3, 8.0, 4.0, 3.0, 1, 2\n",
    ) { _, act ->
        while (current(act())[0] != "2") act().fab_down.performClick()
        assertEquals("辺A", heads(act())[1])
        act().fab_down.performClick()
        assertEquals(listOf("3", "4.0", "8.0", "3.0", "1"), current(act()))
        assertEquals("延長 ⇄", heads(act())[2])
        image(act(), "trapezoid-selected")
        // 表に出ていない三角形に効かせない
        val before = act().trianglelist.getBy(2).mycolor
        act().fab_fillcolor.performClick()
        assertEquals(2, act().trianglelist.size())
        assertEquals(before, act().trianglelist.getBy(2).mycolor)
        act().fab_up.performClick()
        assertEquals("2", current(act())[0])
        assertEquals("辺A", heads(act())[1])
        act().fab_fillcolor.performClick()
        assertTrue(before != act().trianglelist.getBy(2).mycolor)
    }

    @Test
    fun tappingATrapezoidSelectsIt() = launched(trapezoids) { _, act ->
        val view = act().findViewById<MyView>(R.id.my_view)
        val c = act().mixedShapes().rectangles[0].centroid()
        view.pressedInModel = com.example.trilib.PointXY(c.x * view.myScale, -c.y * view.myScale)
        act().setTargetEditText(view.zoomSize)
        assertEquals("1", current(act())[0])
        assertEquals(1, view.mixedSelected)
    }

    private fun type(act: MainActivity, vararg values: Pair<Int, String>) =
        values.forEach { (id, v) -> act.findViewById<android.widget.EditText>(id).setText(v) }
    private fun entry(act: MainActivity) =
        line(act, R.id.editNumber1, R.id.editLengthA1, R.id.editLengthB1, R.id.editLengthC1, R.id.editParentNumber1) +
            act.findViewById<android.widget.Spinner>(R.id.editParentConnect1).selectedItem.toString()

    @Test
    fun roadGoesOnByTypingLengthAndWidth() = launched(trapezoids) { scenario, act ->
        assertEquals(listOf("3", "3.5", "", "", "2", "C"), entry(act()))
        for ((length, width) in listOf("10" to "3.0", "8" to "3.2")) {
            type(act(), R.id.editLengthB1 to length, R.id.editLengthC1 to width)
            act().fab_replace.performClick()
            val view = act().findViewById<MyView>(R.id.my_view)
            image(act(), "trapezoid-added") // 描いたあとも、足した図形が画面の真ん中
            val c = act().selectedMixed()!!.centroid()
            assertEquals(0.0, view.centerInModel.lengthTo(com.example.trilib.PointXY(c.x * view.myScale, c.y * view.myScale)).toDouble(), 0.5)
        }
        assertEquals(listOf("4", "3.0", "8.0", "3.2", "3"), current(act()))
        assertEquals(listOf("5", "3.2", "", "", "4", "C"), entry(act()))
        assertEquals(area + 32.5f + 24.8f, act().mixedShapes().area(), 0.02f)
        // 取り消しは 1 つ前へ
        act().fab_undo.performClick()
        assertEquals(3, act().mixedShapes().size)
        idle()
        scenario.recreate(); idle()
        assertEquals(3, act().mixedShapes().size)
        assertEquals(3, rectRows(file().readText(charset("windows-31j"))).size)
    }

    @Test
    fun trapezoidIsEditedAndDeleted() = launched(trapezoids) { _, act ->
        act().fab_up.performClick()
        type(act(), R.id.editLengthC2 to "4.5")
        act().fab_replace.performClick()
        assertEquals("先の区間の幅も変わる", listOf(4.5, 4.5), act().mixedShapes().rectangles.let { listOf(it[0].widthB, it[1].widthA) })
        act().fab_minus.performClick(); act().fab_minus.performClick()
        assertEquals("先がある区間は消せない", 2, act().mixedShapes().size)
        act().fab_down.performClick()
        act().fab_minus.performClick(); act().fab_minus.performClick()
        assertEquals(1, act().mixedShapes().size)
        act().fab_undo.performClick()
        assertEquals(2, act().mixedShapes().size)
    }

    @Test
    fun headerSwitchesWhatIsAddedNext() = launched("1, 6.0, 5.0, 4.0, -1, -1\n") { _, act ->
        assertEquals(listOf("", "辺A", "辺B ⇄", "辺C"), heads(act()).map { it.trim() })
        val switch = act().findViewById<android.view.View>(R.id.TV_B)
        // 三角形の先に台形
        act().fab_setC.performClick()
        switch.performClick()
        assertEquals("延長 ⇄", heads(act())[2])
        type(act(), R.id.editLengthB1 to "8", R.id.editLengthC1 to "3")
        act().fab_replace.performClick()
        assertEquals(1, act().trianglelist.size())
        assertEquals(listOf("2", "4.0", "8.0", "3.0", "1"), current(act()))
        // 台形の先に三角形。D 辺にも付けられる
        switch.performClick()
        assertEquals("辺B ⇄", heads(act())[2])
        type(act(), R.id.editLengthB1 to "3", R.id.editLengthC1 to "3")
        act().fab_replace.performClick()
        assertEquals(1, act().mixedShapes().triangles.size)
        assertEquals(listOf("3", "3.0", "3.0", "3.0", "2"), current(act()))
        assertEquals("辺B ⇄", heads(act())[2])
        // 三角形を直すと、付いている台形の幅も付いてくる
        act().fab_up.performClick(); act().fab_up.performClick()
        type(act(), R.id.editLengthC2 to "4.5")
        act().fab_replace.performClick()
        assertEquals(4.5, act().mixedShapes().rectangles.single().widthA, 1e-3)
        act().fab_undo.performClick()
        assertEquals(4.0, act().mixedShapes().rectangles.single().widthA, 1e-3)
        assertEquals(4f, act().trianglelist.getBy(1).lengthC_, 1e-3f)
        image(act(), "trapezoid-typed")
    }

    /** 画面の文字は、台形も入れた図面の縮尺で紙面の mm に合う (三角形だけで縮尺を決めると、紙より小さく描かれる)。 */
    @Test
    fun textSizeOnScreenMatchesThePaper() = launched(trapezoids) { _, act ->
        repeat(5) { type(act(), R.id.editLengthB1 to "10", R.id.editLengthC1 to "3.0"); act().fab_replace.performClick() }
        act().fab_texplus.performClick()
        val mm = act().currentDoc.textSizeMm!!
        val scale = drawingScaleDenominator(act().trianglelist, act().mixedShapes())
        assertTrue("$scale", scale > drawingScaleDenominator(act().trianglelist, com.jpaver.trianglelist.datamanager.MixedShapes.EMPTY))
        assertEquals(mm * scale / 1000f, act().findViewById<MyView>(R.id.my_view).drawingTextScale(), 0.01f)
    }

    /** 試作機能がオフ: 台形の図面は開いて計算できるが、足す・直す・消すはできず、三角形の編集は今までどおり。 */
    @Test
    fun withoutExperimentalFeaturesTrapezoidsAreReadOnly() = launched(trapezoids, on = false) { scenario, act ->
        assertEquals(listOf("□", "幅", "延長", "幅"), heads(act()))
        assertEquals(area, act().mixedShapes().area(), 0.01f)
        val saved = act().mixedShapes().all.map { it.vertices().toString() }
        fun unchanged() = assertEquals(saved, act().mixedShapes().all.map { it.vertices().toString() })
        type(act(), R.id.editLengthB1 to "10", R.id.editLengthC1 to "3"); act().fab_replace.performClick(); unchanged()
        type(act(), R.id.editLengthB1 to "", R.id.editLengthC1 to "", R.id.editLengthC2 to "9"); act().fab_replace.performClick(); unchanged()
        act().fab_minus.performClick(); act().fab_minus.performClick(); unchanged()
        for (id in listOf(R.id.TV_A, R.id.TV_B)) act().findViewById<android.view.View>(id).performClick()
        unchanged()
        assertEquals(listOf("□", "幅", "延長", "幅"), heads(act()))
        assertEquals(android.view.View.GONE, act().findViewById<android.view.View>(R.id.fab_camera).visibility)
        idle(); scenario.recreate(); idle(); unchanged()
    }

    @Test
    fun triangleEditingIsUnchangedWithoutExperimentalFeatures() = launched("1, 6.0, 5.0, 4.0, -1, -1\n", on = false) { _, act ->
        assertEquals(listOf("", "辺A", "辺B", "辺C"), heads(act()).map { it.trim() })
        act().findViewById<android.view.View>(R.id.TV_B).performClick()
        act().fab_setB.performClick()
        type(act(), R.id.editLengthB1 to "4", R.id.editLengthC1 to "3")
        act().fab_replace.performClick()
        assertEquals(2, act().trianglelist.size())
        assertTrue(act().mixedShapes().isEmpty)
    }

    @Test
    fun experimentalFeaturesAreOnByDefault() {
        put(trapezoids)
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext())
            .edit().remove("experimental_features").commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idle()
            scenario.onActivity {
                assertEquals(true, it.experimental)
                assertEquals(android.view.View.VISIBLE, it.findViewById<android.view.View>(R.id.fab_camera).visibility)
            }
        }
    }

    @Test
    fun turningExperimentalFeaturesOnAsksFirst() = launched(trapezoids, on = false) { _, act ->
        fun toggle() = act().onOptionsItemSelected(org.robolectric.fakes.RoboMenuItem(R.id.action_experimental))
        fun press(which: Int) { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog).getButton(which).performClick(); idle() }
        toggle(); press(android.app.AlertDialog.BUTTON_NEGATIVE)
        assertEquals(false, act().experimental)
        toggle(); press(android.app.AlertDialog.BUTTON_POSITIVE)
        assertEquals(true, act().experimental)
        assertEquals("延長 ⇄", heads(act())[2])
        assertEquals(android.view.View.VISIBLE, act().findViewById<android.view.View>(R.id.fab_camera).visibility)
        type(act(), R.id.editLengthB1 to "10", R.id.editLengthC1 to "3"); act().fab_replace.performClick()
        assertEquals(3, act().mixedShapes().size)
        toggle()
        assertEquals(false, act().experimental)
        assertEquals("足した台形は残る", 3, act().mixedShapes().size)
        assertEquals("延長", heads(act())[2])
    }

    @Test
    fun crossingRoadIsGuessedAndCanBeSwappedBack() = launched("1, 6.0, 5.0, 4.0, -1, -1\n") { scenario, act ->
        fun outline() = act().mixedShapes().numbered(2)!!.vertices().map { "%.2f,%.2f".format(it.x + 0.001, it.y + 0.001) }.toSet()
        act().fab_setB.performClick()
        act().findViewById<android.view.View>(R.id.TV_B).performClick()
        type(act(), R.id.editLengthB1 to "3", R.id.editLengthC1 to "5")
        act().fab_replace.performClick()
        assertEquals("延長 5、幅 3 とみる", listOf("2", "3.0", "5.0", "3.0", "1"), current(act()))
        val before = outline()
        image(act(), "trapezoid-turned")
        act().findViewById<android.view.View>(R.id.TV_A).performClick()
        assertEquals(listOf("2", "5.0", "3.0", "5.0", "1"), current(act()))
        assertEquals("場所は変わらない", before, outline())
        act().findViewById<android.view.View>(R.id.TV_A).performClick()
        // その先は幅 3 で続く
        assertEquals(listOf("3", "3.0", "", "", "2", "C"), entry(act()))
        type(act(), R.id.editLengthB1 to "10", R.id.editLengthC1 to "3")
        act().fab_replace.performClick()
        assertEquals(45f, act().mixedShapes().area(), 0.02f)
        idle()
        scenario.recreate(); idle()
        assertEquals(45f, act().mixedShapes().area(), 0.02f)
        assertEquals(before, outline())
    }

    @Test
    fun aNewDrawingCanStartWithATrapezoid() = launched("1, 5.0, 5.0, 5.0, -1, -1\n") { _, act ->
        act().findViewById<android.view.View>(R.id.TV_B).performClick()
        type(act(), R.id.editLengthA1 to "7.9", R.id.editLengthB1 to "2.4", R.id.editLengthC1 to "3.5")
        act().fab_replace.performClick()
        assertEquals(0, act().trianglelist.size())
        assertEquals(13.68f, act().mixedShapes().area(), 0.01f)
        act().fab_undo.performClick()
        assertEquals(1, act().trianglelist.size())
        assertTrue(act().mixedShapes().isEmpty)
    }

    @Test
    fun wrongEntriesChangeNothing() = launched(trapezoids) { _, act ->
        for ((b, c) in listOf("0" to "3", "3" to "", "3" to "0")) {
            type(act(), R.id.editLengthB1 to b, R.id.editLengthC1 to c)
            act().fab_replace.performClick()
            assertEquals(2, act().mixedShapes().size)
        }
        act().findViewById<android.view.View>(R.id.TV_B).performClick()
        type(act(), R.id.editLengthB1 to "1", R.id.editLengthC1 to "1")
        act().fab_replace.performClick()
        assertEquals("三角形にならない 3 辺", 2, act().mixedShapes().size)
    }

    @Test
    fun trianglesReplaceTrapezoidsWithoutLeavingThem() = launched(trapezoids) { _, act ->
        assertTrue(act().replaceDrawingFromSketch(header + "1, 3.0, 4.0, 5.0, -1, -1\n"))
        idle()
        assertEquals(1, act().trianglelist.size())
        assertTrue(act().mixedShapes().isEmpty)
    }

    /** 一覧の三角形に台形を二重断面でつなぐと、画面の写しでも三角形の寸法は内側 (3) に寄る。ただの接続なら外のまま。 */
    @Test
    fun theTriangleUnderAStepKeepsItsLengthInside() {
        for (side in 1..2) for ((type, width) in listOf(1 to "4", 0 to if (side == 1) "6" else "6.5"))
            androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    org.junit.Assert.assertTrue(activity.replaceDrawingFromSketch("1,7,6,6.5,-1,-1\nRectangle,2,5,$width,4,1,$side,0,0,$type\n"))
                    val shown = activity.findViewById<MyView>(R.id.my_view).trianglelist.getBy(1).dim.vertical
                    org.junit.Assert.assertEquals("辺$side type=$type", if (type == 1) 3 else 1, if (side == 1) shown.b else shown.c)
                }
            }
    }
}
