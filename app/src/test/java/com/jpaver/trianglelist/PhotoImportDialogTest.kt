package com.jpaver.trianglelist

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.test.core.app.ActivityScenario
import com.example.trilib.PointXY
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.preview.PhotoImportState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class PhotoImportDialogTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val photo1Answer = """
        ```
        幅,No.0,7.90,7.90
        幅,No.0+2.4,3.50,3.25
        幅,No.0+10,3.25,3.25
        幅,No.1,3.25,3.25
        幅,No.1+10,3.25,3.25
        幅,No.2,3.25,3.25
        幅,No.2+10,3.25,3.25
        幅,No.3,3.30,3.30
        幅,No.3+9.1,3.20,3.65
        三角,1,3.65,6.40,3.00,幅,-,左
        三角,2,6.40,6.63,8.0,1,B,-
        四角,3,8.80,3.4,8.80,2,C,右
        不明,No.0+2.4の手前側の幅は図では「350」と小数点が抜けていたため「3.50」として補完
        ```
    """.trimIndent()

    @Test
    fun cameraButtonOpensPhotoImport() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(androidx.test.core.app.ApplicationProvider.getApplicationContext())
            .edit().putBoolean("experimental_features", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var button: View
            scenario.onActivity { button = it.findViewById(R.id.fab_camera) }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("画面の外にはみ出している", button.isShown && button.getGlobalVisibleRect(android.graphics.Rect()))
            assertEquals(button.context.getColor(R.color.colorYellow), button.backgroundTintList!!.defaultColor)
            scenario.onActivity { assertTrue(button.performClick()) }
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()
            composeRule.onNodeWithText("写真を選ぶ").assertIsEnabled()
        }
    }

    /** 開いたらカメラか写真かの二択で、押すとそのまま起動する。渡した後は答えの貼り付けが次の手順になる。 */
    @Test
    fun theFirstChoiceIsTheCameraOrAPhoto() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            fun settle() { shadowOf(Looper.getMainLooper()).idle(); composeRule.waitForIdle() }
            settle()
            val state = PhotoImportState()
            val target = Uri.parse("content://test/photo_import_capture.jpg")
            lateinit var dialog: android.app.AlertDialog
            scenario.onActivity { act.shareableUri = { target }; dialog = act.openPhotoImport(state) }
            settle()
            composeRule.onNodeWithText("置き換える").assertDoesNotExist()
            val steps = act.resources.getStringArray(R.array.photo_import_steps)
            assertEquals(4, steps.size)
            steps.forEach { composeRule.onNodeWithText(it).assertExists() }
            composeRule.onNodeWithText("✓").assertDoesNotExist()
            // 撮るのも選ぶのも同じ大きさで並ぶ
            val (take, pick) = listOf("カメラで撮影", "写真を選ぶ").map { composeRule.onNodeWithText(it).fetchSemanticsNode().size }
            assertEquals(take, pick)
            save(dialog, "photo-import-1-choice.png")

            composeRule.onNodeWithText("カメラで撮影").performClick()
            settle()
            val camera = shadowOf(act).nextStartedActivityForResult.intent
            assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE, camera.action)
            @Suppress("DEPRECATION")
            assertEquals(target, camera.getParcelableExtra<Uri>(android.provider.MediaStore.EXTRA_OUTPUT))
            composeRule.onNodeWithText("写真を選ぶ").performClick()
            settle()
            val picker = shadowOf(act).nextStartedActivityForResult.intent
            assertEquals(Intent.ACTION_GET_CONTENT to "image/*", picker.action to picker.type)

            // 撮らずに戻っただけなら二択のまま
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()
            scenario.onActivity { act.waitForAnswer() }
            settle()
            composeRule.onNodeWithText("カメラで撮影").assertDoesNotExist()
            composeRule.onNodeWithText("答えを貼り付け").assertIsEnabled()
            composeRule.onNodeWithText("✓").assertExists()
            composeRule.onNodeWithText(steps[2]).assertExists()
            save(dialog, "photo-import-2-sent.png")
            composeRule.onNodeWithText("やり直す").performClick()
            settle()
            composeRule.onNodeWithText("カメラで撮影").assertIsEnabled()

            // 撮影中に閉じられていたら、貼り付けの段階で開き直す
            scenario.onActivity { dialog.dismiss() }
            settle()
            scenario.onActivity { act.waitForAnswer() }
            settle()
            assertTrue(act.photoImport!!.first.isShowing && act.photoImport!!.second.photoSent)
            composeRule.onNodeWithText("答えを貼り付け").assertIsEnabled()
        }
    }

    /** 写真を用意している間に閉じたら、AI アプリの一覧も「写真から作る」も出さない。 */
    @Test
    fun closingWhileThePhotoIsPreparedStops() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            shadowOf(Looper.getMainLooper()).idle()
            val source = File(act.filesDir, "source.jpg")
            Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).run { FileOutputStream(source).use { compress(Bitmap.CompressFormat.JPEG, 90, it) } }
            while (shadowOf(act).nextStartedActivity != null) Unit
            scenario.onActivity {
                act.shareableUri = { f -> Uri.fromFile(f) }
                val dialog = act.openPhotoImport()
                act.sharePhotoWithPrompt(Uri.fromFile(source))
                dialog.dismiss()
            }
            Thread.getAllStackTraces().keys.filter { it.name == "photo-import" }.forEach { it.join(20_000) }
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.waitForIdle()
            assertEquals(1, act.filesDir.list()!!.count { it.startsWith(SHARED_PHOTO) })
            assertNull(shadowOf(act).nextStartedActivity)
            assertTrue(act.photoImport!!.first.isShowing.not())

            // 次の写真は別の名前で渡す (同じ名前だと AI アプリが前の写真の見本を出す)。前の画像は残さない
            val first = act.filesDir.list()!!.single { it.startsWith(SHARED_PHOTO) }
            Thread.sleep(5)
            val second = act.writePhotoWithPrompt(Uri.fromFile(source))
            assertNotEquals(first, second.name)
            assertEquals(listOf(second.name), act.filesDir.list()!!.filter { it.startsWith(SHARED_PHOTO) })
        }
    }

    private fun save(dialog: android.app.AlertDialog, name: String) {
        val decor = dialog.window!!.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.AT_MOST),
        )
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        val bmp = Bitmap.createBitmap(decor.measuredWidth, decor.measuredHeight, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bmp))
        val file = File("build/reports", name).apply { parentFile?.mkdirs() }
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun pasteReplaceAndUndoPreservesTitleAndRestoresOriginalDrawing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            // 既存の図面と工事名を記録
            val originalCount = act.trianglelist.size()
            val originalArea = act.trianglelist.getArea()
            act.koujiname = "テスト舗装工事"
            act.rosenname = "市道1号線"
            act.findViewById<android.widget.EditText>(R.id.rosenname).setText("市道1号線")
            act.gyousyaname = "テスト建設"
            act.zumennum = "3/5"
            act.myDeductionList.add(Deduction(1, "仕切弁", 0.23f, 0f, 0, "Circle", 0f, PointXY(0f, 0f), PointXY(0f, 0f)))

            // クリップボードに答えを置くが、開いただけでは読まないこと
            val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("ans", photo1Answer))

            val state = PhotoImportState()
            lateinit var dialog: android.app.AlertDialog
            scenario.onActivity {
                dialog = act.openPhotoImport(state)
            }
            looper.idle()
            composeRule.waitForIdle()

            // 実機の Compose は窓の根元から lifecycle を探す。composeRule は代わりの物を渡すので、無くても落ちない
            val root = dialog.window!!.decorView
            assertNotNull("窓の根元に lifecycle が無いと、実機では開いた瞬間に落ちる", root.findViewTreeLifecycleOwner())
            assertNotNull(root.findViewTreeSavedStateRegistryOwner())

            // 開いた直後はクリップボードを読んでいない
            assertNull(state.result)
            composeRule.onNodeWithText("置き換える").assertDoesNotExist()

            // 「答えを貼り付け」を押す
            composeRule.onNodeWithText("答えを貼り付け").performClick()
            looper.idle()
            composeRule.waitForIdle()

            assertNotNull(state.result)
            assertEquals(9 to 2, state.result!!.run { rectangleCount to triangleCount })
            composeRule.onNodeWithText("置き換える").assertIsEnabled()

            // 画面画像を保存して目視確認できるようにする
            save(dialog, "photo-import-screen.png")

            // 「置き換える」を押す -> 台形 9 と三角形 2 / 284.06 m2 に置き換わり、題名は消えない
            composeRule.onNodeWithText("置き換える").performClick()
            looper.idle()
            composeRule.waitForIdle()

            // 今の図面は保存していないので、先に尋ねる。答えるまで写真の画面も残る
            assertTrue(dialog.isShowing)
            (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog)
                .getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            looper.idle()
            composeRule.waitForIdle()
            assertTrue(!dialog.isShowing)

            assertEquals(11, act.trianglelist.size() + act.mixedShapes().size)
            assertEquals(284.06f, act.trianglelist.getArea() + act.mixedShapes().area(), 0.05f)
            assertEquals("テスト舗装工事", act.koujiname)
            assertEquals("市道1号線", act.rosenname)
            assertEquals("テスト建設", act.gyousyaname)
            assertEquals("3/5", act.zumennum)
            assertEquals(0, act.myDeductionList.size())

            val view = act.findViewById<MyView>(R.id.my_view)
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).let { b ->
                view.draw(Canvas(b))
                FileOutputStream("build/reports/photo-import-result.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }

            // 既存の取り消し (fab_undo) で元の図面に戻る
            act.fab_undo.performClick()
            looper.idle()
            assertEquals(originalCount, act.trianglelist.size())
            assertEquals(originalArea, act.trianglelist.getArea(), 0.01f)
            assertEquals("控除も元に戻る", 1, act.myDeductionList.size())
        }
    }

    @Test
    fun errorInPastedTextDisablesReplaceButton() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            looper.idle()

            val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("bad", "三角,1,3.0,4.0,10.0,-,-,-"))

            val state = PhotoImportState()
            scenario.onActivity { act.openPhotoImport(state) }
            looper.idle()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("答えを貼り付け").performClick()
            looper.idle()
            composeRule.waitForIdle()

            assertTrue(state.result!!.hasErrors)
            composeRule.onNodeWithText("置き換える").assertIsNotEnabled()
        }
    }

    @Test
    fun sharedPhotoCarriesTheInstructionsInsideTheImage() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            // 横向きに保存され、撮影時の向きが付いた写真
            val source = File(act.filesDir, "source.jpg")
            Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).run {
                eraseColor(Color.BLUE)
                FileOutputStream(source).use { compress(Bitmap.CompressFormat.JPEG, 95, it) }
            }
            ExifInterface(source.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }

            val file = act.writePhotoWithPrompt(Uri.fromFile(source))

            val out = BitmapFactory.decodeFile(file.path)
            file.copyTo(File("build/reports/photo-import-share.jpg"), overwrite = true)
            assertEquals("写真は起こして幅いっぱいに載る", 900, out.width)
            val top = out.height - 1200
            assertTrue("写真の上に指示文の分だけ余白がある: $top", top > 300)
            assertTrue(Color.blue(out.getPixel(450, top + 600)) > 200 && Color.red(out.getPixel(450, top + 600)) < 60)
            val dark = (0 until top).count { y -> (0 until 900 step 3).any { x -> Color.luminance(out.getPixel(x, y)) < 0.2f } }
            assertTrue("余白に文字が書いてある: $dark", dark > 100)

            val shared = Uri.parse("content://com.jpaver.trianglelist.fileprovider/files/photo_import_share.jpg")
            val chooser = act.photoShareIntent(shared)
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            @Suppress("DEPRECATION")
            val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertEquals(Intent.ACTION_SEND, target.action)
            assertNull(target.`package`)
            @Suppress("DEPRECATION")
            assertEquals(shared, target.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            assertTrue(target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        }
    }
}
