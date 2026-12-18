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
                preparing = checkNotNull(ShadowDialog.getLatestDialog())
                assertTrue(preparing.isShowing)
                assertEquals(activity.getString(R.string.drawing_preparing_preview),
                    preparing.findViewById<android.widget.TextView>(android.R.id.message).text.toString())
            }

            waitForDialog { it.isShowing }
            assertFalse(preparing.isShowing)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("btn_primary_action")
                .assertTextContains(
                    InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.autolayout_action_free)
                )
                .performClick()
            val exportDialog = waitForDialog { shadowOf(it).title.toString().contains("Export DXF") }
            assertTrue(exportDialog.isShowing)
            // 無料版とパス版の差は1枚に置ける切り身の数だけ。自動配置の設定は課金で切り替えない (2026-12-18)
            assertEquals(arrangeBefore, LabelArrangePolicy.enabled)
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
            val preparing = act.getString(R.string.drawing_preparing_preview)
            fun isPreview(d: AlertDialog) = d.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString() != preparing
            val first = waitForDialog(::isPreview)
            composeTestRule.waitForIdle()
            assertEquals("最初のプレビューで無料版とパス版を作る", 2, act.paperLayouts.computed)
            scenario.onActivity { first.dismiss() }

            scenario.onActivity { it.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf") }
            waitForDialog { isPreview(it) && it !== first }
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

            val exportDialog = waitForDialog { shadowOf(it).title.toString().contains("Export DXF") }
            assertTrue(exportDialog.isShowing)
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

            val latest = ShadowAlertDialog.getLatestDialog() as? AlertDialog
            assertFalse(latest?.isShowing == true && shadowOf(latest).title.toString().contains("Export DXF"))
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

            val exportDialog = waitForDialog { shadowOf(it).title.toString().contains("Export DXF") }
            assertTrue(exportDialog.isShowing)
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
