package com.jpaver.trianglelist

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.EditText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.io.File

/** 1 枚の紙に図が 2 つ以上ある時、残しておいて 1 つずつ画面に出すか捨てる。 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class PhotoFiguresTest {
    @org.junit.Before
    fun whatsNewAlreadySeen() = markWhatsNewSeen()

    @get:Rule val composeRule = createEmptyComposeRule()
    private lateinit var act: MainActivity

    private val answer = """
        ```
        図,1,本線
        幅,No.0,3.5,3.5
        幅,No.1,3.5,4.0
        幅,No.1+15,4.0,4.0
        三角,1,4.0,5.0,6.0,幅,-,-
        図,2,支線
        三角,1,6.0,5.0,4.0,-,-,-
        三角,2,5.0,4.0,3.0,1,B,-
        図,3,-
        不明,辺Bが読めない
        三角,1,3.0,x,5.0,-,-,-
        ```
    """.trimIndent()

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
    }
    private fun press(text: String) {
        composeRule.onNodeWithText(text).run { if (text == "この図を捨てる") performScrollTo() else this }.performClick()
        settle()
    }
    private fun next() { composeRule.onNodeWithTag("photo_figure_next").performClick(); settle() }
    private fun answerAlert(which: Int) {
        when (val d = ShadowDialog.getLatestDialog()) {
            is androidx.appcompat.app.AlertDialog -> d.getButton(which)
            else -> (d as android.app.AlertDialog).getButton(which)
        }.performClick()
        settle()
    }
    private val state get() = act.photoImport!!.second
    private fun waitForPages() {
        val end = System.nanoTime() + 60_000_000_000
        while (state.pages[state.figure!!.no] == null && System.nanoTime() < end) { settle(); Thread.sleep(20) }
        assertTrue("紙面が出ない", !state.pages[state.figure!!.no].isNullOrEmpty())
        settle()
        composeRule.onNodeWithTag("paper_output_page").assertExists()
    }
    private fun ActivityScenario<MainActivity>.attach() { onActivity { act = it }; settle() }
    private fun ActivityScenario<MainActivity>.open() {
        onActivity { it.openPhotoImport() }
        settle()
    }
    private fun paste(text: String) {
        (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("x", text))
        press("答えを貼り付け")
    }
    private fun area() = act.trianglelist.getArea() + act.mixedShapes().area()
    private fun save(name: String) {
        val decor = act.photoImport!!.first.window!!.decorView
        decor.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST))
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        val bmp = Bitmap.createBitmap(decor.measuredWidth, decor.measuredHeight, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bmp))
        File("build/reports", name).apply { parentFile?.mkdirs() }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun figuresAreUsedOneByOneAndTheRestAreKept() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.attach()
            act.rosenname = "元の路線"
            act.findViewById<EditText>(R.id.rosenname).setText("元の路線")
            val before = area()
            s.open()
            paste(answer)
            composeRule.onNodeWithText("図 1 / 3").assertExists()
            composeRule.onNodeWithText("本線").assertExists()
            composeRule.onNodeWithTag("photo_figure_previous").assertIsNotEnabled()
            waitForPages()
            save("photo-figures-1.png")
            next()
            composeRule.onNodeWithText("支線").assertExists()
            waitForPages()
            save("photo-figures-2.png")
            next()
            composeRule.onNodeWithText("置き換える").assertIsNotEnabled()
            composeRule.onNodeWithTag("photo_figure_next").assertIsNotEnabled()
            save("photo-figures-3.png")
            for (button in listOf("やり直す", "閉じる", "置き換える")) composeRule.onNodeWithText(button).assertIsDisplayed()
            assertEquals("見ただけでは変わらない", before, area(), 0f)

            // 読めなかった図を捨てる。間違えて押しても、やめれば残る
            press("この図を捨てる")
            answerAlert(DialogInterface.BUTTON_NEGATIVE)
            assertEquals(3, state.figures.size)
            press("この図を捨てる")
            answerAlert(DialogInterface.BUTTON_POSITIVE)
            composeRule.onNodeWithText("図 2 / 2").assertExists()

            // 支線から画面に出す
            press("置き換える")
            assertEquals(before, area(), 0f)
            answerAlert(DialogInterface.BUTTON_NEGATIVE)
            assertEquals(15.92f, area(), 0.01f)
            assertEquals("支線", act.rosenname)
            assertTrue(act.photoImport!!.first.isShowing.not())
            assertEquals(act.getString(R.string.photo_import_figures_left, 1), ShadowToast.getTextOfLatestToast())

            // 画面が作り直されても続きから。捨てた図は出てこない
            s.recreate()
            s.attach()
            s.open()
            composeRule.onNodeWithText("図 1 / 2").assertExists()
            composeRule.onNodeWithText("本線").assertExists()
            next()
            composeRule.onNodeWithText("✓ 反映済み").assertExists()
            save("photo-figures-4.png")
            composeRule.onNodeWithTag("photo_figure_previous").performClick()
            settle()
            press("置き換える")
            answerAlert(DialogInterface.BUTTON_NEGATIVE)
            assertEquals("本線", act.findViewById<EditText>(R.id.rosenname).text.toString())
            assertEquals(3.5f * 20 + 4f * 15 + 9.92f, area(), 0.02f)

            // 取り消すと、図も路線名も前の図に戻る
            s.onActivity { it.fab_undo.performClick() }
            settle()
            assertEquals(15.92f, area(), 0.01f)
            assertEquals("支線", act.findViewById<EditText>(R.id.rosenname).text.toString())

            // 全部使ったので、次は写真を選ぶ所から
            s.open()
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()
        }
    }

    /** 同じ名前・名前なしの図は、1 つずつ出していっても 1, 2, 3 と番号が続く (前の番号の後ろに重ねない)。 */
    @Test
    fun theRouteNamesAreNumberedWhileFiguresAreUsedOneByOne() {
        for (name in listOf("-", "橋")) ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.attach()
            act.rosenname = "元"
            act.findViewById<EditText>(R.id.rosenname).setText("元")
            s.open()
            paste((1..3).joinToString("\n") { "図,$it,$name\n三角,1,3,4,5,-,-,-" })
            for (n in 1..3) {
                if (n > 1) s.open()
                composeRule.onNodeWithText((if (name == "-") "元" else name) + n).assertExists()
                press("置き換える")
                answerAlert(DialogInterface.BUTTON_NEGATIVE)
                assertEquals((if (name == "-") "元" else name) + n, act.findViewById<EditText>(R.id.rosenname).text.toString())
            }
            s.open()
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()
            act.photoImport!!.first.dismiss()
        }
    }

    /** 読めない図だけが残ったら、残りとして数えない (開いても出せないので)。 */
    @Test
    fun onlyUnreadableFiguresLeftIsNothingLeft() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.attach()
            s.open()
            paste("図,1,本線\n三角,1,3,4,5,-,-,-\n図,2,支線\n三角,1,3,x,5,-,-,-")
            org.robolectric.shadows.ShadowToast.reset()
            press("置き換える")
            answerAlert(DialogInterface.BUTTON_NEGATIVE)
            assertEquals(null, org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
            assertEquals(0, act.remainingPhotoFigures().figures.size)
        }
    }

    /** 残りがある時の「やり直す」は確かめてから。1 つだけの答えは今までどおり。 */
    @Test
    fun startingOverAsksWhenFiguresAreLeft() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.attach()
            s.open()
            paste(answer)
            press("やり直す")
            answerAlert(DialogInterface.BUTTON_NEGATIVE)
            composeRule.onNodeWithText("図 1 / 3").assertExists()
            press("やり直す")
            answerAlert(DialogInterface.BUTTON_POSITIVE)
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()

            paste("三角,1,3,4,5,-,-,-")
            composeRule.onNodeWithTag("photo_figure_next").assertDoesNotExist()
            composeRule.onNodeWithText("この図を捨てる").assertDoesNotExist()
            press("やり直す")
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()
            act.photoImport!!.first.dismiss()
            s.open()
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()
        }
    }

    /** 複数図がある時は「全 N 図を 1 枚にまとめる」で 1 つの図面へ重ならず配置できる。 */
    @Test
    fun combinesAllUsableFiguresIntoOneDrawing() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.attach()
            act.rosenname = "まとめ路線"
            act.findViewById<EditText>(R.id.rosenname).setText("まとめ路線")
            val before = area()
            s.open()
            paste(answer)
            composeRule.onNodeWithTag("photo_figure_combine_all").assertIsDisplayed()
            composeRule.onNodeWithText("全 2 図を 1 枚にまとめる").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_figure_rotate").assertIsDisplayed()
            composeRule.onNodeWithTag("combine_dir_LEFT_TO_RIGHT").assertIsDisplayed()
            composeRule.onNodeWithTag("combine_dir_RIGHT_TO_LEFT").assertIsDisplayed()
            // 図1の向きを 90° 回転し、並べ方向を右→左に切替
            composeRule.onNodeWithTag("photo_figure_rotate").performClick()
            settle()
            assertEquals(90, state.rotationOf(1))
            composeRule.onNodeWithTag("combine_dir_RIGHT_TO_LEFT").performClick()
            settle()
            save("photo-figures-combine.png")

            press("全 2 図を 1 枚にまとめる")
            answerAlert(DialogInterface.BUTTON_NEGATIVE)

            // 図1 (台形2 + 三角1 = 139.92) + 図2 (三角2 = 15.92) が 1 図面に統合される
            val expectedArea = (3.5f * 20 + 4f * 15 + 9.92f) + 15.92f
            assertEquals(5, act.trianglelist.size() + act.mixedShapes().size)
            assertEquals(expectedArea, area(), 0.05f)
            assertTrue(act.photoImport!!.first.isShowing.not())

            // 全図反映済みなのでキャッシュは消え、開き直すと最初から
            s.open()
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()
            act.photoImport!!.first.dismiss()

            // Undo で元の図面に戻る
            s.onActivity { it.fab_undo.performClick() }
            settle()
            assertEquals(before, area(), 0.01f)
        }
    }
}
