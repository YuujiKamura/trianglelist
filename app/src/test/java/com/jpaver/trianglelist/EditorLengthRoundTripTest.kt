package com.jpaver.trianglelist

import android.os.Looper
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.viewmodel.EditTextViewLine
import com.jpaver.trianglelist.viewmodel.EditorTable
import com.jpaver.trianglelist.viewmodel.InputParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 編集の表に出した長さを、触らずに確定しても変わらない。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class EditorLengthRoundTripTest {
    private fun launched(rows: String, check: (MainActivity) -> Unit) {
        val dir = ApplicationProvider.getApplicationContext<android.content.Context>().filesDir
        File(dir, "privateTrilist.csv").writeBytes("koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n$rows".toByteArray(charset("windows-31j")))
        ActivityScenario.launch(MainActivity::class.java).use {
            shadowOf(Looper.getMainLooper()).idle()
            it.onActivity(check)
        }
    }

    private fun line(act: MainActivity, row: Int): EditTextViewLine {
        fun <T : View> v(name: String): T = act.findViewById(act.resources.getIdentifier("$name$row", "id", act.packageName))
        return EditTextViewLine(v("editNumber"), v("editName"), v("editLengthA"), v("editLengthB"), v("editLengthC"), v("editParentNumber"), v("editParentConnect"))
    }

    /** 0.01〜999.99 の境界値・既知の誤差値・全域サンプルを直す行と足す行の両方に通す。 */
    @Test
    fun everyLengthSurvivesTheEditTable() = launched("1,5.0,5.0,5.0,-1,-1\n") { act ->
        val table = EditorTable()
        val bad = mutableListOf<String>()
        val keyCents = listOf(1, 10, 99, 100, 210, 211, 420, 470, 811, 840, 861, 911, 961, 999, 1000, 1011, 1621, 3201, 4051, 9990, 9999, 10000, 10025, 12050, 50000, 99990, 99999)
        for ((row, step) in listOf(2 to 97, 1 to 197)) {
            val line = line(act, row)
            val samples = (keyCents + (1..99999 step step)).distinct()
            for (i in samples) {
                val (a, b, c) = List(3) { minOf(i + it, 99999) / 100f }
                table.lineRewrite(InputParameter(number = 1, a = a, b = b, c = c), line)
                val back = table.readLineTo(InputParameter(), line)
                if (back.a != a || back.b != b || back.c != c) bad += "行$row ($a,$b,$c)→(${back.a},${back.b},${back.c})"
            }
        }
        assertTrue("${bad.size} 個: ${bad.take(10)}", bad.isEmpty())
    }

    /** 三角形の名前だけ直して確定する。 */
    @Test
    fun renamingATriangleKeepsItsLengths() {
        val cases = listOf(
            "1,2.11,8.11,8.61,-1,-1\n" to listOf(2.11f, 8.11f, 8.61f),
            "1,4.2,4.7,8.4,-1,-1\n" to listOf(4.2f, 4.7f, 8.4f),
            "1,100.25,120.5,99.99,-1,-1\n" to listOf(100.25f, 120.5f, 99.99f),
            "1,5.0,2.11,5.0,-1,-1\n2,2.11,8.11,8.61,1,1\n" to listOf(2.11f, 8.11f, 8.61f),
        )
        val bad = mutableListOf<String>()
        for ((csv, want) in cases) launched(csv) { act ->
            fun last() = act.trianglelist.get(act.trianglelist.size())
            fun lengths() = last().let { listOf(it.lengthA_, it.lengthB_, it.lengthC_) }
            assertEquals(want, lengths())
            val area = act.trianglelist.getArea()
            act.findViewById<EditText>(R.id.editName2).setText("No.9")
            act.findViewById<View>(R.id.fab_replace).performClick()
            assertEquals("名前は変わる", "No.9", last().name)
            if (lengths() != want || act.trianglelist.getArea() != area) bad += "$want→${lengths()} 面積 $area→${act.trianglelist.getArea()}"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}
