package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.label.LabelBox

internal class RouteDeductionFlags(
    private val textHeight: Float,
    private val color: Int,
    private val shelfAt: (Deduction) -> Pair<PointXY, PointXY>,
) {
    private data class Flag(val leader: DrawPrim.Line, val shelf: DrawPrim.Line, val text: DrawPrim.Text, val box: LabelBox)

    private val placed = mutableListOf<Flag>()

    /**
     * The input deduction belongs to the temporary, horizontally aligned band scene.
     * obstacles are outlines of what the band already draws (dimension text, number circles, leaders):
     * the flag's text and leader keep off them when a clear position exists (2026-12-12 D route Layout5).
     */
    fun place(
        deduction: Deduction,
        obstacles: List<List<PointXY>> = emptyList(),
        bounds: DoubleArray? = null,
        shapes: List<List<PointXY>> = emptyList(),
    ): List<DrawPrim> {
        val original = deduction.pointFlag
        val height = textHeight.toDouble()
        val textWidth = TextFit.estimateWidth(deduction.infoStr, CapHeight(textHeight)).toDouble()
        val clearance = height / 4
        fun flagAt(point: PointXY): Flag {
            deduction.pointFlag = point
            val (start, end) = shelfAt(deduction)
            val anchor = start.plus(height, height * 0.2)
            val left = minOf(start.x, end.x)
            val right = maxOf(start.x, end.x, anchor.x + textWidth)
            val top = anchor.y + height
            return Flag(
                DrawPrim.Line(deduction.point, point, color, annotation = true),
                DrawPrim.Line(start, end, color, annotation = true),
                DrawPrim.Text(deduction.infoStr, anchor, color, textHeight, 0, 1),
                LabelBox(PointXY((left + right) / 2, (start.y + top) / 2),
                    right - left + 2 * clearance, top - start.y + 2 * clearance),
            )
        }

        fun coversFlag(candidate: Flag, other: Flag): Boolean = candidate.box.intersects(other.box) ||
            boxHitsSegment(candidate.box, other.leader.p1, other.leader.p2)

        fun extent(points: List<PointXY>) = doubleArrayOf(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
        fun extentOf(candidate: Flag): DoubleArray {
            val b = candidate.box
            val r = kotlin.math.hypot(b.widthMm, b.heightMm) / 2
            return doubleArrayOf(
                minOf(b.center.x - r, candidate.leader.p1.x, candidate.leader.p2.x), minOf(b.center.y - r, candidate.leader.p1.y, candidate.leader.p2.y),
                maxOf(b.center.x + r, candidate.leader.p1.x, candidate.leader.p2.x), maxOf(b.center.y + r, candidate.leader.p1.y, candidate.leader.p2.y),
            )
        }
        fun overlaps(a: DoubleArray, b: DoubleArray) = a[0] <= b[2] && b[0] <= a[2] && a[1] <= b[3] && b[1] <= a[3]
        fun hitsObstacle(candidate: Flag, outline: List<PointXY>, oe: DoubleArray): Boolean {
            if (outline.isEmpty()) return false
            // 文字枠と引出線は、それぞれ外接矩形が重なるときだけ線分を調べる
            val b = candidate.box
            val boxNear = b.center.x - b.widthMm / 2 <= oe[2] && oe[0] <= b.center.x + b.widthMm / 2 &&
                b.center.y - b.heightMm / 2 <= oe[3] && oe[1] <= b.center.y + b.heightMm / 2
            val l1 = candidate.leader.p1; val l2 = candidate.leader.p2
            val leaderNear = minOf(l1.x, l2.x) <= oe[2] && oe[0] <= maxOf(l1.x, l2.x) && minOf(l1.y, l2.y) <= oe[3] && oe[1] <= maxOf(l1.y, l2.y)
            if (!boxNear && !leaderNear) return false
            return outline.indices.any { i ->
                val a = outline[i]
                val e = outline[if (i == outline.lastIndex) 0 else i + 1]
                (boxNear && boxHitsSegment(b, a, e)) || (leaderNear && crosses(l1, l2, a, e))
            }
        }
        // 届く範囲 (旗を動かす最大の距離 + 文字幅) にある相手だけ調べる
        val reach = AVOID_ROWS * 1.5 * height + textWidth + height * 4 + deduction.point.lengthTo(original)
        val nearObstacles = obstacles.filter { o -> o.any { kotlin.math.abs(it.x - original.x) <= reach && kotlin.math.abs(it.y - original.y) <= reach } }
        val obstacleExtents = nearObstacles.map(::extent)
        val nearShapes = shapes.filter { o -> o.any { kotlin.math.abs(it.x - original.x) <= reach && kotlin.math.abs(it.y - original.y) <= reach } }
        val shapeExtents = nearShapes.map(::extent)
        fun obstacleHits(candidate: Flag, stopAt: Int): Int {
            val e = extentOf(candidate)
            var count = 0
            for (i in nearObstacles.indices) {
                if (!overlaps(e, obstacleExtents[i])) continue
                if (hitsObstacle(candidate, nearObstacles[i], obstacleExtents[i]) && ++count >= stopAt) break
            }
            return count
        }
        // 旗の文字と棚は図形 (三角形・台形) の外に出す。引出線は図形を渡ってよい (2026-12-12 ユーザー「旗揚を外に出してくれれば読める」)
        fun outsideShapes(candidate: Flag): Boolean {
            val box = candidate.box
            val r = kotlin.math.hypot(box.widthMm, box.heightMm) / 2
            val e = doubleArrayOf(box.center.x - r, box.center.y - r, box.center.x + r, box.center.y + r)
            return nearShapes.indices.none { i ->
                val poly = nearShapes[i]
                overlaps(e, shapeExtents[i]) && (
                    poly.indices.any { boxHitsSegment(box, poly[it], poly[(it + 1) % poly.size]) } ||
                        insidePolygon(box.center, poly))
            }
        }
        // 帯の外形 (bounds) を広げない位置だけを、よけるための候補にする (広げると用紙の割り付けが変わる)
        fun insideBounds(candidate: Flag): Boolean {
            val b = bounds ?: return true
            val e = extentOf(candidate)
            return e[0] >= b[0] && e[1] >= b[1] && e[2] <= b[2] && e[3] <= b[3]
        }
        fun clearOfFlags(candidate: Flag) = placed.none { coversFlag(candidate, it) || coversFlag(it, candidate) }

        val asDrawn = flagAt(original)
        val selected = if (clearOfFlags(asDrawn) && obstacleHits(asDrawn, 1) == 0 && outsideShapes(asDrawn)) asDrawn else {
            val rowStep = 1.5 * height
            val highest = (placed.map { maxOf(it.box.center.y + it.box.heightMm / 2, it.leader.p1.y, it.leader.p2.y) } + original.y).maxOf { it }
            val lowest = (placed.map { minOf(it.box.center.y - it.box.heightMm / 2, it.leader.p1.y, it.leader.p2.y) } + original.y).minOf { it }
            val positions = sequence {
                for (row in 1..AVOID_ROWS) {
                    val step = row * rowStep
                    yield(original.plus(0.0, step))
                    yield(original.plus(0.0, -step))
                    yield(original.plus(step, 0.0))
                    yield(original.plus(-step, 0.0))
                }
                yield(PointXY(original.x, highest + rowStep))
                yield(PointXY(original.x, lowest - rowStep * 2))
                // 斜めにずらした位置 (真上・真下がふさがっていても引出線を短く保つ)
                for (col in -SHIFT_COLS..SHIFT_COLS) for (row in -AVOID_ROWS..AVOID_ROWS) {
                    if (col != 0 && row != 0) yield(original.plus(col * rowStep, row * rowStep))
                }
            }
            // 旧来の安定ソートと同じ優先順 (当たり数、長さ、生成順) を一巡で選ぶ。
            // 当たりゼロが見つかれば、棚を作る前の直線距離だけで長い候補を除外できる。
            var best: Flag? = null
            var fallback: Flag? = null
            var bestHits = Int.MAX_VALUE
            var bestCost = Double.POSITIVE_INFINITY
            for (point in sequenceOf(original) + positions) {
                val distance = deduction.point.lengthTo(point)
                if (bestHits == 0 && distance >= bestCost) continue
                val candidate = if (point === original) asDrawn else flagAt(point)
                if (placed.any { coversFlag(candidate, it) }) continue
                if (fallback == null) fallback = candidate
                if (placed.any { coversFlag(it, candidate) } || !outsideShapes(candidate)) continue
                val cost = distance + if (insideBounds(candidate)) 0.0 else 2 * rowStep
                val cheaper = cost < bestCost
                if (bestHits == 0 && !cheaper) continue
                val limit = if (cheaper && bestHits < Int.MAX_VALUE) bestHits + 1 else bestHits
                val hits = obstacleHits(candidate, limit)
                if (hits < bestHits || (hits == bestHits && cheaper)) {
                    best = candidate
                    bestHits = hits
                    bestCost = cost
                }
            }
            best ?: fallback ?: asDrawn
        }
        placed += selected
        return listOf(selected.leader, selected.shelf, selected.text)
    }

    companion object {
        /** 控除の旗を、帯の寸法などをよけるために動かす段数の上限 (1 段 = 文字高の 1.5 倍)。 */
        const val AVOID_ROWS = 20

        /** 斜めにずらす列数の上限 (1 列 = 文字高の 1.5 倍)。 */
        const val SHIFT_COLS = 8

        /** 回していない枠 (旗の文字枠) と線分の交差。Liang-Barsky の切り取りで調べる。 */
        fun boxHitsSegment(box: LabelBox, a: PointXY, b: PointXY): Boolean {
            if (box.rotationDeg != 0.0) return box.intersectsSegment(a, b)
            val minX = box.center.x - box.widthMm / 2; val maxX = box.center.x + box.widthMm / 2
            val minY = box.center.y - box.heightMm / 2; val maxY = box.center.y + box.heightMm / 2
            val dx = b.x - a.x; val dy = b.y - a.y
            var t0 = 0.0; var t1 = 1.0
            fun clip(p: Double, q: Double): Boolean {
                if (p == 0.0) return q >= 0
                val r = q / p
                if (p < 0) { if (r > t1) return false; if (r > t0) t0 = r } else { if (r < t0) return false; if (r < t1) t1 = r }
                return true
            }
            return clip(-dx, a.x - minX) && clip(dx, maxX - a.x) && clip(-dy, a.y - minY) && clip(dy, maxY - a.y)
        }

        fun insidePolygon(p: PointXY, poly: List<PointXY>): Boolean {
            var inside = false
            var j = poly.size - 1
            for (i in poly.indices) {
                val a = poly[i]; val b = poly[j]
                if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
                j = i
            }
            return inside
        }

        /** Proper crossing of segments p1-p2 and q1-q2 (touching ends do not count). */
        fun crosses(p1: PointXY, p2: PointXY, q1: PointXY, q2: PointXY): Boolean {
            fun side(a: PointXY, b: PointXY, c: PointXY) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
            val d1 = side(q1, q2, p1); val d2 = side(q1, q2, p2)
            val d3 = side(p1, p2, q1); val d4 = side(p1, p2, q2)
            return d1 * d2 < 0 && d3 * d4 < 0
        }
    }
}
