package com.jpaver.trianglelist

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.Paid798Screen.addDeduction
import com.jpaver.trianglelist.Paid798Screen.addTriangle
import com.jpaver.trianglelist.Paid798Screen.autosave
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.sjis
import com.jpaver.trianglelist.Paid798Screen.start
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** 画面だけが作り直された時 (暗い表示・文字の大きさ・言語の切替、分割画面) に、何が残るかを 1 つずつ見る。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class Paid798RecreateTest {
    /** 画面の作り直しをまたいで残す値は、画面でなく図面の入れ物が持つ。 */
    private fun session(a: MainActivity) = androidx.lifecycle.ViewModelProvider(a)[com.jpaver.trianglelist.viewmodel.DrawingSessionViewModel::class.java]
    private fun field(name: String) = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }

    /** [prepare] の後と作り直しの後で [read] が同じ。 */
    private fun <T> keeps(what: String, body: String = "1, 6.0, 5.0, 5.0, -1, -1\n2, 5.0, 5.0, 5.0, 1, 1\n", prepare: (MainActivity) -> Unit = {}, read: (MainActivity) -> T) {
        start(body)
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            val before = s.see { prepare(it); read(it) }
            s.recreate()
            assertEquals(what, before, s.see(read))
        }
    }

    private fun saved(a: MainActivity): List<String> { a.flushAutosave(); return autosave.readText(sjis).lines() }

    /** 保存される中身のうち、図形・控除・表題のほかの行 (文字の大きさ、縮尺、読めない行の持ち越し)。 */
    @Test fun theOtherSavedLines() = keeps("保存される行",
        "1, 6.0, 5.0, 5.0, -1, -1\nListAngle, 0.0\nListScale, 1.0\nMemo, 覚え書き\nTextSize, 30.0\nTextSizeMm, 5.0\n") { a ->
        saved(a).filter { it.startsWith("List") || it.startsWith("Memo") || it.startsWith("TextSize") }
    }
    @Test fun theTriangles() = keeps("三角形の行", prepare = { it.addTriangle(4, 5, 5, 2, 9); repeat(2) { _ -> it.press(R.id.fab_rot_l) } }) { a ->
        saved(a).filter { it.firstOrNull()?.isDigit() == true }
    }
    @Test fun theDeductions() = keeps("控除の行", prepare = { it.addDeduction("桝", 0.5, 0.4, it.trianglelist.getBy(1).centroid()) }) { a ->
        saved(a).filter { it.startsWith("Deduction") }
    }
    @Test fun theTextSizeOnTheScreen() = keeps("画面の文字の大きさ", prepare = { repeat(3) { _ -> it.press(R.id.fab_texplus) } }) { it.findViewById<MyView>(R.id.my_view).textSize }
    @Test fun theStartNumberAndOrder() = keeps("図面の開始番号・逆順", prepare = { session(it).drawingStartNumber = 5; session(it).isNumberReverse = true }) {
        session(it).drawingStartNumber to session(it).isNumberReverse
    }
    @Test fun theSelectedTriangle() = keeps("選んでいる三角形", prepare = { it.trianglelist.lastTapNumber = 1 }) { it.trianglelist.lastTapNumber }
    @Test fun theUndo() = keeps("戻す先の三角形の数", prepare = { it.addTriangle(4, 5, 5, 2, 3) }) { session(it).trilistUndo.size() }

    /** 複数の形式を続けて保存する途中で作り直されても、残りの保存が続く。 */
    @Test fun theRemainingSaves() = keeps("続きの保存", prepare = {
        session(it).pendingSaves.add("PDF" to "")
        field("fileType").set(it, "DXF")
    }) { session(it).pendingSaves.size }

    /** 保存先を選んでいる間に作り直された時、選んだ形式が残る (残らないと、選んだ先に空のファイルができる)。 */
    @Test fun theFormatBeingSaved() {
        for (format in listOf("CSV", "XLSX", "PDF", "DXF", "SFC")) keeps("保存中の形式", prepare = { field("fileType").set(it, format) }) { field("fileType").get(it) }
    }
}
