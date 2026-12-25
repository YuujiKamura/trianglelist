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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File

/** 自動保存の途中や直後に何かあっても、また図形の無いファイルを開いても、今の図面が残ること。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class AutosaveSafetyRobolectricTest {
    private val sjis = charset("windows-31j")
    private val header = "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n"
    private val drawings = mapOf(
        "三角形だけ" to "1, 6.0, 5.0, 4.0, -1, -1, 甲\n2, 5.0, 4.0, 3.0, 1, 1, 乙\n",
        "台形だけ" to "Rectangle, 1, 10.0, 7.9, 3.5, -1, -1\nRectangle, 2, 5.0, 3.5, 3.5, 1, 2\n",
        "混在" to "1, 6.0, 5.0, 4.0, -1, -1, 甲\nRectangle, 2, 8.0, 5.0, 3.0, 1, 1\n",
    )

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
    private fun file() = File(context.filesDir, "privateTrilist.csv")
    private fun backups() = CsvBackupStore(context.filesDir).backups().map { it.readText(sjis) }

    private fun <T> launched(check: (MainActivity) -> T): T = ActivityScenario.launch(MainActivity::class.java).use { s ->
        idle()
        var result: Result<T>? = null
        s.onActivity { a -> result = runCatching { check(a) } }
        result!!.getOrThrow()
    }

    /** 控えも含めて、前の図面を片付けてから置く。 */
    private fun put(body: String) {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        file().writeBytes((header + body).toByteArray(sjis))
    }

    private fun open(act: MainActivity, text: String) {
        val f = File(context.cacheDir, "other.csv").apply { writeBytes(text.toByteArray(sjis)) }
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(act, Intent(Intent.ACTION_VIEW, Uri.fromFile(f)))
        answerReplaceWithoutSaving()
        idle()
    }

    private fun edit(act: MainActivity, route: String): Boolean {
        act.findViewById<android.widget.EditText>(R.id.rosenname).setText(route)
        return act.flushAutosave()
    }

    private fun shapes(a: MainActivity) = ((1..a.trianglelist.size()).map { a.trianglelist.getBy(it) } + a.mixedShapes().all)
        .map { s -> s.vertices().map { "%.2f,%.2f".format(it.x + 0.001, it.y + 0.001) } }

    @Test
    fun theLastAutosaveComesBackWhenTheFileIsBroken() {
        val broken = listOf("", "kouj", "koujiname, 工事\n", header)
        for ((kind, body) in drawings) for (rest in broken) {
            put(body)
            val shown = launched { a -> assertTrue(edit(a, "直した路線")); shapes(a) }
            assertTrue(file().readText(sjis).contains("直した路線"))
            file().writeBytes(rest.toByteArray(sjis))
            val label = "$kind、残ったのは「$rest」"
            launched { a ->
                assertEquals(label, "直した路線", a.rosenname)
                assertEquals(label, shown, shapes(a))
            }
        }
    }

    @Test
    fun aFailedWriteLeavesThePreviousFile() {
        put(drawings.getValue("混在"))
        launched { a ->
            assertTrue(edit(a, "一回目"))
            val before = file().readText(sjis)
            // 一時ファイルに書けない時は、本体に触る前に止まる
            val blocker = File(context.filesDir, "privateTrilist.csv.tmp").apply { mkdirs() }
            assertFalse(edit(a, "二回目"))
            assertEquals(before, file().readText(sjis))
            blocker.delete()
            assertTrue("次の保存では書ける", edit(a, "二回目"))
            assertTrue(file().readText(sjis).contains("二回目"))
        }
    }

    @Test
    fun aFailedBackupDoesNotFailTheSave() {
        put(drawings.getValue("混在"))
        launched { a ->
            File(context.filesDir, "autosave_history").apply { deleteRecursively(); writeText("") }
            assertTrue(edit(a, "直した路線"))
            assertTrue(file().readText(sjis).contains("直した路線"))
        }
    }

    @Test
    fun manyQuickEditsDoNotPushOutThePreviousDrawing() {
        for ((kind, body) in drawings) for (way in listOf("開く", "写真から作る")) {
            put(body)
            launched { a ->
                assertTrue(edit(a, "前の図面"))
                val next = "1, 7.0, 6.0, 5.0, -1, -1, 次\n"
                if (way == "開く") open(a, header + next) else assertTrue(a.replaceDrawingFromSketch(next))
                repeat(20) { assertTrue(edit(a, "次の図面 $it")) }
                val kept = backups()
                assertTrue("$kind・$way: 最後の保存が 1 番", kept[0].contains("次の図面 19"))
                assertTrue("$kind・$way: 前の図面が控えに残る", kept.any { it.contains("前の図面") })
                assertEquals("$kind・$way: 途中の編集で世代を使わない", 2, kept.size)
            }
        }
    }

    @Test
    fun openingAFileWithoutShapesKeepsTheDrawingAndSaysSo() {
        val lines = header.lines().filter { it.isNotEmpty() }
        val empty = (1..4).associate { "見出し $it 行" to lines.take(it).joinToString("\n") } + mapOf(
            "設定の行だけ" to header + "ListAngle, 0.0\nListScale, 1.0\nTextSize, 20.0\n",
            "読めない三角形だけ" to header + "1, x, 5.0, 4.0, -1, -1\n",
            "延長 0 の台形だけ" to header + "Rectangle, 1, 0.0, 5.0, 3.0, -1, -1\n",
        )
        for ((kind, body) in drawings) {
            put(body)
            launched { a ->
                assertTrue(a.flushAutosave())
                val shown = shapes(a)
                val saved = file().readText(sjis)
                for ((name, text) in empty) {
                    ShadowToast.reset()
                    open(a, text)
                    val label = "$kind に「$name」を開く"
                    assertEquals(label, shown, shapes(a))
                    assertEquals(label, "路線", a.rosenname)
                    assertEquals(label, a.getString(R.string.csv_no_shapes), ShadowToast.getTextOfLatestToast())
                    a.flushAutosave()
                    assertEquals(label, saved, file().readText(sjis))
                }
            }
        }
    }

    /** 一覧の三角形が 0 でも、台形があれば空ではない。 */
    @Test
    fun openingADrawingWithShapesStillReplacesTheCurrentOne() {
        for ((from, body) in drawings) for ((to, next) in drawings) {
            put(body)
            launched { a ->
                open(a, header.replace("路線", "開いた") + next)
                assertEquals("$from → $to", "開いた", a.rosenname)
                assertEquals("$from → $to", next.lines().count { it.isNotEmpty() }, shapes(a).size)
                assertTrue("$from → $to", file().readText(sjis).contains("開いた"))
            }
        }
    }
}
