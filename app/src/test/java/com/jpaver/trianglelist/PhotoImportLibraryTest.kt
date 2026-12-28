package com.jpaver.trianglelist

import android.app.AlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class PhotoImportLibraryTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun waitForPhotoImportThreads() {
        Thread.getAllStackTraces().keys
            .filter { it.name == "photo-import" }
            .forEach { it.join(20_000) }
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
    }

    private fun createSampleJpeg(dir: File, name: String, color: Int): File {
        val file = File(dir, name)
        Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).run {
            eraseColor(color)
            FileOutputStream(file).use { compress(Bitmap.CompressFormat.JPEG, 90, it) }
            recycle()
        }
        return file
    }

    /** 撮影・選択で渡した写真が自動登録され、再オープン時にサムネイルから再撮影なしで再送でき、重複登録されない。 */
    @Test
    fun registeredPhotoCanBeReusedWithoutRetakingAndIsNotDuplicated() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity {
                act = it
                it.shareableUri = { f -> Uri.fromFile(f) }
            }
            settle()

            val captured = createSampleJpeg(act.filesDir, "photo_import_capture.jpg", Color.BLUE)
            lateinit var firstDialog: AlertDialog
            scenario.onActivity {
                firstDialog = act.openPhotoImport()
                act.sharePhotoWithPrompt(Uri.fromFile(captured), register = true)
            }
            waitForPhotoImportThreads()
            settle()

            assertEquals("撮影した写真が 1 件登録される", 1, PhotoImportLibrary.count(act))
            val savedId = PhotoImportLibrary.loadSavedEntries(act).single().id
            val firstChooser = shadowOf(act).nextStartedActivity
            assertEquals(Intent.ACTION_CHOOSER, firstChooser.action)

            // 一旦閉じて開き直す → 登録済みサムネイル一覧が出る
            scenario.onActivity { firstDialog.dismiss() }
            settle()
            while (shadowOf(act).nextStartedActivity != null) Unit

            scenario.onActivity { act.openPhotoImport() }
            settle()
            composeRule.onNodeWithText("登録済みの写真 (1)").assertExists()

            // サムネイルをタップ → カメラを起動せず、そのまま AI 共有へ進み、登録数は増えない
            composeRule.onNodeWithTag("saved_photo_$savedId").performClick()
            waitForPhotoImportThreads()
            settle()

            assertEquals("再利用しても重複登録されない", 1, PhotoImportLibrary.count(act))
            val reuseChooser = shadowOf(act).nextStartedActivity
            assertEquals(Intent.ACTION_CHOOSER, reuseChooser.action)
            assertNull("カメラやファイルピッカーなど余計な画面は起動しない", shadowOf(act).nextStartedActivity)
            composeRule.onNodeWithText("答えを貼り付け").assertIsEnabled()
        }
    }

    /** 登録済み写真の削除ボタンで確認ダイアログが出て、キャンセルでは残り、削除で一覧・ファイルから消える。 */
    @Test
    fun deleteSavedPhotoRequiresConfirmationAndRemovesFile() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            settle()

            val bmp = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
            val savedFile = PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = 1_700_000_000_000L)
            bmp.recycle()

            scenario.onActivity { act.openPhotoImport() }
            settle()
            composeRule.onNodeWithText("登録済みの写真 (1)").assertExists()

            // × を押してキャンセル → 残る
            composeRule.onNodeWithTag("saved_photo_delete_${savedFile.name}").performClick()
            settle()
            (ShadowDialog.getLatestDialog() as AlertDialog)
                .getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            settle()
            assertEquals(1, PhotoImportLibrary.count(act))
            composeRule.onNodeWithText("登録済みの写真 (1)").assertExists()

            // × を押して削除 → 消える
            composeRule.onNodeWithTag("saved_photo_delete_${savedFile.name}").performClick()
            settle()
            (ShadowDialog.getLatestDialog() as AlertDialog)
                .getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            settle()
            assertEquals(0, PhotoImportLibrary.count(act))
            assertFalse(savedFile.exists())
            composeRule.onNodeWithText("登録済みの写真 (1)").assertDoesNotExist()
        }
    }

    /** 上限超過時は古い写真から整理され、不正な ID での削除・取得は拒否される。 */
    @Test
    fun libraryPrunesOldPhotosAndRejectsInvalidIds() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            settle()

            val bmp = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            val created = (0 until PhotoImportLibrary.MAX_SAVED_PHOTOS + 3).map { i ->
                PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = 1_700_000_000_000L + i * 1_000L)
            }
            bmp.recycle()

            assertEquals(PhotoImportLibrary.MAX_SAVED_PHOTOS, PhotoImportLibrary.count(act))
            assertFalse("最も古い写真は整理される", created[0].exists())
            assertFalse(created[2].exists())
            assertTrue("最新の写真は残る", created.last().exists())

            assertNull(PhotoImportLibrary.fileFor(act, "../photo_1.jpg"))
            assertFalse(PhotoImportLibrary.delete(act, "../photo_1.jpg"))
            assertNull(PhotoImportLibrary.fileFor(act, "other.txt"))
        }
    }
}
