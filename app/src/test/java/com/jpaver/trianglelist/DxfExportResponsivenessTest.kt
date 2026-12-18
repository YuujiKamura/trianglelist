package com.jpaver.trianglelist

import android.app.Activity
import android.app.AlertDialog as PlatformAlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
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
                assertTrue("共有の事前書き出しを通っていない", message?.text == activity.getString(R.string.drawing_exporting, "DXF"))
            }
        }
    }
}

@RunWith(org.robolectric.ParameterizedRobolectricTestRunner::class)
@Config(shadows = [DxfExportResponsivenessTest.TestFileProvider::class])
class DxfExportResponsivenessTest(private val route: String, private val action: Int, private val mime: String?, private val format: String) {
    companion object {
        @JvmStatic
        @org.robolectric.ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun routes() = listOf(
            // 図面出力ダイアログのボタン (文字列リソース) ごとに確かめる。メールは共有の送り先の 1 つ。
            arrayOf<Any?>("保存", R.string.paper_output_save, null, "DXF"),
            arrayOf<Any?>("共有", R.string.paper_output_share, "*/*", "DXF"),
            arrayOf<Any?>("SFC保存", R.string.paper_output_save, null, "SFC"),
            arrayOf<Any?>("SFC共有", R.string.paper_output_share, "*/*", "SFC"),
            arrayOf<Any?>("同時共有", R.string.paper_output_share, "*/*", "DXF+SFC"),
            arrayOf<Any?>("閲覧", R.string.paper_output_view, "application/dxf", "DXF"),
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

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)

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
        val native = when (dialog) {
            is AlertDialog -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            is PlatformAlertDialog -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            else -> return false
        }
        if (native != null && native.visibility == android.view.View.VISIBLE) native.performClick()
        else if (!clickComposeButton(dialog.window?.decorView ?: return false, "OK")) return false
        idleMain()
        return true
    }

