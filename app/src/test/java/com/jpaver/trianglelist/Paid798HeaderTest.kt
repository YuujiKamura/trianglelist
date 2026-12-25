package com.jpaver.trianglelist

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.Paid798Screen.autosave
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.sjis
import com.jpaver.trianglelist.Paid798Screen.start
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 工事名・路線名・業者名・図面番号が、画面の作り直しの後の保存と図面に残る。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class Paid798HeaderTest {
    private val expected = listOf("市道1号舗装工事", "中央橋", "架空建設", "2/3")
    private fun header(a: MainActivity) = listOf("koujiname", "rosenname", "gyousyaname", "zumennum").map { MainActivity::class.java.getDeclaredField(it).apply { isAccessible = true }.get(a) }
    private fun saved() = autosave.readText(sjis).lines().take(4).map { it.substringAfter(",").trim() }

    /** 画面だけの作り直し (暗い表示への切り替え、言語や文字の大きさの変更) の回数。 */
    @Test fun theHeaderSurvivesRecreatingTheScreen() {
        for (times in 1..2) {
            start("1, 6.0, 5.0, 4.0, -1, -1\n")
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                assertEquals(expected, s.see(::header))
                repeat(times) { s.recreate() }
                assertEquals("$times 回作り直した後、図面に出す表題", expected, s.see { it.flushAutosave(); header(it) })
            }
            assertEquals("$times 回作り直した後に保存された表題", expected, saved())
            assertEquals("次の起動", expected, launched(::header))
        }
    }

    /** 実際の設定変更で通る道。 */
    @Test fun theHeaderSurvivesTheDarkTheme() {
        start("1, 6.0, 5.0, 4.0, -1, -1\n")
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.see(::header)
            RuntimeEnvironment.setQualifiers("+night")
            s.see { it.flushAutosave() }
        }
        assertEquals(expected, saved())
    }

    /** 回転は画面を作り直さない (configChanges) ので消えない。 */
    @Test fun theHeaderSurvivesRotatingThePhone() {
        start("1, 6.0, 5.0, 4.0, -1, -1\n")
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.see(::header)
            RuntimeEnvironment.setQualifiers("+land")
            s.see { it.flushAutosave() }
        }
        assertEquals(expected, saved())
    }
}
