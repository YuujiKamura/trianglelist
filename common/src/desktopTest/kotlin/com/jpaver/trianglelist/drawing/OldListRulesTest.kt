package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Triangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * app の TriangleListTest (2021 年から) の、編集についての条件を edit() に通す。値は元のテストのまま。
 * 元のテストの三角形は 180 度の向きで始まるので、図面の向きも 180 度にする。わざと変えた物は、名前に differs と付けて理由を書く。
 */
class OldListRulesTest {
    private fun t(a: Float, b: Float, c: Float) = Shape.Triangle(a, b, c)
    private fun joint(parent: Int, side: Int, fit: Joint.Fit = Joint.Fit.Shared, place: Int = 2) = Joint(ItemId(parent), side, fit, place)

    /** 前の番号 (親, 辺) につなぐ。A は親の辺の長さ。 */
    private fun list(root: Shape.Triangle, vararg next: Pair<Pair<Int, Int>, Pair<Float, Float>>): Drawing {
        var d = done(Drawing(angle = 180f), Edit.AddFigure(root))
        for ((at, bc) in next) {
            val a = d.shape(at.first).let { if (at.second == 1) it.b else it.c }
            d = done(d, Edit.AddFigure(t(a, bc.first, bc.second), joint = joint(at.first, at.second)))
        }
        return d
    }

    private fun done(d: Drawing, e: Edit): Drawing {
        val r = edit(d, e)
        assertIs<EditResult.Done>(r, "$e → $r")
        assertEquals(emptyList(), editWrong(d, e, r) + drawingWrong(r.drawing))
        return r.drawing
    }

    private fun refused(d: Drawing, e: Edit) = assertIs<EditResult.Refused>(edit(d, e)).reason
    private fun change(d: Drawing, n: Int, s: Shape, j: Joint? = d.figure(ItemId(n)).joint) = Edit.ChangeFigure(ItemId(n), s, "", j)
    private fun Drawing.shape(n: Int) = shapeOf(ItemId(n)) as Shape.Triangle
    private fun Drawing.solved(n: Int) = solve(this).shapes.getValue(ItemId(n)) as Triangle

    private val fives = list(t(5f, 5f, 5f), (1 to 1) to (5f to 5f), (2 to 2) to (5f to 5f))

    /** testResetFromParamCase1、testResetNodeByObjectID、testReplaceByConnectNodeNumber: 親を書き換えると、つなぎ先が変わる。 */
    @Test
    fun theParentCanBeRewritten() {
        val d = done(fives, change(fives, 3, t(5f, 6f, 6f), joint(1, 2)))
        assertEquals(joint(1, 2), d.figure(ItemId(3)).joint)
        assertEquals(3, solve(d).numberOf(ItemId(3)))
        val e = list(t(5f, 8f, 5f), (1 to 1) to (8f to 8f), (2 to 2) to (5f to 5f))
        assertEquals(ItemId(1), done(e, change(e, 3, t(6f, 6f, 6f), joint(1, 2))).figure(ItemId(3)).joint!!.parent)
        assertEquals(ItemId(1), done(fives, change(fives, 3, t(5f, 5f, 5f), joint(1, 1).copy(side = 2))).figure(ItemId(3)).joint!!.parent)
    }

    /** testResetFromParamCase2、testResetPointAndAngleByNodeChain: 長さは子にも親にも伝わる。 */
    @Test
    fun lengthsReachBothTheChildAndTheParent() {
        val child = done(fives, change(fives, 2, t(5f, 6f, 6f)))
        assertEquals(6f, child.shape(3).a)
        val both = done(child, change(child, 2, t(6f, 6f, 6f)))
        assertEquals(6f, both.shape(1).b)
        val e = list(t(5f, 8f, 5f), (1 to 1) to (8f to 8f), (2 to 2) to (5f to 5f))
        assertEquals(6f, done(e, change(e, 2, t(6f, 6f, 6f))).shape(1).b)
    }

    /** testResetFromParamCase3: 二重断面の中央 (7)・右 (3)・左 (4) の場所。 */
    @Test
    fun theThreePlacesOfAWiderTriangle() {
        fun ys(d: Drawing) = d.solved(2).let { listOf(it.pointCA.y, it.pointAB.y) }
        fun same(want: List<Double>, got: List<Double>) = assertTrue(want.zip(got).all { (a, b) -> near(a, b) }, "$want $got")
        assertTrue(near(4.330, fives.solved(1).pointBC.y) && near(0.0, fives.solved(1).pointCA.y))
        same(listOf(4.330, 0.0), ys(fives))
        for ((place, want) in listOf(1 to listOf(4.763, -0.433), 2 to listOf(4.330, -0.866), 0 to listOf(5.196, 0.0)))
            same(want, ys(done(fives, change(fives, 2, t(6f, 6f, 6f), joint(1, 1, Joint.Fit.Stepped, place)))))
    }

