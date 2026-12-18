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
            ShadowLooper.idleMainLooper()
            val d = ShadowAlertDialog.getLatestDialog() as? AlertDialog
            if (d != null && d.isShowing && predicate(d)) return d
            Thread.sleep(20)
        }
        val latest = ShadowAlertDialog.getLatestDialog() as? AlertDialog
        throw AssertionError("Expected dialog did not appear; latest=${latest?.let { shadowOf(it).title }} showing=${latest?.isShowing}")
    }

    /** 紙面出力の関門の質問 (開始番号 → 図面名) に答える。図面名は NotUse で飛ばす。 */
    private fun answerGateQuestions(act: MainActivity) {
        val gateTitle = act.getString(R.string.paper_gate_title)
        val number = waitForDialog { shadowOf(it).title.toString() == gateTitle && findFirstEditText(it.window?.decorView)?.text?.toString()?.all(Char::isDigit) == true }
        number.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        val titles = waitForDialog { it !== number && shadowOf(it).title.toString() == gateTitle }
        titles.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        ShadowLooper.idleMainLooper()
    }

    /** 関門のあと保存先の選択画面 (CREATE_DOCUMENT) が開いたか。 */
    private fun saveScreenOpened(act: MainActivity): Boolean {
        val shadow = shadowOf(act)
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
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

            waitForDialog { it.isShowing }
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
            waitForDialog { shadowOf(it).title.toString() == act.getString(R.string.paper_gate_title) }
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
            val preparing = act.getString(R.string.drawing_preparing_preview)
            fun isPreview(d: AlertDialog) = d.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString() != preparing
            val first = waitForDialog(::isPreview)
            composeTestRule.waitForIdle()
            assertEquals("最初のプレビューで無料版とパス版を作る", 2, act.paperLayouts.computed)
            scenario.onActivity { first.dismiss() }

            scenario.onActivity { it.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf") }
            answerGateQuestions(act)
            waitForDialog { isPreview(it) && it !== first && shadowOf(it).title.toString() != act.getString(R.string.paper_gate_title) }
            composeTestRule.waitForIdle()
            assertEquals("開き直しで紙面レイアウトを作り直した", 2, act.paperLayouts.computed)
        }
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

            val passDialog = waitForDialog { it.isShowing }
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

            waitForDialog { it.isShowing }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("tab_pass_edition").performClick()
            composeTestRule.waitForIdle()
            // 実 BillingManager (未接続/商品未取得) にそのまま流し、onPurchaseError 発火を確認
            composeTestRule.onNodeWithTag("btn_primary_action").performClick()
            ShadowLooper.idleMainLooper()

            act.autoLayoutPassStore.grantPass(AutoLayoutPassStore.PRODUCT_30D, "tok_later_restore")
            act.handlePassGranted()
            ShadowLooper.idleMainLooper()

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

            waitForDialog { it.isShowing }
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
            ShadowLooper.idleMainLooper()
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

            waitForDialog { it.isShowing }
            composeTestRule.waitForIdle()
            while (shadowOf(act).nextStartedActivity != null) {
                // drain startup permission intents
            }
            composeTestRule.onNodeWithTag("btn_full_edition_link").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            ShadowLooper.idleMainLooper()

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
