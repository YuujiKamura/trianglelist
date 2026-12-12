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
class DxfExportResponsivenessTest {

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

    /** CSV を開き、DXF 保存のダイアログをすべて OK して、保存先を返すまでを通す。保存先を返した後の時間 (ms) を返す。 */
    private fun openAndSave(activity: MainActivity, csv: File, out: File): Long {
        val shadow = shadowOf(activity)
        idleMain()
        activity.onOptionsItemSelected(RoboMenuItem(R.id.action_load_csv))
        val open = checkNotNull(nextScreen(shadow)) { "CSV の選択画面が開かない" }
        shadow.receiveResult(open.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(csv)))
        idleMain()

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
