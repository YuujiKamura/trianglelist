package com.jpaver.trianglelist

import android.app.AlertDialog
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class StateTransitionGuardsRobolectricTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    @Test
    fun enterKeyOnEmptyRowDoesNotCrashOrAddDegenerateTriangle() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { act ->
                val before = act.trianglelist.size()
                act.findViewById<EditText>(R.id.editLengthA1).setText("")
                act.findViewById<EditText>(R.id.editLengthB1).setText("")
                val c1 = act.findViewById<EditText>(R.id.editLengthC1)
                c1.setText("")
                c1.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                c1.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                ShadowLooper.idleMainLooper()
                assertEquals("空欄Enterで不正な三角形が増えない", before, act.trianglelist.size())
            }
        }
    }

    @Test
    fun toolbarClickOpensWhatsNewAndGuideWithoutClearingModel() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { act ->
                val before = act.trianglelist.size()
                act.findViewById<View>(R.id.toolbar).performClick()
                ShadowLooper.idleMainLooper()
                val dialog = checkNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
                assertTrue(dialog.isShowing)
                assertEquals(before, act.trianglelist.size())
                fun findByDesc(v: View?, desc: String): View? {
                    if (v == null) return null
                    if (v.contentDescription == desc) return v
                    if (v is ViewGroup) {
                        for (i in 0 until v.childCount) findByDesc(v.getChildAt(i), desc)?.let { return it }
                    }
                    return null
                }
                checkNotNull(findByDesc(dialog.window?.decorView, "whats_new_guide")).performClick()
                ShadowLooper.idleMainLooper()
                val guide = checkNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
                assertTrue(guide.isShowing)
            }
        }
    }

    @Test
    fun layoutViewEmptyTapDoesNotFallBackToModelNearestEdge() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { act ->
                val mv = act.findViewById<MyView>(R.id.my_view)
                mv.showPaperPlacement(
                    listOf(
                        com.jpaver.trianglelist.datamanager.DrawPrim.Circle(PointXY(0.0, 0.0), 0.5f, 0, triangle = 1),
                    ),
                    textMm = 3.5f,
                )
                act.trianglelist.lastTapNumber = 1
                act.trianglelist.lastTapSide = 3
                // 画面上の遠い点（紙面番号丸が当たらない位置）をタップしてもモデル空間の辺にフォールバックしない
                mv.pressedInModel = PointXY(999.0, 999.0)
                val hit = act.getTriTapNumber(1.0f)
                assertEquals("紙面外タップで別図形/辺を誤選択しない", 0, hit)
                assertEquals(1, act.trianglelist.lastTapNumber)
            }
        }
    }

    @Test
    fun projectSettingsCancelDiscardsEditsAndOkRecordsHistory() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity {
                act = it
                it.findViewById<View>(R.id.fab_output).performClick()
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(act.getString(R.string.project_output_settings)).performClick()
            composeTestRule.waitForIdle()
            ShadowLooper.idleMainLooper()

            fun findEdit(v: View, desc: String): EditText? {
                if (v is EditText && v.contentDescription == desc) return v
                if (v is ViewGroup) {
                    for (i in 0 until v.childCount) findEdit(v.getChildAt(i), desc)?.let { return it }
                }
                return null
            }

            // 1. キャンセル時は反映しない
            scenario.onActivity {
                val dlg = ShadowAlertDialog.getLatestAlertDialog()
                val root = checkNotNull(dlg.window?.decorView)
                checkNotNull(findEdit(root, "project_input")).setText("キャンセル工事")
                dlg.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            }
            ShadowLooper.idleMainLooper()
            assertEquals("", checkNotNull(act.paperOutputState).form.project)

            // 2. OK時は反映して履歴辞書にも残る
            composeTestRule.onNodeWithText(act.getString(R.string.project_output_settings)).performClick()
            composeTestRule.waitForIdle()
            ShadowLooper.idleMainLooper()
            scenario.onActivity {
                val dlg = ShadowAlertDialog.getLatestAlertDialog()
                val root = checkNotNull(dlg.window?.decorView)
                checkNotNull(findEdit(root, "project_input")).setText("履歴テスト工事")
                checkNotNull(findEdit(root, "route_input")).setText("履歴テスト路線")
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            ShadowLooper.idleMainLooper()
            assertEquals("履歴テスト工事", checkNotNull(act.paperOutputState).form.project)
            val store = ProjectOutputSettings(PreferenceManager.getDefaultSharedPreferences(act))
            assertTrue("履歴に工事名が残る", "履歴テスト工事" in store.history("project"))
            assertTrue("履歴に路線名が残る", "履歴テスト路線" in store.history("route"))
        }
    }

    @Test
    fun paperOutputFormatSelectionGuardsViewShareAndSave() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var act: MainActivity
            scenario.onActivity {
                act = it
                it.findViewById<View>(R.id.fab_output).performClick()
            }
            composeTestRule.waitForIdle()
            val state = checkNotNull(act.paperOutputState)
            val viewBtn = composeTestRule.onNodeWithText(act.getString(R.string.paper_output_view))
            val shareBtn = composeTestRule.onNodeWithText(act.getString(R.string.paper_output_share))
            val saveBtn = composeTestRule.onNodeWithText(act.getString(R.string.paper_output_save))

            // 複数形式選択時は「閲覧」無効、「共有」「保存」有効
            scenario.onActivity { state.formats = setOf("DXF", "PDF") }
            composeTestRule.waitForIdle()
            viewBtn.assertIsNotEnabled()
            shareBtn.assertIsEnabled()
            saveBtn.assertIsEnabled()

            // 0形式選択時はすべて無効
            scenario.onActivity { state.formats = emptySet() }
            composeTestRule.waitForIdle()
            viewBtn.assertIsNotEnabled()
            shareBtn.assertIsNotEnabled()
            saveBtn.assertIsNotEnabled()

            // 単一形式に戻すと有効
            scenario.onActivity { state.formats = setOf("DXF") }
            composeTestRule.waitForIdle()
            assertFalse(state.formats.isEmpty())
            viewBtn.assertIsEnabled()
            saveBtn.assertIsEnabled()
        }
    }
}
