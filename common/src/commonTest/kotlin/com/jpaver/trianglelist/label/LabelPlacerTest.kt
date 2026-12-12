package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import kotlin.test.Test
import kotlin.test.assertEquals

/** ADR 0012 C: 候補 × 費用の最小化。重なりと引出線の損を足した値が最小の組合せを選ぶ */
class LabelPlacerTest {

    private fun box(x: Double, y: Double, w: Double = 2.0, h: Double = 1.0) = LabelBox(PointXY(x, y), w, h, 0.0)
    private fun cand(x: Double, y: Double, pref: Double, leader: Pair<PointXY, PointXY>? = null) =
        LabelPlacer.Candidate(box(x, y), listOfNotNull(leader), pref)

    @Test
    fun `重ならなければ一番好む候補のまま動かさない`() {
        val items = listOf(
            LabelPlacer.Item("a", listOf(cand(0.0, 0.0, 0.0), cand(0.0, 5.0, 1.0)), 0),
            LabelPlacer.Item("b", listOf(cand(10.0, 0.0, 0.0), cand(10.0, 5.0, 1.0)), 0),
        )
        assertEquals(listOf(0, 0), LabelPlacer.solve(items, LabelPlacer.Obstacles(), 1.0))
    }

    @Test
    fun `重なる 2 つは片方だけを次に好む候補へ動かす`() {
        val items = listOf(
            LabelPlacer.Item("a", listOf(cand(0.0, 0.0, 0.0), cand(0.0, 5.0, 1.0)), 0),
            LabelPlacer.Item("b", listOf(cand(0.5, 0.0, 0.0), cand(0.5, -5.0, 1.0)), 0),
        )
        val chosen = LabelPlacer.solve(items, LabelPlacer.Obstacles(), 1.0)
        assertEquals(1, chosen.count { it == 1 }, "動くのは 1 つだけ: $chosen")
    }

    @Test
    fun `固定の線に当たる候補より当たらない候補を選ぶ`() {
        val wall = PointXY(0.0, -1.0) to PointXY(0.0, 1.0)
        val items = listOf(LabelPlacer.Item("a", listOf(cand(0.0, 0.0, 0.0), cand(0.0, 5.0, 1.0)), 0))
        assertEquals(listOf(1), LabelPlacer.solve(items, LabelPlacer.Obstacles(segments = listOf(wall)), 1.0))
    }

    @Test
    fun `自分の辺は障害物から外す`() {
        val own = PointXY(-3.0, -0.5) to PointXY(3.0, -0.5)
        val items = listOf(LabelPlacer.Item("a", listOf(cand(0.0, 0.0, 0.0), cand(0.0, 5.0, 1.0)), 0, ownSegments = listOf(own)))
        assertEquals(listOf(0), LabelPlacer.solve(items, LabelPlacer.Obstacles(segments = listOf(own)), 1.0))
    }

    @Test
    fun `引出線どうしが交わる組合せは選ばない`() {
        // a と b は中央 (好み 0) だと重なる。旗揚げは両方とも右上と左上があり、
        // a 右上 × b 左上 は引出線が交差する
        val aRight = cand(4.0, 3.0, 2.0, PointXY(0.0, 0.0) to PointXY(4.0, 3.0))
        val aLeft = cand(-4.0, 3.0, 2.0, PointXY(0.0, 0.0) to PointXY(-4.0, 3.0))
        val bLeft = cand(-3.0, 3.0, 2.0, PointXY(1.0, 0.0) to PointXY(-3.0, 3.0))
        val bRight = cand(5.0, 6.0, 2.5, PointXY(1.0, 0.0) to PointXY(5.0, 6.0))
        val items = listOf(
            LabelPlacer.Item("a", listOf(cand(0.0, 0.0, 0.0), aRight, aLeft), 0),
            LabelPlacer.Item("b", listOf(cand(0.5, 0.0, 0.0), bLeft, bRight), 0),
        )
        val chosen = LabelPlacer.solve(items, LabelPlacer.Obstacles(), 1.0)
        val crossing = chosen == listOf(1, 1)
        assertEquals(false, crossing, "引出線が交差する組合せ: $chosen")
    }

    @Test
    fun `同じ入力からは毎回同じ答え`() {
        val items = (0 until 30).map { i ->
            LabelPlacer.Item("$i", listOf(cand(i * 0.7, 0.0, 0.0), cand(i * 0.7, 2.0, 1.0), cand(i * 0.7, -2.0, 1.0)), 0)
        }
        val a = LabelPlacer.solve(items, LabelPlacer.Obstacles(), 1.0)
        val b = LabelPlacer.solve(items, LabelPlacer.Obstacles(), 1.0)
        assertEquals(a, b)
    }

    @Test
    fun `費用の合計は初期配置より下がる`() {
        val items = (0 until 30).map { i ->
            LabelPlacer.Item("$i", listOf(cand(i * 0.7, 0.0, 0.0), cand(i * 0.7, 2.0, 1.0), cand(i * 0.7, -2.0, 1.0)), 0)
        }
        val obstacles = LabelPlacer.Obstacles()
        val start = LabelPlacer.totalCost(items, obstacles, 1.0, items.map { it.initial })
        val end = LabelPlacer.totalCost(items, obstacles, 1.0, LabelPlacer.solve(items, obstacles, 1.0))
        assert(end < start) { "$start -> $end" }
    }
}
