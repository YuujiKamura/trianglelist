package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 文字の置き場所を、候補 × 費用の最小化で選ぶ (ADR 0012 C)。図形のことは知らない純粋な部分。
 *
 * 文字ごとに置き場所の候補 (箱 + 引出線 + 好み) を受け取り、
 * 「重なり + 引出線の損 + 好み」の合計が下がる限り、1 つずつ最良の候補へ移す (局所探索)。
 * 順序は入力順で固定、乱数なし。同じ入力からは同じ答えが出る。
 *
 * 重なりの重さは相手の種類で変える。深さは文字高で割って、縮尺に依らない値にする。
 * 地図製図の候補位置 + 目的関数の枠組み (Christensen, Marks, Shieber 1995) に沿う。
 */
object LabelPlacer {

    /** 置き場所の候補 1 つ。boxes は文字の箱、leaders は引出線、preference は好み (小さいほど好む)。 */
    class Candidate(val boxes: List<LabelBox>, val leaders: List<Pair<PointXY, PointXY>>, val preference: Double) {
        constructor(box: LabelBox, leaders: List<Pair<PointXY, PointXY>>, preference: Double) : this(listOf(box), leaders, preference)
    }

    /**
     * 動かす文字 1 つ。initial は探索の出発点。ownSegments は自分が乗っている辺 (障害物から外す)。
     */
    class Item(
        val id: String,
        val candidates: List<Candidate>,
        val initial: Int,
        val ownSegments: List<Pair<PointXY, PointXY>> = emptyList(),
    )

    /** 動かない障害物。 */
    class Obstacles(
        val segments: List<Pair<PointXY, PointXY>> = emptyList(),
        val circles: List<Pair<PointXY, Double>> = emptyList(),
        val boxes: List<LabelBox> = emptyList(),
    )

    /** 費用の重み。人が決める値なので 1 か所に置く。 */
    data class Weights(
        val labelOverlap: Double = 20.0,
        val circleOverlap: Double = 20.0,
        val edgeOverlap: Double = 8.0,
        val leaderCrossesLine: Double = 3.0,
        val leaderCrossesLeader: Double = 12.0,
        val leaderThroughLabel: Double = 8.0,
        /** 文字高に対して、この比より浅い重なりは数えない (辺に寄り添う配置を咎めない)。 */
        val touchRatio: Double = 0.02,
    )

    fun solve(items: List<Item>, obstacles: Obstacles, textHeight: Double, weights: Weights = Weights(), maxPasses: Int = 20): List<Int> {
        val ctx = Context(items, obstacles, textHeight, weights)
        val chosen = items.map { it.initial.coerceIn(0, it.candidates.lastIndex) }.toMutableList()
        repeat(maxPasses) {
            var changed = false
            for (i in items.indices) {
                val current = chosen[i]
                var best = current
                var bestCost = ctx.localCost(i, current, chosen)
                for (c in items[i].candidates.indices) {
                    if (c == current) continue
                    val cost = ctx.localCost(i, c, chosen)
                    if (cost < bestCost - 1e-9) { best = c; bestCost = cost }
                }
                if (best != current) { chosen[i] = best; changed = true }
            }
            if (!changed && !ctx.improvePairs(chosen)) return chosen
        }
        return chosen
    }

    /** 文字 i の候補ごとの費用 (ほかは chosen のまま)。調べる時に使う。 */
    fun candidateCosts(items: List<Item>, obstacles: Obstacles, textHeight: Double, chosen: List<Int>, i: Int, weights: Weights = Weights()): List<Pair<Double, Double>> {
        val ctx = Context(items, obstacles, textHeight, weights)
        return items[i].candidates.indices.map { c -> ctx.ownCost(i, c) to ctx.localCost(i, c, chosen) }
    }

    /** 全体の費用 (検査と比較用)。対になる費用は 1 回ずつ数える。 */
    fun totalCost(items: List<Item>, obstacles: Obstacles, textHeight: Double, chosen: List<Int>, weights: Weights = Weights()): Double {
        val ctx = Context(items, obstacles, textHeight, weights)
        var sum = 0.0
        for (i in items.indices) {
            sum += ctx.ownCost(i, chosen[i])
            for (j in ctx.neighbors[i]) if (j > i) sum += ctx.pairCost(i, chosen[i], j, chosen[j])
        }
        return sum
    }

