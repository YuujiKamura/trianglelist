package com.jpaver.trianglelist

import android.os.Looper
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** CP932 に無い字を入れた名前が、保存して開き直しても ? にならない。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class UnusualCharactersSaveRobolectricTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val csv get() = File(context.filesDir, "privateTrilist.csv")
    private val typed = "No.1〜5 é𠮷 10m²"
    private val restored = "No.1～5 é𠮷 10m²"

    private fun launched(check: (MainActivity) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { s ->
        shadowOf(Looper.getMainLooper()).idle()
        s.onActivity(check)
    }

    private fun start() = csv.writeText(
        "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n1, 8.0, 9.0, 10.0, -1, -1\n", charset("windows-31j"))

    private fun saveAndReopen(save: (MainActivity) -> Unit) {
        start()
        launched {
            it.findViewById<EditText>(R.id.rosenname).setText(typed)
            it.trianglelist.getBy(1).name = typed
            save(it)
        }
        assertTrue(csv.readText(charset("windows-31j")), '?' !in csv.readText(charset("windows-31j")))
        launched {
            assertEquals(restored, it.findViewById<EditText>(R.id.rosenname).text.toString())
            assertEquals(restored, it.trianglelist.getBy(1).name)
        }
    }

    @Test fun namesSurviveTheAutosave() = saveAndReopen { assertTrue(it.flushAutosave()) }

    @Test fun namesSurviveTheSaveToAFile() = saveAndReopen { act ->
        val save = MainActivity::class.java.getDeclaredMethod("saveCSVtoPrivate", String::class.java).apply { isAccessible = true }
        assertEquals(true, save.invoke(act, csv.name))
    }

    /** 書けない字は、図面を保存・共有する時に知らせる。書ける字だけなら何も出さない。 */
    @Test fun charactersThatCannotBeDrawnAreShown() {
        for (format in listOf("dxf", "sfc")) for ((route, shown) in listOf("区é間" to "é", "No.1〜5 10m²" to null)) {
            start()
            ShadowDialog.reset()
            launched { act ->
                act.findViewById<EditText>(R.id.rosenname).setText(route)
                act.flushAutosave()
                var done = false
                val then: () -> Unit = { done = true }
                MainActivity::class.java.declaredMethods.single { it.name == "withDrawingsReady" }.apply { isAccessible = true }
                    .invoke(act, listOf("unusual.$format"), 3.5f, then)
                val end = System.currentTimeMillis() + 60_000
                while (!done && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
                assertTrue("$format $route が書けない", done)
                val message = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }
                    ?.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString()
                val expected = shown?.let { act.getString(R.string.drawing_unwritable_characters, format.uppercase(), it) }
                assertEquals("$format $route", expected, message)
            }
        }
    }
}
