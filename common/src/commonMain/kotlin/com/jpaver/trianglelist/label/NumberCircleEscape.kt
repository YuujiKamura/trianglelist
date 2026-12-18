package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Line
import com.jpaver.trianglelist.editmodel.Triangle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 番号サークルの退避 (2026-08-27 user 指示 / 2026-12-10 トポロジー・占有・引出線非交差対応)。
 *
 * 順番:
 *   1. 余裕がある (文字にも他番号にも当たっていない) なら動かさない
 *   2. 衝突したらまず図形内をスライドして解く (文字 + 他番号を回避)
 *   3. 図形内に解が無ければ外へ旗揚げする:
 *      - 自由辺 (非共有辺) の外向き法線方向を優先
 *      - 3辺とも囲まれた内陸三角形でも16方向レイ探索で最短の外周空き地へ抜ける
 *      - ハード制約: 他図形の内部に着地しない / 他番号と重ならない / 文字に当たらない / 既配置の引出線と交差しない
 *      - 最後に 2-opt で残存する引出線交差を解消
 */
object NumberCircleEscape {

    /** 退避 1 件。to が図形の外なら旗揚げ (引出線は既存の描画が containsPoint で自動判定)。 */
    data class Move(
        val shapeNumber: Int,
        val from: PointXY,
        val to: PointXY,
        val isFlagOut: Boolean,
    )

    /** 番号サークルの半径。ModelOverlapAnalyzer が判定に使う値と同一でなければ意味がない。 */
    fun circleRadius(textSize: Float): Double = (textSize * 0.85f).toDouble()

    /** 図形内スライド距離の梯子 (円半径の倍数)。 */
    private val INSIDE_STEPS = listOf(0.5, 1.0, 1.5, 2.0, 2.5, 3.0)

    /** 図形外旗揚げ距離の梯子 (密集した極小三角形群を抜けられるよう拡張)。 */
    private val OUTSIDE_STEPS = listOf(1.2, 1.7, 2.2, 2.8, 3.5, 4.5, 5.5, 7.0, 9.0, 11.0)

    /** 判定に持たせる余白の比率。 */
    const val DEFAULT_CLEARANCE: Float = 0.10f

    private const val CIRCLE_SEP_FACTOR = 2.15
    private const val EDGE_MATCH_EPS = 0.02

