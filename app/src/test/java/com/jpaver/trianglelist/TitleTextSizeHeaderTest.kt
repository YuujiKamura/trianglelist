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
            val expectedMm = TextSizePolicy.modelSizeToPaperMm(mv.drawingTextScale(), expectedScale.toFloat())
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
    fun plusAndMinusButtonsUpdateTitleImmediately() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            val before = act.title.toString()
            act.fab_texplus.performClick()
            val afterPlus = act.title.toString()
            assertTrue("Title should change after A+: $before -> $afterPlus", before != afterPlus)

            act.fab_texminus.performClick()
            val afterMinus = act.title.toString()
            assertEquals(before, afterMinus)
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
}
