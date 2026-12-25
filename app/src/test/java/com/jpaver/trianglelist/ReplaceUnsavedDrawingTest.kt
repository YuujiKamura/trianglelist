package com.jpaver.trianglelist

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.jpaver.trianglelist.preview.PhotoImportState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** 置き換える前の「保存しますか？」に「保存しない」と答える。 */
internal fun answerReplaceWithoutSaving() {
    shadowOf(Looper.getMainLooper()).idle()
    (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
    shadowOf(Looper.getMainLooper()).idle()
}

/**
 * 図面を別の図面に置き換える前に、いつも保存するかを尋ねる。
 * 入り口 (写真・新規・CSV を開く・ほかのアプリから受け取る) × 答え × 保存先を選ぶ間に画面が作り直されたか、の全組。
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "ja-rJP")
class ReplaceUnsavedDrawingTest(private val way: String, private val answer: String, private val recreated: Boolean) {
    private val sjis = charset("windows-31j")
    private val header = "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n"
    private val photo = header + "1, 3.0, 4.0, 5.0, -1, -1, 写真\n"
    private lateinit var act: MainActivity

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun names() = (1..act.trianglelist.size()).map { act.trianglelist.getBy(it).name }
    private fun asked() = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    @Before fun install() {
        FakeDocuments.install()
        FakeDocuments.file.writeBytes(ByteArray(0))
    }
    @After fun remove() { FakeDocuments.file.delete() }

    private fun replace() {
        when (way) {
            PHOTO -> {
                act.keepPhotoFigures(PhotoImportState().apply { applyPastedText("図,1,写真の路線\n三角,1,3,4,5,-,-,-", "", "", "", "") })
                act.replaceAfterAskingToSave(MainActivity.REPLACE_WITH_FIGURE + 1)
            }
            RECEIVED -> InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(act, Intent(Intent.ACTION_VIEW, Uri.fromFile(
                File(act.cacheDir, "received.csv").apply { writeBytes(photo.replace("写真", "届いた").toByteArray(sjis)) })))
            NEW -> assertTrue(shadowOf(act).clickMenuItem(R.id.action_new))
            else -> assertTrue(shadowOf(act).clickMenuItem(R.id.action_load_csv))
        }
        idle()
    }

    private fun assertReplaced() = when (way) {
        PHOTO -> assertEquals(listOf("") to "写真の路線", names() to act.rosenname)
        RECEIVED -> assertEquals(listOf("届いた"), names())
        NEW -> assertEquals(listOf(""), names())
        else -> assertTrue("ファイルを選ぶ画面が出ない", generateSequence { shadowOf(act).nextStartedActivity }.any { it.action == Intent.ACTION_OPEN_DOCUMENT })
    }

    @Test fun theCurrentDrawingIsNotLostSilently() {
        val files = ApplicationProvider.getApplicationContext<Context>().filesDir
        File(files, "privateTrilist.csv").writeBytes((header + "1, 6.0, 5.0, 4.0, -1, -1, 自分\n").toByteArray(sjis))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { act = it }
            idle()
            act.trianglelist.getBy(1).name = "直前の編集" // 自動保存を待っている編集
            replace()
            val dialog = checkNotNull(asked()) { "尋ねずに置き換えた" }
            assertEquals("答える前は変わらない", listOf("直前の編集"), names())
            dialog.getButton(when (answer) {
                CANCEL -> DialogInterface.BUTTON_NEUTRAL
                DISCARD -> DialogInterface.BUTTON_NEGATIVE
                else -> DialogInterface.BUTTON_POSITIVE
            }).performClick()
            idle()

            if (answer == CANCEL || answer == DISCARD) {
                if (answer == CANCEL) assertEquals(listOf("直前の編集"), names()) else assertReplaced()
                if (answer == DISCARD && way != OPEN) assertTrue("控えに無い", CsvBackupStore(files).backups().any { "直前の編集" in it.readText(sjis) })
                return
            }

            val request = generateSequence { shadowOf(act).nextStartedActivityForResult }.first { it.intent.action == Intent.ACTION_CREATE_DOCUMENT }.requestCode
            if (recreated) {
                scenario.recreate()
                scenario.onActivity { act = it }
                idle()
            }
            while (shadowOf(act).nextStartedActivity != null) Unit
            FakeDocuments.failingWrites = if (answer == FAILED) 1 else 0
            FakeDocuments.dropsWrites = answer == DROPPED
            FakeDocuments.unreadable = answer == UNREADABLE
            act.activityResultRegistry.dispatchResult(
                request, if (answer == PICKER_CLOSED) Activity.RESULT_CANCELED else Activity.RESULT_OK,
                if (answer == PICKER_CLOSED) null else Intent().setData(FakeDocuments.uri),
            )
            val end = System.nanoTime() + 20_000_000_000
            while ((act.pendingReplacement ?: act.replacementBeingSaved) != null && System.nanoTime() < end) { idle(); Thread.sleep(10) }
            idle()

            assertNull(act.pendingReplacement ?: act.replacementBeingSaved)
            if (answer != SAVED) return assertEquals("保存できていないのに置き換えた", listOf("直前の編集"), names())
            assertTrue("直前の編集" in FakeDocuments.file.readText(sjis))
            assertReplaced()
        }
    }

    companion object {
        private const val PHOTO = "写真"
        private const val NEW = "新規"
        private const val RECEIVED = "受け取る"
        private const val OPEN = "開く"
        private const val SAVED = "保存できた"
        private const val FAILED = "保存に失敗"
        private const val DROPPED = "エラーなしで中身が無い"
        private const val UNREADABLE = "読み返せない"
        private const val PICKER_CLOSED = "保存先をやめた"
        private const val DISCARD = "保存しない"
        private const val CANCEL = "やめる"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}-作り直し={2}")
        fun cases(): List<Array<Any>> = listOf(PHOTO, NEW, OPEN, RECEIVED).flatMap { w ->
            listOf(SAVED, FAILED, DROPPED, UNREADABLE, PICKER_CLOSED).flatMap { a -> listOf(false, true).map { arrayOf<Any>(w, a, it) } } +
                listOf(DISCARD, CANCEL).map { arrayOf<Any>(w, it, false) }
        }
    }
}
