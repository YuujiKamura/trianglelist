package com.jpaver.trianglelist.drawing

import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 1 番の 2 つの辺に 2 番と 3 番、3 番の先に 4 番が付いた、枝分かれした図面。
 * 2 番の長さを変えて 1 番の辺が変わる時、別の枝の 3 番・4 番・控除も合うかを見る ([EveryCombinationTest] は一列だけ)。
 */
class BranchingTest {
    private class Case(val label: String, val drawing: Drawing)

    private val triangle = Shape.Triangle(6f, 5f, 4.5f)
    private val trapezoid = Shape.Trapezoid(4f, 3f, 5f, 1)

    private val cases: List<Case> by lazy {
        val fits = listOf(Joint.Fit.Shared, Joint.Fit.Stepped, Joint.Fit.Apart)
        val kinds = listOf(triangle, trapezoid, trapezoid.copy(ownSide = 1))
        val all = mutableListOf<Case>()
        for (root in listOf(triangle, trapezoid)) {
            val sides = if (root is Shape.Trapezoid) listOf(1, 2, 3) else listOf(1, 2)
            for (x in sides) for (y in sides - x) for (two in kinds) for (three in kinds) for (four in kinds.take(2)) for (f2 in fits) for (f3 in fits) for (f4 in fits) for (angle in listOf(0f, 37f)) {
                var d = Drawing(angle = angle).with(root, "1").with(two, "2", Joint(ItemId(1), x, f2, if (f2 == Joint.Fit.Shared) 2 else 1)).with(three, "3", Joint(ItemId(1), y, f3, if (f3 == Joint.Fit.Shared) 2 else 0))
                d = d.with(four, "4", Joint(ItemId(3), 2, f4, if (f4 == Joint.Fit.Shared) 2 else 1))
                val solved = solve(d)
                for (n in 1..4) solved.shapes.getValue(ItemId(n)).centroid().let { c -> d = d.hole("桝$n", Hole.Box(0.6f, 0.4f), Point(c.x + 0.05, c.y - 0.1), 15.0, Point(c.x + 2, c.y + 1).takeIf { n % 2 == 0 }) }
                all += Case("${root.javaClass.simpleName}: 辺 $x に $two $f2、辺 $y に $three $f3、その先に $four $f4、向き $angle", d)
            }
        }
        all
    }

    /** 載る長さ・ほかの長さを変える、つなぐ辺を替える。 */
    private fun edits(d: Drawing): List<Edit> = buildList {
        for (n in 1..4) {
            val f = d.figure(ItemId(n))
            val shapes = when (val s = d.shapeOf(f.id)!!) {
                is Shape.Triangle -> listOf(s.copy(a = s.a + 0.4f), s.copy(a = s.a - 0.3f), s.copy(b = s.b + 0.25f), s.copy(c = s.c - 0.35f))
                is Shape.Trapezoid -> listOf(s.copy(near = s.near + 0.4f), s.copy(far = s.far + 0.7f), s.copy(length = s.length - 0.3f), s.copy(align = 2))
            }
            for (s in shapes) add(Edit.ChangeFigure(f.id, s, f.name, f.joint))
            add(Edit.ChangeFigure(f.id, if (d.shapeOf(f.id) is Shape.Triangle) trapezoid else triangle, f.name, f.joint))
            f.joint?.let { j -> for (side in 1..3) add(Edit.ChangeFigure(f.id, d.shapeOf(f.id)!!, f.name, j.copy(side = side))) }
            add(Edit.RemoveFigure(f.id)); add(Edit.TurnPart(f.id, 25f)); add(Edit.NextPlace(f.id))
        }
        add(Edit.ChangeFigure(ItemId(4), d.shapeOf(ItemId(4))!!, "4", Joint(ItemId(2), 2)))
        add(Edit.TurnAll(-50f))
    }

