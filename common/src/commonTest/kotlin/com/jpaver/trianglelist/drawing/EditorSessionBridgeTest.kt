package com.jpaver.trianglelist.drawing

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class EditorSessionBridgeTest {
    private val csv = EditorSession()
        .let { (it.apply(Edit.AddFigure(Shape.Triangle(6f, 5f, 4f))) as SessionResult.Ok).session }
        .toCsv()

    private fun open(): Int = id(EditorSessionBridge.create(csv))
    private fun id(json: String) = Regex("\"id\":(\\d+)").find(json)!!.groupValues[1].toInt()

    @Test
    fun deductionWithoutTapIsAnErrorAndKeepsDraft() {
        val s = open()
        EditorSessionBridge.toggleMode(s)
        EditorSessionBridge.setDraft(s, "name", "人孔\"1\"\n")
        val json = EditorSessionBridge.addDeduction(s, "人孔", 0.5f, 0f)
        assertContains(json, "\"ok\":false")
        assertContains(json, "\"error\":\"NoCanvasTap\"")
        assertContains(json, "\"draft\":{\"name\":\"人孔\\\"1\\\"\\n\"}")
        assertContains(json, "\"deductionCount\":0")
    }

    @Test
    fun modeToggles() {
        val s = open()
        assertContains(EditorSessionBridge.stateJson(s), "\"mode\":\"FIGURE\"")
        assertContains(EditorSessionBridge.toggleMode(s), "\"mode\":\"DEDUCTION\"")
        assertContains(EditorSessionBridge.toggleMode(s), "\"mode\":\"FIGURE\"")
    }

    @Test
    fun tapAddUndoRedo() {
        val s = open()
        EditorSessionBridge.toggleMode(s)
        val at = EditorSession.fromCsv(csv).solved().shapes.values.single().vertices()
        val x = at.sumOf { it.x.toDouble() } / at.size
        val y = at.sumOf { it.y.toDouble() } / at.size
        assertContains(EditorSessionBridge.tapCanvas(s, x, y), "\"pendingCanvasTap\":{")

        val added = EditorSessionBridge.addDeduction(s, "人孔", 0.5f, 0f)
        assertContains(added, "\"ok\":true")
        assertContains(added, "\"deductionCount\":1")
        assertContains(added, "\"pendingCanvasTap\":null")
        assertContains(added, "\"canUndo\":true")

        val undone = EditorSessionBridge.undo(s)
        assertContains(undone, "\"deductionCount\":0")
        assertContains(undone, "\"canRedo\":true")
        assertContains(EditorSessionBridge.redo(s), "\"deductionCount\":1")
    }

    @Test
    fun refusalAndBadInputAreReportedAsJson() {
        val s = open()
        EditorSessionBridge.toggleMode(s)
        EditorSessionBridge.tapCanvas(s, 1.0, 1.0)
        assertContains(EditorSessionBridge.addDeduction(s, "", 0.5f, 0f), "\"error\":\"NoName\"")
        assertContains(EditorSessionBridge.tapCanvas(s, Double.NaN, 0.0), "\"error\":\"BadSize\"")
        assertContains(EditorSessionBridge.stateJson(-1), "\"error\":\"NoSession\"")
    }

    @Test
    fun sessionsAreIndependentAndClosable() {
        val a = open()
        val b = open()
        assertNotEquals(a, b)
        EditorSessionBridge.toggleMode(a)
        assertContains(EditorSessionBridge.stateJson(b), "\"mode\":\"FIGURE\"")
        EditorSessionBridge.close(a)
        assertContains(EditorSessionBridge.stateJson(a), "\"error\":\"NoSession\"")
        assertEquals(b, id(EditorSessionBridge.stateJson(b)))
    }
}
