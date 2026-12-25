package com.jpaver.trianglelist

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 使えない行がある CSV を開いて起動し直しても、残りの図面が消えたり別の図になったりしないこと。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class UnusableRowRestoreRobolectricTest {
    private val sjis = charset("windows-31j")
    private val header = "koujiname, k\nrosenname, r\ngyousyaname, g\nzumennum, 1/1\n"
    private val mine = "1, 6.0, 5.0, 4.0, -1, -1, 自分\n2, 5.0, 4.0, 3.0, 1, 1\n"

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
    private fun file() = File(context.filesDir, "privateTrilist.csv")
    private fun put(body: String) = file().writeBytes((header + body).toByteArray(sjis))

    private fun outside(text: String, name: String = "other.csv"): Uri {
        val f = File(context.cacheDir, name)
        f.writeBytes(text.toByteArray(sjis))
        return Uri.fromFile(f)
    }

    private fun open(act: MainActivity, uri: Uri) {
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(act, Intent(Intent.ACTION_VIEW, uri))
        answerReplaceWithoutSaving()
        idle()
    }

    private fun <T> launched(check: (MainActivity) -> T): T = ActivityScenario.launch(MainActivity::class.java).use { s ->
        idle()
        var result: Result<T>? = null
        s.onActivity { a -> result = runCatching { check(a) } }
        result!!.getOrThrow()
    }

    private fun names(a: MainActivity) = (1..a.trianglelist.size()).map { a.trianglelist.getBy(it).name } + a.mixedShapes().all.map { it.name }
    private fun corners(a: MainActivity) = ((1..a.trianglelist.size()).map { a.trianglelist.getBy(it) } + a.mixedShapes().all)
        .map { s -> s.vertices().map { "%.2f,%.2f".format(it.x + 0.001, it.y + 0.001) } }

    @Test
    fun aDrawingWithAnOrphanRowSurvivesRestart() {
        put(mine)
        val shown = launched { a ->
            open(a, outside(header + "1, 7.0, 6.0, 5.0, -1, -1, 甲\n2, 5.0, 4.0, 3.0, 9, 1, 迷子\n3, 6.0, 4.0, 4.0, 1, 1, 乙\n"))
            names(a) to corners(a)
        }
        assertEquals(listOf("甲", "乙"), shown.first)
        assertEquals("起動し直しても同じ図面", shown, launched { names(it) to corners(it) })
    }

    @Test
    fun aDrawingWithAnUnreadableRowSurvivesRestart() {
        put(mine)
        val shown = launched { a ->
            open(a, outside(header + "1, 7.0, 6.0, 5.0, -1, -1, 甲\n2, 6.0, 4.0, 4.0, 1, 1, 乙\n3, 5.0, x, 3.0, 2, 1, 迷子\n"))
            names(a) to corners(a)
        }
        assertEquals(listOf("甲", "乙"), shown.first)
        assertEquals("起動し直しても同じ図面", shown, launched { names(it) to corners(it) })
    }

    @Test
    fun aDrawingWithAnImpossibleTriangleRowSurvivesRestart() {
        put(mine)
        val shown = launched { a ->
            open(a, outside(header + "1, 7.0, 6.0, 5.0, -1, -1, 甲\n2, 5.0, 1.0, 9.0, 1, 1, 閉じない\n3, 6.0, 4.0, 4.0, 1, 2, 乙\n"))
            names(a) to corners(a)
        }
        assertEquals(listOf("甲", "乙"), shown.first)
        assertEquals("起動し直しても同じ図面", shown, launched { names(it) to corners(it) })
    }

    @Test
    fun aBrokenRowInATrapezoidDrawingKeepsTheTrapezoidInPlace() {
        val good = "1, 6.0, 5.0, 4.0, -1, -1, 甲\n2, 5.0, 4.0, 3.0, 1, 1, 乙\n3, 4.0, 4.0, 4.0, 1, 2, 丙\nRectangle, 4, 8.0, 4.0, 3.0, 3, 1, 1, 0, 0, 丁\n"
        put(good)
        val expected = launched(::corners)
        put(good.replace("2, 5.0, 4.0, 3.0", "2, 5.0, 0.0, 3.0"))
        launched { it.flushAutosave() }
        val after = launched(::corners)
        assertEquals("台形の場所", expected.last(), after.last())
    }
}
