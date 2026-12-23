package com.jpaver.trianglelist

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.Spinner
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.editmodel.TriangleList
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper
import java.io.File
import kotlin.math.abs

/**
 * CSV 直読み込み（アンチョコ）を使わず、UI 操作列（楽譜）を順番に再生して
 * 実現場図面を白紙から組み上げるテストランナー。
 */
internal object UiOperationScore {
    sealed interface Step {
        data class Tap(val viewId: String) : Step
        data class SetText(val viewId: String, val value: String) : Step
        data class Select(val viewId: String, val position: Int) : Step
        data class Enter(val viewId: String) : Step
        data class Drag(val x1: Float, val y1: Float, val x2: Float, val y2: Float) : Step
        data class Pinch(val cx: Float, val cy: Float, val scale: Float) : Step
        data object Reset : Step
    }

    fun parse(text: String): List<Step> {
        val steps = mutableListOf<Step>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"))
            when (parts[0].lowercase()) {
                "tap" -> steps.add(Step.Tap(parts[1]))
                "set" -> steps.add(Step.SetText(parts[1], parts.drop(2).joinToString(" ")))
                "select" -> steps.add(Step.Select(parts[1], parts[2].toInt()))
                "enter" -> steps.add(Step.Enter(parts[1]))
                "drag" -> steps.add(Step.Drag(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat(), parts[4].toFloat()))
                "pinch" -> steps.add(Step.Pinch(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()))
                "reset" -> steps.add(Step.Reset)
                "first" -> {
                    // first <lenA> <lenB> <lenC> : 1個目を上書き修正（新規状態から）
                    steps.add(Step.Tap("editLengthA2"))
                    steps.add(Step.SetText("editLengthA2", parts[1]))
                    steps.add(Step.SetText("editLengthB2", parts[2]))
                    steps.add(Step.SetText("editLengthC2", parts[3]))
                    steps.add(Step.Enter("editLengthC2"))
                }
                "add" -> {
                    // add <parent> <B|C|1..6> <lenB> <lenC> [lenA]
                    val parent = parts[1]
                    val sideArg = parts[2].uppercase()
                    val connPos = sideArg.toIntOrNull()
                    val useC = sideArg == "C" || connPos in listOf(2, 5, 6)
                    steps.add(Step.SetText("editParentNumber1", parent))
                    steps.add(Step.Tap(if (useC) "fab_setC" else "fab_setB"))
                    if (connPos != null) {
                        steps.add(Step.Select("editParentConnect1", connPos))
                    }
                    if (parts.size >= 6) {
                        steps.add(Step.SetText("editLengthA1", parts[5]))
                    }
                    steps.add(Step.SetText("editLengthB1", parts[3]))
                    steps.add(Step.SetText("editLengthC1", parts[4]))
                    steps.add(Step.Enter("editLengthC1"))
                }
                "indep" -> {
                    // indep <lenA> <lenB> <lenC> : 独立三角形を追加
                    steps.add(Step.SetText("editParentNumber1", "-1"))
                    steps.add(Step.Select("editParentConnect1", 0))
                    steps.add(Step.SetText("editLengthA1", parts[1]))
                    steps.add(Step.SetText("editLengthB1", parts[2]))
                    steps.add(Step.SetText("editLengthC1", parts[3]))
                    steps.add(Step.Enter("editLengthC1"))
                }
            }
        }
        return steps
    }

    /** 実現場 CSV から UI 操作楽譜（手順リスト）を生成する。 */
    fun fromCsv(csvFile: File): Pair<List<Step>, TriangleList> {
        val text = csvFile.readText(charset("windows-31j"))
        val doc = CsvCodec.parse(text)
        val ref = CsvCodec.build(doc, applyRecoverState = false)
        check(doc.textSize != null || ref.size() > 0)
        val lines = mutableListOf<String>()
        for (i in 1..ref.size()) {
            val t = ref.get(i)
            val a = t.length.getOrNull(0) ?: 5f
            val b = t.length.getOrNull(1) ?: 5f
            val c = t.length.getOrNull(2) ?: 5f
            if (i == 1) {
                lines.add("first $a $b $c")
            } else if (t.parentnumber <= 0) {
                lines.add("indep $a $b $c")
            } else {
                if (t.connectionSide > 2) {
                    lines.add("add ${t.parentnumber} ${t.connectionSide} $b $c $a")
                } else {
                    val side = if (t.connectionSide == 2) "C" else "B"
                    lines.add("add ${t.parentnumber} $side $b $c")
                }
            }
        }
        return parse(lines.joinToString("\n")) to ref
    }

    fun play(
        activity: MainActivity,
        steps: List<Step>,
        idle: () -> Unit = { ShadowLooper.idleMainLooper() },
    ) {
        idle()
        for (step in steps) {
            when (step) {
                is Step.Tap -> {
                    val id = activity.resources.getIdentifier(step.viewId, "id", activity.packageName)
                    check(id != 0) { "View id not found: ${step.viewId}" }
                    activity.findViewById<View>(id).performClick()
                }
                is Step.SetText -> {
                    val id = activity.resources.getIdentifier(step.viewId, "id", activity.packageName)
                    check(id != 0) { "EditText id not found: ${step.viewId}" }
                    val edit = activity.findViewById<EditText>(id)
                    edit.requestFocus()
                    edit.setText(step.value)
                }
                is Step.Select -> {
                    val id = activity.resources.getIdentifier(step.viewId, "id", activity.packageName)
                    check(id != 0) { "Spinner id not found: ${step.viewId}" }
                    activity.findViewById<Spinner>(id).setSelection(step.position)
                }
                is Step.Enter -> {
                    val id = activity.resources.getIdentifier(step.viewId, "id", activity.packageName)
                    check(id != 0) { "EditText id not found: ${step.viewId}" }
                    val edit = activity.findViewById<EditText>(id)
                    edit.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    edit.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
                is Step.Drag -> dispatchDrag(activity.window.decorView, step.x1, step.y1, step.x2, step.y2)
                is Step.Pinch -> dispatchPinch(activity.window.decorView, step.cx, step.cy, step.scale)
                Step.Reset -> activity.onDialogNegativeClick(null)
            }
            idle()
        }
    }

    fun dispatchDrag(target: View, x1: Float, y1: Float, x2: Float, y2: Float, steps: Int = 8) {
        val down = SystemClock.uptimeMillis()
        val downEv = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x1, y1, 0)
        try {
            target.dispatchTouchEvent(downEv)
        } finally {
            downEv.recycle()
        }
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            val moveEv = MotionEvent.obtain(down, down + i * 16L, MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * t, y1 + (y2 - y1) * t, 0)
            try {
                target.dispatchTouchEvent(moveEv)
            } finally {
                moveEv.recycle()
            }
        }
        val upEv = MotionEvent.obtain(down, down + (steps + 1) * 16L, MotionEvent.ACTION_UP, x2, y2, 0)
        try {
            target.dispatchTouchEvent(upEv)
        } finally {
            upEv.recycle()
        }
    }

    fun dispatchPinch(target: View, cx: Float, cy: Float, scale: Float, steps: Int = 8) {
        val down = SystemClock.uptimeMillis()
        val safeScale = scale.coerceIn(0.25f, 4.0f)
        val (startSpan, endSpan) = if (safeScale < 1f) {
            val end = 270f
            val start = (end / safeScale.coerceAtMost(0.95f)).coerceAtMost(500f)
            start to end
        } else {
            val start = 270f
            val end = (start * safeScale.coerceAtLeast(1.05f)).coerceAtMost(500f)
            start to end
        }
        val pProps = arrayOf(
            MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER },
            MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER },
        )
        fun coords(span: Float) = arrayOf(
            MotionEvent.PointerCoords().apply { x = cx - span; y = cy; pressure = 1f; size = 1f },
            MotionEvent.PointerCoords().apply { x = cx + span; y = cy; pressure = 1f; size = 1f },
        )
        val d0 = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, cx - startSpan, cy, 0)
        try { target.dispatchTouchEvent(d0) } finally { d0.recycle() }
        val d1 = MotionEvent.obtain(down, down + 8L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, pProps, coords(startSpan), 0, 0, 1f, 1f, 0, 0, 0, 0)
        try { target.dispatchTouchEvent(d1) } finally { d1.recycle() }
        for (i in 1..steps) {
            val span = startSpan + (endSpan - startSpan) * (i.toFloat() / steps)
            val mv = MotionEvent.obtain(down, down + 8L + i * 16L, MotionEvent.ACTION_MOVE, 2, pProps, coords(span), 0, 0, 1f, 1f, 0, 0, 0, 0)
            try { target.dispatchTouchEvent(mv) } finally { mv.recycle() }
        }
        val u1 = MotionEvent.obtain(down, down + 120L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, pProps, coords(endSpan), 0, 0, 1f, 1f, 0, 0, 0, 0)
        try { target.dispatchTouchEvent(u1) } finally { u1.recycle() }
        val u0 = MotionEvent.obtain(down, down + 136L, MotionEvent.ACTION_UP, cx - endSpan, cy, 0)
        try { target.dispatchTouchEvent(u0) } finally { u0.recycle() }
    }
}

