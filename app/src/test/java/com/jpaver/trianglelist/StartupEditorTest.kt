package com.jpaver.trianglelist

import android.content.Context
import android.os.Looper
import android.widget.Spinner
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 起動した直後の編集表が、開いた図面のとおりで、そのまま直せること。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class StartupEditorTest {
    private fun launched(connection: Int, check: (MainActivity) -> Unit) {
        File(ApplicationProvider.getApplicationContext<Context>().filesDir, "privateTrilist.csv").writeBytes(
            ("koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n" +
                "1, 6.0, 6.0, 6.0, -1, -1, 甲\n2, 6.0, 6.0, 6.0, 1, $connection, 乙\n").toByteArray(charset("windows-31j")))
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
            s.onActivity(check)
        }
    }

    @Test fun theLastTriangleCanBeEditedRightAway() {
        for (connection in 1..10) launched(connection) { a ->
            assertEquals("接続 $connection の欄", connection, a.findViewById<Spinner>(R.id.editParentConnect2).selectedItemPosition)
            a.findViewById<TextView>(R.id.editName2).text = "直した名前"
            a.fab_replace.performClick()
            assertEquals("接続 $connection", "直した名前", a.trianglelist.getBy(2).name)
        }
    }

    @Test fun theHeadersMatchTheColumnsInBothModes() = launched(1) { a ->
        fun headers() = listOf(R.id.TV_Name, R.id.TV_A, R.id.TV_B, R.id.TV_C, R.id.TV_PL)
            .map { a.findViewById<TextView>(it).text.toString().filter { c -> c.isLetter() } }
        val triangle = headers()
        assertEquals(listOf("測点", "辺A", "辺B", "辺C", "接"), triangle)
        a.fab_deduction.performClick()
        assertEquals(listOf("名称", "形"), headers().let { listOf(it.first(), it.last()) })
        a.fab_deduction.performClick()
        assertEquals(triangle, headers())
    }
}
