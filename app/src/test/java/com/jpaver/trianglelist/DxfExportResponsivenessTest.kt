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

/**
 * ユーザーの操作どおりに「CSV を開く → DXF 保存 → ダイアログで OK → 保存先を選ぶ」を通し、
 * 保存先を選んだあと画面の処理 (メインスレッド) がどれだけ止まるかを測る。
 *
 * 7.76 では DXF の書き出し (自動割り付けと配置) を保存先が返ってきた処理の中でそのまま
 * 回していた。343 三角形の路線は PC でも約 28 秒かかり、スマホでは「アプリが応答しません」
 * (画面が約 5 秒止まると出る) になる (2026-12-12 ユーザー「ユーザーの手触りとか分析してみろ」)。
 * 書き出しは裏で回し、画面はすぐ操作に戻ること。
 */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [DxfExportResponsivenessTest.TestFileProvider::class])
class DxfExportResponsivenessTest {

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


    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    /** 1 本の路線: 三角形を交互に B 辺・C 辺へつなぐ (実際の路線と同じ帯状)。 */
    private fun routeCsv(count: Int): String = buildString {
        append("koujiname, 応答性テスト\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1\n")
        append("1, 3.0, 4.0, 3.5, -1, -1\n")
        for (n in 2..count) {
            // 親の B 辺 (長さ 4.0) と C 辺 (長さ 3.5) へ交互につなぐ。子の A 辺 = つなぐ辺の長さ
            if (n % 2 == 0) append("$n, 4.0, 3.5, 3.0, ${n - 1}, 1\n")
            else append("$n, 3.5, 3.0, 4.0, ${n - 1}, 2\n")
        }
    }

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

