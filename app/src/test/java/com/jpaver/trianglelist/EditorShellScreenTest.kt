package com.jpaver.trianglelist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.drawing.EditorMode
import com.jpaver.trianglelist.drawing.EditorSession
import com.jpaver.trianglelist.drawing.Point
import com.jpaver.trianglelist.preview.createEditorShellView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorShellScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var session by mutableStateOf(EditorSession())

    private fun node(tag: String) = compose.onNodeWithTag(tag)
    private fun press(tag: String) {
        node(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }
    private fun type(tag: String, text: String) {
        node(tag).performScrollTo().performTextInput(text)
        compose.waitForIdle()
    }

    private fun shown(test: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        scenario.onActivity { activity ->
            activity.setContentView(createEditorShellView(activity, { session }, { session = it }))
        }
        compose.waitForIdle()
        test()
    }

    @Test fun switchingModeShowsTheDeductionButtonAndKeepsInput() = shown {
        type("editor_name", "桝")
        node("editor_add_deduction").assertDoesNotExist()
        press("editor_mode_deduction")
        assertEquals(EditorMode.DEDUCTION, session.mode)
        node("editor_add_deduction").assertExists()
        press("editor_mode_figure")
        assertEquals(EditorMode.FIGURE, session.mode)
        node("editor_name").assertTextContains("桝")
    }

    @Test fun addingDeductionWithoutTapShowsErrorAndKeepsInput() = shown {
        press("editor_mode_deduction")
        type("editor_name", "人孔")
        type("editor_a", "0.6")
        press("editor_add_deduction")
        node("editor_error").assertTextContains("タップ", substring = true)
        node("editor_name").assertTextContains("人孔")
        node("editor_a").assertTextContains("0.6")
        assertEquals(0, session.drawing.deductions.size)
    }

    @Test fun applyingAStationSpanShowsTheTotalArea() = shown {
        type("editor_span_length", "10")
        type("editor_span_left_start", "3.0")
        type("editor_span_left_end", "3.0")
        type("editor_span_right_start", "2.0")
        type("editor_span_right_end", "4.0")
        press("editor_apply_span")
        node("editor_area").assertTextContains("60.00", substring = true)
        node("editor_undo").assertIsEnabled()
    }

    @Test fun undoAndRedoFollowTheHistory() = shown {
        node("editor_undo").assertIsNotEnabled()
        node("editor_redo").assertIsNotEnabled()
        press("editor_mode_deduction")
        session = session.tap(Point(1.0, 1.0))
        type("editor_name", "人孔")
        type("editor_a", "0.6")
        press("editor_add_deduction")
        assertEquals(1, session.drawing.deductions.size)
        node("editor_undo").assertIsEnabled()
        node("editor_redo").assertIsNotEnabled()
        press("editor_undo")
        assertEquals(0, session.drawing.deductions.size)
        node("editor_undo").assertIsNotEnabled()
        node("editor_redo").assertIsEnabled()
    }
}
