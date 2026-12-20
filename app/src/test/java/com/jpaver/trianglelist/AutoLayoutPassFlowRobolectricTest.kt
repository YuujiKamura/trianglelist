package com.jpaver.trianglelist

import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.EditText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class AutoLayoutPassFlowRobolectricTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    /**
     * 図面出力ダイアログ (連続の質問はなく、開くとすぐ入力と形式が並ぶ) で保存を押す。
     * 押した時の値で紙面を確定する。
     */
    private fun pressSave(act: MainActivity) {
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

    /** 操作の前の自動配置の設定。出力操作でこれが変わらないことを確かめる。 */
    private var arrangeBefore = true

    private fun setupSplitRoute(activity: MainActivity, arrange: Boolean = true) {
        activity.setAutoArrangeEnabled(arrange)
        arrangeBefore = arrange

        // 複数の切り身に分かれる図面を用意
        val list = TriangleList()
        for (i in 1..6) {
            list.add(Triangle(10f, 10f, 10f, PointXY(i * 30f, i * 30f), 0f))
        }
        activity.trianglelist = list
    }

    @Test
    fun splitRoute_usesUnrestrictedLayoutAndOpensExportDialog() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                setupSplitRoute(activity)
                activity.launchIntentBasedOnFileType("DXF", "application/dxf", "dxf")
            }
            lateinit var act: MainActivity
            scenario.onActivity { act = it }
            pressSave(act)
            assertTrue("複数の切り身がある図面でも保存先の選択が開く", saveScreenOpened(act))
            assertFalse(checkNotNull(act.passedPaperGate()).singleBandPerSheet)
            // 関門を通ったら、編集画面の文字サイズと配置は紙面と同じ (段階 3)
            val layout = checkNotNull(act.paperLayoutOfGate())
            assertEquals(layout.screenTextSize, act.screenTextScale(), 1e-4f)
            val view = act.findViewById<MyView>(R.id.my_view)
            val previewScale = 9f
            val previewRatio = drawingTextPaintSize(layout.screenTextSize, previewScale) / previewScale
            for (paint in listOf(view.paintTexS, view.paintBlue, view.paintRed)) {
                assertEquals(previewRatio, paint.textSize / view.myScale, 1e-4f)
            }
            for ((num, p) in layout.placements) {
                val t = act.trianglelist.getBy(num)
                val mine = com.jpaver.trianglelist.datamanager.LabelPlacement.of(t)
                assertEquals("三角形 $num の寸法の配置が紙面と違う", listOf(p.horizontal, p.vertical, p.lift, p.slide, p.autoFlipped),
                    listOf(mine.horizontal, mine.vertical, mine.lift, mine.slide, mine.autoFlipped))
            }
            // 出力しても自動配置の設定は維持する。
            assertEquals(arrangeBefore, LabelArrangePolicy.enabled)
            // 関門を通ったので、図面を変えなければ別の形式でも質問を挟まずに保存先の選択へ進む
            scenario.onActivity { it.launchIntentBasedOnFileType("SFC", "*/*", ".sfc") }
            assertTrue("関門を通ったのに SFC で質問をやり直した", saveScreenOpened(act))
            assertEquals("関門のあと紙面を作り直した", 1, act.paperLayouts.computed)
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
    private fun openOutputDialog(scenario: ActivityScenario<MainActivity>, formats: Set<String>): MainActivity {
        lateinit var act: MainActivity
        scenario.onActivity { activity ->
            act = activity
            setupSplitRoute(activity)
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
            val act = openOutputDialog(scenario, setOf("DXF", "SFC"))
            composeTestRule.onNodeWithText(act.getString(R.string.paper_output_save)).performClick()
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
            val act = openOutputDialog(scenario, setOf("DXF"))
            pressSave(act)
            assertNotNull("保存先の選択が開かない", nextSaveScreen(act))
            val decided = checkNotNull(act.passedPaperGate()).textSizeMm
            assertNotNull(decided)
            // 図面を直すと関門を通り直す
            scenario.onActivity {
                it.trianglelist.add(Triangle(10f, 10f, 10f, PointXY(300f, 300f), 0f))
                assertNull(it.passedPaperGate())
                it.openPaperOutput()
            }
            pressSave(act)
            val deadline = System.currentTimeMillis() + 30_000L
            while (act.passedPaperGate() == null && System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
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
            val act = openOutputDialog(scenario, setOf("DXF"))
            composeTestRule.onNodeWithTag("paper_output_start").performTextReplacement("5")
            composeTestRule.onNodeWithText(act.getString(R.string.paper_output_reverse_label)).performClick()
            editTitleInProjectSettings(act, project = "出力フォーム工事", route = "出力フォーム路線")
            pressSave(act)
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
            val act = openOutputDialog(scenario, setOf("DXF"))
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

    private fun editTitleInProjectSettings(act: MainActivity, project: String? = null, route: String? = null) {
        composeTestRule.onNodeWithText(act.getString(R.string.project_output_settings)).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        ShadowLooper.idleMainLooper()
        fun findEdit(v: View?, desc: String): EditText? {
            if (v == null) return null
            if (v is EditText && v.contentDescription == desc) return v
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) findEdit(v.getChildAt(i), desc)?.let { return it }
            }
            return null
        }
        val dialog = checkNotNull(
            org.robolectric.shadows.ShadowAlertDialog.getShownDialogs().asReversed().firstOrNull { d ->
                val ad = d as? android.app.AlertDialog ?: return@firstOrNull false
                val r = org.robolectric.Shadows.shadowOf(ad).view ?: ad.window?.decorView
                findEdit(r, "project_input") != null
            } as? android.app.AlertDialog,
        ) { "現場設定ダイアログが開かない" }
        val root = checkNotNull(org.robolectric.Shadows.shadowOf(dialog).view ?: dialog.window?.decorView)
        project?.let { checkNotNull(findEdit(root, "project_input")).setText(it) }
        route?.let { checkNotNull(findEdit(root, "route_input")).setText(it) }
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()
    }

    private fun redrawAfter(act: MainActivity, change: () -> Unit) {
        val state = checkNotNull(act.paperOutputState)
        val oldPages = checkNotNull(state.pages)
        change()
        val deadline = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS)
            val updated = state.pages
            if (updated != null && updated !== oldPages) return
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
            val act = openOutputDialog(scenario, setOf("DXF"))
            val before = act.paperLayouts.computed
            redrawAfter(act) { editTitleInProjectSettings(act, project = "別の工事") }

            assertEquals("図面名を変えただけで紙面を作り直した", before, act.paperLayouts.computed)

            redrawAfter(act) { composeTestRule.onNodeWithTag("paper_output_start").performTextReplacement("7") }

            assertEquals("開始番号を変えただけで紙面を作り直した", before, act.paperLayouts.computed)

            // 保存すると、変えた図面名と番号で紙面が書かれる (配置済み紙面を再利用する)
            pressSave(act)
            assertNotNull(nextSaveScreen(act))
            val dxf = checkNotNull(act.paperLayoutOfGate()).dxf.replace("\r\n", "\n")
            assertTrue("別の工事" in dxf)
            assertTrue("番号丸が 7 から始まらない", "\n1\n7\n" in dxf)
            assertEquals(7, checkNotNull(act.passedPaperGate()).startNumber)

            // 関門を通ったあと開始番号だけを変えて保存: 配置済み紙面のまま保存先の選択へ
            scenario.onActivity { assertTrue(it.findViewById<View>(R.id.fab_output).performClick()) }
            waitForPages()
            val computed = act.paperLayouts.computed
            redrawAfter(act) { composeTestRule.onNodeWithTag("paper_output_start").performTextReplacement("9") }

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
            val act = openOutputDialog(scenario, setOf("DXF"))
            val before = act.paperLayouts.computed
            redrawAfter(act) { composeTestRule.onNodeWithText(act.getString(R.string.paper_output_reverse_label)).performScrollTo().performClick() }

            assertEquals("逆順を変えたのに紙面を作り直していない", before + 1, act.paperLayouts.computed)
        }
    }

    @Test
    fun reopeningPreview_reusesHeldPaperLayout() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialog(scenario, setOf("DXF"))
            assertEquals(1, act.paperLayouts.computed)
            scenario.onActivity {
                closeAllDialogs()
                it.openPaperOutput("DXF")
            }
            waitForPages()
            assertEquals(1, act.paperLayouts.computed)
        }
    }

    @Test
    fun applyingSavedProjectSettings_updatesFormatsTitlesAndSuggestedFilename() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialog(scenario, setOf("DXF"))
            val state = checkNotNull(act.paperOutputState)
            val original = state.form
            val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(act)
            val preset = ProjectOutputPreset("舗装工事", "舗装工事", "市道", "施工会社", setOf("SFC"), "提出用")
            scenario.onActivity {
                ProjectOutputSettings(prefs).save(preset)
                assertEquals(listOf(preset), ProjectOutputSettings(prefs).presets())
            }
            composeTestRule.onNodeWithText(act.getString(R.string.project_output_settings)).performClick()
            scenario.onActivity {
                val picker = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
                fun findButton(v: View, desc: String): android.widget.Button? {
                    if (v is android.widget.Button && v.contentDescription == desc) return v
                    if (v is android.view.ViewGroup) {
                        for (i in 0 until v.childCount) findButton(v.getChildAt(i), desc)?.let { return it }
                    }
                    return null
                }
                checkNotNull(findButton(checkNotNull(picker.window?.decorView), "preset_load_btn")).performClick()
                val popup = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu()
                org.robolectric.Shadows.shadowOf(popup).onMenuItemClickListener.onMenuItemClick(popup.menu.getItem(0))
                picker.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
            }
            assertEquals(original.copy(project = "舗装工事", route = "市道", contractor = "施工会社"), state.form)
            assertEquals(setOf("SFC"), state.formats)
            pressSave(act)
            val result = checkNotNull(nextSaveScreen(act)).getStringExtra(Intent.EXTRA_TITLE).orEmpty()
            assertTrue(result.startsWith("提出用_"))
            assertTrue(result.endsWith("市道.sfc"))
            scenario.onActivity {
                val store = ProjectOutputSettings(prefs)
                store.delete(preset.name)
                assertTrue(store.presets().isEmpty())
            }
        }
    }

    @Test
    fun paperPreviewPinchAndPanDoNotAdvanceThePage() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val act = openOutputDialog(scenario, setOf("DXF"))
            scenario.onActivity {
                val state = checkNotNull(it.paperOutputState)
                val page = checkNotNull(state.pages).first()
                state.pages = listOf(page, page)
            }
            val image = composeTestRule.onNodeWithTag("paper_output_page")
            fun zoom() = image.fetchSemanticsNode().config[SemanticsProperties.StateDescription]
            val normal = act.getString(R.string.paper_output_zoom, 100)
            assertEquals(normal, zoom())
            image.performTouchInput {
                val start = (width * 0.08f).coerceAtMost(height * 0.2f)
                val end = start * 3
                pinch(center - Offset(start, 0f), center - Offset(end, 0f),
                    center + Offset(start, 0f), center + Offset(end, 0f))
            }
            val enlarged = zoom()
            assertTrue("Pinch did not zoom the page", enlarged != normal)
            image.performTouchInput {
                swipe(center, center + Offset(0f, height * 0.25f))
            }
            assertEquals(enlarged, zoom())
            composeTestRule.onNodeWithText(act.getString(R.string.paper_output_page, 1, 2)).assertExists()
            image.performClick()
            composeTestRule.onNodeWithText(act.getString(R.string.paper_output_page, 2, 2)).assertExists()
            assertEquals(normal, zoom())
        }
    }

    @Test
    // Robolectric の Android 16 jar は POI とは別の Commons Compress を同梱する。
    @org.robolectric.annotation.Config(sdk = [35], shadows = [DxfExportResponsivenessTest.TestFileProvider::class])
    fun xlsxShortcutOpensTheTableWithoutBuildingPaper() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity {
                activity = it
                setupSplitRoute(it)
                assertTrue(it.findViewById<View>(R.id.fab_xlsx).performClick())
            }
            val shadow = shadowOf(activity)
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15)
            var chooser: Intent? = null
            while (chooser == null && System.nanoTime() < deadline) {
                ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
                chooser = generateSequence { shadow.nextStartedActivity }.firstOrNull { it.action == Intent.ACTION_CHOOSER }
                if (chooser == null) Thread.sleep(20)
            }
            val view = androidx.core.content.IntentCompat.getParcelableExtra(
                checkNotNull(chooser) {
                    val errors = org.robolectric.shadows.ShadowLog.getLogsForTag("DrawingExport")
                        .map { it.throwable?.stackTraceToString() ?: it.msg }
                    "XLSX viewer did not open: $errors"
                },
                Intent.EXTRA_INTENT,
                Intent::class.java,
            )
            assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", view?.type)
            assertEquals(0, activity.paperLayouts.computed)
            assertNull(activity.paperOutputState)
        }
    }

    @Test
    fun paperPlacementTextFabsKeepTheOverlayAndSavePaperTextSize() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var prefs: android.content.SharedPreferences
            val sizeKey = "dxf_dimension_text_size_mm"
            var legacyTextSize = 0f
            scenario.onActivity { activity ->
                setupSplitRoute(activity)
                prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(activity)
                prefs.edit().putFloat(sizeKey, 2.5f).apply()
                val view = activity.findViewById<MyView>(R.id.my_view)
                legacyTextSize = view.textSize
                view.showPaperPlacement(listOf(
                    com.jpaver.trianglelist.datamanager.DrawPrim.Line(PointXY(0f, 0f), PointXY(2f, 1f), 7),
                ))
            }
            scenario.onActivity { activity ->
                val view = activity.findViewById<MyView>(R.id.my_view)
                val computations = activity.paperLayouts.computed
                for ((fab, expected) in listOf(R.id.fab_texplus to 3.5f, R.id.fab_texminus to 2.5f)) {
                    activity.findViewById<View>(fab).performClick()
                    assertEquals(expected, view.paperTextSizeMm ?: 0f, 0f)
                    assertEquals(expected, prefs.getFloat(sizeKey, 0f), 0f)
                    assertTrue(view.isPaperPlacementVisible)
                    assertFalse(ShadowDialog.getShownDialogs().any { it.isShowing })
                    assertEquals(legacyTextSize, view.textSize, 0f)
                    assertEquals(computations, activity.paperLayouts.computed)
                }
            }
        }
    }

    @Test
    fun paperPlacementStaysVisibleAcrossEditsAndColorChange() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                setupSplitRoute(activity)
                val view = activity.findViewById<MyView>(R.id.my_view)
                view.showPaperPlacement(listOf(
                    com.jpaver.trianglelist.datamanager.DrawPrim.Hatch(
                        listOf(PointXY(0f, 0f), PointXY(2f, 0f), PointXY(1f, 1f)), 7, 4
                    ),
                    com.jpaver.trianglelist.datamanager.DrawPrim.Line(PointXY(0f, 0f), PointXY(2f, 1f), 7),
                ))
                assertTrue(view.isPaperPlacementVisible)

                activity.findViewById<View>(R.id.fab_fillcolor).performClick()
                assertTrue("fill color change keeps layout view", view.isPaperPlacementVisible)

                activity.findViewById<View>(R.id.fab_dimsidew).performClick()
                assertTrue("dim W toggle keeps layout view", view.isPaperPlacementVisible)

                activity.findViewById<View>(R.id.fab_dimsideh).performClick()
                assertTrue("dim H toggle keeps layout view", view.isPaperPlacementVisible)

                activity.performDelete()
                assertTrue("delete keeps layout view", view.isPaperPlacementVisible)

                activity.findViewById<View>(R.id.fab_undo).performClick()
                assertTrue("undo keeps layout view", view.isPaperPlacementVisible)
            }
        }
    }

    @Test
    fun paperPlacementSurvivesZoomAndWholeDrawingRotation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                setupSplitRoute(activity)
                val view = activity.findViewById<MyView>(R.id.my_view)
                view.showPaperPlacement(listOf(
                    com.jpaver.trianglelist.datamanager.DrawPrim.Line(PointXY(0f, 0f), PointXY(2f, 1f), 7)
                ))

                view.onZoomChange(0.2f, 100f, 100f)
                assertTrue(view.isPaperPlacementVisible)
                activity.fabRotate(3f, false, false, true)
                assertTrue(view.isPaperPlacementVisible)

                view.setTriangleList(activity.trianglelist, view.myScale)
                assertFalse(view.isPaperPlacementVisible)
            }
        }
    }

    @Test
    fun paperPlacementHitUsesTheDisplayedNumberCircle() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                setupSplitRoute(activity)
                val view = activity.findViewById<MyView>(R.id.my_view)
                val center = PointXY(4f, 7f)
                view.showPaperPlacement(listOf(
                    com.jpaver.trianglelist.datamanager.DrawPrim.Circle(center, 0.1f, 5, triangle = 2),
                ))
                view.pressedInModel = center.scale(view.myScale.toDouble(), -view.myScale.toDouble())
                assertEquals(2, activity.getTriTapNumber(0.5f))
                assertEquals(3, view.trianglelist.lastTapSide)
                view.rotatePaperPlacement(90f)
                val rotated = center.rotate(PointXY(0f, 0f), 90.0)
                assertEquals(2, view.paperNumberAt(rotated.scale(view.myScale.toDouble())))
            }
        }
    }

    private fun closeAllDialogs() {
        for (d in ShadowDialog.getShownDialogs()) if (d.isShowing) d.dismiss()
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

}
