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
import org.junit.Assert.assertNotEquals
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

    private fun awaitSavedPhotos(act: MainActivity, expectedSize: Int) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (System.nanoTime() < deadline) {
            settle()
            if (act.photoImport?.second?.savedPhotos?.size == expectedSize) return
            Thread.sleep(20)
        }
        assertEquals(expectedSize, act.photoImport?.second?.savedPhotos?.size)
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
            awaitSavedPhotos(act, 1)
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
            awaitSavedPhotos(act, 1)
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

    private fun createDistinctBitmap(width: Int, height: Int, seed: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb((seed * 53) % 256, (seed * 97) % 256, (seed * 193) % 256))
            for (x in 0 until minOf(width, 16)) {
                setPixel(x, 0, Color.rgb((seed * 17 + x * 13) % 256, (seed * 29) % 256, 255 - (seed * 7) % 256))
            }
        }

    /** 上限超過時は古い写真から整理され、不正な ID での削除・取得は拒否される。 */
    @Test
    fun libraryPrunesOldPhotosAndRejectsInvalidIds() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            settle()

            val created = (0 until PhotoImportLibrary.MAX_SAVED_PHOTOS + 3).map { i ->
                val bmp = createDistinctBitmap(120, 90, i)
                try {
                    PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = 1_700_000_000_000L + i * 1_000L)
                } finally {
                    bmp.recycle()
                }
            }

            assertEquals(PhotoImportLibrary.MAX_SAVED_PHOTOS, PhotoImportLibrary.count(act))
            assertFalse("最も古い写真は整理される", created[0].exists())
            assertFalse(created[2].exists())
            assertTrue("最新の写真は残る", created.last().exists())

            assertNull(PhotoImportLibrary.fileFor(act, "../photo_1.jpg"))
            assertFalse(PhotoImportLibrary.delete(act, "../photo_1.jpg"))
            assertNull(PhotoImportLibrary.fileFor(act, "other.txt"))
            assertFalse(PhotoImportLibrary.isValidPhotoId("photo_.jpg"))
            assertFalse(PhotoImportLibrary.isValidPhotoId("photo_abc.jpg"))
            assertTrue(
                "noBackupFilesDir 配下に保存されること",
                created.last().absolutePath.startsWith(act.noBackupFilesDir.absolutePath),
            )
        }
    }

    /** 同一ミリ秒の連番は辞書順ではなく数値降順で並び、破損JPEGと古い.tmpは掃除される。 */
    @Test
    fun sameMillisecondSequenceSortsNumericallyAndCleansCorruptFiles() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            settle()

            val ts = 1_700_000_000_000L
            repeat(12) { i ->
                val bmp = createDistinctBitmap(120, 90, i + 100)
                try {
                    PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = ts)
                } finally {
                    bmp.recycle()
                }
            }

            val dir = PhotoImportLibrary.libraryDir(act)
            val corrupt = File(dir, "photo_${ts + 9999}.jpg").apply { writeText("corrupt") }
            val staleTmp = File(dir, "photo_${ts + 1}.jpg.tmp").apply {
                writeText("half-written")
                setLastModified(System.currentTimeMillis() - 120_000L)
            }

            val entries = PhotoImportLibrary.loadSavedEntries(act)
            assertEquals(12, entries.size)
            assertEquals("photo_${ts}_11.jpg", entries[0].id)
            assertEquals("photo_${ts}_10.jpg", entries[1].id)
            assertEquals("photo_${ts}_2.jpg", entries[9].id)
            assertEquals("photo_${ts}_1.jpg", entries[10].id)
            assertEquals("photo_${ts}.jpg", entries[11].id)
            assertFalse("破損ファイルは自動削除される", corrupt.exists())
            assertFalse("古い .tmp は自動削除される", staleTmp.exists())
        }
    }

    /** 端末時刻が巻き戻っても、今回登録した写真は上限整理で即削除されない。 */
    @Test
    fun newlyRegisteredPhotoIsNotPrunedWhenClockMovesBackwards() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            settle()

            val futureBase = 1_900_000_000_000L
            repeat(PhotoImportLibrary.MAX_SAVED_PHOTOS) { i ->
                val bmp = createDistinctBitmap(80, 60, i + 200)
                try {
                    PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = futureBase + i * 1_000L)
                } finally {
                    bmp.recycle()
                }
            }
            val currentBmp = createDistinctBitmap(80, 60, 999)
            val currentPhoto = try {
                PhotoImportLibrary.registerBitmap(act, currentBmp, nowMillis = 1_700_000_000_000L)
            } finally {
                currentBmp.recycle()
            }

            assertEquals(PhotoImportLibrary.MAX_SAVED_PHOTOS, PhotoImportLibrary.count(act))
            assertTrue("今回登録した写真は必ず残る", currentPhoto.exists())
        }
    }

    /** 複数スレッドから同一ミリ秒で並行登録しても破損・衝突せず全件保存される。 */
    @Test
    fun concurrentRegistrationsAreThreadSafe() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            settle()

            val ts = 1_700_000_123_456L
            val threads = (0 until 8).map { idx ->
                Thread {
                    val bmp = createDistinctBitmap(80, 60, idx + 300)
                    PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = ts)
                    bmp.recycle()
                }.apply { start() }
            }
            threads.forEach { it.join(10_000) }

            val entries = PhotoImportLibrary.loadSavedEntries(act)
            assertEquals(8, entries.size)
            assertEquals(8, entries.map { it.id }.toSet().size)
        }
    }

    /** 同じ画像をギャラリーから2回選んでも重複登録されず、カメラ一時ファイルは登録後に掃除される。 */
    @Test
    fun duplicatePhotoIsDeduplicatedAndCaptureTempFileIsCleaned() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity {
                act = it
                it.shareableUri = { f -> Uri.fromFile(f) }
            }
            settle()

            val bmp = createDistinctBitmap(200, 150, 777)
            val first = PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = 1_700_000_000_000L)
            val second = PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = 1_700_000_010_000L)
            bmp.recycle()

            assertEquals("同一画像は既存ファイルを再利用して重複登録しない", first.name, second.name)
            assertEquals(1, PhotoImportLibrary.count(act))

            // カメラ撮影用一時ファイルは登録完了後に削除される
            val captureFile = createSampleJpeg(act.filesDir, "photo_import_capture.jpg", Color.BLUE)
            scenario.onActivity {
                act.openPhotoImport()
                act.sharePhotoWithPrompt(act.cameraPhotoUri(), register = true)
            }
            waitForPhotoImportThreads()
            settle()

            assertFalse("カメラ一時ファイルは登録後に削除される", captureFile.exists())
            assertEquals(2, PhotoImportLibrary.count(act))
        }
    }

    /** 連打しても二重送信されず、同一ダイアログで「やり直す」に戻ると登録済み一覧が出て、ファイル消失時は安全にフォールバックする。 */
    @Test
    fun rapidShareIsDebouncedStartOverShowsLibraryAndMissingFileRecovers() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity {
                act = it
                it.shareableUri = { f -> Uri.fromFile(f) }
            }
            settle()

            val bmp = createDistinctBitmap(320, 240, 888)
            val savedFile = PhotoImportLibrary.registerBitmap(act, bmp, nowMillis = 1_700_000_000_000L)
            bmp.recycle()

            lateinit var firstDialog: AlertDialog
            lateinit var secondDialog: AlertDialog
            scenario.onActivity {
                firstDialog = act.openPhotoImport()
                secondDialog = act.openPhotoImport()
            }
            settle()
            assertFalse("多重起動時は前のダイアログが閉じられる", firstDialog.isShowing)
            assertTrue(secondDialog.isShowing)

            // 連続呼び出ししても 1 回だけ共有が走る
            while (shadowOf(act).nextStartedActivity != null) Unit
            scenario.onActivity {
                act.shareSavedPhotoWithPrompt(savedFile)
                act.shareSavedPhotoWithPrompt(savedFile)
            }
            waitForPhotoImportThreads()
            settle()

            val firstChooser = shadowOf(act).nextStartedActivity
            assertEquals(Intent.ACTION_CHOOSER, firstChooser.action)
            assertNull("連打による二重 Chooser 起動が起きない", shadowOf(act).nextStartedActivity)
            assertFalse("準備完了後は isPreparingPhoto が false に戻る", act.photoImport!!.second.isPreparingPhoto)

            // 同一ダイアログで「やり直す」を押すと登録済み一覧に戻る
            composeRule.onNodeWithText("やり直す").performClick()
            awaitSavedPhotos(act, 1)
            composeRule.onNodeWithText("登録済みの写真 (1)").assertExists()

            // 裏でファイルが消えていた状態でタップしても落ちずに一覧が更新される
            assertTrue(savedFile.delete())
            composeRule.onNodeWithTag("saved_photo_${savedFile.name}").performClick()
            settle()
            assertEquals("写真を開けませんでした", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
            composeRule.onNodeWithText("登録済みの写真 (1)").assertDoesNotExist()

            // ダイアログ終了時はサムネイル参照が解放される
            val stateRef = act.photoImport!!.second
            scenario.onActivity { secondDialog.dismiss() }
            settle()
            assertTrue("ダイアログ終了後にサムネイル参照が解放される", stateRef.savedPhotos.isEmpty())
        }
    }

    /** 同一分内に登録した複数枚でも秒付きラベルで識別でき、新しい順に表示される。 */
    @Test
    fun multiplePhotosWithinSameMinuteHaveDistinctSecondLabelsInDescendingOrder() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            settle()

            val baseTs = 1_700_000_000_000L
            val olderBmp = createDistinctBitmap(120, 90, 41)
            val newerBmp = createDistinctBitmap(120, 90, 42)
            val older = PhotoImportLibrary.registerBitmap(act, olderBmp, nowMillis = baseTs)
            val newer = PhotoImportLibrary.registerBitmap(act, newerBmp, nowMillis = baseTs + 5_000L)
            olderBmp.recycle()
            newerBmp.recycle()

            scenario.onActivity { act.openPhotoImport() }
            awaitSavedPhotos(act, 2)

            val shown = act.photoImport!!.second.savedPhotos
            assertEquals(listOf(newer.name, older.name), shown.map { it.id })
            assertNotEquals("同一分内でも秒表示でラベルが衝突しない", shown[0].label, shown[1].label)
            composeRule.onNodeWithText("登録済みの写真 (2)").assertExists()
        }
    }
}
