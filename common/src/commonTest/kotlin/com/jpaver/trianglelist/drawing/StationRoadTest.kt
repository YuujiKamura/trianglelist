package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.datamanager.CsvCodec
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StationRoadTest {
    /** 頂点は起点右 (DA)、起点左 (AB)、終点左 (BC)、終点右 (CD) の順 ([com.jpaver.trianglelist.editmodel.Rectangle.vertices])。 */
    private class Quad(v: List<Point>) {
        val da = v[0]; val ab = v[1]; val bc = v[2]; val cd = v[3]
        val start = mid(da, ab)
        val end = mid(bc, cd)
        val center = mid(start, end)
    }

    private fun Solved.quad(i: Int) = Quad(shapes.getValue(drawing.figures[i].id).vertices().map { Point(it.x.toDouble(), it.y.toDouble()) })

    /** 解けて、面積が合い、CSV を往復しても同じ図面になる。 */
    private fun check(road: StationRoad, figures: Int, area: Double): Solved {
        val drawing = road.toDrawing()
        assertEquals(figures, drawing.figures.size)
        val solved = solve(drawing)
        assertEquals(drawing.figures.map { it.id }, solved.shapes.keys.toList())
        assertEquals(area, solved.area, 1e-9)
        val text = CsvCodec.serialize(DrawingFile.write(drawing))
        val again = DrawingFile.read(CsvCodec.parse(text))
        assertEquals(drawing, again)
        assertEquals(text, CsvCodec.serialize(DrawingFile.write(again)))
        return solved
    }

    private companion object {
        fun mid(p: Point, q: Point) = Point((p.x + q.x) / 2, (p.y + q.y) / 2)
    }

    private fun assertSame(expected: Point, actual: Point) =
        assertTrue(hypot(expected.x - actual.x, expected.y - actual.y) < 1e-3, "expected $expected, actual $actual")

    /** 右の台形が進む向きの右側にあり、左の台形と中心線の辺を端から端まで共有する。 */
    private fun assertPair(left: Quad, right: Quad) {
        val x = left.end.x - left.start.x
        val y = left.end.y - left.start.y
        assertTrue(x * (right.center.y - left.center.y) - y * (right.center.x - left.center.x) < 0.0, "右側に無い")
        assertSame(left.da, right.ab)
        assertSame(left.cd, right.bc)
    }

    @Test
    fun singleWidthTwoSpans() {
        val s = check(
            StationRoad(listOf(StationSpan("No.0", 10f, 3f, 3.5f), StationSpan("No.1", 10f, 3.5f, 4f))),
            figures = 2, area = 32.5 + 37.5,
        )
        val second = s.drawing.figures[1].joint!!
        assertEquals(Joint(s.drawing.figures[0].id, 2, Joint.Fit.Shared, 1), second)
        assertEquals(listOf("No.0", "No.1"), s.drawing.figures.map { it.name })
        assertSame(s.quad(0).end, s.quad(1).start)
    }

    @Test
    fun leftAndRightTwoSpansWithWidening() {
        val s = check(
            StationRoad(listOf(
                StationSpan("No.0", 10f, 3f, 3f, 3f, 3f),
                StationSpan("No.1", 10f, 3f, 4f, 3f, 3.5f),
            )),
            figures = 4, area = 30.0 + 30.0 + 35.0 + 32.5,
        )
        assertPair(s.quad(0), s.quad(1))
        assertPair(s.quad(2), s.quad(3))
        // 中心線が区間をまたいで続く
        assertSame(s.quad(0).cd, s.quad(2).da)
        assertEquals(Joint.Fit.Shared, s.drawing.figures[2].joint!!.fit)
        assertEquals(s.drawing.figures[2].id, s.drawing.figures[3].joint!!.parent)
    }

    @Test
    fun stepKeepsTheCenterLine() {
        val both = check(
            StationRoad(listOf(
                StationSpan("No.0", 10f, 3f, 3f, 2f, 2f),
                StationSpan("No.1", 10f, 4f, 4f, 2.5f, 2.5f),
            )),
            figures = 4, area = 30.0 + 20.0 + 40.0 + 25.0,
        )
        assertEquals(Joint.Fit.Stepped, both.drawing.figures[2].joint!!.fit)
        assertPair(both.quad(0), both.quad(1))
        assertPair(both.quad(2), both.quad(3))
        assertSame(both.quad(0).cd, both.quad(2).da)

        val single = check(
            StationRoad(listOf(StationSpan("No.0", 10f, 3f, 3f), StationSpan("No.1", 10f, 4f, 4f))),
            figures = 2, area = 30.0 + 40.0,
        )
        assertEquals(Joint.Fit.Stepped, single.drawing.figures[1].joint!!.fit)
        assertSame(single.quad(0).end, single.quad(1).start)
    }

    @Test
    fun spanThatCannotBeDrawnIsRefused() {
        assertFailsWith<IllegalArgumentException> { StationSpan("", 0f, 3f, 3f) }
        assertFailsWith<IllegalArgumentException> { StationSpan("", 10f, 0f, 3f) }
        assertFailsWith<IllegalArgumentException> { StationSpan("", 10f, 3f, 3f, rightStart = 2f) }
        assertFailsWith<IllegalArgumentException> { StationSpan("", 10f, 3f, 3f, align = 3) }
    }
}
