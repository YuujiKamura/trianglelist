package com.jpaver.trianglelist

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.datamanager.PaperLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** 図面出力の「面積計算表のページを付ける」。初めは付き、外すとどの形式からも消えて、次に開いた時も外れたまま。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-night-450dpi")
class AreaTableOptionTest {
    @Test
    fun theChoiceReachesEveryFormatAndIsRemembered() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { act ->
                val form = act.currentPaperOutputForm()
                assertTrue("初めは付く", form.areaTable)
                val pages = listOf(true, false).associateWith { on ->
                    val snap = act.drawingSnapshot(form.copy(areaTable = on, textSizeMm = 2.5f).params(singleBandPerSheet = false)!!)
                    val layout = PaperLayout.compute(snap.paperKey, snap.writer(DrawingFormat.DXF))
                    val sfc = ByteArrayOutputStream().also { writeSfc(layout, "a.sfc", it) }.toString("windows-31j")
                    for (text in listOf(layout.dxf, sfc, layout.sheets.values.joinToString(""))) {
                        assertEquals("表 $on", on, "面積計算表" in text)
                    }
                    snap.paperKey to layout.sheets.size
                }
                assertNotEquals("表の有無で紙面の鍵が同じ", pages.getValue(true).first, pages.getValue(false).first)
                assertEquals(pages.getValue(false).second + 1, pages.getValue(true).second)

                act.applyPaperOutputForm(form.copy(areaTable = false))
                assertFalse("次に開いた時に戻っている", act.currentPaperOutputForm().areaTable)
                act.applyPaperOutputForm(form.copy(areaTable = true))
                assertTrue(act.currentPaperOutputForm().areaTable)
            }
        }
    }
}