@RunWith(AndroidJUnit4::class)
class UiOperationScoreRobolectricTest {

    @Test
    fun replaysMultipleRealConstructionDrawingsFromBlankViaUiScore() {
        val cases = listOf(
            "src/test/resources/route-case2.csv",
            "src/test/resources/4.11.csv",
            "../common/src/desktopTest/resources/route-cases/case1.csv",
        )
        for (path in cases) {
            val file = File(path)
            if (!file.exists()) continue
            val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            ctx.filesDir.listFiles()?.filter { it.name.startsWith("privateTrilist") }?.forEach { it.delete() }
            val (steps, ref) = UiOperationScore.fromCsv(file)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { act ->
                    UiOperationScore.play(act, steps)
                    assertEquals("件数一致 ($path)", ref.size(), act.trianglelist.size())
                    val diff = abs(ref.getArea().toDouble() - act.trianglelist.getArea().toDouble())
                    if (diff > 0.05) {
                        val firstMismatch = (1..minOf(ref.size(), act.trianglelist.size())).firstOrNull { idx ->
                            val r = ref.get(idx)
                            val a = act.trianglelist.get(idx)
                            abs(r.getArea() - a.getArea()) > 0.01f
                        }
                        val detail = firstMismatch?.let { idx ->
                            val r = ref.get(idx)
                            val a = act.trianglelist.get(idx)
                            " firstMismatch=#$idx ref=(${r.length.toList()}, side=${r.connectionSide}, area=${r.getArea()}) act=(${a.length.toList()}, side=${a.connectionSide}, area=${a.getArea()})"
                        } ?: ""
                        assertEquals("総面積一致 ($path): ref=${ref.getArea()} actual=${act.trianglelist.getArea()}$detail", 0.0, diff, 0.05)
                    }
                }
            }
        }
    }
}