    fun solve(
        list: EditList<out CycleShape>,
        textSize: Float,
        scale: Float = 1f,
        sokutenListVector: Int = 0,
        thresholdAngle: Float = 125f,
        metrics: LabelMetrics = LabelMetrics.Approximate,
        allowFlagOut: Boolean = true,
        clearance: Float = DEFAULT_CLEARANCE,
        movable: Set<Int>? = null,
    ): List<Move> {
        val judgeSize = textSize * (1f + clearance)
        val boxes = ModelOverlapAnalyzer.boxes(list, judgeSize, scale, sokutenListVector, thresholdAngle, metrics)
        val radius = circleRadius(judgeSize)
        val minCircleDist = radius * CIRCLE_SEP_FACTOR

        // 全図形と初期番号位置を収集 (決定的なインデックス順)
        val indexedShapes = mutableListOf<Pair<Int, CycleShape>>()
        list.forEachItemIndexed { num, shape -> indexedShapes.add(num to shape) }
        val allShapes = indexedShapes.map { it.second }

        val occupiedCircles = mutableMapOf<Int, PointXY>()
        val placedLeaders = mutableListOf<LeaderSeg>()
        for ((num, shape) in indexedShapes) {
            val anchor = shape.pointNumberAnchor()
            occupiedCircles[num] = anchor
            if (shape is Triangle && !shape.containsPoint(anchor)) {
                placedLeaders.add(LeaderSeg(num, triangleCentroid(shape), anchor))
            }
        }

        val cellSize = maxOf(radius * 4.0, 0.5)
        fun cellKey(cx: Int, cy: Int): Long = (cx.toLong() shl 32) or (cy.toLong() and 0xffffffffL)
        fun cellOf(v: Double): Int = kotlin.math.floor(v / cellSize).toInt()

        val boxGrid = HashMap<Long, MutableList<Pair<String, LabelBox>>>()
        // 文字枠の番号の格子。引いた枠を元の並び順に戻す (平均の向きを全件走査と同じ順で足す)
        val boxIndexGrid = HashMap<Long, MutableList<Int>>()
        var maxBoxRadius = 0.0
        boxes.forEachIndexed { i, entry ->
            val b = entry.second
            if (b.boundingRadiusMm > maxBoxRadius) maxBoxRadius = b.boundingRadiusMm
            val r = b.boundingRadiusMm + LabelBox.EPS
            for (cx in cellOf(b.center.x - r)..cellOf(b.center.x + r)) {
                for (cy in cellOf(b.center.y - r)..cellOf(b.center.y + r)) {
                    boxGrid.getOrPut(cellKey(cx, cy)) { mutableListOf() }.add(entry)
                    boxIndexGrid.getOrPut(cellKey(cx, cy)) { mutableListOf() }.add(i)
                }
            }
        }

        fun queryBoxesInOrder(minX: Double, maxX: Double, minY: Double, maxY: Double): List<Pair<String, LabelBox>> {
            val idx = HashSet<Int>()
            for (cx in cellOf(minX)..cellOf(maxX)) {
                for (cy in cellOf(minY)..cellOf(maxY)) {
                    boxIndexGrid[cellKey(cx, cy)]?.let { idx.addAll(it) }
                }
            }
            return idx.sorted().map { boxes[it] }
        }

        val shapeGrid = HashMap<Long, MutableList<CycleShape>>()
        for (s in allShapes) {
            val pts = s.vertices()
            if (pts.isEmpty()) continue
            val minX = pts.minOf { it.x }
            val maxX = pts.maxOf { it.x }
            val minY = pts.minOf { it.y }
            val maxY = pts.maxOf { it.y }
            for (cx in cellOf(minX)..cellOf(maxX)) {
                for (cy in cellOf(minY)..cellOf(maxY)) {
                    shapeGrid.getOrPut(cellKey(cx, cy)) { mutableListOf() }.add(s)
                }
            }
        }

        val circleGrid = HashMap<Long, MutableList<Int>>()
        fun indexCircle(num: Int, pos: PointXY) {
            circleGrid.getOrPut(cellKey(cellOf(pos.x), cellOf(pos.y))) { mutableListOf() }.add(num)
        }
        for ((num, pos) in occupiedCircles) indexCircle(num, pos)

        fun queryBoxes(minX: Double, maxX: Double, minY: Double, maxY: Double): List<Pair<String, LabelBox>> {
            val out = ArrayList<Pair<String, LabelBox>>()
            val seen = HashSet<LabelBox>()
            for (cx in cellOf(minX)..cellOf(maxX)) {
                for (cy in cellOf(minY)..cellOf(maxY)) {
                    val bucket = boxGrid[cellKey(cx, cy)] ?: continue
                    for (entry in bucket) {
                        if (seen.add(entry.second)) out.add(entry)
                    }
                }
            }
            return out
        }

        fun queryShapes(at: PointXY, pad: Double): List<CycleShape> {
            val out = ArrayList<CycleShape>()
            val seen = HashSet<CycleShape>()
            for (cx in cellOf(at.x - pad)..cellOf(at.x + pad)) {
                for (cy in cellOf(at.y - pad)..cellOf(at.y + pad)) {
                    val bucket = shapeGrid[cellKey(cx, cy)] ?: continue
                    for (s in bucket) {
                        if (seen.add(s)) out.add(s)
                    }
                }
            }
            return out
        }

        fun near(box: LabelBox, at: PointXY): Boolean {
            val limit = box.boundingRadiusMm + radius + LabelBox.EPS
            val dx = box.center.x - at.x
            val dy = box.center.y - at.y
            return dx * dx + dy * dy <= limit * limit
        }

        val work = com.jpaver.trianglelist.datamanager.ExportWork.active
        fun scan(size: Int) { work?.let { it.numberEscapeScans += size } }

        fun hitsAnyBox(at: PointXY): Boolean {
            val pad = radius + maxBoxRadius + LabelBox.EPS
            val candidates = queryBoxes(at.x - pad, at.x + pad, at.y - pad, at.y + pad)
            scan(candidates.size)
            return candidates.any { (_, box) -> near(box, at) && box.penetrationDepthCircle(at, radius) != null }
        }

        fun hitsOtherCircle(selfNum: Int, at: PointXY, threshold: Double): Boolean {
            val checked = HashSet<Int>()
            for (cx in cellOf(at.x - threshold)..cellOf(at.x + threshold)) {
                for (cy in cellOf(at.y - threshold)..cellOf(at.y + threshold)) {
                    val bucket = circleGrid[cellKey(cx, cy)] ?: continue
                    for (otherNum in bucket) {
                        if (otherNum == selfNum || !checked.add(otherNum)) continue
                        val otherPos = occupiedCircles[otherNum] ?: continue
                        scan(1)
                        if (hypot(at.x - otherPos.x, at.y - otherPos.y) < threshold) return true
                    }
                }
            }
            return false
        }

        fun anyOtherShapeContains(self: CycleShape, at: PointXY): Boolean {
            val candidates = queryShapes(at, 0.0)
            scan(candidates.size)
            return candidates.any { it !== self && it.containsPoint(at) }
        }

        fun hitsAnyShapeDisk(at: PointXY, clearanceRadius: Double): Boolean {
            val r2 = clearanceRadius * clearanceRadius
            val candidates = queryShapes(at, clearanceRadius)
            scan(candidates.size)
            return candidates.any { s ->
                s.containsPoint(at) || s.edges().any { e -> distSqPointToSegment(at, e.left, e.right) < r2 }
            }
        }

        fun countLeaderTextHits(from: PointXY, to: PointXY): Int {
            val pad = maxBoxRadius + LabelBox.EPS
            val candidates = queryBoxes(
                minOf(from.x, to.x) - pad, maxOf(from.x, to.x) + pad,
                minOf(from.y, to.y) - pad, maxOf(from.y, to.y) + pad,
            )
            scan(candidates.size)
            var count = 0
            for ((_, box) in candidates) {
                val limit = box.boundingRadiusMm + LabelBox.EPS
                if (distSqPointToSegment(box.center, from, to) <= limit * limit &&
                    box.intersectsSegment(from, to)
                ) {
                    count++
                }
            }
            return count
        }

        val moves = mutableMapOf<Int, Move>()
        val radial16 = (0 until 16).map { k ->
            val a = k * (2.0 * PI / 16.0)
            PointXY(cos(a), sin(a))
        }

        for ((num, shape) in indexedShapes) {
            if (shape !is Triangle) continue
            if (shape.pointNumber.flag.isMovedByUser) continue
            if (movable != null && num !in movable) continue
            val anchor = shape.pointNumberAnchor()

            // 全部の文字枠を見ず、丸の周りの格子だけ引く (near と同じ範囲)
            val pad = radius + maxBoxRadius + LabelBox.EPS
            val nearby = queryBoxesInOrder(anchor.x - pad, anchor.x + pad, anchor.y - pad, anchor.y + pad)
            scan(nearby.size)
            val textHits = nearby.filter { (_, box) ->
                near(box, anchor) && box.penetrationDepthCircle(anchor, radius) != null
            }
            val circleHit = hitsOtherCircle(num, anchor, radius * 2.0 - 1e-4)
            val alreadyOutsideInOther = !shape.containsPoint(anchor) && anyOtherShapeContains(shape, anchor)
            if (textHits.isEmpty() && !circleHit && !alreadyOutsideInOther) continue

            // 1. 図形内スライドを全距離試す (辺方向 + 中点方向)
            val away = if (textHits.isNotEmpty()) {
                val ax = textHits.sumOf { anchor.x - it.second.center.x } / textHits.size
                val ay = textHits.sumOf { anchor.y - it.second.center.y } / textHits.size
                PointXY(ax, ay).normalize()
            } else {
                PointXY(0.0, 0.0)
            }
            val insideDirs = buildList {
                for (edge in shape.edges()) {
                    val along = (edge.right - edge.left).normalize()
                    add(along)
                    add(PointXY(-along.x, -along.y))
                    val mid = edge.left.calcMidPoint(edge.right)
                    add((mid - anchor).normalize())
                }
            }.filter { it.x != 0.0 || it.y != 0.0 }
                .sortedByDescending { it.x * away.x + it.y * away.y }

            var chosen: Move? = null
            run insideSearch@{
                for (step in INSIDE_STEPS) {
                    val distance = radius * step
                    for (dir in insideDirs) {
                        val candidate = PointXY(anchor.x + dir.x * distance, anchor.y + dir.y * distance)
                        if (!shape.containsPoint(candidate)) continue
                        if (hitsAnyBox(candidate)) continue
                        if (hitsOtherCircle(num, candidate, minCircleDist)) continue
                        chosen = Move(num, anchor, candidate, isFlagOut = false)
                        return@insideSearch
                    }
                }
            }

            // 2. 図形内に解が無ければ、トポロジー対応の外周旗揚げ
            if (chosen == null && allowFlagOut) {
                val origin = triangleCentroid(shape)
                scan(allShapes.size)
                val freeNormals = freeEdgeOutwardNormals(shape, allShapes)
                val candidateDirs = buildList {
                    addAll(freeNormals)
                    // 自由辺の法線から頂点方向へ振った候補 (±25°, ±40°) と各頂点方向を追加
                    // (辺中点にある寸法値を引出線が貫通しないように逃がす)
                    for (n in freeNormals) {
                        for (deg in listOf(25.0, -25.0, 40.0, -40.0)) {
                            add(rotateUnit(n, deg))
                        }
                    }
                    for (v in shape.vertices()) {
                        val vd = (v - origin).normalize()
                        if (vd.x != 0.0 || vd.y != 0.0) add(vd)
                    }
                    if (freeNormals.size >= 2) {
                        val bx = freeNormals.sumOf { it.x }
                        val by = freeNormals.sumOf { it.y }
                        val bl = hypot(bx, by)
                        if (bl > 1e-6) add(PointXY(bx / bl, by / bl))
                    }
                    addAll(radial16)
                }

                fun searchFlagOut(requireDiskClearance: Boolean): PointXY? {
                    var bestCandidate: PointXY? = null
                    var bestScore = Double.POSITIVE_INFINITY
                    val shapeClearance = radius * 1.15

                    for (step in OUTSIDE_STEPS) {
                        val distance = radius * step
                        for (dir in candidateDirs) {
                            val candidate = PointXY(origin.x + dir.x * distance, origin.y + dir.y * distance)
                            if (requireDiskClearance) {
                                if (hitsAnyShapeDisk(candidate, shapeClearance)) continue
                            } else {
                                if (shape.containsPoint(candidate)) continue
                                if (anyOtherShapeContains(shape, candidate)) continue
                            }
                            if (hitsAnyBox(candidate)) continue
                            if (hitsOtherCircle(num, candidate, minCircleDist)) continue
                            scan(placedLeaders.size)
                            if (placedLeaders.any { it.num != num && segmentsCross(origin, candidate, it.from, it.to) }) {
                                continue
                            }

                            // スコア: 引出線が短く、他図形を横切らず、寸法文字を貫通せず、自由辺寄りほど優れる
                            scan(allShapes.size)
                            val crossedShapes = countCrossedShapes(shape, origin, candidate, allShapes)
                            val leaderTextHits = countLeaderTextHits(origin, candidate)
                            val alignPenalty = if (freeNormals.isNotEmpty()) {
                                val maxDot = freeNormals.maxOf { it.x * dir.x + it.y * dir.y }
                                (1.0 - maxDot) * 0.4
                            } else {
                                0.0
                            }
                            val score = step + crossedShapes * 3.0 + leaderTextHits * 3.5 + alignPenalty
                            if (score < bestScore - 1e-9) {
                                bestScore = score
                                bestCandidate = candidate
                            }
                        }
                        // 自由辺から他図形も寸法文字も跨がずに置ける近い解が見つかったら早期終了
                        if (bestCandidate != null && bestScore < step + 1.0) break
                    }
                    return bestCandidate
                }

                val bestCandidate = searchFlagOut(requireDiskClearance = true)
                    ?: searchFlagOut(requireDiskClearance = false)

                if (bestCandidate != null) {
                    chosen = Move(num, anchor, bestCandidate, isFlagOut = true)
                }
            }

            val m = chosen ?: continue
            moves[num] = m
            occupiedCircles[num] = m.to
            indexCircle(num, m.to)
            placedLeaders.removeAll { it.num == num }
            if (m.isFlagOut) {
                placedLeaders.add(LeaderSeg(num, triangleCentroid(shape), m.to))
            }
        }

        // 3. 決定的な 2-opt 引出線交差解消 (既存配置との干渉を生まない場合のみ交換)
        if (placedLeaders.size >= 2) {
            val shapeByNum = indexedShapes.toMap()
            var improved = true
            var guard = 0
            while (improved && guard < 16) {
                improved = false
                guard++
                for (i in 0 until placedLeaders.size) {
                    for (j in i + 1 until placedLeaders.size) {
                        scan(1)
                        val a = placedLeaders[i]
                        val b = placedLeaders[j]
                        val ma = moves[a.num] ?: continue
                        val mb = moves[b.num] ?: continue
                        if (!segmentsCross(a.from, a.to, b.from, b.to)) continue
                        // 交換後に交差が消え、かつ他引出線とも新たに交差しないか確認
                        if (segmentsCross(a.from, b.to, b.from, a.to)) continue
                        val sa = shapeByNum[a.num] as? Triangle ?: continue
                        val sb = shapeByNum[b.num] as? Triangle ?: continue
                        if (sa.containsPoint(b.to) || sb.containsPoint(a.to)) continue
                        scan(placedLeaders.size)
                        val newCross = placedLeaders.indices.any { k ->
                            k != i && k != j && (
                                segmentsCross(a.from, b.to, placedLeaders[k].from, placedLeaders[k].to) ||
                                segmentsCross(b.from, a.to, placedLeaders[k].from, placedLeaders[k].to)
                            )
                        }
                        if (newCross) continue
                        placedLeaders[i] = LeaderSeg(a.num, a.from, b.to)
                        placedLeaders[j] = LeaderSeg(b.num, b.from, a.to)
                        moves[a.num] = ma.copy(to = b.to)
                        moves[b.num] = mb.copy(to = a.to)
                        improved = true
                    }
                }
            }
        }

        return indexedShapes.mapNotNull { (num, _) -> moves[num] }
    }

