package com.jpaver.trianglelist

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import android.view.View
import android.widget.EditText
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelArrangePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
class AutoLayoutPassFlowRobolectricTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private fun waitForDialog(predicate: (AlertDialog) -> Boolean): AlertDialog {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
            val d = ShadowAlertDialog.getLatestDialog() as? AlertDialog
            if (d != null && d.isShowing && predicate(d)) return d
            Thread.sleep(20)
        }
        val latest = ShadowAlertDialog.getLatestDialog() as? AlertDialog
        throw AssertionError("Expected dialog did not appear; latest=${latest?.let { shadowOf(it).title }} showing=${latest?.isShowing}")
    }

    /**
     * 図面出力ダイアログ (連続の質問はなく、開くとすぐ入力と形式が並ぶ) で保存を押す。
     * 押した時の値で関門を通るので、パスが無ければ続いて比較が出る。
     */
    private fun answerGateQuestions(act: MainActivity) {
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(act.getString(R.string.paper_output_save)).performClick()
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    /** 関門のあと保存先の選択画面 (CREATE_DOCUMENT) が開いたか。 */
    private fun saveScreenOpened(act: MainActivity): Boolean {
        val shadow = shadowOf(act)
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
            while (true) {
                val next = shadow.nextStartedActivityForResult ?: break
                if (next.intent.action == Intent.ACTION_CREATE_DOCUMENT) return true
            }
            Thread.sleep(20)
        }
        return false
    }

    /** 操作の前の自動配置の設定。課金の操作でこれが変わらないことを確かめる。 */
    private var arrangeBefore = true

    private fun setupFreeUserWithSplitRoute(activity: MainActivity, arrange: Boolean = true) {
        val prefs = activity.getSharedPreferences("flow_test_${System.nanoTime()}", Context.MODE_PRIVATE)
        activity.autoLayoutPassStore = AutoLayoutPassStore(prefs, isFullEdition = false)
        activity.setAutoArrangeEnabled(arrange)
        arrangeBefore = arrange

        // 複数路線バンドに分かれ、フリー(1枚1路線)とパス(複数バンド詰め込み)で差が出るデータを用意
        val list = TriangleList()
        for (i in 1..6) {
            list.add(Triangle(10f, 10f, 10f, PointXY(i * 30f, i * 30f), 0f))
        }
        activity.trianglelist = list
    }

    @Test
    fun freeSelection_keepsAutoArrangeSettingAndOpensExportDialog() {
        lateinit var preparing: android.app.Dialog
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                setupFreeUserWithSplitRoute(activity)
                activity.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf")
            }
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            answerGateQuestions(act)
            preparing = checkNotNull(ShadowDialog.getLatestDialog())
            assertTrue(preparing.isShowing)
            assertEquals(act.getString(R.string.drawing_preparing_preview),
                preparing.findViewById<android.widget.TextView>(android.R.id.message).text.toString())

            waitForCompare()
            assertFalse(preparing.isShowing)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("btn_primary_action")
                .assertTextContains(
                    InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.autolayout_action_free)
                )
                .performClick()
            assertTrue("無料版を選んだあと保存先の選択が開かない", saveScreenOpened(act))
            // 関門を通ったら、編集画面の文字サイズと配置は紙面と同じ (段階 3)
            val layout = checkNotNull(act.paperLayoutOfGate())
            assertEquals(layout.screenTextSize, act.screenTextScale(), 1e-4f)
            for ((num, p) in layout.placements) {
                val t = act.trianglelist.getBy(num)
                val mine = com.jpaver.trianglelist.datamanager.LabelPlacement.of(t)
                assertEquals("三角形 $num の寸法の配置が紙面と違う", listOf(p.horizontal, p.vertical, p.lift, p.slide, p.autoFlipped),
                    listOf(mine.horizontal, mine.vertical, mine.lift, mine.slide, mine.autoFlipped))
            }
            // 無料版とパス版の差は1枚に置ける切り身の数だけ。自動配置の設定は課金で切り替えない (2026-12-18)
            assertEquals(arrangeBefore, LabelArrangePolicy.enabled)
            // 関門を通ったので、図面を変えなければ別の形式でも質問を挟まずに保存先の選択へ進む
            scenario.onActivity { it.launchIntentBasedOnFileType("SFC", "*/*", ".sfc") }
            assertTrue("関門を通ったのに SFC で質問をやり直した", saveScreenOpened(act))
            assertEquals("関門のあと紙面を作り直した", 2, act.paperLayouts.computed)
            // 図面を変えると関門を通り直す
            scenario.onActivity {
                it.trianglelist.add(Triangle(10f, 10f, 10f, PointXY(300f, 300f), 0f))
                it.launchIntentBasedOnFileType("SFC", "*/*", ".sfc")
            }
            assertNull(act.passedPaperGate())
            assertNotNull("図面を変えたのに図面出力ダイアログを出さずに保存へ進んだ", act.paperOutputState)
        }
    }

    /** 画面の出力ボタンで図面出力ダイアログを開き、紙面のページができるまで待つ (関門はまだ通らない)。 */
    private fun openOutputDialogAsFree(scenario: ActivityScenario<MainActivity>, formats: Set<String>): MainActivity {
        lateinit var act: MainActivity
        scenario.onActivity { activity ->
            act = activity
            setupFreeUserWithSplitRoute(activity)
            java.io.File(activity.filesDir, activity.SHAREFILENAME).writeText(
                activity.fileTypes.joinToString("\n") { (it.removePrefix(".").uppercase() in formats).toString() })
            assertTrue(activity.findViewById<View>(R.id.fab_output).performClick())
        }
        waitForPages()
        return act
    }

    private fun waitForPages() {
        val deadline = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (runCatching { composeTestRule.onNodeWithTag("paper_output_page").assertExists() }.isSuccess) break
            Thread.sleep(50)
        }
        composeTestRule.onNodeWithTag("paper_output_page").assertExists()
    }

    /** 無料版とパス版の比較が出るまで待つ。 */
    private fun waitForCompare() {
        val deadline = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (runCatching { composeTestRule.onNodeWithTag("btn_primary_action").assertExists() }.isSuccess) break
            Thread.sleep(50)
        }
        composeTestRule.onNodeWithTag("btn_primary_action").assertExists()
        composeTestRule.waitForIdle()
    }

    /** 比較で無料版を選ぶ (比較が出るまで待つ)。 */
    private fun chooseFree() {
        val deadline = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (runCatching { composeTestRule.onNodeWithTag("btn_primary_action").performClick() }.isSuccess) break
            Thread.sleep(50)
        }
        composeTestRule.waitForIdle()
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    /** 次に開いた保存先の選択画面 (CREATE_DOCUMENT) の題 (ファイル名)。 */
    private fun nextSaveScreen(act: MainActivity): Intent? {
        val shadow = shadowOf(act)
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
            while (true) {
                val next = shadow.nextStartedActivityForResult ?: break
                if (next.intent.action == Intent.ACTION_CREATE_DOCUMENT) return next.intent
            }
            Thread.sleep(20)
        }
        return null
    }

    /** 図面出力ダイアログで複数の形式を選んで保存すると、形式ごとに保存先の選択を順に開く。 */
    @Test
    fun outputDialog_savesEachSelectedFormatInTurn() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialogAsFree(scenario, setOf("DXF", "SFC"))
            composeTestRule.onNodeWithText(act.getString(R.string.paper_output_save)).performClick()
            chooseFree()
            val first = checkNotNull(nextSaveScreen(act)) { "保存先の選択が開かない" }
            assertTrue(first.getStringExtra(Intent.EXTRA_TITLE)!!.endsWith(".dxf"))
            val out = java.io.File(act.cacheDir, "first.dxf").apply { createNewFile() }
            scenario.onActivity {
                shadowOf(it).receiveResult(first, android.app.Activity.RESULT_OK, Intent().setData(Uri.fromFile(out)))
            }
            val second = checkNotNull(nextSaveScreen(act)) { "2 つ目の形式の保存先の選択が開かない" }
            assertTrue(second.getStringExtra(Intent.EXTRA_TITLE)!!.endsWith(".sfc"))
        }
    }

    /**
     * 図面を直して関門を通り直しても、紙面の文字 mm は前に決めた値のまま。
     * 関門のあと画面の文字を紙面に合わせるので、画面から求め直すと縮尺の違う路線で文字が変わってしまう。
     */
    @Test
    fun passingTheGateAgain_keepsThePaperTextSize() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialogAsFree(scenario, setOf("DXF"))
            answerGateQuestions(act)
            chooseFree()
            assertNotNull("保存先の選択が開かない", nextSaveScreen(act))
            val decided = checkNotNull(act.passedPaperGate()).textSizeMm
            assertNotNull(decided)
            // 図面を直すと関門を通り直す
            scenario.onActivity {
                it.trianglelist.add(Triangle(10f, 10f, 10f, PointXY(300f, 300f), 0f))
                assertNull(it.passedPaperGate())
                it.openPaperOutput()
            }
            answerGateQuestions(act)
            val deadline = System.currentTimeMillis() + 30_000L
            while (act.passedPaperGate() == null && System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
                runCatching { composeTestRule.onNodeWithTag("btn_primary_action").performClick() }
                Thread.sleep(50)
            }
            assertEquals(decided!!, checkNotNull(act.passedPaperGate()).textSizeMm!!, 1e-4f)
        }
    }

    /**
     * 開始番号・逆順・図面名は図面出力ダイアログ 1 枚で入れ、保存を押した時の値で紙面を作る
     * (2026-12-18 ユーザー「図面出力時のインプットフォーム群も、一覧にまとめたい」)。
     */
    @Test
    fun outputForm_valuesGoIntoThePaper() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialogAsFree(scenario, setOf("DXF"))
            composeTestRule.onNodeWithTag("paper_output_start").performTextReplacement("5")
            composeTestRule.onNodeWithText(act.getString(R.string.paper_output_reverse_label)).performClick()
            composeTestRule.onNodeWithTag("paper_output_project").performTextReplacement("出力フォーム工事")
            composeTestRule.onNodeWithTag("paper_output_route").performTextReplacement("出力フォーム路線")
            answerGateQuestions(act)
            chooseFree()
            val save = checkNotNull(nextSaveScreen(act)) { "保存先の選択が開かない" }
            val p = checkNotNull(act.passedPaperGate())
            assertEquals(5, p.startNumber)
            assertTrue(p.reverse)
            val dxf = checkNotNull(act.paperLayoutOfGate()).dxf
            assertTrue("工事名が紙面に出ない", "出力フォーム工事" in dxf)
            assertTrue("路線名が紙面に出ない", "出力フォーム路線" in dxf)
            // 路線名は編集画面の路線名欄とファイル名にも出る
            assertTrue(save.getStringExtra(Intent.EXTRA_TITLE)!!.contains("出力フォーム路線"))
            assertEquals("出力フォーム路線", act.findViewById<EditText>(R.id.rosenname).text.toString())
        }
    }

    /** 開始番号が正しくない間 (空・0) は 閲覧・共有・保存 を押せない。 */
    @Test
    fun outputForm_invalidStartNumberDisablesTheActions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialogAsFree(scenario, setOf("DXF"))
            val save = composeTestRule.onNodeWithText(act.getString(R.string.paper_output_save))
            save.assertIsEnabled()
            for (bad in listOf("", "0")) {
                composeTestRule.onNodeWithTag("paper_output_start").performTextReplacement(bad)
                save.assertIsNotEnabled()
                composeTestRule.onNodeWithText(act.getString(R.string.paper_output_share)).assertIsNotEnabled()
            }
            composeTestRule.onNodeWithTag("paper_output_start").performTextReplacement("2")
            save.assertIsEnabled()
        }
    }

    /** 値を変えると紙面のページを描き直すまで待つ (作成中の表示を経て、新しいページが出る)。 */
    private fun waitForRedraw(act: MainActivity) {
        val state = checkNotNull(act.paperOutputState)
        var cleared = false
        val deadline = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < deadline) {
            // 打ち終わりを待つ遅延 (500 ms) をメインルーパーの時計で進める
            ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (state.pages == null) cleared = true
            if (cleared && state.pages != null) return
            Thread.sleep(20)
        }
        throw AssertionError("紙面のページを描き直さない")
    }

    /**
     * 図面名と開始番号を変えた時は配置と割り付けを作り直さず、書き出しだけをやり直す
     * (2026-12-18 ユーザー「表題部の変更は切り離して、全体を再構成しなくて済むようにすれば早くなる」
     * 「開始番号の変更も差分で速くできないか」)。逆順など紙面に効く値を変えた時は作り直す。
     * 関門を通ったあと開始番号だけを変えても、比較を出し直さずに保存へ進む。
     */
    @Test
    fun outputForm_titlesAndStartNumberOnlyRewrite() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialogAsFree(scenario, setOf("DXF"))
            val before = act.paperLayouts.computed
            composeTestRule.onNodeWithTag("paper_output_project").performTextReplacement("別の工事")
            waitForRedraw(act)
            assertEquals("図面名を変えただけで紙面を作り直した", before, act.paperLayouts.computed)

            composeTestRule.onNodeWithTag("paper_output_start").performTextReplacement("7")
            waitForRedraw(act)
            assertEquals("開始番号を変えただけで紙面を作り直した", before, act.paperLayouts.computed)

            // 保存すると、変えた図面名と番号で紙面が書かれる (作り直しはパス版との比較の分だけ)
            answerGateQuestions(act)
            chooseFree()
            assertNotNull(nextSaveScreen(act))
            val dxf = checkNotNull(act.paperLayoutOfGate()).dxf.replace("\r\n", "\n")
            assertTrue("別の工事" in dxf)
            assertTrue("番号丸が 7 から始まらない", "\n1\n7\n" in dxf)
            assertEquals(7, checkNotNull(act.passedPaperGate()).startNumber)

            // 関門を通ったあと開始番号だけを変えて保存: 比較は出ず、そのまま保存先の選択へ
            scenario.onActivity { assertTrue(it.findViewById<View>(R.id.fab_output).performClick()) }
            waitForPages()
            val computed = act.paperLayouts.computed
            composeTestRule.onNodeWithTag("paper_output_start").performTextReplacement("9")
            waitForRedraw(act)
            composeTestRule.onNodeWithText(act.getString(R.string.paper_output_save)).performClick()
            assertNotNull("開始番号だけを変えたのに保存へ進まない", nextSaveScreen(act))
            assertEquals(9, checkNotNull(act.passedPaperGate()).startNumber)
            assertTrue("\n1\n9\n" in checkNotNull(act.paperLayoutOfGate()).dxf.replace("\r\n", "\n"))
            assertEquals("開始番号だけを変えて紙面を作り直した", computed, act.paperLayouts.computed)
        }
    }

    /** 逆順は番号の並びに合わせて控除の順も変えるので、紙面を作り直す。 */
    @Test
    fun outputForm_reverseRebuilds() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialogAsFree(scenario, setOf("DXF"))
            val before = act.paperLayouts.computed
            composeTestRule.onNodeWithText(act.getString(R.string.paper_output_reverse_label)).performClick()
            waitForRedraw(act)
            assertEquals("逆順を変えたのに紙面を作り直していない", before + 1, act.paperLayouts.computed)
        }
    }

    /** 同じ図面で比較プレビューを開き直しても、紙面レイアウトは作り直さない (無料版とパス版の 2 つだけ)。 */
    @Test
    fun reopeningPreview_reusesHeldPaperLayouts() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { activity ->
                act = activity
                setupFreeUserWithSplitRoute(activity)
                activity.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf")
            }
            answerGateQuestions(act)
            waitForCompare()
            assertEquals("最初のプレビューで無料版とパス版を作る", 2, act.paperLayouts.computed)
            // 比較と図面出力ダイアログを閉じて、同じ図面でもう一度
            scenario.onActivity { closeAllDialogs() }

            scenario.onActivity { it.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf") }
            answerGateQuestions(act)
            waitForCompare()
            assertEquals("開き直しで紙面レイアウトを作り直した", 2, act.paperLayouts.computed)
        }
    }

    private fun closeAllDialogs() {
        for (d in ShadowDialog.getShownDialogs()) if (d.isShowing) d.dismiss()
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    @Test
    fun passPurchaseCompletion_keepsAutoArrangeSettingAndResumesPendingExportDialog() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            var launchedProductId: String? = null
            scenario.onActivity { activity ->
                act = activity
                setupFreeUserWithSplitRoute(activity, arrange = false)
                activity.launchPassPurchase = { productId -> launchedProductId = productId }
                activity.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf")
            }
            answerGateQuestions(act)

            waitForCompare()
            val passDialog = checkNotNull(ShadowDialog.getLatestDialog())
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("tab_pass_edition").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("btn_primary_action").assertTextContains("30日間パス", substring = true)

            // 購入ボタン押下 → 決済シート起動後に購入完了コールバックが返った想定
            composeTestRule.onNodeWithTag("btn_primary_action").performClick()
            composeTestRule.waitForIdle()
            assertFalse(passDialog.isShowing)
            assertEquals(AutoLayoutPassStore.PRODUCT_30D, launchedProductId)

            act.autoLayoutPassStore.grantPass(AutoLayoutPassStore.PRODUCT_30D, "tok_flow_test")
            act.handlePassGranted()

            assertTrue("購入のあと保存先の選択に進まない", saveScreenOpened(act))
            assertEquals(false, act.passedPaperGate()?.singleBandPerSheet)
            // 無料版とパス版の差は1枚に置ける切り身の数だけ。自動配置の設定は課金で切り替えない (2026-12-18)
            assertEquals(arrangeBefore, LabelArrangePolicy.enabled)
            assertTrue(act.autoLayoutPassStore.hasActivePass())
        }
    }

    @Test
    fun purchaseError_clearsPendingExportSoLaterGrantDoesNotReopenStaleDialog() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { activity ->
                act = activity
                setupFreeUserWithSplitRoute(activity)
                activity.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf")
            }
            answerGateQuestions(act)
            waitForCompare()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("tab_pass_edition").performClick()
            composeTestRule.waitForIdle()
            // 実 BillingManager (未接続/商品未取得) にそのまま流し、onPurchaseError 発火を確認
            composeTestRule.onNodeWithTag("btn_primary_action").performClick()
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)

            act.autoLayoutPassStore.grantPass(AutoLayoutPassStore.PRODUCT_30D, "tok_later_restore")
            act.handlePassGranted()
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)

            // 失敗した購入の続きは、あとで復元されても走らない (保存先の選択も関門の通過も起きない)
            assertNull(act.passedPaperGate())
            assertFalse(saveScreenOpened(act))
        }
    }

    @Test
    fun recoveryCodeFlow_rejectsInvalidThenGrantsValidAndOpensExportDialog() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { activity ->
                act = activity
                setupFreeUserWithSplitRoute(activity, arrange = false)
                activity.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf")
            }
            answerGateQuestions(act)
            waitForCompare()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("btn_pass_recovery").performScrollTo().performClick()
            composeTestRule.waitForIdle()

            val recoveryDialog = waitForDialog {
                shadowOf(it).title.toString() == act.getString(R.string.autolayout_pass_recovery_title)
            }
            val edit = findFirstEditText(recoveryDialog.window?.decorView)
            assertNotNull(edit)

            // 無効コードは拒否されダイアログが残る
            edit!!.setText("30-261231-DEADBEEF")
            recoveryDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
            assertTrue(recoveryDialog.isShowing)
            assertEquals(act.getString(R.string.autolayout_pass_recovery_invalid), ShadowToast.getTextOfLatestToast())

            // 正当な端末ID向けコードは即時復元され、エクスポートダイアログへ進む
            val validCode = PassRecoveryCode.issue(PassRecoveryCode.deviceId(act), 30, "291231")
            edit.setText(validCode)
            recoveryDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()

            assertTrue("復元のあと保存先の選択に進まない", saveScreenOpened(act))
            assertTrue(act.autoLayoutPassStore.hasActivePass())
            // 無料版とパス版の差は1枚に置ける切り身の数だけ。自動配置の設定は課金で切り替えない (2026-12-18)
            assertEquals(arrangeBefore, LabelArrangePolicy.enabled)
        }
    }

    @Test
    fun fullEditionLink_launchesPlayStoreIntent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        shadowOf(context.packageManager).addResolveInfoForIntent(
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.paver.myapplication")),
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "com.android.vending"
                    name = "com.android.vending.AssetBrowserActivity"
                }
            },
        )

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity { activity ->
                act = activity
                setupFreeUserWithSplitRoute(activity)
                activity.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf")
            }
            answerGateQuestions(act)
            waitForCompare()
            composeTestRule.waitForIdle()
            while (shadowOf(act).nextStartedActivity != null) {
                // drain startup permission intents
            }
            composeTestRule.onNodeWithTag("btn_full_edition_link").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)

            val started = shadowOf(act).nextStartedActivity
            assertNotNull(started)
            assertEquals(Intent.ACTION_VIEW, started.action)
            assertEquals("market://details?id=com.paver.myapplication", started.dataString)
        }
    }

    private fun findFirstEditText(root: View?): EditText? {
        if (root == null) return null
        if (root is EditText) return root
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findFirstEditText(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }
}
