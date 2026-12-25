package com.jpaver.trianglelist

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** 図面出力と現場設定の、見えている所のどこを押しても、そこにある物が効く。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class OutputDialogTouchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun settle() { ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS); compose.waitForIdle() }
    private fun SemanticsNodeInteraction.press(x: Float, y: Float) { performTouchInput { down(Offset(width * x, height * y)); up() }; settle() }

    private fun opened(test: (MainActivity) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { s ->
        lateinit var act: MainActivity
        s.onActivity { act = it; it.openPaperOutput() }
        settle()
        test(act)
    }

    @Test fun everyPartOfAChoiceTogglesIt() = opened { act ->
        val failures = mutableListOf<String>()
        for (name in listOf("DXF", "SFC", "PDF", "XLSX", "CSV", act.getString(R.string.paper_output_reverse_label), act.getString(R.string.paper_output_area_table)))
            for (scrolled in listOf(false, true)) for (x in listOf(0.1f, 0.5f, 0.9f)) for (y in listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)) {
                val choice = compose.onNode(hasText(name) and isToggleable())
                choice.performScrollTo()
                if (scrolled) compose.onNodeWithTag("paper_output_start").performScrollTo()
                settle()
                fun on() = choice.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On
                val before = on()
                choice.press(x, y)
                if (on() == before) failures += "$name${if (scrolled) " (下まで送った時)" else ""} の横 $x 縦 $y"
            }
        assertEquals("押しても変わらない所 ${failures.size}\n" + failures.joinToString("\n") + "\n", 0, failures.size)
    }

    /** 上の欄の下の方を押した時、その下の欄へ入らない。 */
    @Test fun everyPartOfATextFieldFocusesIt() = opened { act ->
        compose.onNodeWithText(act.getString(R.string.project_output_settings)).performScrollTo().performClick()
        settle()
        val fields = listOf("project_input", "route_input", "contractor_input", "number_input")
        val failures = mutableListOf<String>()
        for (field in fields) for (y in listOf(0.2f, 0.5f, 0.8f, 0.95f)) {
            compose.onNodeWithTag(field).performScrollTo()
            compose.onNodeWithTag(fields.first { it != field }).press(0.5f, 0.4f)
            compose.onNodeWithTag(field).performScrollTo().press(0.5f, y)
            val focused = fields.filter { compose.onNodeWithTag(it).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true }
            if (focused != listOf(field)) failures += "$field の縦 $y → $focused"
        }
        assertEquals("${failures.size}\n" + failures.joinToString("\n") + "\n", 0, failures.size)
    }
}
