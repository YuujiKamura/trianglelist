package com.jpaver.trianglelist

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.Paid798Screen.autosave
import com.jpaver.trianglelist.Paid798Screen.idle
import com.jpaver.trianglelist.Paid798Screen.launched
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.Paid798Screen.type
import com.jpaver.trianglelist.Paid798Screen.typeTriangle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** 三角形を打って確定し、画面を開いたまましばらく置いた後にアプリが落ちても、打った分が残っている。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class Paid798KeyboardSaveTest {
    private val ways = linkedMapOf<String, (EditText) -> Unit>(
        "✓ (DONE)" to { it.onEditorAction(EditorInfo.IME_ACTION_DONE) },
        "移動 (GO)" to { it.onEditorAction(EditorInfo.IME_ACTION_GO) },
        "送信 (SEND)" to { it.onEditorAction(EditorInfo.IME_ACTION_SEND) },
        "Enter キー" to { it.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)); it.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)) },
        "追加ボタン" to { (it.context as? MainActivity ?: activity).findViewById<android.view.View>(R.id.fab_replace).performClick() },
    )
    private lateinit var activity: MainActivity

    private fun lengths(a: MainActivity) = (1..a.trianglelist.size()).map { n -> a.trianglelist.getBy(n).let { listOf(it.lengthA_, it.lengthB_, it.lengthC_) } }

    private fun crashAfter(edit: (MainActivity, (EditText) -> Unit) -> Unit) {
        val failures = mutableListOf<String>()
        for ((name, confirm) in ways) {
            start("1, 6.0, 5.0, 5.0, -1, -1\n")
            val s = ActivityScenario.launch(MainActivity::class.java)
            val opened = s.see(::lengths)
            val shown = s.see { a -> activity = a; edit(a, confirm); idle(10_000); lengths(a) }
            check(shown != opened) { "$name で確定できていない (前提)" }
            val onDisk = autosave.readBytes() // ここで落ちる。onStop は来ない
            s.close()
            autosave.writeBytes(onDisk)
            val after = launched(::lengths)
            if (after != shown) failures += "$name: 画面では $shown だったのに、開き直すと $after"
        }
        assertEquals(failures.joinToString("\n") + "\n", 0, failures.size)
    }

    @Test fun anAddedTriangleSurvivesACrash() = crashAfter { a, confirm ->
        a.typeTriangle(5, 4, 3, 1, 1)
        confirm(a.findViewById(R.id.editLengthC1))
    }

    @Test fun anEditedTriangleSurvivesACrash() = crashAfter { a, confirm ->
        a.type(R.id.editLengthB1, "")
        a.type(R.id.editLengthC2, "7.25")
        confirm(a.findViewById(R.id.editLengthC2))
    }
}