    @Test
    fun theOtherBranchFollowsToo() {
        val failures = Collections.synchronizedList(mutableListOf<Pair<String, List<String>>>())
        val (count, both) = AtomicInteger() to AtomicInteger()
        cases.parallelStream().forEach { c ->
            drawingWrong(c.drawing).let { if (it.isNotEmpty()) failures += c.label to it }
            for (e in edits(c.drawing)) {
                count.incrementAndGet()
                val (next, wrong) = step(c.drawing, e)
                if (e is Edit.ChangeFigure && e.id == ItemId(2) && next.figure(ItemId(1)) != c.drawing.figure(ItemId(1))) both.incrementAndGet()
                val all = wrong.ifEmpty { if (next == c.drawing) wrong else drawingWrong(next) }
                if (all.isNotEmpty()) failures += "${c.label}\n    $e" to all
            }
        }
        println("枝分かれ: 図面 ${cases.size}、操作 $count 件、2 番を直して 1 番も変わった $both、失敗 ${failures.size}")
        assertTrue(failures.isEmpty(), summary(failures.toList(), count.get()))
        assertTrue(both.get() > 500, "2 番から 1 番へ伝わる手が $both しか無い")
    }

    /** 数字で書いた 1 つの例。2 番の A を 5 → 6 にすると 1 番の B が 6 になり、C 辺の 3 番と、その先の 4 番と控除も付いて動く。 */
    @Test
    fun changingOneBranchMovesTheOther() {
        val t = Shape.Triangle(5f, 5f, 5f)
        var d = Drawing()
        fun go(e: Edit) { d = (edit(d, e) as EditResult.Done).drawing }
        go(Edit.AddFigure(t)); go(Edit.AddFigure(t, joint = Joint(ItemId(1), 1))); go(Edit.AddFigure(t, joint = Joint(ItemId(1), 2))); go(Edit.AddFigure(t, joint = Joint(ItemId(3), 1)))
        for (n in 3..4) solve(d).shapes.getValue(ItemId(n)).centroid().let { go(Edit.AddDeduction("桝", Hole.Box(0.5f, 0.5f), Point(it.x, it.y))) }
        val was = Look(d)
        go(Edit.ChangeFigure(ItemId(2), t.copy(a = 6f), "", Joint(ItemId(1), 1)))
        val now = Look(d)
        assertEquals(listOf(Shape.Triangle(5f, 6f, 5f), Shape.Triangle(6f, 5f, 5f), t, t), d.figures.map { d.shapeOf(it.id) })
        fun line(l: Look, id: Int, side: Int) = l.solved.shapes.getValue(ItemId(id)).getLine(side).let { it.left.toPoint() to it.right.toPoint() }
        for ((child, side) in listOf(2 to 1, 3 to 2)) line(now, 1, side).let { (a, b) -> line(now, child, 0).let { (p, q) -> assertTrue(near(a, q) && near(b, p), "$child 番") } }
        line(now, 3, 1).let { (a, b) -> line(now, 4, 0).let { (p, q) -> assertTrue(near(a, q) && near(b, p), "4 番") } }
        assertTrue(!near(line(was, 3, 0).second, line(now, 3, 0).second) || !near(line(was, 3, 0).first, line(now, 3, 0).first), "3 番が動いていない")
        for ((i, x) in d.deductions.withIndex()) {
            val c = now.solved.shapes.getValue(ItemId(3 + i)).centroid()
            assertEquals(ItemId(3 + i), x.seat.on)
            assertTrue(near(Point(c.x, c.y), now.deductions.getValue(x.id).at), "控除 ${3 + i}")
            val turned = now.solved.shapes.getValue(x.seat.on!!).getLine(0).getAngle() - was.solved.shapes.getValue(x.seat.on!!).getLine(0).getAngle()
            assertTrue(turnNear(was.deductions.getValue(x.id).turn!! + turned, now.deductions.getValue(x.id).turn!!), "控除 ${3 + i} の向き")
        }
    }
}