    private class Context(val items: List<Item>, obstacles: Obstacles, val h: Double, val w: Weights) {
        private val touch = h * w.touchRatio
        private val grid = Grid(max(h * 4, 1e-9))
        private val segments = obstacles.segments
        private val circles = obstacles.circles
        private val boxes = obstacles.boxes

        init {
            segments.forEachIndexed { k, (a, b) -> grid.add(Grid.Ref(0, k), min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)) }
            circles.forEachIndexed { k, (c, r) -> grid.add(Grid.Ref(1, k), c.x - r, c.y - r, c.x + r, c.y + r) }
            boxes.forEachIndexed { k, b -> val r = b.boundingRadiusMm; grid.add(Grid.Ref(2, k), b.center.x - r, b.center.y - r, b.center.x + r, b.center.y + r) }
        }

        /** 候補ごとの、動かない相手との費用 + 好み。最初に 1 回だけ数える。 */
        private val fixed: List<DoubleArray> = items.map { item ->
            DoubleArray(item.candidates.size) { c -> fixedCost(item, item.candidates[c]) + item.candidates[c].preference }
        }

        /** 候補のどれかが届きうる相手だけを近所として持つ。 */
        val neighbors: List<IntArray> = run {
            val env = items.map { envelope(it) }
            val g = Grid(max(h * 8, 1e-9))
            env.forEachIndexed { i, e -> g.add(Grid.Ref(0, i), e[0], e[1], e[2], e[3]) }
            env.mapIndexed { i, e ->
                g.query(e[0], e[1], e[2], e[3]).map { it.index }.filter { j ->
                    j != i && env[j][0] <= e[2] && env[j][2] >= e[0] && env[j][1] <= e[3] && env[j][3] >= e[1]
                }.distinct().sorted().toIntArray()
            }
        }

        fun ownCost(i: Int, c: Int): Double = fixed[i][c]

        /**
         * 1 つずつでは抜けない谷を、重なっている 2 つを同時に動かして抜ける。
         * 下がる組が見つかれば 1 組だけ適用して true。
         */
        fun improvePairs(chosen: MutableList<Int>): Boolean {
            for (i in items.indices) for (j in neighbors[i]) {
                if (j <= i || pairCost(i, chosen[i], j, chosen[j]) <= 0.0) continue
                val base = localCost(i, chosen[i], chosen) + localCost(j, chosen[j], chosen) - pairCost(i, chosen[i], j, chosen[j])
                var best: Pair<Int, Int>? = null
                var bestCost = base
                val keepI = chosen[i]; val keepJ = chosen[j]
                for (ci in items[i].candidates.indices) for (cj in items[j].candidates.indices) {
                    if (ci == keepI && cj == keepJ) continue
                    chosen[i] = ci; chosen[j] = cj
                    val cost = localCost(i, ci, chosen) + localCost(j, cj, chosen) - pairCost(i, ci, j, cj)
                    if (cost < bestCost - 1e-9) { bestCost = cost; best = ci to cj }
                }
                chosen[i] = keepI; chosen[j] = keepJ
                if (best != null) { chosen[i] = best.first; chosen[j] = best.second; return true }
            }
            return false
        }

        fun localCost(i: Int, c: Int, chosen: List<Int>): Double {
            var sum = fixed[i][c]
            for (j in neighbors[i]) sum += pairCost(i, c, j, chosen[j])
            return sum
        }

        fun pairCost(i: Int, ci: Int, j: Int, cj: Int): Double {
            val a = items[i].candidates[ci]
            val b = items[j].candidates[cj]
            var sum = 0.0
            for (x in a.boxes) for (y in b.boxes) sum += overlap(x.penetrationDepth(y), w.labelOverlap)
            for (s in a.leaders) {
                for (y in b.boxes) if (deep(y.penetrationDepthSegment(s.first, s.second))) sum += w.leaderThroughLabel
                for (t in b.leaders) if (crosses(s, t)) sum += w.leaderCrossesLeader
            }
            for (t in b.leaders) for (x in a.boxes) if (deep(x.penetrationDepthSegment(t.first, t.second))) sum += w.leaderThroughLabel
            return sum
        }

