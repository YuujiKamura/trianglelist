package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.DimensionSpec
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0012: 寸法値の配置。D 路線 (2026-12-12) の 37〜45 番のように、幅 1.5〜3 m・長さ 3〜4 m の
 * 細い三角形が交互に並び、文字が辺に入りきらない区間を合成して確かめる。
 */
class DimensionPlacerTest {

    private fun route(widths: List<Float>, step: Float, startDeg: Float): TriangleList {
        val list = TriangleList()
        val w0 = widths[0]
        list.add(Triangle(w0, step, hypot(step.toDouble(), w0.toDouble()).toFloat(), PointXY(0f, 0f), startDeg), true)
        for (i in 1 until widths.size) {
            val prev = list.getBy(list.size())
            val w = widths[i]
            if (i % 2 == 1) list.add(Triangle(prev, 2, w, step), true)
            else list.add(Triangle(prev, 1, step, hypot(step.toDouble(), w.toDouble()).toFloat()), true)
        }
        return list
    }

    private fun edit(list: TriangleList): EditList<CycleShape> {
        val e = EditList<CycleShape>()
        for (i in 1..list.size()) e.add(list.getBy(i))
        return e
    }

    private data class Score(val labelOverlaps: Int, val leaderCrossings: Int, val flags: Int)

    private fun score(list: EditList<CycleShape>, ts: Float): Score {
        val report = ModelOverlapAnalyzer.analyze(list, ts)
        val overlaps = report.pairs.count { it.otherKind == ObstacleKind.LABEL && it.depthMm > ts * 0.02 }
        val leaders = mutableListOf<Pair<PointXY, PointXY>>()
        list.forEachItem { s -> s.emitDimensionSpecs(1f, 0).filter { it.side < 3 && it.h > 2 }.forEach { leaders += it.place.pointA to it.place.pointB } }
        var crossings = 0
        for (i in leaders.indices) for (j in i + 1 until leaders.size) if (properCross(leaders[i], leaders[j])) crossings++
        return Score(overlaps, crossings, leaders.size)
    }

    private fun properCross(s: Pair<PointXY, PointXY>, t: Pair<PointXY, PointXY>): Boolean {
        val (p, p2) = s; val (q, q2) = t
        val rx = p2.x - p.x; val ry = p2.y - p.y; val sx = q2.x - q.x; val sy = q2.y - q.y
        val den = rx * sy - ry * sx
        if (kotlin.math.abs(den) < 1e-12) return false
        val u = ((q.x - p.x) * sy - (q.y - p.y) * sx) / den
        val v = ((q.x - p.x) * ry - (q.y - p.y) * rx) / den
        return u > 1e-6 && u < 1 - 1e-6 && v > 1e-6 && v < 1 - 1e-6
    }

    private val widths = listOf(1.55f, 3.4f, 1.58f, 3.37f, 1.9f, 3.4f, 1.6f, 4.35f, 2.65f, 2.18f, 3.0f, 1.6f, 2.2f, 3.1f)

    @Test
    fun `細い区間で今の退避より重なりが少なく引出線は交わらず旗揚げも増えない`() {
        val ts = 0.625f
        for (deg in listOf(0f, 37f, 90f, 180f, 271f)) for (step in listOf(3.0f, 4.0f)) {
            val escape = edit(route(widths, step, deg))
            LabelArrangeReset.reset(escape)
            NumberCircleEscape.apply(escape, NumberCircleEscape.solve(escape, ts))
            DimensionTextEscape.apply(escape, DimensionTextEscape.solve(escape, ts))
            val before = score(escape, ts)

            val placed = edit(route(widths, step, deg))
            LabelArrangeReset.reset(placed)
            NumberCircleEscape.apply(placed, NumberCircleEscape.solve(placed, ts))
            DimensionPlacer.apply(placed, DimensionPlacer.solve(placed, ts))
            val after = score(placed, ts)

            val tag = "deg=$deg step=$step 退避 $before / 新 $after"
            assertTrue(after.labelOverlaps <= before.labelOverlaps, tag)
            assertEquals(0, after.leaderCrossings, tag)
            assertTrue(after.flags <= before.flags, tag)
        }
    }