    private fun composeDialogShown(): Boolean {
        val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } ?: return false
        fun has(v: android.view.View): Boolean = v is androidx.compose.ui.platform.ViewRootForTest ||
            (v is android.view.ViewGroup && (0 until v.childCount).any { has(v.getChildAt(it)) })
        return dialog.window?.decorView?.let(::has) == true
    }

    /** 共有ファイル形式のダイアログは Compose で描くので、ボタンはセマンティクスの OnClick で押す。 */
    private fun clickComposeButton(root: android.view.View, label: String): Boolean {
        fun find(v: android.view.View): androidx.compose.ui.platform.ViewRootForTest? = when {
            v is androidx.compose.ui.platform.ViewRootForTest -> v
            v is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        val owner = find(root)?.semanticsOwner ?: return false
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode): Sequence<androidx.compose.ui.semantics.SemanticsNode> =
            sequenceOf(n) + n.children.asSequence().flatMap { walk(it) }
        val ok = walk(owner.rootSemanticsNode).firstOrNull { node ->
            val text = androidx.compose.ui.semantics.SemanticsProperties.Text
            (text in node.config && node.config[text].any { it.text == label }) &&
                androidx.compose.ui.semantics.SemanticsActions.OnClick in node.config
        } ?: return false
        return ok.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke() == true
    }

    private fun openCsv(activity: MainActivity, csv: File) {
        val shadow = shadowOf(activity)
        idleMain()
        activity.onOptionsItemSelected(RoboMenuItem(R.id.action_load_csv))
        val open = checkNotNull(nextScreen(shadow)) { "CSV の選択画面が開かない" }
        shadow.receiveResult(open.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(csv)))
        idleMain()
        activity.autoLayoutPassStore = AutoLayoutPassStore(
            activity.getSharedPreferences("resp_${System.nanoTime()}", android.content.Context.MODE_PRIVATE),
            isFullEdition = true,
        )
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
    @Config(qualifiers = "ja-rJP")
    fun 画面を止めず完成後だけ通知または開く() = exercise(false)

    @Test
    fun 書き出し失敗を知らせて開かない() = exercise(true)

    private fun checkTitles(activity: MainActivity, text: String) {
        val byOwner = mutableMapOf<String, MutableList<String>>()
        val modelLabels = mutableListOf<String>()
        var record = mutableMapOf<Int, String>()
        for ((code, value) in text.lineSequence().chunked(2).filter { it.size == 2 }) {
            val key = code.trim().toInt()
            if (key == 0) {
                if (record[0] == "TEXT") {
                    if (record[67] == "1") {
                        byOwner.getOrPut(record.getValue(330)) { mutableListOf() }.add(record.getValue(1))
                    } else {
                        modelLabels.add(record.getValue(1))
                    }
                }
                record = mutableMapOf()
            }
            record[key] = value.trim()
        }
        val required = listOf("試験工事", "試験路線", "試験施工者") +
            listOf(R.string.tenkai_title, R.string.tenkai_koujimei, R.string.tenkai_zumenmei,
                R.string.tenkai_rosenmei, R.string.tenkai_syukusyaku, R.string.tenkai_zuban,
                R.string.tenkai_sekousya, R.string.tenkai_sakuseibi).map { activity.getString(it).trim() }
        assertTrue(byOwner.size > 1)
        for (page in 1..byOwner.size) {
            assertTrue(byOwner.values.count { "$page/${byOwner.size}" in it } == 1)
        }
        assertTrue(byOwner.values.count { "割付図" in it } == 1)
        for (title in required) {
            assertTrue("Missing shared $title in Model Space", title in modelLabels || byOwner.values.any { title in it })
        }
        for ((owner, labels) in byOwner) {
            assertTrue("Missing scale on $owner", labels.any { (it.startsWith("1/") && "(" in it) || it == "図示" })
        }
    }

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
        } else {
            val charset = charset("windows-31j")
            val source = File("src/test/resources/route-case2.csv").readLines(charset)
            val names = listOf("koujiname, 試験工事", "rosenname, 試験路線", "gyousyaname, 試験施工者")
            csv.writeText((names + source.drop(3)).joinToString("\n"), charset)
        }
        grantPermissions()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                openCsv(activity, csv)
                val out = File(context.cacheDir, "saved.${format.lowercase()}")
                if (failure && format == "SFC") {
                    // SFC には DXF の割り付け上限がない。保存先と同名のディレクトリで失敗させる。
                    val today = java.time.LocalDate.now()
                    val dest = if (mime == null) out else File(activity.filesDir, "${today.monthValue}.${today.dayOfMonth} route.sfc")
                    check(dest.mkdir())
                }
                val shadow = shadowOf(activity)
                startExport(activity, out)
                assertTrue("$route が同期で完了した", nextScreen(shadow) == null)
                assertTrue("$route の進捗が出ない: ${message()}", progressShown(activity))
                val saved = activity.getString(R.string.drawing_saved, format)
                val expected = activity.getString(R.string.drawing_export_failed, format.substringBefore("+"), "")
                fun toasted() = org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == saved
                var chooser: Intent? = null
                waitFor(180_000) {
                    if (route == "閲覧" && !failure && chooser == null) {
                        val dialog = ShadowDialog.getLatestDialog() as? AlertDialog
                        val list = dialog?.takeIf { it.isShowing }?.listView
                        if (list != null && list.count > 1) {
                            val count = list.count - 1
                            for (page in 1..count) {
                                val file = File(activity.filesDir, "preview-paper-mm-$page.dxf")
                                val content = file.readText(charset("windows-31j"))
                                assertTrue(content.trimEnd().endsWith("EOF"))
                                assertTrue(content.contains("\n$page/$count\n"))
                                assertTrue(content.contains("\nLINE\n"))
                                assertTrue(!content.contains("\nVIEWPORT\n"))
                            }
                            list.performItemClick(null, count - 1, (count - 1).toLong())
                        }
                    }
                    if (chooser == null) chooser = nextScreen(shadow)?.intent
                    chooser != null || toasted() || message()?.startsWith(expected) == true
                }
                if (failure) {
                    if (format != "SFC") assertTrue(message()?.contains("DXF annotations") == true)
                    assertTrue("$route で割り付け失敗が出ない: ${message()}", message()?.startsWith(expected) == true)
                    assertTrue(chooser == null && !toasted())
                } else {
                    val files = if (mime == null) {
                        assertTrue(toasted())
                        listOf(out)
                    } else {
                        assertTrue("$route が開かない: ${message()}", chooser?.action == Intent.ACTION_CHOOSER)
                        @Suppress("DEPRECATION")
                        val intent = chooser?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        assertTrue(intent?.type == mime)
                        if (intent?.action == Intent.ACTION_VIEW) listOf(File(activity.filesDir, activity.PRIVATE_FILENAME_DXF))
                        else activity.shareFiles.map { File(activity.filesDir, it) }
                    }
                    assertTrue(files.map { it.extension.uppercase() } == format.split("+"))
                    files.forEach { file ->
                        val end = if (file.extension == "sfc") "END-ISO-10303-21;" else "EOF"
                        val text = file.readText(charset("windows-31j"))
                        assertTrue(text.trimEnd().endsWith(end))
                        if (file.extension == "dxf") {
                            if (mime == null) file.copyTo(File("build/title-preview.dxf"), overwrite = true)
                            checkTitles(activity, text)
                        }
                    }
                }
            }
        }
    }

    /**
     * 書き出し中に画面が作り直されても (ダークモード切替・言語変更・分割画面など) 落ちない。
     * 作り直しで書き出しはキャンセルされるが、書き終えた文書は残す。
     */
    @Test
    fun 書き出し中に画面を作り直しても落ちない() {
        val csv = File(context.cacheDir, "route.csv")
        csv.writeBytes(File("src/test/resources/route-case2.csv").readBytes())
        grantPermissions()
        val uncaught = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val mainThread = Thread.currentThread()
        val oldThread = mainThread.uncaughtExceptionHandler
        val oldDefault = Thread.getDefaultUncaughtExceptionHandler()
        val record = Thread.UncaughtExceptionHandler { _, e -> uncaught += e }
        mainThread.uncaughtExceptionHandler = record
        Thread.setDefaultUncaughtExceptionHandler(record)
        val app = context as android.app.Application
        val closeLeakedWindows = ClosesLeakedWindowsOnDestroy()
        app.registerActivityLifecycleCallbacks(closeLeakedWindows)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var written: File
                lateinit var progressDialog: android.app.Dialog
                scenario.onActivity { activity ->
                    openCsv(activity, csv)
                    val out = File(context.cacheDir, "saved.${format.lowercase()}")
                    startExport(activity, out)
                    progressDialog = ShadowDialog.getShownDialogs().last {
                        it.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString() == progressText(activity)
                    }
                    assertTrue("$route の書き出しが作り直しの前に終わった", progressDialog.isShowing)
                    val first = format.substringBefore("+").lowercase()
                    written = when {
                        mime == null -> out
                        mime == "application/dxf" -> File(activity.filesDir, activity.PRIVATE_FILENAME_DXF)
                        else -> File(activity.filesDir, activity.shareFiles.first { it.endsWith(".$first") })
                    }
                }
                // 進捗表示は変換スレッドがファイルを開く前に出る。
                val openedBeforeRecreation = written.isFile
                scenario.recreate()
                val end = if (written.extension == "sfc") "END-ISO-10303-21;" else "EOF"
                fun finished() = written.isFile && written.readText(charset("windows-31j")).trimEnd().endsWith(end)
                try {
                    waitFor(180_000) {
                        finished() || uncaught.isNotEmpty() || (!openedBeforeRecreation && !written.exists())
                    }
                    // 裏の書き出しが戻ってきた後の finally まで流す。
                    repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS); Thread.sleep(20) }
                } catch (e: Throwable) {
                    uncaught += e
                }
                assertTrue("$route で作り直し後に落ちた: ${uncaught.map { it.toString() }}", uncaught.isEmpty())
                assertTrue("$route の出力が途中の状態で残った、または開いた文書が失われた",
                    finished() || (!openedBeforeRecreation && !written.exists()))
                assertTrue("$route の進捗表示が残っている", !progressDialog.isShowing)
            }
        } finally {
            app.unregisterActivityLifecycleCallbacks(closeLeakedWindows)
            mainThread.uncaughtExceptionHandler = oldThread
            Thread.setDefaultUncaughtExceptionHandler(oldDefault)
        }
    }

    /**
     * 端末では Activity の破棄時に WindowManagerGlobal.closeAll が、閉じ忘れたダイアログの窓を
     * WindowManager から外す (WindowLeaked)。Dialog 側は表示中のまま残るので、後の dismiss は
     * IllegalArgumentException を投げる。Robolectric はこれをしないので、破棄の通知で同じことをする。
     */
    private class ClosesLeakedWindowsOnDestroy : android.app.Application.ActivityLifecycleCallbacks {
        override fun onActivityDestroyed(activity: Activity) {
            ShadowDialog.getShownDialogs().filter { it.isShowing && ownerOf(it) === activity }.forEach {
                val decor = checkNotNull(it.window).decorView
                if (decor.isAttachedToWindow) it.window!!.windowManager.removeViewImmediate(decor)
            }
        }

        private fun ownerOf(dialog: android.app.Dialog): Activity? {
            var c: android.content.Context? = dialog.context
            while (c is android.content.ContextWrapper) {
                if (c is Activity) return c
                c = c.baseContext
            }
            return null
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
    }

    private fun progressText(activity: MainActivity) =
        activity.getString(R.string.drawing_exporting, format.substringBefore("+"))

    /** 書き出し中の表示が一度でも出たか。SFC は失敗が速く、見る前に失敗の表示へ替わることがある。 */
    private fun progressShown(activity: MainActivity) = ShadowDialog.getShownDialogs().any {
        it.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString() == progressText(activity)
    }

    private fun message() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
        ?.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString()

    private fun startExport(activity: MainActivity, out: File) {
        File(activity.filesDir, activity.SHAREFILENAME).writeText(
            activity.fileTypes.joinToString("\n") { (it.substring(1).uppercase() in format.split("+")).toString() }
        )
        val shadow = shadowOf(activity)
        // 入口は画面左の出力ボタン 1 つ。図面出力ダイアログがすぐ出るので、そのボタンを押す。
        val button = activity.findViewById<android.view.View>(R.id.fab_output)
        fun <T> checkResponsive(action: () -> T): T {
            val start = System.nanoTime()
            val result = action()
            val ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
            assertTrue("$route で画面が $ms ms 停止", ms < 2000)
            return result
        }
        val label = activity.getString(action)
        // 図面出力ダイアログは Compose で描く。Robolectric では Compose の初回だけ数秒かかるので、
        // 同じ画面を単体で一度出して閉じ、温めてから計測する。
        run {
            val warm = AlertDialog.Builder(activity).create()
            val form = com.jpaver.trianglelist.datamanager.PaperOutputForm("1", false, "", "", "", "1/1", null)
            warm.setView(com.jpaver.trianglelist.preview.createPaperOutputView(
                context = activity, state = com.jpaver.trianglelist.preview.PaperOutputState(form, setOf("DXF")).apply { pages = emptyList() },
                strings = com.jpaver.trianglelist.preview.PaperOutputStrings(),
                onFormChange = {}, onView = {}, onShare = {}, onSave = {}, onCancel = {},
            ))
            warm.window?.decorView?.let { decor ->
                decor.setViewTreeLifecycleOwner(activity)
                decor.setViewTreeSavedStateRegistryOwner(activity)
            }
            warm.show(); idleMain()
            warm.dismiss(); idleMain()
        }
        fun pressOutputButton(): Boolean {
            idleMain()
            val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } ?: return false
            val root = dialog.window?.decorView ?: return false
            // 関門で作った紙面を保持していると書き出しはすぐ終わる。押した時の関門が紙面を作り直して保持するので、
            // 保持そのものを止めて、書き出しが紙面を作り直す重い場合を測る
            // (画面を止めないこと・書き出し中の作り直しで落ちないことを見るため)。
            activity.paperLayouts.invalidate()
            activity.paperLayouts.capacity = 0
            return checkResponsive { clickComposeButton(root, label) }.also { if (it) idleMain() }
        }
        checkResponsive { check(button.performClick()) }
        val preparingPreview = activity.getString(R.string.drawing_preparing_preview)
        repeat(10) {
            // 失敗の表示を確認ダイアログと取り違えて OK で閉じない
            if (progressShown(activity)) return
            if (message() == preparingPreview) {
                waitFor(30_000) { message() != preparingPreview }
                check(message() != preparingPreview) { "$route の紙面プレビューの準備が完了しない" }
                // 関門を通るとそのまま書き出しが始まるので、書き出し中の表示から見直す
                return@repeat
            }
            val screen = nextScreen(shadow)
            if (screen != null) {
                check(screen.intent.action == Intent.ACTION_CREATE_DOCUMENT)
                out.createNewFile()
                checkResponsive {
                    shadow.receiveResult(screen.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(out)))
                }
            } else check(pressOutputButton() || checkResponsive { pressOk() }) { "$route の書き出しが始まらない: ${message()}" }
        }
        error("$route のダイアログが閉じない")
    }
}
