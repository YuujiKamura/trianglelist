package com.jpaver.trianglelist

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.jpaver.trianglelist.datamanager.SketchText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.io.File

/**
 * 「写真から作る」を主画面のボタンから置き換えまで通す。
 * 入り口 (撮影・選ぶ) × 写真 (使える・やめた・壊れている) × その間にアプリの画面が作り直されたか、の全組。
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class PhotoImportFlowTest(private val source: String, private val photo: String, private val recreated: Boolean) {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var act: MainActivity

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
    }

    private fun ActivityScenario<MainActivity>.attach() {
        onActivity {
            act = it
            it.shareableUri = { file -> Uri.fromFile(file) }
        }
        settle()
    }

    private fun press(text: String) {
        composeRule.onNodeWithText(text).performClick()
        settle()
    }

    /** 別スレッドで写真を作り終えるまで待つ。 */
    private fun <T : Any> await(what: String, get: () -> T?): T {
        val end = System.nanoTime() + 20_000_000_000
        while (System.nanoTime() < end) {
            settle()
            get()?.let { return it }
            Thread.sleep(20)
        }
        throw AssertionError("$what が来ない")
    }

    @Test
    fun fromTheButtonToTheDrawing() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
            .edit().putBoolean("experimental_features", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.attach()
            val before = act.trianglelist.getArea()

            scenario.onActivity { it.findViewById<View>(R.id.fab_camera).performClick() }
            settle()
            press(source)
            val request = shadowOf(act).nextStartedActivityForResult

            if (recreated) {
                scenario.recreate()
                scenario.attach()
            }
            while (shadowOf(act).nextStartedActivity != null) Unit

            ShadowToast.reset()

            // カメラ・写真選びから戻る
            val file = File(act.filesDir, if (source == TAKE) "photo_import_capture.jpg" else "picked.jpg")
            if (photo == BROKEN) file.writeText("not a photo") else Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).run {
                eraseColor(Color.LTGRAY)
                file.outputStream().use { compress(Bitmap.CompressFormat.JPEG, 90, it) }
            }
            scenario.onActivity {
                it.activityResultRegistry.dispatchResult(
                    request.requestCode,
                    if (photo == CANCELED) Activity.RESULT_CANCELED else Activity.RESULT_OK,
                    if (photo != CANCELED && source == PICK) Intent().setData(Uri.fromFile(file)) else null,
                )
            }
            settle()

            if (photo != GOOD) {
                if (photo == BROKEN) await("知らせ") { ShadowToast.getTextOfLatestToast() }
                    .let { assertEquals("写真を開けませんでした", it) }
                assertNull("AI アプリを選ぶ画面は出ない", shadowOf(act).nextStartedActivity)
                if (!recreated) composeRule.onNodeWithText(TAKE).assertIsEnabled()
                assertEquals(before, act.trianglelist.getArea(), 0f)
                return
            }

            // AI アプリへ: 指示文を書き込んだ写真が渡り、アプリ内ライブラリにも自動登録される
            val chooser = await("AI アプリを選ぶ画面") { shadowOf(act).nextStartedActivity }
            assertEquals("撮影・選択した使える写真がアプリ内に自動登録される", 1, PhotoImportLibrary.count(act))
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            @Suppress("DEPRECATION")
            val sent = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            @Suppress("DEPRECATION")
            assertTrue(sent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM).toString().contains(SHARED_PHOTO))
            assertEquals(SketchText.IMAGE_NOTE_JA, sent.getStringExtra(Intent.EXTRA_TEXT))

            // 戻ると貼り付けの段階。先に関係ない文、次に正しい答え
            composeRule.onNodeWithText(TAKE).assertDoesNotExist()
            val clipboard = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("x", "こんにちは"))
            press("答えを貼り付け")
            composeRule.onNodeWithText("置き換える").assertDoesNotExist()
            clipboard.setPrimaryClip(ClipData.newPlainText("x", ANSWER))
            press("答えを貼り付け")
            press("置き換える")
            (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog)
                .getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            settle()

            assertEquals(3, act.trianglelist.size() + act.mixedShapes().size)
            assertEquals(3.0f * 10 + 3.0f * 5 + 6f, act.trianglelist.getArea() + act.mixedShapes().area(), 0.01f)
            assertTrue("画面が閉じる", act.photoImport?.first?.isShowing != true)

            scenario.onActivity { it.fab_undo.performClick() }
            settle()
            assertEquals("取り消しで元の図に戻る", before, act.trianglelist.getArea(), 0.01f)
            assertEquals(0, act.mixedShapes().size)
        }
    }

    companion object {
        private const val TAKE = "カメラで撮影"
        private const val PICK = "写真を選ぶ"
        private const val GOOD = "使える写真"
        private const val CANCELED = "途中でやめた"
        private const val BROKEN = "壊れた写真"
        private val ANSWER = """
            ```
            幅,No.0,3.0,3.0
            幅,No.0+10,3.0,3.0
            幅,No.0+15,3.0,3.0
            三角,1,3.0,4.0,5.0,幅,-,-
            ```
        """.trimIndent()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}-作り直し={2}")
        fun cases(): List<Array<Any>> = listOf(TAKE, PICK).flatMap { s ->
            listOf(GOOD, CANCELED, BROKEN).flatMap { p -> listOf(false, true).map { arrayOf<Any>(s, p, it) } }
        }
    }
}
