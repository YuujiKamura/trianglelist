package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.drawing.Shape.Triangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditorSessionTest {
    private fun EditorSession.ok(result: SessionResult) = assertIs<SessionResult.Ok>(result).session
    private fun EditorSession.doing(e: Edit) = ok(apply(e))

    /** 三角形 2 つ (2 つ目は 1 つ目の B 辺)。 */
    private fun two() = EditorSession()
        .doing(Edit.AddFigure(Triangle(6f, 5f, 4f)))
        .doing(Edit.AddFigure(Triangle(5f, 4f, 4f), joint = Joint(ItemId(1), 1)))

    private fun EditorSession.center(id: ItemId): Point =
        solve(drawing).shapes.getValue(id).vertices().let { v -> Point(v.sumOf { it.x.toDouble() } / v.size, v.sumOf { it.y.toDouble() } / v.size) }

    // a) 全編集は History を通り、canUndo / canRedo はそこから決まる

    @Test
    fun everyEditGoesThroughHistory() {
        val start = two()
        val edits = listOf(
            Edit.AddFigure(Triangle(4f, 3f, 3f), joint = Joint(ItemId(2), 1)),
            Edit.ChangeFigure(ItemId(2), Triangle(5f, 4.5f, 4f), "", Joint(ItemId(1), 1)),
            Edit.RemoveFigure(ItemId(2)),
            Edit.SetNumbering(Numbering(reversed = true)),
            Edit.TurnAll(30f),
            Edit.AddDeduction("桝", Hole.Circle(0.5f), Point(100.0, 100.0)),
        )
        for (e in edits) {
            val next = start.doing(e)
            assertTrue(next.canUndo, "$e")
            assertFalse(next.canRedo, "$e")
            val undone = next.undo()
            assertEquals(start.drawing, undone.drawing, "$e")
            assertTrue(undone.canRedo, "$e")
            assertEquals(next.drawing, undone.redo().drawing, "$e")
        }
    }

    @Test
    fun newSessionCannotUndoOrRedo() {
        val s = EditorSession()
        assertFalse(s.canUndo)
        assertFalse(s.canRedo)
        assertEquals(s, s.undo())
        assertEquals(s, s.redo())
    }

    @Test
    fun refusedEditChangesNothing() {
        val s = two().withDraft("a", "1.0")
        val result = assertIs<SessionResult.Refused>(s.apply(Edit.RemoveFigure(ItemId(1))))
        assertEquals(Refusal.HasChildren, result.reason)
        assertEquals(s, result.session)
    }

    @Test
    fun selectionNeverPointsToRemovedItems() {
        val added = two()
        assertEquals(ItemId(2), added.selectedFigure)
        assertNull(added.doing(Edit.RemoveFigure(ItemId(2))).selectedFigure)
        assertNull(added.undo().undo().selectedFigure)
    }

    // b) 紙面配置の控除モードのタップは、三角形の選択を変えない

    @Test
    fun tapSelectsFigureExceptInPaperDeductionMode() {
        for (paper in listOf(false, true)) for (mode in EditorMode.entries) {
            val s = two().withPaperMode(paper).withMode(mode)
            val tapped = s.tap(s.center(ItemId(1)))
            val expected = if (paper && mode == EditorMode.DEDUCTION) ItemId(2) else ItemId(1)
            assertEquals(expected, tapped.selectedFigure, "paper=$paper mode=$mode")
            assertEquals(s.center(ItemId(1)).takeIf { mode == EditorMode.DEDUCTION }, tapped.pendingCanvasTap, "paper=$paper mode=$mode")
        }
    }

    @Test
    fun tapOnBlankKeepsSelection() {
        assertEquals(ItemId(2), two().tap(Point(500.0, 500.0)).selectedFigure)
    }

    // c) タップ無しの控除追加はエラーで、入力は残る

    @Test
    fun addingDeductionWithoutTapFailsAndKeepsDraft() {
        val s = two().withMode(EditorMode.DEDUCTION).withDraft("name", "人孔")
        val result = assertIs<SessionResult.NoCanvasTap>(s.addDeduction("人孔", Hole.Circle(0.5f)))
        assertTrue(result.message.isNotBlank())
        assertEquals(s, result.session)
        assertEquals("人孔", result.session.draft["name"])
    }

    @Test
    fun addingDeductionAfterTapUsesTapAndClearsInput() {
        val s = two().withMode(EditorMode.DEDUCTION).withDraft("name", "人孔")
        val tapped = s.tap(s.center(ItemId(1)))
        val done = tapped.ok(tapped.addDeduction("人孔", Hole.Circle(0.5f)))
        val added = done.drawing.deductions.single()
        assertEquals(added.id, done.selectedDeduction)
        assertEquals(ItemId(1), added.seat.on)
        assertNull(done.pendingCanvasTap)
        assertEquals(emptyMap(), done.draft)
        assertTrue(done.canUndo)
    }

    @Test
    fun refusedDeductionKeepsTapAndDraft() {
        val s = two().withMode(EditorMode.DEDUCTION).tap(Point(1.0, 1.0)).withDraft("name", "")
        val result = assertIs<SessionResult.Refused>(s.addDeduction("", Hole.Circle(0.5f)))
        assertEquals(Refusal.NoName, result.reason)
        assertEquals(s, result.session)
    }

    // d) mode と draft は状態が持つ

    @Test
    fun modeAndDraftSurviveOtherOperations() {
        val s = two().withMode(EditorMode.DEDUCTION).withDraft("name", "桝")
        for (next in listOf(s.copy(), s.withPaperMode(true), s.tap(Point(1.0, 1.0)), s.undo(), s.undo().redo())) {
            assertEquals(EditorMode.DEDUCTION, next.mode)
            assertEquals("桝", next.draft["name"])
        }
    }

    @Test
    fun leavingDeductionModeDropsTheTapButNotTheDraft() {
        val s = two().withMode(EditorMode.DEDUCTION).withDraft("name", "桝").tap(Point(1.0, 1.0))
        val back = s.withMode(EditorMode.FIGURE)
        assertNull(back.pendingCanvasTap)
        assertEquals("桝", back.draft["name"])
    }

    // e) CSV の往復と計算

    @Test
    fun csvRoundTripAfterEditDeductionAndUndo() {
        val loaded = EditorSession.fromCsv(two().toCsv())
        assertEquals(2, loaded.drawing.figures.size)
        assertFalse(loaded.canUndo)
        val edited = loaded.doing(Edit.ChangeFigure(ItemId(2), Triangle(5f, 4.5f, 4f), "", Joint(ItemId(1), 1)))
        val tapped = edited.withMode(EditorMode.DEDUCTION).let { it.tap(it.center(ItemId(1))) }
        val deducted = tapped.ok(tapped.addDeduction("人孔", Hole.Circle(0.5f)))
        for (s in listOf(loaded, edited, deducted, deducted.undo(), deducted.undo().redo())) {
            val csv = s.toCsv()
            val again = EditorSession.fromCsv(csv)
            assertEquals(csv, again.toCsv())
            assertEquals(s.drawing.figures.size, again.drawing.figures.size)
            assertEquals(s.drawing.deductions.size, again.drawing.deductions.size)
            assertEquals(s.solved().area, again.solved().area)
        }
        assertEquals(edited.toCsv(), deducted.undo().toCsv())
    }

    @Test
    fun solvedCountsFiguresAndSubtractsDeductions() {
        val s = two().withMode(EditorMode.DEDUCTION)
        val tapped = s.tap(s.center(ItemId(1)))
        val done = tapped.ok(tapped.addDeduction("人孔", Hole.Circle(0.5f)))
        assertEquals(2, done.solved().shapes.size)
        assertEquals(s.solved().area - 0.2, done.solved().area, 1e-9)
    }
}