    private data class LeaderSeg(val num: Int, val from: PointXY, val to: PointXY)

    private fun triangleCentroid(tri: Triangle): PointXY {
        val vs = tri.vertices()
        if (vs.size < 3) return tri.pointNumberAnchor()
        return PointXY(
            (vs[0].x + vs[1].x + vs[2].x) / 3.0,
            (vs[0].y + vs[1].y + vs[2].y) / 3.0,
        )
    }

    /** 親・子・幾何隣接のどれにも接していない「自由辺」の外向き単位法線ベクトル一覧。 */
    private fun freeEdgeOutwardNormals(tri: Triangle, allShapes: List<CycleShape>): List<PointXY> {
        if (!tri.isClosed()) return emptyList()
        val edges = tri.edges()
        val normals = mutableListOf<PointXY>()
        for (side in 0 until minOf(3, edges.size)) {
            val sharedByNode = when (side) {
                0 -> tri.parentnumber > 0 || tri.node.a != null
                1 -> tri.node.b != null
                2 -> tri.node.c != null
                else -> false
            }
            if (sharedByNode) continue
            val e = edges[side]
            val sharedByGeom = allShapes.any { other ->
                other !== tri && other.edges().any { oe -> sameUndirectedEdge(e, oe) }
            }
            if (sharedByGeom) continue
            val n = tri.outwardPerpUnit(side)
            if (n.x != 0.0 || n.y != 0.0) normals.add(n)
        }
        return normals
    }

