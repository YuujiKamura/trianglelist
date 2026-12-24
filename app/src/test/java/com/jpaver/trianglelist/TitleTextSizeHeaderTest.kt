package com.jpaver.trianglelist

import android.os.Looper
import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.datamanager.PaperGateParams
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.scale.TextSizePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-night-450dpi")
class TitleTextSizeHeaderTest {

    @Test
    fun unspecifiedShowsPaperMmAndAssumedScaleMatchingDrawingSnapshot() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            val mv = act.findViewById<MyView>(R.id.my_view)
            val expectedScale = (act.trianglelist.getPrintScale(1f) * 100f).toInt()
            // 画面から求めた 9.6 mm は、CAD 製図基準の次の段 10 mm になる
            assertEquals(9.6f, TextSizePolicy.modelSizeToPaperMm(mv.drawingTextScale(), expectedScale.toFloat()), 0.01f)
            val expectedMm = 10f
            val title = act.title.toString()

            assertTrue("Should contain area: $title", title.startsWith("面積: 10.83 m^2"))
            assertTrue("Should contain text mm and assumed scale: $title", title.contains("  文字${"%.1f".format(expectedMm)}mm (1/$expectedScale)"))
            assertFalse("Should not contain 小/大 mark: $title", title.contains("小") || title.contains("大"))