        private fun fixedCost(item: Item, cand: Candidate): Double {
            var sum = 0.0
            for (box in cand.boxes) {
                val r = box.boundingRadiusMm
                for (ref in grid.query(box.center.x - r, box.center.y - r, box.center.x + r, box.center.y + r).distinct()) {
                    sum += when (ref.kind) {
                        0 -> { val s = segments[ref.index]; if (isOwn(item, s)) 0.0 else overlap(box.penetrationDepthSegment(s.first, s.second), w.edgeOverlap) }
                        1 -> { val (c, rad) = circles[ref.index]; overlap(box.penetrationDepthCircle(c, rad), w.circleOverlap) }
                        else -> overlap(box.penetrationDepth(boxes[ref.index]), w.labelOverlap)
                    }
                }
            }
            for (leader in cand.leaders) {
                val (a, b) = leader
                for (ref in grid.query(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)).distinct()) {
                    sum += when (ref.kind) {
                        0 -> { val s = segments[ref.index]; if (!isOwn(item, s) && crosses(leader, s)) w.leaderCrossesLine else 0.0 }
                        1 -> 0.0
                        else -> if (deep(boxes[ref.index].penetrationDepthSegment(a, b))) w.leaderThroughLabel else 0.0
                    }
                }
            }
            return sum
        }

        private fun overlap(depth: Double?, weight: Double): Double =
            if (depth == null || depth <= touch) 0.0 else weight * (1.0 + depth / h)

        private fun deep(depth: Double?): Boolean = depth != null && depth > touch

        private fun isOwn(item: Item, s: Pair<PointXY, PointXY>): Boolean = item.ownSegments.any { same(it, s) }

        private fun same(a: Pair<PointXY, PointXY>, b: Pair<PointXY, PointXY>): Boolean {
            val e = h * 1e-3
            fun near(p: PointXY, q: PointXY) = abs(p.x - q.x) <= e && abs(p.y - q.y) <= e
            return (near(a.first, b.first) && near(a.second, b.second)) || (near(a.first, b.second) && near(a.second, b.first))
        }

        /** 端点どうしが触れるだけの交わりは数えない (引出線は図形の頂点から出るため)。 */
        private fun crosses(s: Pair<PointXY, PointXY>, t: Pair<PointXY, PointXY>): Boolean {
            val (p, p2) = s
            val (q, q2) = t
            val rx = p2.x - p.x; val ry = p2.y - p.y
            val sx = q2.x - q.x; val sy = q2.y - q.y
            val den = rx * sy - ry * sx
            if (abs(den) < 1e-12) return false
            val qpx = q.x - p.x; val qpy = q.y - p.y
            val u = (qpx * sy - qpy * sx) / den
            val v = (qpx * ry - qpy * rx) / den
            val eps = 1e-6
            return u > eps && u < 1 - eps && v > eps && v < 1 - eps
        }

        private fun envelope(item: Item): DoubleArray {
            var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
            var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
            for (c in item.candidates) {
                for (b in c.boxes) { val r = b.boundingRadiusMm; x0 = min(x0, b.center.x - r); y0 = min(y0, b.center.y - r); x1 = max(x1, b.center.x + r); y1 = max(y1, b.center.y + r) }
                for ((a, b) in c.leaders) { x0 = min(x0, min(a.x, b.x)); y0 = min(y0, min(a.y, b.y)); x1 = max(x1, max(a.x, b.x)); y1 = max(y1, max(a.y, b.y)) }
            }
            return doubleArrayOf(x0, y0, x1, y1)
        }
    }

    /** 粗い当たりの絞り込み用の格子。 */
    private class Grid(val cell: Double) {
        data class Ref(val kind: Int, val index: Int)
        private val cells = HashMap<Long, MutableList<Ref>>()
        private fun key(ix: Long, iy: Long) = (ix shl 32) xor (iy and 0xffffffffL)
        fun add(ref: Ref, x0: Double, y0: Double, x1: Double, y1: Double) {
            for (ix in floor(x0 / cell).toLong()..floor(x1 / cell).toLong())
                for (iy in floor(y0 / cell).toLong()..floor(y1 / cell).toLong())
                    cells.getOrPut(key(ix, iy)) { mutableListOf() }.add(ref)
        }
        fun query(x0: Double, y0: Double, x1: Double, y1: Double): List<Ref> {
            val out = ArrayList<Ref>()
            for (ix in floor(x0 / cell).toLong()..floor(x1 / cell).toLong())
                for (iy in floor(y0 / cell).toLong()..floor(y1 / cell).toLong())
                    cells[key(ix, iy)]?.let { out.addAll(it) }
            return out
        }
    }
}