    private fun sameUndirectedEdge(a: Line, b: Line): Boolean {
        val same = hypot(a.left.x - b.left.x, a.left.y - b.left.y) <= EDGE_MATCH_EPS &&
            hypot(a.right.x - b.right.x, a.right.y - b.right.y) <= EDGE_MATCH_EPS
        if (same) return true
        return hypot(a.left.x - b.right.x, a.left.y - b.right.y) <= EDGE_MATCH_EPS &&
            hypot(a.right.x - b.left.x, a.right.y - b.left.y) <= EDGE_MATCH_EPS
    }

    private fun countCrossedShapes(
        self: CycleShape,
        from: PointXY,
        to: PointXY,
        allShapes: List<CycleShape>,
    ): Int {
        var count = 0
        for (other in allShapes) {
            if (other === self) continue
            if (other.edges().any { e -> segmentsCross(from, to, e.left, e.right) }) {
                count++
            }
        }
        return count
    }

    private fun rotateUnit(v: PointXY, deg: Double): PointXY {
        val rad = deg * PI / 180.0
        val c = cos(rad)
        val s = sin(rad)
        return PointXY(v.x * c - v.y * s, v.x * s + v.y * c)
    }

    private fun distSqPointToSegment(p: PointXY, a: PointXY, b: PointXY): Double {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val lenSq = abx * abx + aby * aby
        if (lenSq < 1e-12) {
            val dx = p.x - a.x
            val dy = p.y - a.y
            return dx * dx + dy * dy
        }
        val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / lenSq).coerceIn(0.0, 1.0)
        val cx = a.x + t * abx
        val cy = a.y + t * aby
        val dx = p.x - cx
        val dy = p.y - cy
        return dx * dx + dy * dy
    }

    private fun segmentsCross(a1: PointXY, a2: PointXY, b1: PointXY, b2: PointXY): Boolean {
        fun orient(p: PointXY, q: PointXY, r: PointXY): Double =
            (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
        val o1 = orient(a1, a2, b1)
        val o2 = orient(a1, a2, b2)
        val o3 = orient(b1, b2, a1)
        val o4 = orient(b1, b2, a2)
        val eps = 1e-6
        return ((o1 > eps && o2 < -eps) || (o1 < -eps && o2 > eps)) &&
            ((o3 > eps && o4 < -eps) || (o3 < -eps && o4 > eps))
    }

    /**
     * 退避結果をモデルに適用する。番号位置を持てるのは Triangle (pointnumber) だけ。
     */
    fun apply(list: EditList<out CycleShape>, moves: List<Move>) {
        val byNumber = moves.associateBy { it.shapeNumber }
        list.forEachItemIndexed { num, shape ->
            val move = byNumber[num] ?: return@forEachItemIndexed
            if (shape is Triangle) {
                shape.pointnumber = move.to
                shape.pointNumber.flag.isEscaped = true
            }
        }
    }
}