            val snap = act.drawingSnapshot(PaperGateParams(1, false, null, false))
            assertEquals(expectedMm, snap.paperTextMm, 0.001f)
        }
    }

    @Test
    fun specifiedMmHidesAssumedScaleAndUpdatesWithPaperOutput() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            act.applyPaperOutputForm(act.currentPaperOutputForm().copy(textSizeMm = 3.5f))
            act.setTitles()
            val title = act.title.toString()

            assertTrue("Should contain 文字3.5mm: $title", title.contains("  文字3.5mm"))
            assertFalse("Should not show assumed scale when mm is specified: $title", title.contains("(1/"))
            val info = resolvePaperTextSize(3.5f, 10f, act.trianglelist)
            assertNull(info.assumedScaleDenominator)
            assertEquals(3.5f, info.mm, 0.001f)
        }
    }

    @Test
    fun plusAndMinusButtonsWalkTheCadStandardSizesAndMatchTheOutput() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()
            val mv = act.findViewById<MyView>(R.id.my_view)
            val ladder = listOf(1.8f, 2.5f, 3.5f, 5f, 7f, 10f, 14f, 20f)

            fun check(mm: Float) {
                assertTrue("$mm: ${act.title}", act.title.toString().endsWith("  文字${"%.1f".format(mm)}mm"))
                val form = act.currentPaperOutputForm()
                assertEquals(mm, form.textSizeMm!!, 0f)
                assertEquals(mm, act.drawingSnapshot(form.params(singleBandPerSheet = false)!!).paperTextMm, 0f)
                val den = act.trianglelist.getPrintScale(1f) * 100f
                assertEquals(mm, TextSizePolicy.modelSizeToPaperMm(mv.drawingTextScale(), den), 0.01f)
            }

            repeat(ladder.size + 2) { act.fab_texminus.performClick() }
            check(ladder.first())
            for (mm in ladder.drop(1)) { act.fab_texplus.performClick(); check(mm) }
            act.fab_texplus.performClick()
            check(ladder.last())
            for (mm in ladder.dropLast(1).reversed()) { act.fab_texminus.performClick(); check(mm) }
        }
    }

    /** A+ で選んだ大きさは、三角形を足して縮尺の段が変わっても基準の値のまま。ほかの図面の既定値にはしない。 */
    @Test
    fun chosenSizeSurvivesAScaleChangeAndStaysWithThisDrawing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            repeat(10) { act.fab_texminus.performClick() }
            act.fab_texplus.performClick()
            val before = act.trianglelist.getPrintScale(1f)
            UiOperationScore.play(act, UiOperationScore.parse("add 1 B 60.0 60.0")) {}
            looper.idle()
            assertTrue(act.trianglelist.getPrintScale(1f) > before)
            assertTrue(act.title.toString(), act.title.toString().endsWith("  文字2.5mm"))
            val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(act)
            assertFalse(prefs.contains("dxf_dimension_text_size_mm"))
        }
    }

    /** 自動のまま一度出力した後は、図面出力が覚えている mm をヘッダーにも出す。 */
    @Test
    fun afterOutputTheHeaderShowsTheDecidedSize() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            val params = PaperGateParams(1, false, 4.2f, false)
            act.paperGate.pass(params, act.drawingSnapshot(params).paperKey)
            act.setTitles()
            assertTrue(act.title.toString(), act.title.toString().endsWith("  文字4.2mm"))
        }
    }

    @Test
    fun addingLargeTriangleUpdatesAssumedScaleStepInTitle() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            val before = act.title.toString()
            UiOperationScore.play(act, UiOperationScore.parse("add 1 B 60.0 60.0")) {}
            looper.idle()
            val after = act.title.toString()

            assertTrue("Title should reflect larger assumed scale after adding big triangle: $before -> $after", before != after)
            val expectedScale = (act.trianglelist.getPrintScale(1f) * 100f).toInt()
            assertTrue("Title should show new scale 1/$expectedScale: $after", after.contains("(1/$expectedScale)"))
        }
    }

    @Test
    fun emptyDrawingShowsAreaOnly() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            act.trianglelist = TriangleList()
            act.setTitles()
            val title = act.title.toString()

            assertEquals("面積:  0.0 m^2", title)
        }
    }

    @Test
    fun narrowToolbarDropsScaleFirstThenTextKeepingAreaIntact() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            UiOperationScore.play(act, UiOperationScore.parse("first 200.0 200.0 200.0")) {}
            val toolbar = act.findViewById<Toolbar>(R.id.toolbar)
            val measureSpecH = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY)
            val d = act.resources.displayMetrics.density
            val titleView = (0 until toolbar.childCount)
                .map { toolbar.getChildAt(it) }
                .filterIsInstance<android.widget.TextView>()
                .first()
            val otherWidth = (0 until toolbar.childCount)
                .map { toolbar.getChildAt(it) }
                .filter { it !is android.widget.TextView && it.visibility != View.GONE }
                .sumOf { it.width }
                .toFloat()
            val reserved = if (otherWidth > 0f) otherWidth + 16f * d else 72f * d
            val wideW = (520 * d).toInt()
            toolbar.measure(View.MeasureSpec.makeMeasureSpec(wideW, View.MeasureSpec.EXACTLY), measureSpecH)
            toolbar.layout(0, 0, wideW, 100)
            act.setTitles()
            val fullTitle = act.title.toString()
            val areaStr = "面積: 17320.51 m^2"
            val suffix = fullTitle.removePrefix(areaStr)
            val scaleIdx = suffix.indexOf(" (1/")
            assertTrue("Full title should include scale before narrowing: $fullTitle", scaleIdx > 0)
            val textOnlySuffix = suffix.substring(0, scaleIdx)
            val basePaint = titleView.paint
            val suffixPaint = android.graphics.Paint(basePaint).apply { textSize = basePaint.textSize * 0.75f }
            val wArea = basePaint.measureText(areaStr)
            val wText = wArea + suffixPaint.measureText(textOnlySuffix)
            val wFull = wArea + suffixPaint.measureText(suffix)

            // Medium width between wText and wFull: fits area + 文字X.Xmm, drops (1/YYY)
            val mediumW = (reserved + (wText + wFull) / 2f).toInt() + toolbar.paddingStart + toolbar.paddingEnd
            toolbar.measure(View.MeasureSpec.makeMeasureSpec(mediumW, View.MeasureSpec.EXACTLY), measureSpecH)
            toolbar.layout(0, 0, mediumW, 100)
            act.setTitles()
            val mediumTitle = act.title.toString()
            assertTrue("Area must stay intact: $mediumTitle", mediumTitle.startsWith(areaStr))
            assertTrue("Text mm should remain when it fits: $mediumTitle", mediumTitle.contains("文字"))
            assertFalse("Scale should be dropped first: $mediumTitle", mediumTitle.contains("(1/"))

            // Narrow width between wArea and wText: fits only area
            val narrowW = (reserved + (wArea + wText) / 2f).toInt() + toolbar.paddingStart + toolbar.paddingEnd
            toolbar.measure(View.MeasureSpec.makeMeasureSpec(narrowW, View.MeasureSpec.EXACTLY), measureSpecH)
            toolbar.layout(0, 0, narrowW, 100)
            act.setTitles()
            val narrowTitle = act.title.toString()
            assertEquals(areaStr, narrowTitle)
        }
    }

    /** 自動 (指定なし) の寸法文字も CAD 製図基準の段から選ぶ。画面の大きさから求めた値を 1 つ上の段へ切り上げる。 */
    @Test
    fun automaticSizeIsRoundedUpToAStandardHeight() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            val list = act.trianglelist
            val den = list.getPrintScale(1f) * 100f
            fun auto(rawMm: Float) = resolvePaperTextSize(null, TextSizePolicy.paperMmToModelSize(rawMm, den), list).mm

            val ladder = listOf(1.8f, 2.5f, 3.5f, 5f, 7f, 10f, 14f, 20f)
            for (mm in ladder) assertEquals(mm, auto(mm), 0f)
            for ((low, high) in ladder.zipWithNext()) {
                assertEquals(high, auto(low + 0.05f), 0f)
                assertEquals(high, auto((low + high) / 2), 0f)
                assertEquals(high, auto(high - 0.05f), 0f)
            }
            assertEquals(1.8f, auto(0.56f), 0f)
            assertEquals(2.5f, auto(1.92f), 0f)
            assertEquals(20f, auto(35f), 0f)
        }
    }

    /** SFC の寸法文字も図面出力で決めた紙面の大きさで書く (以前は独自の表で決め、1/250 では 1.4 mm だった)。 */
    @Test
    fun sfcWritesDimensionsInTheChosenPaperSize() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            for (mm in listOf(null, 1.8f, 2.5f, 3.5f, 5f)) {
                val snapshot = act.drawingSnapshot(PaperGateParams(1, false, mm, false))
                val out = java.io.ByteArrayOutputStream()
                DrawingFormat.SFC.write(snapshot.writer(DrawingFormat.SFC), out)
                // 寸法は区間の部分図に実寸 mm で入り、部分図の縮尺で紙面の大きさになる
                val band = out.toString("windows-31j").substringBefore("sfig_org_feature")
                val scale = Regex("""sfig_locate_feature\('0',\\'1/[^']*','[^']*','[^']*','[^']*','([^']*)'""")
                    .find(out.toString("windows-31j"))!!.groupValues[1].toFloat()
                val dims = Regex("""text_string_feature\('[^']*','[^']*','[^']*',\\'\s*5\.0+\s*\\','[^']*','[^']*','([^']*)'""")
                    .findAll(band).map { it.groupValues[1].toFloat() * scale }.toList()
                assertTrue("寸法 5.00 が無い", dims.isNotEmpty())
                for (d in dims) assertEquals(mm ?: snapshot.paperTextMm, d, 0.01f)
            }
        }
    }
}
