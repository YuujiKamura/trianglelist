package com.jpaver.trianglelist

import android.app.Activity
import android.app.AlertDialog as PlatformAlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(shadows = [DxfExportResponsivenessTest.TestFileProvider::class])
class DxfDocumentTest {
    @Test
    fun 共有用URI生成でも同期の書き出しをしない() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val target = File(activity.filesDir, "unwritable.dxf")
                check(target.mkdir())
                activity.makeShareUrisForTest(listOf(target.name))
                val dialog = ShadowDialog.getLatestDialog()
                val message = dialog?.findViewById<android.widget.TextView>(android.R.id.message)
                assertTrue("共有の事前書き出しを通っていない", message?.text == activity.getString(R.string.dxf_exporting))
            }
        }
    }

    @Test
    fun 保存先が開けなければ失敗して空の文書を消す() {
        var deleted = false
        val error = runCatching {
            writeNewDxfDocument({ null }, { deleted = true }) { error("書き込み不可") }
        }.exceptionOrNull()
        assertTrue("null が成功扱い", error is java.io.IOException)
        assertTrue("空の文書が残る", deleted)
    }

    @Test
    fun 書き込み失敗後は閉じてから途中の文書を消す() {
        var closed = false
        var deleted = false
        val stream = object : java.io.ByteArrayOutputStream() {
            override fun close() { closed = true }
        }
        val failure = OutOfMemoryError("test")
        val error = runCatching {
            writeNewDxfDocument({ stream }, { deleted = closed }) { it.write(1); throw failure }
        }.exceptionOrNull()
        assertTrue(error === failure)
        assertTrue("途中の文書が残る", deleted)
    }
}

@RunWith(org.robolectric.ParameterizedRobolectricTestRunner::class)
@Config(shadows = [DxfExportResponsivenessTest.TestFileProvider::class])
class DxfExportResponsivenessTest(private val route: String, private val id: Int, private val mime: String?) {
    companion object {
        @JvmStatic
        @org.robolectric.ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun routes() = listOf(
            arrayOf<Any?>("保存", R.id.action_save_dxf, null),
            arrayOf<Any?>("共有", R.id.fab_share, "*/*"),
            arrayOf<Any?>("メール", R.id.action_send_mail, "message/rfc822"),
            arrayOf<Any?>("閲覧", R.id.fab_dxfview, "application/dxf"),
        )
    }


    // Windows では AndroidX が filesDir 以下の判定に使う "/" と実パスの区切りが異なる。
    @Implements(androidx.core.content.FileProvider::class)
    class TestFileProvider {
        companion object {
            @JvmStatic
            @Implementation
            fun getUriForFile(context: android.content.Context, authority: String, file: File): Uri {
                check(file.parentFile == context.filesDir)
                return Uri.parse("content://$authority/files/${file.name}")
            }
        }
    }

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    /** 次に開かれた画面 (権限の要求は飛ばす)。 */
    private fun nextScreen(shadow: org.robolectric.shadows.ShadowActivity): org.robolectric.shadows.ShadowActivity.IntentForResult? {
        while (true) {
            val next = shadow.nextStartedActivityForResult ?: return null
            if (next.intent.action != "android.content.pm.action.REQUEST_PERMISSIONS") return next
        }
    }

    /** 出ているダイアログの OK を押す (アプリの AlertDialog と標準の AlertDialog の両方)。 */
    private fun pressOk(): Boolean {
        idleMain()
        val dialog = ShadowDialog.getLatestDialog() ?: return false
        if (!dialog.isShowing) return false
        when (dialog) {
            is AlertDialog -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.performClick()
            is PlatformAlertDialog -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.performClick()
            else -> return false
        }
        idleMain()
        return true
    }

