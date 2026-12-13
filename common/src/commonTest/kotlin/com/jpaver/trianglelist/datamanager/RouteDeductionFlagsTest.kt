package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Deduction
import kotlin.math.abs
import kotlin.test.*

class RouteDeductionFlagsTest {
    private val road = listOf(PointXY(-10.0, -3.0), PointXY(10.0, 3.0), PointXY(-10.0, 3.0), PointXY(-10.0, -3.0), PointXY(10.0, -3.0), PointXY(10.0, 3.0))
    private val roadOutline = road.chunked(3)
    private fun flag(i: Int, y: Double, x: Double = 0.0) = Deduction(i, "汚水", 0.97f, type = "Circle",
        point = PointXY(x, y), pointFlag = PointXY(80.0, -80.0))

    // 旗 1 本 = 引出線 1 本 (控除の位置 → 折れ点) + 折れ点を起点とする横線 1 本 + 横線の上の文字
    @Test fun nearColumnLeavesTheShorterLeaderVertical() {
        val ink = RouteDeductionFlags.place(listOf(flag(1, -0.3, 0.08), flag(2, -1.8)), road,
            roadOutline, 40.0, 0.625f, 1, labels = emptyList())
        val lines = ink.filterIsInstance<DrawPrim.Line>()
        val long = lines[0]
        val short = lines[2]
        assertEquals(short.p1.x, short.p2.x)
        val t = (short.p1.y - long.p1.y) / (long.p2.y - long.p1.y)
        assertTrue(long.p1.x + t * (long.p2.x - long.p1.x) < short.p1.x)
    }

    @Test fun boundaryFlagsPointAwayFromTheOppositeEdge() {
        val edges = listOf(-1.0, 2.0).map { y -> PointXY(-5.0, y) to PointXY(5.0, y) }
        val ink = RouteDeductionFlags.place(listOf(flag(1, -1.0), flag(2, 2.0), flag(3, -0.8, 2.0)),
            road, roadOutline, 40.0, 0.625f, 1, exposed = edges)
        val lines = ink.filterIsInstance<DrawPrim.Line>()
        assertTrue(lines[0].p2.y < -3 && lines[2].p2.y > 3 && lines[4].p2.y < -3)
        assertEquals(2.0, lines[4].p1.x)
    }

    @Test fun nearbyDeductionsUseSeparateExitsBeforePlacingLabels() {
        val edges = listOf(PointXY(-5.0, 2.0) to PointXY(5.0, 2.0),
            PointXY(-5.0, -1.0) to PointXY(5.0, -1.0))
        val ink = RouteDeductionFlags.place(listOf(flag(1, 0.8), flag(2, 0.2)), road, roadOutline,
            40.0, 0.625f, 1, exposed = edges)
        val lines = ink.filterIsInstance<DrawPrim.Line>()
        assertTrue(lines[0].p2.y > 3 && lines[2].p2.y < -3)
        assertEquals(0.0, lines[0].p2.x)
        assertEquals(0.0, lines[2].p2.x)
    }

    @Test fun eachFlagIsOneLeaderOneLineAndText() {
        // 横線より離れた 2 本は別の群。それぞれ近い側へ真上・真下
        val items = RouteDeductionFlags.place(listOf(flag(1, 1.0, -5.0), flag(2, -1.0, 5.0)), road, roadOutline, 40.0, 0.625f, 1)
        val lines = items.filterIsInstance<DrawPrim.Line>()
        val text = items.filterIsInstance<DrawPrim.Text>()
        assertEquals(4, lines.size)
        assertEquals(2, text.size)
        for (k in 0..1) {
            val leader = lines[2 * k]
            val line = lines[2 * k + 1]
            assertEquals(PointXY(if (k == 0) -5.0 else 5.0, if (k == 0) 1.0 else -1.0), leader.p1)
            assertEquals(leader.p2, line.p1, "横線は折れ点から始まる (左起点)")
            assertEquals(line.p1.y, line.p2.y)
            assertEquals(leader.p1.x, leader.p2.x, 1e-9)
            assertTrue(text[k].pos.y > line.p1.y && text[k].pos.x > line.p1.x)
        }
        assertTrue(lines[1].p1.y > 3 && lines[3].p1.y < -3)
    }

    @Test fun lineHeightFollowsLocalOutlineNotFarObstacles() {
        val far = listOf(PointXY(30.0, 20.0))
        val items = RouteDeductionFlags.place(listOf(flag(1, 1.0)), road, roadOutline + listOf(far), 80.0, 0.625f, 1)
        val line = items.filterIsInstance<DrawPrim.Line>()[1]
        assertTrue(line.p1.y in 3.0..3.0 + 0.625, "line y=${line.p1.y}")
    }

    @Test fun signsAndDimensionsUnderTheFlagAreCleared() {
        val marks = listOf(PointXY(-3.0, -5.0), PointXY(7.0, 6.0))
        val items = RouteDeductionFlags.place(listOf(flag(1, 1.0, 5.0), flag(2, -1.0, -5.0)), road, marks.map { listOf(it) }, 40.0, 0.625f, 1)
        val lines = items.filterIsInstance<DrawPrim.Line>()
        assertTrue(lines[1].p1.y > 6 && lines[3].p1.y < -5 - 0.625)
    }

    // 旗は境目の線を越えない (控除と同じ側に折れ点・横線の両端がある)
    @Test fun flagNeverCrossesASeam() {
        val seam = PointXY(0.5, 0.0) to PointXY(-3.0, 12.0)
        val items = RouteDeductionFlags.place(listOf(flag(1, 1.0)), road, roadOutline, 40.0, 0.625f, 1,
            seams = listOf(seam))
        val (leader, line) = items.filterIsInstance<DrawPrim.Line>()
        fun side(p: PointXY) = (seam.second.x - seam.first.x) * (p.y - seam.first.y) - (seam.second.y - seam.first.y) * (p.x - seam.first.x)
        val own = side(leader.p1)
        for (p in listOf(leader.p2, line.p1, line.p2)) assertTrue(side(p) * own > 0, "$p")
    }

    // 近い旗は群で同じ向き。引出線どうし・引出線と横線が交わらない
    @Test fun nearbyFlagsShareOneDirectionAndDoNotCross() {
        val ds = listOf(flag(1, 1.0, 0.0), flag(2, 1.5, 1.0), flag(3, 0.5, 2.0))
        val lines = RouteDeductionFlags.place(ds, road, roadOutline, 40.0, 0.625f, 1).filterIsInstance<DrawPrim.Line>()
        val leaders = lines.filterIndexed { i, _ -> i % 2 == 0 }
        val shelves = lines.filterIndexed { i, _ -> i % 2 == 1 }
        val slopes = leaders.map { (it.p2.x - it.p1.x) / (it.p2.y - it.p1.y) }
        slopes.forEach { assertEquals(slopes[0], it, 1e-9) }
        fun crosses(a: DrawPrim.Line, b: DrawPrim.Line): Boolean {
            fun side(p: PointXY, q: PointXY, r: PointXY) = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
            return side(b.p1, b.p2, a.p1) * side(b.p1, b.p2, a.p2) < 0 && side(a.p1, a.p2, b.p1) * side(a.p1, a.p2, b.p2) < 0
        }
        for (a in leaders.indices) for (b in leaders.indices) if (a != b) {
            assertFalse(crosses(leaders[a], leaders[b]))
            assertFalse(crosses(leaders[a], shelves[b]))
        }
        assertTrue(abs(shelves[0].p1.y - shelves[1].p1.y) >= 0.625 * 1.6 - 1e-9)
    }
}
