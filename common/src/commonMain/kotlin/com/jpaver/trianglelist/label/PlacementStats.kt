package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Triangle
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 配置の集計 (docs/dxf-auto-layout-handoff.md「配置の仕事の分け方」の 6)。配置が済んだ図形の並びから数を出す。
 * 配置は変えない。直す前と後を同じ表で並べ、目視は表で変わった所だけを観るためのもの。
 *
 * 寸法: 三角形の辺の寸法 (書き出しと同じ emitDimensionSpecs、測点を除く)。数えるのは旗揚げ (横の配置コード 3/4)、
 * 浮かせ (dimLift > 0)、寄せ (dimSlide ≠ 0 か横の配置コード 1/2)、上下が外 (dimVertical = 3)。
 * 隙間は文字の箱 (DimensionPlacer の判定と同じ TextFootprint) と周りの最小の隙間で、周りは
 * 全図形の辺 (自分が測る辺を除く。寸法は自分の辺に沿って置くもので、そこは隙間ではない)、
 * ほかの寸法・測点・台形の寸法の文字の箱、番号丸。
 *
 * 番号丸: 半径は文字高 × 0.85 (DimensionPlacer と同じ)、引出線は Triangle.pointNumberLeader (丸が自分の三角形の
 * 外にある時だけ)。隙間の周りは全図形の辺 (自分の辺を含む)、寸法・測点の文字の箱、ほかの番号丸。
 *
 * 隙間と長さは文字高を 1 とした値。負は重なり (めり込みの深さ)、接するのは 0。
 */