    private fun openCsv(activity: MainActivity, csv: File) {
        val shadow = shadowOf(activity)
        idleMain()
        activity.onOptionsItemSelected(RoboMenuItem(R.id.action_load_csv))
        val open = checkNotNull(nextScreen(shadow)) { "CSV の選択画面が開かない" }
        shadow.receiveResult(open.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(csv)))
        idleMain()
    }

    private fun waitFor(timeoutMs: Long, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done() && System.currentTimeMillis() < deadline) {
            val start = System.nanoTime()
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            val ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
            assertTrue("$route の処理中に画面が $ms ms 停止", ms < 2000)
            Thread.sleep(50)
        }
    }

    private fun grantPermissions() = shadowOf(context as android.app.Application).grantPermissions(
        android.Manifest.permission.READ_EXTERNAL_STORAGE, "android.permission.READ_USER_DICTIONARY",
    )

    @Test
    fun 画面を止めず完成後だけ通知または開く() = exercise(false)

    @Test
    fun 割り付け失敗を知らせて開かない() = exercise(true)

    private fun exercise(failure: Boolean) {
        val csv = File(context.cacheDir, "route.csv")
        if (failure) {
            // 単票に収まらない大きさの寸法文字で縮尺の上限に到達させる。
            csv.writeText("""
                koujiname, test
                rosenname, route
                gyousyaname, test
                zumennum, 1
                1, 3.0, 4.0, 3.5, -1, -1
                TextSizeMm, 500.0
            """.trimIndent(), charset("windows-31j"))
        } else csv.writeBytes(File("src/test/resources/route-case2.csv").readBytes())
        grantPermissions()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                openCsv(activity, csv)
                val out = File(context.cacheDir, "saved.dxf")
                val shadow = shadowOf(activity)
                startExport(activity, out)
                assertTrue("$route が同期で完了した", nextScreen(shadow) == null)
                assertTrue("$route の進捗が出ない: ${message()}", message() == activity.getString(R.string.dxf_exporting))
                val saved = activity.getString(R.string.dxf_saved)
                fun toasted() = org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == saved
                var chooser: Intent? = null
                waitFor(180_000) {
                    if (chooser == null) chooser = nextScreen(shadow)?.intent
                    chooser != null || toasted() || message()?.contains("DXF annotations") == true
                }
                if (failure) {
                    val expected = activity.getString(R.string.dxf_export_failed, "DXF annotations")
                    assertTrue("$route で割り付け失敗が出ない: ${message()}", message()?.startsWith(expected) == true)
                    assertTrue(chooser == null && !toasted())
                } else {
                    val file = if (mime == null) {
                        assertTrue(toasted())
                        out
                    } else {
                        assertTrue("$route が開かない: ${message()}", chooser?.action == Intent.ACTION_CHOOSER)
                        @Suppress("DEPRECATION")
                        val intent = chooser?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        assertTrue(intent?.type == mime)
                        File(activity.filesDir, if (intent?.action == Intent.ACTION_VIEW) activity.PRIVATE_FILENAME_DXF
                            else activity.shareFiles.single())
                    }
                    assertTrue(file.readText(charset("windows-31j")).trimEnd().endsWith("EOF"))
                }
            }
        }
    }

    private fun message() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
        ?.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString()

    private fun startExport(activity: MainActivity, out: File) {
        File(activity.filesDir, activity.SHAREFILENAME).writeText(
            activity.fileTypes.joinToString("\n") { (it == ".dxf").toString() }
        )
        val shadow = shadowOf(activity)
        var start = System.nanoTime()
        val button = activity.findViewById<android.view.View>(id)
        if (button != null) button.performClick() else activity.onOptionsItemSelected(RoboMenuItem(id))
        repeat(10) {
            val ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
            assertTrue("$route で画面が $ms ms 停止", ms < 2000)
            if (message() == activity.getString(R.string.dxf_exporting)) return
            start = System.nanoTime()
            val screen = nextScreen(shadow)
            if (screen != null) {
                check(screen.intent.action == Intent.ACTION_CREATE_DOCUMENT)
                out.createNewFile()
                shadow.receiveResult(screen.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(out)))
            } else check(pressOk()) { "$route の書き出しが始まらない: ${message()}" }
        }
        error("$route のダイアログが閉じない")
    }
}