    /** testResetFromParamCase4: 昔は、親が閉じない長さなら伝えるのだけ止め、親子の長さが食い違ったまま残した。今は図面を変えずに断る。 */
    @Test
    fun aLengthTheParentCannotTakeDiffers() {
        val d = list(t(5f, 8f, 5f), (1 to 1) to (8f to 8f), (2 to 2) to (5f to 5f))
        assertEquals(Refusal.NotATriangle, refused(d, change(d, 2, t(12f, 12f, 12f))))
        assertEquals(listOf(8f, 8f), listOf(d.shape(1).b, d.shape(3).a))
    }

    /** testReset、testResetConnectedTriangles: 長さだけ直しても、つなぎは変わらない。根元も直せる。 */
    @Test
    fun lengthsAloneKeepTheJoint() {
        val d = list(t(5f, 5f, 5f), (1 to 1) to (5f to 5f), (1 to 2) to (5f to 5f))
        assertEquals(joint(1, 2), done(d, change(d, 3, t(5f, 6f, 6f))).figure(ItemId(3)).joint)
        val one = list(t(5f, 5f, 5f))
        assertEquals(t(7f, 7f, 7f), done(one, change(one, 1, t(7f, 7f, 7f))).shape(1))
    }

    /** testReplaceA: A を 2.5 にしても、B 点が親と離れない。 */
    @Test
    fun aShorterAStaysOnTheParent() {
        val d = list(t(5f, 5f, 5f), (1 to 2) to (5f to 5f))
        for (now in listOf(d, done(d, change(d, 2, t(2.5f, 5f, 5f))))) assertTrue(now.solved(2).pointAB.lengthTo(now.solved(1).pointBC) < 0.001)
    }

    /** testReplace: (3,2,4.5) にすると、昔は B に付いた 3 番の A が 4 のまま食い違った。今は 3 番が (2,3,5) で閉じないので断る。閉じる長さなら 3 番の A も変わる。 */
    @Test
    fun aRootLengthTheChildCannotTakeDiffers() {
        val d = list(t(3f, 4f, 5f), (1 to 2) to (3f to 4f), (1 to 1) to (3f to 5f))
        assertEquals(Refusal.NotATriangle, refused(d, change(d, 1, t(3f, 2f, 4.5f))))
        val e = done(d, change(d, 1, t(3f, 2.5f, 4.5f)))
        assertEquals(listOf(2.5f, 4.5f), listOf(e.shape(3).a, e.shape(2).a))
        assertEquals(3, e.figures.size)
    }

    /** testTriangleList: 4 つの列。根元を (5,5,5) にしても、番号と 3 番の A は変わらない。 */
    @Test
    fun aChainKeepsItsNumbers() {
        val d = list(t(3f, 4f, 5f), (1 to 2) to (3f to 4f), (2 to 1) to (4f to 5f), (3 to 2) to (3f to 4f))
        assertEquals(5f, d.shape(4).a)
        val e = done(d, change(d, 1, t(5f, 5f, 5f)))
        assertEquals(2, solve(e).numberOf(ItemId(2)))
        assertEquals(3f, e.shape(3).a)
    }

    /** testRemoveNode、testRemoveBranchThenRemoveRemaining。 */
    @Test
    fun aRemovedFigureLeavesItsSideFree() {
        val d = list(t(5f, 8f, 5f), (1 to 1) to (8f to 8f), (2 to 2) to (5f to 5f), (1 to 2) to (5f to 5f))
        done(d, Edit.RemoveFigure(ItemId(4))).let { assertEquals(3, it.figures.size); done(it, Edit.AddFigure(t(5f, 5f, 5f), joint = joint(1, 2))) }
        val e = done(list(t(5f, 8f, 5f), (1 to 1) to (8f to 8f), (1 to 2) to (5f to 5f)), Edit.RemoveFigure(ItemId(3)))
        assertEquals(joint(1, 1), e.figures[1].joint)
        assertEquals(2, solve(e).numberOf(ItemId(2)))
        val f = done(e, Edit.RemoveFigure(ItemId(2)))
        assertEquals(1, f.figures.size)
        done(f, Edit.AddFigure(t(8f, 5f, 5f), joint = joint(1, 1)))
    }

    /** testSeparateChild、testParentHaveAChild、testTriListSetChild: どの辺に誰が付いているか。 */
    @Test
    fun everySideKnowsItsChild() {
        val d = list(t(5f, 5f, 5f), (1 to 2) to (5f to 5f), (2 to 2) to (6f to 6f), (3 to 1) to (6f to 6f), (1 to 1) to (6f to 6f), (4 to 1) to (6f to 6f), (2 to 1) to (6f to 6f))
        assertEquals(setOf(1 to 1, 1 to 2, 2 to 1, 2 to 2, 3 to 1, 4 to 1), d.figures.mapNotNull { f -> f.joint?.let { it.parent.value to it.side } }.toSet())
    }