    @Test
    fun `余裕のある図形では寸法を動かさない`() {
        val list = edit(route(listOf(6f, 6f, 6f, 6f), 10f, 0f))
        LabelArrangeReset.reset(list)
        assertEquals(emptyList(), DimensionPlacer.solve(list, 0.25f))
    }

    @Test
    fun `手で動かした寸法は重ならなければそのまま`() {
        val list = edit(route(listOf(6f, 6f, 6f, 6f), 10f, 0f))
        val t = list.get(2) as Triangle
        t.dimHorizontal.b = 1
        t.dim.flag[1].isMovedByUser = true
        LabelArrangeReset.reset(list)
        assertTrue(DimensionPlacer.solve(list, 0.25f).none { it.shapeNumber == 2 && it.side == 1 })
    }

    @Test
    fun `二度回しても同じ配置 (冪等)`() {
        val ts = 0.625f
        val list = edit(route(widths, 3.5f, 20f))
        LabelArrangeReset.reset(list)
        DimensionPlacer.apply(list, DimensionPlacer.solve(list, ts))
        LabelArrangeReset.reset(list)
        val first = (1..list.size()).map { (list.get(it) as Triangle).let { t -> Triple(t.dimHorizontal.a, t.dimHorizontal.b, t.dimHorizontal.c) } }
        DimensionPlacer.apply(list, DimensionPlacer.solve(list, ts))
        val second = (1..list.size()).map { (list.get(it) as Triangle).let { t -> Triple(t.dimHorizontal.a, t.dimHorizontal.b, t.dimHorizontal.c) } }
        assertEquals(first.size, second.size)
        LabelArrangeReset.reset(list)
        DimensionPlacer.apply(list, DimensionPlacer.solve(list, ts))
        val third = (1..list.size()).map { (list.get(it) as Triangle).let { t -> Triple(t.dimHorizontal.a, t.dimHorizontal.b, t.dimHorizontal.c) } }
        assertEquals(second, third)
    }
    // D 路線 313→314 (2026-12-12): 314 が次の紙の先頭に来ると、親と共有する A 辺 5.57 を
    // 314 の側にもう一度書く。細い三角形なので B 辺 5.16 の文字と重なっていた。
    @Test
    fun ページ頭でもう一度書くA辺も判定に入る() {
        val ts = 0.625f
        // 313, 314 の行から番号と座標だけ外したもの (縦の配置 313: 3,1,3 / 314: 3,3,1 を含む)
        val nl = 10.toChar().toString()
        val list = com.jpaver.trianglelist.web.WebCsvReader.read(
            "1, 6.5, 7.5, 5.57, -1, -1, , 0, 0, false, 4, 0, 0, 0, 3, 1, 3, 1, 0, 2, false, false, 225.49492, 0, 0, -86.44071" + nl +
            "2, 5.57, 5.16, 2.05, 1, 2, , 0, 0, false, 4, 0, 0, 0, 3, 3, 1, 2, 0, 2, false, false, 149.09367, 0, 0, -86.44071" + nl,
        ).apply { setChildsToAllParents() }
        val e = edit(list)
        LabelArrangeReset.reset(e)
        val t = list.getBy(2)
        fun box(spec: DimensionSpec) = TextFootprint.box(spec.text, ts.toDouble(), alignH = 1,
            alignV = spec.place.verticalDxf, angleDeg = spec.angle, anchor = spec.place.dimpoint)
        t.applyDimTextSize(ts)
        assertTrue(box(t.sideADimensionSpec()).intersects(box(t.emitDimensionSpecs(1f, 0).first { it.side == 1 })),
            "前提: 何もしなければ A 辺と B 辺の文字が重なる")
        DimensionPlacer.apply(e, DimensionPlacer.solve(e, ts, seamSideA = setOf(2)))
        val a = box(t.sideADimensionSpec())
        val others = t.emitDimensionSpecs(1f, 0).filter { it.side in 1..2 }.map(::box)
        assertTrue(others.none { it.intersects(a) }, "ページ頭の A 辺の文字が B/C 辺の文字と重なっている")
    }
}
