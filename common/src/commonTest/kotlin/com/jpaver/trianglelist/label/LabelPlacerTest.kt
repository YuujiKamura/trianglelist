package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

    /** 省略を一切しない、定義どおりの費用。動かない障害物と引出線の対は無い場面だけを扱う。 */
    private fun plainCost(items: List<LabelPlacer.Item>, chosen: List<Int>, h: Double): Double {
        val w = LabelPlacer.Weights()
        fun padded(b: LabelBox) = LabelBox(b.center, b.widthMm + 0.2 * h, b.heightMm + 0.2 * h, b.rotationDeg)
        fun near(b: LabelBox, s: Pair<PointXY, PointXY>) = (padded(b).penetrationDepthSegment(s.first, s.second) ?: 0.0) > 1e-9
        val at = items.mapIndexed { i, item -> item.candidates[chosen[i]] }
        var sum = at.sumOf { it.preference }
        for (i in at.indices) for (j in i + 1 until at.size) {
            val a = at[i]; val b = at[j]
            for (x in a.boxes) for (y in b.boxes) {
                val d = x.penetrationDepth(y) ?: 0.0
                if (d > 1e-9) sum += w.labelOverlap * (1.0 + d / h) + w.perHit
            }
            for (s in a.leaders) for (y in b.boxes) if (near(y, s)) sum += w.leaderThroughLabel + w.perHit
            for (t in b.leaders) for (x in a.boxes) if (near(x, t)) sum += w.leaderThroughLabel + w.perHit
            for (s in a.leaders) for (t in b.leaders)
                if (LabelPlacer.properlyCross(s.first, s.second, t.first, t.second)) sum += w.leaderCrossesLeader + w.perHit
        }
        return sum
    }

    @Test
    fun `計算を省いても費用は定義どおりで、答えから 1 つ動かしてもそれ以上は下がらない`() {
        var crowded = 0
        for (seed in 0 until 200) {
            val r = Random(seed)
            val h = listOf(1.0, 0.35, 125.0)[seed % 3]
            val items = List(r.nextInt(2, 10)) { i ->
                val base = PointXY(r.nextDouble(4.0) * h, r.nextDouble(4.0) * h)
                val width = r.nextDouble(1.0, 4.0) * h
                val angle = if (i % 3 == 0) 0.0 else r.nextDouble(-180.0, 180.0)
                LabelPlacer.Item("t$i", List(r.nextInt(1, 12)) {
                    val c = PointXY(base.x + r.nextDouble(-3.0, 3.0) * h, base.y + r.nextDouble(-3.0, 3.0) * h)
                    val leader = if (r.nextInt(3) == 0) listOf(base to c) else emptyList()
                    LabelPlacer.Candidate(LabelBox(c, width, h, angle), leader, r.nextInt(0, 20) * 0.5)
                }, 0)
            }
            val none = LabelPlacer.Obstacles()
            val chosen = LabelPlacer.solve(items, none, h)
            val best = plainCost(items, chosen, h)
            assertEquals(best, LabelPlacer.totalCost(items, none, h, chosen), 1e-6, "seed $seed")
            if (best > 100) crowded++
            for (i in items.indices) for (c in items[i].candidates.indices) {
                val moved = chosen.toMutableList().also { it[i] = c }
                val cost = plainCost(items, moved, h)
                assertEquals(cost, LabelPlacer.totalCost(items, none, h, moved), 1e-6, "seed $seed 文字 $i 候補 $c")
                assertTrue(cost >= best - 1e-6, "seed $seed: 文字 $i を候補 $c へ動かすと $best → $cost に下がる")
            }
        }
        assertTrue(crowded in 20..180, "混んだ場面と空いた場面の両方を通す: $crowded")
    }
}
