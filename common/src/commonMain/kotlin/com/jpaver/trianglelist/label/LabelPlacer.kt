package com.jpaver.trianglelist.label

import com.jpaver.trianglelist.datamanager.ExportWork

import com.example.trilib.PointXY
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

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
        val pairedLeaderId: String? = null,
        val fixedFlags: CollisionField? = null,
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
        // 引出線が文字を貫くと文字が読めない。文字どうしの重なりと同じ重さ (2026-12-12 user「322 の番号の引き出し線」)
        val leaderThroughLabel: Double = 20.0,
        /**
         * 当たり 1 件ごとの定額。好みより必ず重くして、当たりの件数を先に減らす (2026-12-12 Codex 実測の提案)。
         * 引出線が図形の辺をまたぐのは当たりに数えない。
         */
        val perHit: Double = 100.0,
        /** 文字高に対して、この比より浅い重なりは数えない (辺に寄り添う配置を咎めない)。 */
        val touchRatio: Double = 0.02,
        val splitLeaders: Double = 4.0,
    )

    /** 線分 p-p2 と q-q2 が内側で交わるか。端点どうしが触れるだけの交わりは数えない (引出線は図形の頂点から出るため)。 */
    fun properlyCross(p: PointXY, p2: PointXY, q: PointXY, q2: PointXY): Boolean {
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

    fun solve(
        items: List<Item>,
        obstacles: Obstacles,
        textHeight: Double,
        weights: Weights = Weights(),
        maxPasses: Int = 60,
        profile: SolverProfile = SolverProfilePolicy.active,
    ): List<Int> {
        val work = ExportWork.active
        val ctx = ExportWork.timeActive(ExportWork.PLACER_SETUP) { Context(items, obstacles, textHeight, weights, profile) }
        work?.let { w ->
            w.placerItems += items.size
            w.placerCandidates += items.sumOf { it.candidates.size }
            w.placerNeighbors += ctx.neighbors.sumOf { it.size.toLong() }
        }
        val chosen = items.map { it.initial.coerceIn(0, it.candidates.lastIndex) }.toMutableList()
        if (profile.twoStage) {
            repeat(min(maxPasses, 6)) {
                var changed = false
                for (i in items.indices) {
                    val isDim = !items[i].id.startsWith("circle:")
                    val current = chosen[i]
                    var best = current
                    var bestCost = ctx.localCost(i, current, chosen)
                    if (ctx.minOwnCost[i] < bestCost - 1e-9) for (c in ctx.byOwnCost(i)) {
                        if (ctx.ownCost(i, c) >= bestCost - 1e-9) break
                        if (c == current) continue
                        if (isDim && items[i].candidates[c].leaders.isNotEmpty()) continue
                        val cost = ctx.localCost(i, c, chosen, bestCost)
                        if (cost < bestCost - 1e-9) { best = c; bestCost = cost }
                    }
                    if (best != current) { chosen[i] = best; changed = true }
                }
                if (!changed) return@repeat
            }
        }
        var dirty = items.indices.toMutableList()
        repeat(maxPasses) {
            work?.let { it.placerPasses++ }
            val sweep = work?.mark()
            val nextDirty = linkedSetOf<Int>()
            for (i in dirty) {
                if (items[i].candidates.size <= 1) continue
                val current = chosen[i]
                var best = current
                var bestCost = ctx.localCost(i, current, chosen)
                // 近所との費用は 0 以上なので、自分の費用 (固定物 + 好み) が今の費用を超えた所から先は見なくてよい
                if (ctx.minOwnCost[i] < bestCost - 1e-9) for (c in ctx.byOwnCost(i)) {
                    if (ctx.ownCost(i, c) >= bestCost - 1e-9) break
                    if (c == current) continue
                    val cost = ctx.localCost(i, c, chosen, bestCost)
                    if (cost < bestCost - 1e-9) { best = c; bestCost = cost }
                }
                if (best != current) {
                    chosen[i] = best
                    nextDirty += i
                    for (n in ctx.neighbors[i]) nextDirty += n
                }
            }
            sweep?.let { work.add(ExportWork.PLACER_SWEEP, it) }
            if (nextDirty.isEmpty()) {
                val improving = work?.mark()
                val p = ctx.improvePairs(chosen)
                val c = ctx.improveChains(chosen)
                val k = ctx.improveClusters(chosen)
                improving?.let { work.add(ExportWork.PLACER_IMPROVE, it) }
                if (p || c || k) {
                    dirty = items.indices.toMutableList()
                    return@repeat
                }
                return chosen
            }
            dirty = nextDirty.toMutableList()
        }
        return chosen
    }

    /** 文字 i の候補ごとの費用 (ほかは chosen のまま)。調べる時に使う。 */
    fun candidateCosts(items: List<Item>, obstacles: Obstacles, textHeight: Double, chosen: List<Int>, i: Int, weights: Weights = Weights()): List<Pair<Double, Double>> {
        val ctx = Context(items, obstacles, textHeight, weights)
        return items[i].candidates.indices.map { c -> ctx.ownCost(i, c) to ctx.localCost(i, c, chosen) }
    }

    /** 文字 i の候補 c が、どの相手 (id と相手の候補) にいくら当たっているか。調べる時に使う。 */
    fun pairBreakdown(items: List<Item>, obstacles: Obstacles, textHeight: Double, chosen: List<Int>, i: Int, c: Int, weights: Weights = Weights()): List<Pair<String, Double>> {
        val ctx = Context(items, obstacles, textHeight, weights)
        return ctx.neighbors[i].map { j -> "${items[j].id}#${chosen[j]}" to ctx.pairCost(i, c, j, chosen[j]) }.filter { it.second > 0 }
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

    private class Context(val items: List<Item>, obstacles: Obstacles, val h: Double, val w: Weights, val profile: SolverProfile = SolverProfilePolicy.active) {
        private val touch = h * w.touchRatio
        private val leaderGap = h * 0.1
        private val grid = Grid(run {
            var minX = Double.POSITIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            for ((a, b) in obstacles.segments) {
                minX = min(minX, min(a.x, b.x)); minY = min(minY, min(a.y, b.y))
                maxX = max(maxX, max(a.x, b.x)); maxY = max(maxY, max(a.y, b.y))
            }
            val span = if (minX.isFinite()) max(maxX - minX, maxY - minY) else 0.0
            max(max(h * 4, span / 64.0), 1e-9)
        })
        private val segments = obstacles.segments
        private val circles = obstacles.circles
        private val boxes = obstacles.boxes
        private val reservedFlagBoxes: List<LabelBox> = if (profile.reserveShortEdgePenalty <= 0.0) emptyList() else {
            val out = ArrayList<LabelBox>()
            for (item in items) {
                if (item.id.startsWith("circle:")) continue
                val seg = item.ownSegments.firstOrNull() ?: continue
                val firstBox = item.candidates.firstOrNull()?.boxes?.firstOrNull() ?: continue
                val edgeLen = kotlin.math.hypot(seg.second.x - seg.first.x, seg.second.y - seg.first.y)
                if (edgeLen < firstBox.widthMm * profile.shortEdgeRatio) {
                    for (cand in item.candidates) {
                        if (cand.leaders.isNotEmpty()) out.addAll(cand.boxes)
                    }
                }
            }
            out
        }

        init {
            segments.forEachIndexed { k, (a, b) -> grid.add(0, k, min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)) }
            circles.forEachIndexed { k, (c, r) -> grid.add(1, k, c.x - r, c.y - r, c.x + r, c.y + r) }
            boxes.forEachIndexed { k, b -> val r = b.boundingRadiusMm; grid.add(2, k, b.center.x - r, b.center.y - r, b.center.x + r, b.center.y + r) }
        }

        private fun reservedFlagPenalty(item: Item, cand: Candidate): Double {
            if (reservedFlagBoxes.isEmpty() || !item.id.startsWith("circle:")) return 0.0
            for (b in cand.boxes) {
                val br = b.boundingRadiusMm
                for (rb in reservedFlagBoxes) {
                    val rr = rb.boundingRadiusMm
                    if (abs(b.center.x - rb.center.x) > br + rr || abs(b.center.y - rb.center.y) > br + rr) continue
                    val d = b.penetrationDepth(rb)
                    if (d != null && d > touch) return profile.reserveShortEdgePenalty
                }
            }
            return 0.0
        }

        /** 候補ごとの、動かない相手との費用 + 好み。最初に 1 回だけ数える。 */
        private val fixed: List<DoubleArray> = items.map { item ->
            // 番号丸の候補は、同じ位置の丸に引出線の先端だけ違うものが続く。箱の費用は使い回す
            var last: LabelBox? = null
            var lastCost = 0.0
            DoubleArray(item.candidates.size) { c ->
                val cand = item.candidates[c]
                val box = cand.boxes.singleOrNull()
                val boxCost = if (box != null && last?.let { sameBox(it, box) } == true) lastCost else fixedBoxCost(item, cand)
                last = box
                lastCost = boxCost
                fixedLeaderCost(item, cand, boxCost) + cand.preference + reservedFlagPenalty(item, cand)
            }
        }

        private fun sameBox(a: LabelBox, b: LabelBox) = a.center.x == b.center.x && a.center.y == b.center.y &&
            a.widthMm == b.widthMm && a.heightMm == b.heightMm && a.rotationDeg == b.rotationDeg

        /** 候補のどれかが届きうる相手だけを近所として持つ。 */
        val neighbors: List<IntArray> = run {
            val env = items.map { envelope(it) }
            val g = Grid(max(h * 8, 1e-9))
            env.forEachIndexed { i, e -> g.add(0, i, e[0], e[1], e[2], e[3]) }
            env.mapIndexed { i, e ->
                g.query(e[0], e[1], e[2], e[3]).map { g.index(it) }.filter { j ->
                    j != i && env[j][0] <= e[2] && env[j][2] >= e[0] && env[j][1] <= e[3] && env[j][3] >= e[1]
                }.sorted().toIntArray()
            }
        }

        fun ownCost(i: Int, c: Int): Double = fixed[i][c]

        /** 候補を自分の費用の小さい順に並べたもの。下限で打ち切るのに使う。 */
        fun byOwnCost(i: Int): IntArray = sortedByOwnCost[i]
            ?: items[i].candidates.indices.sortedBy { fixed[i][it] }.toIntArray().also { sortedByOwnCost[i] = it }

        private val sortedByOwnCost = arrayOfNulls<IntArray>(items.size)

        /** 自分の費用の最小。今の費用がこれ以下なら、並べるまでもなく動かない。 */
        val minOwnCost = DoubleArray(items.size) { i -> fixed[i].minOrNull() ?: 0.0 }

        /** 候補ごとの外枠 (左, 下, 右, 上)。文字枠に leaderNear の余白を足し、引出線を含める。離れていれば当たらない。 */
        private val bounds: List<DoubleArray> = items.map { item ->
            val out = DoubleArray(item.candidates.size * 4)
            item.candidates.forEachIndexed { c, cand ->
                var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
                var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
                for (b in cand.boxes) {
                    val hw = b.widthMm / 2 + leaderGap; val hh = b.heightMm / 2 + leaderGap
                    var ex = hw; var ey = hh
                    if (b.rotationDeg != 0.0) {
                        val radians = b.rotationDeg / 180 * PI
                        val co = abs(cos(radians)); val si = abs(sin(radians))
                        ex = co * hw + si * hh; ey = si * hw + co * hh
                    }
                    x0 = min(x0, b.center.x - ex); y0 = min(y0, b.center.y - ey)
                    x1 = max(x1, b.center.x + ex); y1 = max(y1, b.center.y + ey)
                }
                for ((a, b) in cand.leaders) {
                    x0 = min(x0, min(a.x, b.x)); y0 = min(y0, min(a.y, b.y))
                    x1 = max(x1, max(a.x, b.x)); y1 = max(y1, max(a.y, b.y))
                }
                out[c * 4] = x0; out[c * 4 + 1] = y0; out[c * 4 + 2] = x1; out[c * 4 + 3] = y1
            }
            out
        }

        /**
         * 1 つずつでは抜けない谷を、重なっている 2 つを同時に動かして抜ける。
         * 下がる組が見つかれば 1 組だけ適用して true。
         */
        /**
         * まだ不満がある文字: 何かに当たっている (好み以外の費用がある) か、いちばん好む候補にいない。
         * 2 本を同時に動かす手は、片方でも不満がある近所の組だけ試す。重なっていない組でも、
         * 片方をどけるともう片方が好む位置に戻れる (D 路線 322 の番号丸と 321 の 1.0、2026-12-12)。
         */
        private fun unhappy(i: Int, chosen: List<Int>): Boolean {
            val c = chosen[i]
            return localCost(i, c, chosen) - items[i].candidates[c].preference > 1e-9
        }

        /** 当たり 1 件以上 (perHit を含む費用) が残っている。重い手はこの文字のまわりだけで試す。 */
        private fun hit(i: Int, chosen: List<Int>): Boolean {
            val c = chosen[i]
            return localCost(i, c, chosen) - items[i].candidates[c].preference >= w.perHit
        }

        private val minPreference = items.map { item -> item.candidates.minOf { it.preference } }

        /** 旗揚げのような、好みから大きく外れた候補にいる (当たりを避けるために我慢している)。 */
        private fun strained(i: Int, chosen: List<Int>): Boolean =
            items[i].candidates[chosen[i]].preference > minPreference[i] + 5.0

        /** 重い手 (2 本同時・連鎖・厳密) で数える評価の上限。決定的に打ち切るため時間ではなく回数で持つ。 */
        private var budget = 20_000L + 50L * items.size
        private fun spend(n: Int): Boolean { budget -= n; return budget > 0 }

        /** 厳密に解き直す組の節の上限。2 本同時の手とは別に持つ (先に使い切られると旗を戻す組が試されない)。 */
        private var clusterBudget = 200_000L + 100L * items.size


        fun improvePairs(chosen: MutableList<Int>): Boolean {
            var improved = false
            // 1 = 不満がある、0 = ない、-1 = まだ見ていない。誰かが動いたら見直す
            val restless = IntArray(items.size) { -1 }
            fun restless(i: Int): Boolean {
                if (restless[i] < 0) restless[i] = if (hit(i, chosen) || strained(i, chosen)) 1 else 0
                return restless[i] == 1
            }
            for (i in items.indices) for (j in neighbors[i]) {
                if (j <= i || (!restless(i) && !restless(j))) continue
                val keepI = chosen[i]; val keepJ = chosen[j]
                val base = localCost(i, keepI, chosen) + localCost(j, keepJ, chosen) - pairCost(i, keepI, j, keepJ)
                var bestI = keepI; var bestJ = keepJ
                var bestCost = base
                // 自分の費用 (動かない相手 + 好み) だけで今の合計を超える候補は、組にしても下がらない
                val ri = byOwnCost(i); val rj = byOwnCost(j)
                val ni = ri.count { fixed[i][it] < base }; val nj = rj.count { fixed[j][it] < base }
                if (!spend(ni * nj)) return improved
                val mutual = i in neighbors[j]
                // 組の外との費用は相方の候補に依らないので、候補ごとに 1 回だけ数える
                val outsideJ = DoubleArray(nj) { Double.NaN }
                for (a in 0 until ni) {
                    val ci = ri[a]
                    if (nj == 0 || fixed[i][ci] + fixed[j][rj[0]] >= bestCost - 1e-9) break
                    val outsideI = outsideCost(i, ci, j, chosen)
                    for (b in 0 until nj) {
                        val cj = rj[b]
                        if (outsideI + fixed[j][cj] >= bestCost - 1e-9) break
                        if (ci == keepI && cj == keepJ) continue
                        if (outsideJ[b].isNaN()) outsideJ[b] = outsideCost(j, cj, i, chosen)
                        val apart = outsideI + outsideJ[b]
                        if (apart >= bestCost - 1e-9) continue
                        val cost = if (mutual) apart + pairCost(i, ci, j, cj) else apart
                        if (cost < bestCost - 1e-9) { bestCost = cost; bestI = ci; bestJ = cj }
                    }
                }
                if (bestI != keepI || bestJ != keepJ) {
                    chosen[i] = bestI; chosen[j] = bestJ
                    restless.fill(-1)
                    improved = true
                }
            }
            return improved
        }

        /** 文字 i を候補 c に置いた時の費用のうち、文字 skip とのものを除いた分。 */
        private fun outsideCost(i: Int, c: Int, skip: Int, chosen: List<Int>): Double {
            var sum = fixed[i][c]
            for (n in neighbors[i]) if (n != skip) sum += pairCost(i, c, n, chosen[n])
            return sum
        }

        /**
         * 押し出しの連鎖: 不満がある文字 i を別の候補へ動かし、そのせいで当たるようになった近所の文字に
         * それぞれ最良の候補を選び直させる。関わった組の費用の合計が下がれば採る。
         * 2 本の同時移動でも届かない 3 本以上の組み替えを拾う (D 路線 321 の 1.0 を浮かせるには
         * 1.54 の旗を反対側へ切り替える必要がある、2026-12-12 Codex 実測)。
         */
        private val CHAIN_DEPTH = 3

        fun improveChains(chosen: MutableList<Int>): Boolean {
            for (i in items.indices) {
                if (!hit(i, chosen)) continue
                if (!spend(items[i].candidates.size * 50)) return false
                val keepI = chosen[i]
                for (ci in items[i].candidates.indices) {
                    if (ci == keepI) continue
                    // 押し出された文字が選び直した先でさらに押し出す文字まで (CHAIN_DEPTH 段) 連鎖させる
                    val group = linkedSetOf(i)
                    val keep = HashMap<Int, Int>()
                    keep[i] = keepI
                    chosen[i] = ci
                    var front = listOf(i)
                    repeat(CHAIN_DEPTH) {
                        val pushed = front.flatMap { a -> neighbors[a].filter { b -> b !in group && pairCost(a, chosen[a], b, chosen[b]) > 0.0 } }.distinct()
                        for (j in pushed) {
                            group += j
                            keep[j] = chosen[j]
                            var best = chosen[j]
                            var bestCost = localCost(j, best, chosen)
                            for (cj in items[j].candidates.indices) {
                                if (fixed[j][cj] >= bestCost - 1e-9) continue
                                val cost = localCost(j, cj, chosen, bestCost)
                                if (cost < bestCost - 1e-9) { best = cj; bestCost = cost }
                            }
                            chosen[j] = best
                        }
                        front = pushed
                    }
                    val after = groupCost(group.toList(), chosen)
                    val now = group.associateWith { chosen[it] }
                    for (g in group) chosen[g] = keep.getValue(g)
                    val before = groupCost(group.toList(), chosen)
                    if (after < before - 1e-9) { for ((g, c) in now) chosen[g] = c; return true }
                }
            }
            return false
        }

        /**
         * まだ当たりが残る文字のまわりの小さな組を、枝刈り付きの総当たりで厳密に解き直す。
         * 組はその文字と、不満のある近所 (CLUSTER_MAX まで)。組の外は固定。調べる節の数に上限を置く。
         */
        fun improveClusters(chosen: MutableList<Int>): Boolean {
            var improved = false
            // 当たっている文字から、費用の大きい順に (節の上限を先に使い切らないよう、重いものから解く)
            val seeds = items.indices.filter { hit(it, chosen) || strained(it, chosen) }
                .sortedWith(compareByDescending<Int> { hit(it, chosen) }.thenByDescending { localCost(it, chosen[it], chosen) })
            for (s in seeds) {
                if (!hit(s, chosen) && !strained(s, chosen)) continue
                fun blockers(a: Int, maxPref: Double) = neighbors[a].filter { j -> items[a].candidates.indices.any { c -> items[a].candidates[c].preference < maxPref && pairCost(a, c, j, chosen[j]) > 0 } }
                val tries = if (hit(s, chosen)) listOf((listOf(s) + neighbors[s].filter { unhappy(it, chosen) }).take(CLUSTER_MAX))
                else {
                    // 旗揚げで我慢している文字: まず旗を戻すと当たる相手だけ、だめならその相手が動いた先で当たる相手まで
                    val first = blockers(s, items[s].candidates[chosen[s]].preference)
                    val second = first.flatMap { m -> blockers(m, minPreference[m] + 5.0) }
                    listOf((listOf(s) + first).distinct().take(CLUSTER_MAX), (listOf(s) + first + second).distinct().take(CLUSTER_MAX)).distinct()
                }
                for (cluster in tries) {
                    if (cluster.size < 2) continue
                    if (clusterBudget <= 0) return improved
                    if (solveCluster(cluster, chosen)) { improved = true; break }
                }
            }
            return improved
        }

        /** 組を、組の外を固定して厳密に解き直す (枝刈り付きの総当たり)。下がれば適用して true。 */
        private fun solveCluster(cluster: List<Int>, chosen: MutableList<Int>): Boolean {
            val inCluster = cluster.toSet()
            val keep = cluster.map { chosen[it] }
            // 組の外との費用を候補ごとに前もって数える
            val outside = cluster.map { a ->
                DoubleArray(items[a].candidates.size) { ca ->
                    var sum = fixed[a][ca]
                    for (b in neighbors[a]) if (b !in inCluster) sum += pairCost(a, ca, b, chosen[b])
                    sum
                }
            }
            val order = cluster.indices.map { k -> outside[k].indices.sortedBy { outside[k][it] } }
            // まだ決めていない文字の費用の下限 (外との費用の最小の和)。組の中どうしの費用は 0 以上なので下限になる
            val restMin = DoubleArray(cluster.size + 1)
            for (k in cluster.indices.reversed()) restMin[k] = restMin[k + 1] + outside[k][order[k][0]]
            val adjacent = cluster.indices.map { k -> (0 until k).filter { m -> cluster[m] in neighbors[cluster[k]].asIterable() } }
            // The same candidate pair occurs under many prefixes. Keep only a bounded
            // set of scores for this cluster, including zero-cost non-intersections.
            val slots = 4096
            val keys = LongArray(slots) { -1L }
            val scores = DoubleArray(slots)
            val offsets = IntArray(cluster.size + 1)
            for (k in cluster.indices) offsets[k + 1] = offsets[k] + order[k].size
            fun inner(k: Int, ck: Int, assign: IntArray): Double {
                var sum = 0.0
                for (m in adjacent[k]) {
                    val key = (offsets[k] + ck).toLong() * offsets.last() + offsets[m] + assign[m]
                    val slot = ((key * -7046029254386353131L) ushr 52).toInt()
                    if (keys[slot] != key) {
                        scores[slot] = pairCost(cluster[k], ck, cluster[m], assign[m])
                        keys[slot] = key
                    }
                    sum += scores[slot]
                }
                return sum
            }
            val current = IntArray(cluster.size) { keep[it] }
            var best = cluster.indices.sumOf { k -> outside[k][current[k]] + inner(k, current[k], current) }
            var bestAssign: IntArray? = null
            var nodes = 0
            val assign = IntArray(cluster.size)
            fun search(k: Int, acc: Double) {
                if (nodes++ > CLUSTER_NODES || acc + restMin[k] >= best - 1e-9) return
                if (k == cluster.size) { best = acc; bestAssign = assign.copyOf(); return }
                for (ck in order[k]) {
                    val add = outside[k][ck]
                    if (acc + add + restMin[k + 1] >= best - 1e-9) break // 外との費用の小さい順なので、ここから先は全部超える
                    assign[k] = ck
                    search(k + 1, acc + add + inner(k, ck, assign))
                }
            }
            search(0, 0.0)
            clusterBudget -= nodes
            val found = bestAssign ?: return false
            cluster.forEachIndexed { k, a -> chosen[a] = found[k] }
            return true
        }

        private val CLUSTER_MAX = 8
        private val CLUSTER_NODES = 60_000

        /** 組の中の文字の費用の合計。組の中どうしの干渉は 1 回だけ数える。 */
        private fun groupCost(group: List<Int>, chosen: List<Int>): Double {
            val inGroup = group.toSet()
            var sum = 0.0
            for (a in group) {
                sum += fixed[a][chosen[a]]
                for (b in neighbors[a]) {
                    val p = pairCost(a, chosen[a], b, chosen[b])
                    sum += if (b in inGroup) p / 2 else p
                }
            }
            return sum
        }

        /** 相手との費用は 0 以上なので、limit に届いたらそこで打ち切ってよい (limit 以上の値を返す)。 */
        fun localCost(i: Int, c: Int, chosen: List<Int>, limit: Double = Double.POSITIVE_INFINITY): Double {
            var sum = fixed[i][c]
            for (j in neighbors[i]) {
                if (sum >= limit) return sum
                sum += pairCost(i, c, j, chosen[j])
            }
            return sum
        }

        private val work = ExportWork.active

        fun pairCost(i: Int, ci: Int, j: Int, cj: Int): Double {
            work?.let { it.pairCosts++ }
            val p = bounds[i]; val q = bounds[j]
            val pk = ci * 4; val qk = cj * 4
            val apart = p[pk] > q[qk + 2] || p[pk + 2] < q[qk] || p[pk + 1] > q[qk + 3] || p[pk + 3] < q[qk + 1]
            val a = items[i].candidates[ci]
            val b = items[j].candidates[cj]
            if (apart && (a.leaders.isEmpty() || b.leaders.isEmpty())) return 0.0
            var sum = 0.0
            // 両方が旗のときだけ同じ端を優先する。線の記録順は文字の正置で反転し得る。
            if (a.leaders.size == 1 && b.leaders.size == 1 &&
                (items[i].pairedLeaderId == items[j].id || items[j].pairedLeaderId == items[i].id) &&
                !same(a.leaders.single(), b.leaders.single())) sum += w.splitLeaders
            if (apart) return sum
            for (x in a.boxes) for (y in b.boxes) sum += overlap(x.penetrationDepth(y), w.labelOverlap, 1e-9)
            for (s in a.leaders) {
                repeat(leaderHits(j, cj, s)) { sum += w.leaderThroughLabel + w.perHit }
                for (t in b.leaders) if (crosses(s, t)) sum += w.leaderCrossesLeader + w.perHit
            }
            for (t in b.leaders) repeat(leaderHits(i, ci, t)) { sum += w.leaderThroughLabel + w.perHit }
            return sum
        }

        private fun fixedBoxCost(item: Item, cand: Candidate): Double {
            var sum = 0.0
            for (box in cand.boxes) {
                item.fixedFlags?.query(box)?.forEach { sum += overlap(it.depthMm, w.labelOverlap, 1e-9) }
                val r = box.boundingRadiusMm
                var padded: LabelBox? = null
                for (ref in grid.query(box.center.x - r, box.center.y - r, box.center.x + r, box.center.y + r)) {
                    val index = grid.index(ref)
                    sum += when (grid.kind(ref)) {
                        0 -> {
                            val s = segments[index]
                            if (isOwn(item, s)) 0.0
                            else {
                                val hit = overlap(box.penetrationDepthSegment(s.first, s.second), w.edgeOverlap)
                                if (hit > 0.0 || item.id.startsWith("circle:")) hit
                                else narrowWedgeClearancePenalty(padded ?: pad(box, h * 0.2).also { padded = it }, s)
                            }
                        }
                        1 -> { val (c, rad) = circles[index]; overlap(box.penetrationDepthCircle(c, rad), w.circleOverlap, 1e-9) }
                        else -> overlap(box.penetrationDepth(boxes[index]), w.labelOverlap, 1e-9)
                    }
                }
            }
            return sum
        }

        /** 箱の費用 boxCost に、引出線が動かない相手に掛かる費用を足す。 */
        private fun fixedLeaderCost(item: Item, cand: Candidate, boxCost: Double): Double {
            var sum = boxCost
            for (leader in cand.leaders) {
                val (a, b) = leader
                for (ref in grid.query(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))) {
                    val index = grid.index(ref)
                    sum += when (grid.kind(ref)) {
                        0 -> { val s = segments[index]; if (crosses(leader, s) && !isOwn(item, s)) w.leaderCrossesLine else 0.0 }
                        1 -> 0.0
                        else -> if (leaderNear(pad(boxes[index], leaderGap), a, b)) w.leaderThroughLabel + w.perHit else 0.0
                    }
                }
            }
            return sum
        }

        /** 文字が辺に接するのは正常 (touch まで許す)。文字どうし・丸とは少しでも重なれば当たり (limit = 0)。 */
        private fun overlap(depth: Double?, weight: Double, limit: Double = touch): Double =
            if (depth == null || depth <= limit) 0.0 else weight * (1.0 + depth / h) + w.perHit

        private fun pad(box: LabelBox, gap: Double) =
            LabelBox(box.center, box.widthMm + 2 * gap, box.heightMm + 2 * gap, box.rotationDeg)

        /** 鋭角の狭い隙間に押し込まれた寸法文字が他辺へ接近 (< 0.2*h) しているときの軽い混雑ペナルティ。padded は 0.2*h 広げた文字枠。 */
        private fun narrowWedgeClearancePenalty(padded: LabelBox, seg: Pair<PointXY, PointXY>): Double {
            val d = padded.penetrationDepthSegment(seg.first, seg.second) ?: return 0.0
            return if (d > 1e-9) 1.5 * (d / (h * 0.2)).coerceIn(0.0, 1.0) else 0.0
        }

        /** 引出線は文字の角をかすめるだけでも読みにくいので、文字枠から文字高の 0.1 以内 (padded) を通れば当たり。 */
        private fun leaderNear(padded: LabelBox, a: PointXY, b: PointXY): Boolean {
            val d = padded.penetrationDepthSegment(a, b)
            return d != null && d > 1e-9
        }

        /** 候補ごとの、余白を足した文字枠。使った候補の分だけ作る。 */
        private val paddedBoxes = arrayOfNulls<Array<List<LabelBox>?>>(items.size)

        /** 引出線 leader が文字 i の候補 c の箱に掛かっている数。 */
        private fun leaderHits(i: Int, c: Int, leader: Pair<PointXY, PointXY>): Int {
            val row = paddedBoxes[i] ?: arrayOfNulls<List<LabelBox>>(items[i].candidates.size).also { paddedBoxes[i] = it }
            val padded = row[c] ?: items[i].candidates[c].boxes.map { pad(it, leaderGap) }.also { row[c] = it }
            return padded.count { leaderNear(it, leader.first, leader.second) }
        }

        private fun isOwn(item: Item, s: Pair<PointXY, PointXY>): Boolean = item.ownSegments.any { same(it, s) }

        private fun same(a: Pair<PointXY, PointXY>, b: Pair<PointXY, PointXY>): Boolean {
            val e = h * 1e-3
            fun near(p: PointXY, q: PointXY) = abs(p.x - q.x) <= e && abs(p.y - q.y) <= e
            return (near(a.first, b.first) && near(a.second, b.second)) || (near(a.first, b.second) && near(a.second, b.first))
        }

        private fun crosses(s: Pair<PointXY, PointXY>, t: Pair<PointXY, PointXY>): Boolean =
            properlyCross(s.first, s.second, t.first, t.second)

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

    /** 粗い当たりの絞り込み用の格子。登録した物は番号で返し、種類と添字は [kind] [index] で引く。 */
    private class Grid(val cell: Double) {
        private val kinds = mutableListOf<Int>()
        private val indices = mutableListOf<Int>()
        private val cells = HashMap<Long, MutableList<Int>>()
        /** 最後に返した [query] の回。同じ物を 1 回の問い合わせで 2 度返さない。 */
        private var seen = IntArray(0)
        private var round = 0
        private fun key(ix: Long, iy: Long) = (ix shl 32) xor (iy and 0xffffffffL)
        fun kind(ref: Int) = kinds[ref]
        fun index(ref: Int) = indices[ref]
        fun add(kind: Int, index: Int, x0: Double, y0: Double, x1: Double, y1: Double) {
            if (!x0.isFinite() || !y0.isFinite() || !x1.isFinite() || !y1.isFinite()) return
            val ix0 = floor(x0 / cell).toLong()
            val ix1 = floor(x1 / cell).toLong()
            val iy0 = floor(y0 / cell).toLong()
            val iy1 = floor(y1 / cell).toLong()
            if (ix1 - ix0 > 256L || iy1 - iy0 > 256L) return
            val ref = kinds.size
            kinds += kind
            indices += index
            for (ix in ix0..ix1)
                for (iy in iy0..iy1)
                    cells.getOrPut(key(ix, iy)) { mutableListOf() }.add(ref)
        }
        fun query(x0: Double, y0: Double, x1: Double, y1: Double): List<Int> {
            if (seen.size < kinds.size) seen = IntArray(kinds.size)
            round++
            val out = ArrayList<Int>()
            for (ix in floor(x0 / cell).toLong()..floor(x1 / cell).toLong())
                for (iy in floor(y0 / cell).toLong()..floor(y1 / cell).toLong()) {
                    val refs = cells[key(ix, iy)] ?: continue
                    for (ref in refs) if (seen[ref] != round) { seen[ref] = round; out += ref }
                }
            return out
        }
    }
}