    @Test
    fun DXFを見るとき画面が止まらず完成後に開く() {
        val csv = File(context.cacheDir, "view.csv").apply {
            writeBytes(File("src/test/resources/route-case2.csv").readBytes())
        }
        grantPermissions()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                openCsv(activity, csv)
                val shadow = shadowOf(activity)
                val start = System.nanoTime()
                activity.fab_dxfview.performClick()
                if ((ShadowDialog.getLatestDialog() as? AlertDialog)?.listView != null) pressOk()
                assertTrue("クリック処理中にビューアまで開いた", nextScreen(shadow) == null)
                val ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
                var chooser: Intent? = null
                waitFor(180_000) {
                    if (chooser == null) chooser = nextScreen(shadow)?.intent
                    chooser != null
                }
                assertTrue("ビューアが開かない", chooser?.action == Intent.ACTION_CHOOSER)
                val file = File(activity.filesDir, activity.PRIVATE_FILENAME_DXF)
                assertTrue(file.readText(charset("windows-31j")).trimEnd().endsWith("EOF"))
                assertTrue("DXF 閲覧で画面が $ms ms 止まった", ms < 2000)
            }
        }
    }

    @Test
    fun DXF閲覧の書き出し失敗を知らせて開かない() {
        val csv = File(context.cacheDir, "view.csv").apply { writeText(routeCsv(10), charset("windows-31j")) }
        grantPermissions()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                openCsv(activity, csv)
                check(File(activity.filesDir, activity.PRIVATE_FILENAME_DXF).mkdir())
                activity.fab_dxfview.performClick()
                idleMain()
                val expected = activity.getString(R.string.dxf_export_failed, "").trimEnd(' ', ':', '：')
                fun failed() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
                    ?.findViewById<android.widget.TextView>(android.R.id.message)?.text?.contains(expected) == true
                waitFor(5000) { failed() }
                assertTrue("閲覧失敗のダイアログが出ない", failed())
                assertTrue(nextScreen(shadowOf(activity)) == null)
            }
        }
    }

    /** CSV を開き、DXF 保存のダイアログをすべて OK して、保存先を返すまでを通す。保存先を返した後の時間 (ms) を返す。 */
    private fun openAndSave(activity: MainActivity, csv: File, out: File): Long {
        openCsv(activity, csv)
        val shadow = shadowOf(activity)
        activity.onOptionsItemSelected(RoboMenuItem(R.id.action_save_dxf))
        var save = nextScreen(shadow)
        var presses = 0
        while (save == null && presses < 5 && pressOk()) {
            presses++
            save = nextScreen(shadow)
        }
        checkNotNull(save) { "保存先の選択画面が開かない (OK を $presses 回押した)" }
        val start = System.nanoTime()
        shadow.receiveResult(save.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(out)))
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
    }

    private fun waitFor(timeoutMs: Long, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            Thread.sleep(50)
        }
    }

    private fun grantPermissions() = shadowOf(context as android.app.Application).grantPermissions(
        android.Manifest.permission.READ_EXTERNAL_STORAGE, "android.permission.READ_USER_DICTIONARY",
    )

    @Test
    fun DXF保存で保存先を選んだあと画面が止まらない() {
        val dir = File(context.cacheDir, "responsiveness").apply { mkdirs() }
        // 実例を伏せた 139 三角形の路線 (common の route-cases/case2 と同じ)。PC で約 5 秒
        val csv = File(dir, "route.csv").apply {
            writeBytes(File("src/test/resources/route-case2.csv").readBytes())
        }
        val out = File(dir, "route.dxf").apply { delete(); createNewFile() }
        grantPermissions()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val blockedMs = openAndSave(activity, csv, out)
                println("DXF export blocked main thread for $blockedMs ms")
                waitFor(180_000) { out.readText(charset("windows-31j")).trimEnd().endsWith("EOF") }
                val text = out.readText(charset("windows-31j"))
                assertTrue("DXF が書き出されていない (${text.length} 文字)", text.trimEnd().endsWith("EOF"))
                // 書き出しを画面の処理で回すと 139 三角形で 5 秒以上止まる (7.76 は 5113 ms)。ダイアログの用意などは
                // PC の負荷で 200〜1000 ms 揺れるので、線は書き出し本体を回したかどうかが分かれる 2 秒に置く
                assertTrue("保存先を選んだあと画面が $blockedMs ms 止まった (2000 ms 未満であること)", blockedMs < 2000)
                // 書き出しが終わったことを知らせる (エミュレータでダイアログが黙って消えるだけだった、2026-12-12)
                waitFor(10_000) { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == activity.getString(R.string.dxf_saved) }
                val toast = org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
                assertTrue("書き出しが終わっても知らせが出ない (Toast: $toast)", toast == activity.getString(R.string.dxf_saved))
            }
        }
    }

    @Test
    fun DXF保存に失敗してもアプリは落ちず失敗を知らせる() {
        // 7.76 は保存処理が IOException と SecurityException しか捕まえず、割り付けの例外 (120 三角形の
        // 帯状の路線で IllegalStateException) でアプリが落ちた。どの失敗でも落ちずに理由を出すこと。
        // ここでは書き込めない保存先 (フォルダ) を渡して、書き出しの途中で必ず失敗させる
        val dir = File(context.cacheDir, "failure").apply { mkdirs() }
        val csv = File(dir, "route.csv").apply { writeText(routeCsv(10), charset("windows-31j")) }
        val out = File(dir, "not-a-file").apply { deleteRecursively(); mkdirs() }
        grantPermissions()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val crash = runCatching { openAndSave(activity, csv, out) }.exceptionOrNull()
                assertTrue("保存でアプリが落ちる: $crash", crash == null)
                val expected = activity.getString(R.string.dxf_export_failed, "").trimEnd(' ', ':', '：')
                fun shown(): String? = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
                    ?.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString()
                waitFor(60_000) { shown()?.contains(expected) == true }
                assertTrue("失敗したことが画面に出ない (出ている文: ${shown()})", shown()?.contains(expected) == true)
            }
        }
    }
}
