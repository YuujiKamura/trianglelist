package com.jpaver.trianglelist

import android.content.Context
import android.os.Looper
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.viewmodel.InputParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * 表での親番号入力の検査と、再起動後の図面保持を確認するテスト。
 * 自分自身・後ろの番号・範囲外の親番号は拒否され、保存と再起動で図面が消えないこと。
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class ParentNumberValidationRobolectricTest {
    private val sjis = charset("windows-31j")
    private val header = "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n"

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
    private fun file() = File(context.filesDir, "privateTrilist.csv")
    private fun put(body: String) = file().writeBytes((header + body).toByteArray(sjis))

    private fun <T> launched(check: (MainActivity) -> T): T = ActivityScenario.launch(MainActivity::class.java).use { s ->
        idle()
        var result: Result<T>? = null
        s.onActivity { a -> result = runCatching { check(a) } }
        result!!.getOrThrow()
    }

    private fun names(a: MainActivity) = (1..a.trianglelist.size()).map { a.trianglelist.getBy(it).name } + a.mixedShapes().all.map { it.name }
    private fun corners(a: MainActivity) = ((1..a.trianglelist.size()).map { a.trianglelist.getBy(it) } + a.mixedShapes().all)
        .map { s -> s.vertices().map { "%.2f,%.2f".format(it.x + 0.001, it.y + 0.001) } }

    /** 画面の表で親番号を自分の番号に打ち直し、更新ボタンを押す。 */
    @Test
    fun typingItsOwnNumberAsTheParentKeepsTheDrawing() {
        put("1, 6.0, 6.0, 6.0, -1, -1, 甲\n2, 6.0, 6.0, 6.0, 1, 1, 乙\n3, 6.0, 6.0, 6.0, 2, 1, 丙\n")
        val shown = launched { a ->
            a.findViewById<TextView>(R.id.editLengthB1).text = ""
            a.fab_up.performClick(); idle()
            assertEquals("2", a.findViewById<TextView>(R.id.editNumber2).text.toString())
            a.findViewById<TextView>(R.id.editParentNumber2).text = "2"
            a.fab_replace.performClick(); idle()
            assertEquals(1, a.trianglelist.getBy(2).parentnumber)
            names(a)
        }
        assertEquals(listOf("甲", "乙", "丙"), shown)
        assertEquals("保存された行:\n" + file().readText(sjis), shown, launched(::names))
    }

    /** 表で親番号を自分自身・後ろ・範囲外・0以下に変えた時、無効なら拒否して壊さず、有効なら再起動後も残る。 */
    @Test
    fun changingTheParentNumberNeverLosesTheDrawing() {
        val failures = mutableListOf<String>()
        for (number in 1..4) for (parent in -1..5) for (side in 1..2) {
            if (number == 1 && side == 2) continue
            put("1, 6.0, 6.0, 6.0, -1, -1, 甲\n2, 6.0, 6.0, 6.0, 1, 1, 乙\n3, 6.0, 6.0, 6.0, 2, 1, 丙\n4, 6.0, 6.0, 6.0, 3, 2, 丁\n")
            val label = "$number 番の親を $parent、辺 $side"
            val expectedValid = if (number == 1) parent <= 0 else parent in 1 until number
            val before = runCatching {
                launched { a ->
                    a.findViewById<EditText>(R.id.editLengthB1).setText("")
                    val origParent = a.trianglelist.getBy(number).parentnumber
                    val origName = a.trianglelist.getBy(number).name
                    a.fabReplace(InputParameter(origName, "", number, 6f, 6f, 6f, parent, side))
                    val afterParent = a.trianglelist.getBy(number).parentnumber
                    if (!expectedValid && afterParent != origParent) {
                        failures += "$label: 無効な親が通った ($origParent → $afterParent)"
                    }
                    assertTrue(a.flushAutosave())
                    names(a) to corners(a)
                }
            }.getOrElse { failures += "$label: 落ちる $it"; null } ?: continue
            val after = launched { names(it) to corners(it) }
            if (before.first != after.first) failures += "$label: ${before.first} → ${after.first}"
            else if (before.second != after.second) failures += "$label: 形か位置が変わる"
        }
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    /** 追加行で範囲外の親番号は拒否され、末尾の三角形を親にした追加は editNumber1 == size() でも通ること。 */
    @Test
    fun addingTriangleValidatesParentAgainstListSize() {
        put("1, 6.0, 6.0, 6.0, -1, -1, 甲\n2, 6.0, 6.0, 6.0, 1, 1, 乙\n")
        val result = launched { a ->
            // 範囲外の親番号 (0, 3, 99) は拒否される
            for (badParent in listOf(0, 3, 99)) {
                a.findViewById<EditText>(R.id.editLengthB1).setText("6.0")
                a.findViewById<EditText>(R.id.editLengthC1).setText("6.0")
                a.fabReplace(InputParameter("不正", "", 3, 6f, 6f, 6f, badParent, 1))
                assertEquals("badParent=$badParent は追加されない", 2, a.trianglelist.size())
            }
            // setEditTextContent が editNumber1 = size() (2) を入れた直後でも、親 2 への追加は成功する
            a.findViewById<EditText>(R.id.editLengthB1).setText("6.0")
            a.findViewById<EditText>(R.id.editLengthC1).setText("6.0")
            a.fabReplace(InputParameter("丙", "", 2, 6f, 6f, 6f, 2, 1))
            assertEquals(3, a.trianglelist.size())
            assertEquals(2, a.trianglelist.getBy(3).parentnumber)
            assertTrue(a.flushAutosave())
            names(a)
        }
        assertEquals(listOf("甲", "乙", "丙"), result)
        assertEquals(result, launched(::names))
    }
}