    /** testTriListSlide: 昔は同じ辺に 2 つ重ねられた。今は断る。最初の 1 つの場所は同じ。 */
    @Test
    fun aSecondFigureOnTheSameSideDiffers() {
        val d = list(t(5f, 5f, 5f), (1 to 2) to (5f to 5f))
        assertTrue(near(2.5, d.solved(2).pointBC.x))
        assertEquals(Refusal.SideTaken, refused(d, Edit.AddFigure(t(5f, 6f, 6f), joint = joint(1, 2))))
    }

    /** testTriListUndo: 二重断面で足す。元のテストは足すだけなので、戻す所まで見る。 */
    @Test
    fun aSteppedFigureCanBeUndone() {
        val one = list(t(5f, 5f, 5f))
        val two = done(one, Edit.AddFigure(t(6f, 5f, 5f), joint = joint(1, 1, Joint.Fit.Stepped, 0)))
        assertEquals(2, two.figures.size)
        assertEquals(one, History(one).record(two).undo().now)
    }

    /** testConnectionType、testConnectionType2、testConnectionType3 (rotateLCR の所): 寄せを送る順と場所。先の図形も付いて来る。 */
    @Test
    fun thePlaceGoesRound() {
        fun round(root: Shape.Triangle, s: Shape.Triangle, fit: Joint.Fit, want: List<Double>) {
            var d = done(list(root), Edit.AddFigure(s, joint = joint(1, 1, fit, 2)))
            d = done(d, Edit.AddFigure(t(s.b, 3f, 5f), joint = joint(2, 1)))
            for (y in want) {
                d = done(d, Edit.NextPlace(ItemId(2)))
                assertTrue(near(y, d.solved(2).pointCA.y), "$y ${d.solved(2).pointCA}")
                assertTrue(d.solved(3).pointCA.lengthTo(d.solved(2).pointBC) < 0.001)
            }
        }
        round(t(5f, 5f, 5f), t(4f, 5f, 5f), Joint.Fit.Stepped, listOf(3.8971, 3.4641, 4.3301))
        round(t(3f, 4f, 5f), t(3f, 4f, 5f), Joint.Fit.Apart, listOf(3.5, 3.0, 4.0))
        // 端の場所そのもの
        val one = list(t(3f, 4f, 5f))
        for ((side, place, x, y) in listOf(listOf(1.0, 2.0, -3.0, 4.0), listOf(2.0, 2.0, 0.0, 0.0), listOf(2.0, 0.0, -1.2, 1.6)))
            done(one, Edit.AddFigure(t(3f, 3f, 5f), joint = joint(1, side.toInt(), Joint.Fit.Stepped, place.toInt()))).solved(2).pointCA.let { assertTrue(near(it.toPoint(), Point(x, y)), "$side $place $it") }
    }

    /** testFloatConnection: 離して置いた場所。 */
    @Test
    fun anApartFigureHasItsPlace() {
        val d = list(t(3f, 4f, 5f), (1 to 2) to (3f to 4f))
        assertTrue(near(5.0, done(d, Edit.AddFigure(t(3f, 4f, 5f), joint = joint(2, 1, Joint.Fit.Apart))).solved(3).pointCA.y))
    }

    /** testRotate: 90 度を 4 回で元に戻る。 */
    @Test
    fun fourQuarterTurnsComeBack() {
        val d = list(t(3f, 4f, 5f), (1 to 2) to (3f to 4f))
        var e = d
        repeat(4) { e = done(e, Edit.TurnAll(-90f)) }
        for (n in 1..2) assertTrue(d.solved(n).corners.zip(e.solved(n).corners).all { (p, q) -> near(p, q) })
    }

    /** testRotateFloat: 全体を回した所までは同じ。昔はその後 1 番を直すと 1 番だけ元の向きに戻り、2 番と離れた。今は向きが残る。 */
    @Test
    fun turningThenChangingTheRootDiffers() {
        val d = done(list(t(3f, 4f, 5f)), Edit.AddFigure(t(4f, 3f, 5f), joint = joint(1, 1, Joint.Fit.Apart)))
        val e = done(d, Edit.TurnAll(-90f))
        fun ys(x: Drawing) = listOf(x.solved(1).pointBC.y, x.solved(2).pointBC.y)
        assertTrue(ys(e).zip(listOf(3.0, 7.0)).all { (a, b) -> near(a, b) }, "${ys(e)}")
        val f = done(e, change(e, 1, t(3f, 4f, 5f)))
        assertEquals(ys(e), ys(f))
    }

    /** testDedMapping: 控除は、置いた場所の図形に付く。testTriangleArea: 面積。 */
    @Test
    fun aDeductionBelongsToTheFigureUnderIt() {
        var d = list(t(5f, 5f, 5f), (1 to 1) to (5f to 5f))
        for (x in listOf(-2.5, -5.0)) d = done(d, Edit.AddDeduction("test", Hole.Circle(0.5f), Point(x, 2.5)))
        assertEquals(listOf<ItemId?>(ItemId(1), ItemId(2)), d.deductions.map { it.seat.on })
        assertEquals(12.0, solve(list(t(3f, 4f, 5f), (1 to 2) to (3f to 4f))).area)
    }
}