data class PlacementStats(
    val dimensions: Int,
    val flags: Int,
    val lifts: Int,
    val slides: Int,
    val outside: Int,
    val dimensionGaps: Gaps,
    val circles: Int,
    val leaders: Int,
    val crossings: Int,
    val leaderMax: Double,
    val leaderMedian: Double,
    val circleGaps: Gaps,
) {
    /** 隙間の区分の件数: 0 未満、0〜0.2、0.2〜0.5、0.5 以上。min は最小の隙間 (無ければ +∞)。 */
    data class Gaps(val overlap: Int, val under02: Int, val under05: Int, val clear: Int, val min: Double)

    /** 集計する寸法 1 つ。own は自分が測る辺 (隙間に数えない)。 */
    data class Dim(
        val box: LabelBox,
        val own: Pair<PointXY, PointXY>? = null,
        val flag: Boolean = false,
        val lift: Boolean = false,
        val slide: Boolean = false,
        val outside: Boolean = false,
    )

    /** 番号丸 1 つ。leader は (先端, 丸の縁)、丸が図形の中なら null。 */
    data class Circle(val center: PointXY, val radius: Double, val leader: Pair<PointXY, PointXY>?)

    companion object {
        private const val EPS = 1e-9

        /** 表の見出し (row と同じ並び、タブ区切り)。 */
        const val HEADER = "寸法\t旗揚げ\t浮かせ\t寄せ\t外\t寸法<0\t0〜0.2\t0.2〜0.5\t0.5〜\t寸法の最小\t" +
            "丸\t引出線\t交差\t引出線の最大\t中央\t丸<0\t0〜0.2\t0.2〜0.5\t0.5〜\t丸の最小"

        /**
         * 配置が済んだ図形の並びから集計する。textHeight はモデルの寸法文字の高さ (書き出しの textscale_)。
         * 図形の寸法の文字高はここで揃える (DimensionPlacer と同じく applyDimTextSize)。
         */
        fun of(shapes: EditList<out CycleShape>, textHeight: Float): PlacementStats {
            val h = textHeight.toDouble()
            val radius = h * 0.85
            val edges = mutableListOf<Pair<PointXY, PointXY>>()
            val dims = mutableListOf<Dim>()
            val others = mutableListOf<LabelBox>()
            val circles = mutableListOf<Circle>()
            shapes.forEachItem { shape ->
                shape.applyDimTextSize(textHeight)
                shape.edges().forEach { edges += it.left to it.right }
                for (spec in shape.emitDimensionSpecs(1f, 0)) {
                    if (shape !is Triangle) {
                        others += boxOf(spec.text, h, spec.place.verticalDxf, spec.angle, spec.place.dimpoint)
                        continue
                    }
                    if (spec.side !in 0..2) {
                        // 測点名は DimensionPlacer と同じ位置 (Triangle.sokutenSpec) を障害にする
                        shape.sokutenSpec(h)?.let { others += boxOf(it.text, h, it.place.verticalDxf, it.angle, it.place.dimpoint) }
                        continue
                    }
                    val side = spec.side
                    val edge = shape.edges()[side]
                    val code = spec.h
                    dims += Dim(
                        boxOf(spec.text, h, spec.place.verticalDxf, spec.angle, spec.place.dimpoint),
                        own = edge.left to edge.right,
                        flag = code > 2,
                        lift = pick(shape.dimLift, side) > 0,
                        slide = pick(shape.dimSlide, side) != 0 || code == 1 || code == 2,
                        outside = spec.v == 3,
                    )
                }
                if (shape is Triangle) {
                    val p = shape.pointnumber
                    circles += Circle(p, radius, if (shape.containsPoint(p)) null else shape.pointNumberLeader(radius))
                }
            }
            return measure(dims, circles, edges, h, others)
        }

        /** 箱・丸・辺から集計する (of の幾何の部分)。otherBoxes は数えないが障害になる文字の箱 (測点・台形の寸法)。 */
        fun measure(
            dims: List<Dim>,
            circles: List<Circle>,
            edges: List<Pair<PointXY, PointXY>>,
            textHeight: Double,
            otherBoxes: List<LabelBox> = emptyList(),
        ): PlacementStats {
            val h = textHeight
            // 下限 (中心どうしの距離 − 外接半径) がいまの最小より遠い相手は、正確な隙間を測らずに飛ばす
            val dimGaps = dims.mapIndexed { i, d ->
                val b = d.box
                val rb = b.boundingRadiusMm
                var g = Double.POSITIVE_INFINITY
                for (e in edges) {
                    if (pointSegmentDistance(b.center, e.first, e.second) - rb >= g) continue
                    if (d.own == null || !sameSegment(e, d.own)) g = minOf(g, boxSegmentGap(b, e))
                }
                for ((j, o) in dims.withIndex()) {
                    if (j == i || b.center.lengthTo(o.box.center) - rb - o.box.boundingRadiusMm >= g) continue
                    g = minOf(g, boxBoxGap(b, o.box))
                }
                for (o in otherBoxes) {
                    if (b.center.lengthTo(o.center) - rb - o.boundingRadiusMm >= g) continue
                    g = minOf(g, boxBoxGap(b, o))
                }
                for (c in circles) g = minOf(g, boxCircleGap(b, c))
                g / h
            }
            val circleGaps = circles.mapIndexed { i, c ->
                var g = Double.POSITIVE_INFINITY
                for (e in edges) g = minOf(g, pointSegmentDistance(c.center, e.first, e.second) - c.radius)
                for (d in dims) {
                    if (c.center.lengthTo(d.box.center) - d.box.boundingRadiusMm - c.radius >= g) continue
                    g = minOf(g, boxCircleGap(d.box, c))
                }
                for (o in otherBoxes) g = minOf(g, boxCircleGap(o, c))
                for ((j, o) in circles.withIndex()) if (j != i) g = minOf(g, c.center.lengthTo(o.center) - c.radius - o.radius)
                g / h
            }
            val leaders = circles.mapNotNull { it.leader }
            var crossings = 0
            for (i in leaders.indices) for (j in i + 1 until leaders.size) {
                val a = leaders[i]; val b = leaders[j]
                if (LabelPlacer.properlyCross(a.first, a.second, b.first, b.second)) crossings++
            }
            val lengths = leaders.map { it.first.lengthTo(it.second) / h }.sorted()
            val median = when {
                lengths.isEmpty() -> 0.0
                lengths.size % 2 == 1 -> lengths[lengths.size / 2]
                else -> (lengths[lengths.size / 2 - 1] + lengths[lengths.size / 2]) / 2
            }
            return PlacementStats(
                dimensions = dims.size,
                flags = dims.count { it.flag },
                lifts = dims.count { it.lift },
                slides = dims.count { it.slide },
                outside = dims.count { it.outside },
                dimensionGaps = bucket(dimGaps),
                circles = circles.size,
                leaders = leaders.size,
                crossings = crossings,
                leaderMax = lengths.lastOrNull() ?: 0.0,
                leaderMedian = median,
                circleGaps = bucket(circleGaps),
            )
        }

        private fun bucket(gaps: List<Double>) = Gaps(
            overlap = gaps.count { it < 0.0 },
            under02 = gaps.count { it >= 0.0 && it < 0.2 },
            under05 = gaps.count { it >= 0.2 && it < 0.5 },
            clear = gaps.count { it >= 0.5 },
            min = gaps.minOrNull() ?: Double.POSITIVE_INFINITY,
        )

        private fun pick(a: com.jpaver.trianglelist.editmodel.DimAligns, side: Int) = when (side) { 0 -> a.a; 1 -> a.b; else -> a.c }

        private fun boxOf(text: String, h: Double, verticalDxf: Int, angle: Double, anchor: PointXY) =
            TextFootprint.box(text, h, alignH = 1, alignV = verticalDxf, angleDeg = angle, anchor = anchor)

        private fun sameSegment(a: Pair<PointXY, PointXY>, b: Pair<PointXY, PointXY>): Boolean {
            val e = 1e-6 * maxOf(1.0, a.first.lengthTo(a.second))
            fun near(p: PointXY, q: PointXY) = abs(p.x - q.x) <= e && abs(p.y - q.y) <= e
            return (near(a.first, b.first) && near(a.second, b.second)) || (near(a.first, b.second) && near(a.second, b.first))
        }

        private fun edgesOf(box: LabelBox): List<Pair<PointXY, PointXY>> {
            val c = box.corners()
            return c.indices.map { c[it] to c[(it + 1) % c.size] }
        }

        /** 箱と線分の隙間。離れていれば距離、触れていれば 0、めり込めば負 (深さ)。 */
        internal fun boxSegmentGap(box: LabelBox, s: Pair<PointXY, PointXY>): Double {
            val d = edgesOf(box).minOf { segmentDistance(it, s) }
                .let { if (insideBox(box, s.first) || insideBox(box, s.second)) 0.0 else it }
            if (d > EPS) return d
            val depth = box.penetrationDepthSegment(s.first, s.second) ?: 0.0
            return if (depth > EPS) -depth else 0.0
        }

        internal fun boxBoxGap(a: LabelBox, b: LabelBox): Double {
            val d = if (edgesOf(b).any { insideBox(a, it.first) } || edgesOf(a).any { insideBox(b, it.first) }) 0.0
            else edgesOf(a).minOf { ea -> edgesOf(b).minOf { eb -> segmentDistance(ea, eb) } }
            if (d > EPS) return d
            val depth = a.penetrationDepth(b) ?: 0.0
            return if (depth > EPS) -depth else 0.0
        }

        /** 箱と丸の隙間 (丸の中心から箱までの距離 − 半径)。中心が箱の中なら −半径。 */
        internal fun boxCircleGap(box: LabelBox, c: Circle): Double {
            val local = c.center.rotate(box.center, -box.rotationDeg)
            val x = local.x - box.center.x
            val y = local.y - box.center.y
            val dist = hypot(x - x.coerceIn(-box.widthMm / 2, box.widthMm / 2), y - y.coerceIn(-box.heightMm / 2, box.heightMm / 2))
            return dist - c.radius
        }

        private fun insideBox(box: LabelBox, p: PointXY): Boolean {
            val local = p.rotate(box.center, -box.rotationDeg)
            return abs(local.x - box.center.x) <= box.widthMm / 2 + EPS && abs(local.y - box.center.y) <= box.heightMm / 2 + EPS
        }

        internal fun pointSegmentDistance(p: PointXY, a: PointXY, b: PointXY): Double {
            val dx = b.x - a.x; val dy = b.y - a.y
            val len2 = dx * dx + dy * dy
            val u = if (len2 == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0.0, 1.0)
            return hypot(a.x + u * dx - p.x, a.y + u * dy - p.y)
        }

        private fun segmentDistance(s: Pair<PointXY, PointXY>, t: Pair<PointXY, PointXY>): Double {
            if (segmentsTouch(s.first, s.second, t.first, t.second)) return 0.0
            return minOf(
                pointSegmentDistance(s.first, t.first, t.second), pointSegmentDistance(s.second, t.first, t.second),
                pointSegmentDistance(t.first, s.first, s.second), pointSegmentDistance(t.second, s.first, s.second),
            )
        }

        private fun cross(o: PointXY, a: PointXY, b: PointXY) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

        /** 線分どうしが交わるか (端点で触れるのも含む)。平行で重なる場合は距離 0 になるので endpoint 距離で拾える。 */
        private fun segmentsTouch(p: PointXY, p2: PointXY, q: PointXY, q2: PointXY): Boolean {
            val d1 = cross(q, q2, p); val d2 = cross(q, q2, p2)
            val d3 = cross(p, p2, q); val d4 = cross(p, p2, q2)
            return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
        }
    }

    /** 表の 1 行 (HEADER と同じ並び)。 */
    fun row(): String {
        fun f(v: Double) = if (v.isInfinite()) "-" else (kotlin.math.round(v * 1000).toLong() / 1000.0).let { if (it == 0.0 && v >= 0) 0.0 else if (it == 0.0) -0.0 else it }.toString()
        fun g(x: Gaps) = "${x.overlap}\t${x.under02}\t${x.under05}\t${x.clear}\t${f(x.min)}"
        return "$dimensions\t$flags\t$lifts\t$slides\t$outside\t${g(dimensionGaps)}\t" +
            "$circles\t$leaders\t$crossings\t${f(leaderMax)}\t${f(leaderMedian)}\t${g(circleGaps)}"
    }
}
