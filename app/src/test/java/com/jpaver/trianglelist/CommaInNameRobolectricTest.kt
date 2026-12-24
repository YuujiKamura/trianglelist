package com.jpaver.trianglelist

import android.content.Context
import android.os.Looper
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 画面で区切り文字の入った名前を打って自動保存し、起動し直しても同じ図面であること。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class CommaInNameRobolectricTest {
    private val sjis = charset("windows-31j")
    private val head = "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n"
    private val deduction = "Deduction, 1, 桝, 0.5, 0.4, 1, Box, 0, -1.0, -1.0, -2.0, -2.0, 0.0\n"
    private val file get() = File(ApplicationProvider.getApplicationContext<Context>().filesDir, "privateTrilist.csv")
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))

    private fun <T> launched(check: (MainActivity) -> T): T = ActivityScenario.launch(MainActivity::class.java).use { s ->
        idle()
        var result: Result<T>? = null
        s.onActivity { a -> result = runCatching { check(a) } }
        result!!.getOrThrow()
    }

    /** 形と場所・色・控除の面積。 */
    private fun drawing(a: MainActivity) = ((1..a.trianglelist.size()).map { a.trianglelist.getBy(it) } + a.mixedShapes().all)
        .map { s -> s.mycolor to s.vertices().map { "%.2f,%.2f".format(it.x + 0.001, it.y + 0.001) } } to a.myDeductionList.getArea()
    private fun names(a: MainActivity) = (1..a.trianglelist.size()).map { a.trianglelist.getBy(it).name } + a.mixedShapes().all.map { it.name } +
        a.myDeductionList.get(1).name + a.findViewById<TextView>(R.id.rosenname).text.toString()

    private fun check(rows: String) {
        androidx.preference.PreferenceManager
            .getDefaultSharedPreferences(ApplicationProvider.getApplicationContext())
            .edit().putBoolean("experimental_features", true).commit()
        file.writeBytes((head + rows + deduction).toByteArray(sjis))
        val (typed, shown) = launched { a ->
            a.findViewById<TextView>(R.id.editName2).text = "No.1,左"
            a.fab_replace.performClick(); idle()
            a.findViewById<TextView>(R.id.rosenname).text = "1号,A\n1,3,3,3"
            a.myDeductionList.get(1).name = "桝,小"
            assertTrue(a.flushAutosave())
            names(a) to drawing(a)
        }
        assertEquals("打った名前: $typed", 1, typed.count { it == "No.1,左" })
        val saved = file.readText(sjis)
        val (reopened, again) = launched { names(it) to drawing(it) }
        assertEquals("保存された行:\n$saved", shown, again)
        assertEquals(typed.map { it.replace(",", "，").replace("\n", " ") }, reopened)
    }

    @Test
    fun aTriangleNameWithACommaKeepsTheDrawing() = check("1, 6.0, 5.0, 4.0, -1, -1, 甲, , , , 1\n2, 5.0, 4.0, 3.0, 1, 1, 乙, , , , 2\n")

    @Test
    fun aTrapezoidNameWithACommaKeepsTheDrawing() =
        check("Rectangle, 1, 10.0, 6.0, 6.0, -1, 0, 1, 0, 0, 甲\nRectangle, 2, 3.0, 4.0, 4.0, 1, 1, 1, 1, 1, 乙, , , , 2, , , , , , 3\n")
}
