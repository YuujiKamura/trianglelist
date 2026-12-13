package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 控除の旗揚げの規則 (docs/dxf-auto-layout-handoff.md「旗揚げの規則」)。
 * 旗 1 本 = 控除の位置 point、折れ点 knee、向き right、横線の長さ width。
 * 引出線は point から knee への直線 1 本。横線は knee を起点に、right なら右へ (左起点)、そうでなければ左へ (右起点) 伸びる。
 * (DrawingFileWriter.deductionLabelLine と同じ形。) 文字は横線の上 (高さ textHeight × 1.4 まで) に載る。
 *
 * 1. 向きは上下 2 × 垂直からの角度 5 (0, 右30, 右60, 左30, 左60) の 10 通りだけ。横線は引出線の傾く側へ (垂直は右へ)。
 * 2. 控除の位置どうしが横線の長さより近い旗は群にし、群ごとに 1 つの向きを選ぶ (引出線は平行)。
 *    10 通りを決まった順に見て、禁止 (境目・紙・引出線の重なり) を満たすもののうち、既に置いた旗を横切る数が最少のもの。
 *    境目サインは割り付けで決まるペーパー空間のラベルで、旗の後から置くので見ない。
 * 3. 群の中は、引出線に直角な方向で横線の伸びる側に近い旗ほど内側。他は一段ずつ外へ。
 * 4. 一番内側の横線は、その引出線と横線の上 (下) にある外形の外。
 */
internal object FlagRule {
    data class Flag(val index: Int, val point: PointXY, val knee: PointXY, val right: Boolean, val width: Double) {
        val lineStart: PointXY get() = if (right) knee else PointXY(knee.x - width, knee.y)
        val lineEnd: PointXY get() = if (right) PointXY(knee.x + width, knee.y) else knee
    }

    /** 引出線の向き。degrees は垂直からの角度で、正が右へ傾く。 */
    data class Direction(val up: Boolean, val degrees: Int) {
        val right: Boolean get() = degrees >= 0
        private val radians get() = degrees * PI / 180
        val dx: Double get() = sin(radians)
        val dy: Double get() = (if (up) 1.0 else -1.0) * cos(radians)

        /** 引出線上で高さ y の点。 */
        fun knee(point: PointXY, y: Double) = PointXY(point.x + (y - point.y) * dx / dy, y)

        /** 引出線に直角で、横線の伸びる側を向く単位ベクトル。 */
        fun across(): PointXY {
            val a = PointXY(dy, -dx)
            return if ((a.x > 0) == right) a else PointXY(-dy, dx)
        }
    }

    /** 禁止の判定に使うもの。紙は横線の左右の端で見る。 */
    data class Limits(
        val seams: List<Pair<PointXY, PointXY>>,
        val paperLeft: Double, val paperRight: Double, val textHeight: Double,
    )

    /** 10 通りを見る順。垂直 → 30° → 60°。同じ角度の中は近い側 (preferUp) が先、その中は右が先。 */
    fun directions(preferUp: Boolean): List<Direction> = listOf(0, 30, 60).flatMap { a ->
        listOf(preferUp, !preferUp).flatMap { up ->
            if (a == 0) listOf(Direction(up, 0)) else listOf(Direction(up, a), Direction(up, -a))
        }
    }

    /** 控除の位置どうしが横線の長さ (2 本の長い方) より近い旗を、つながりでまとめる。群は先頭の添字の順。 */
    fun groups(points: List<PointXY>, widths: List<Double>): List<List<Int>> {
        val root = IntArray(points.size) { it }
        fun find(i: Int): Int { var r = i; while (root[r] != r) r = root[r]; return r }
        for (i in points.indices) for (j in i + 1 until points.size) {
            val dx = points[i].x - points[j].x; val dy = points[i].y - points[j].y
            val w = maxOf(widths[i], widths[j])
            if (dx * dx + dy * dy < w * w) root[maxOf(find(i), find(j))] = minOf(find(i), find(j))
        }
        return points.indices.groupBy(::find).values.toList()
    }

    private fun across(p: PointXY, d: Direction): Double { val n = d.across(); return p.x * n.x + p.y * n.y }

    /** 内側から外側への並び。横線の伸びる側に近い旗が先。 */
    fun stackOrder(points: List<PointXY>, d: Direction): List<Int> =
        points.indices.sortedWith(compareByDescending<Int> { across(points[it], d) }.thenBy { it })

    /** 2 本の引出線が同じ直線に乗る (直角方向の差が gap 未満) か。乗ると平行の前提が崩れる。 */
    fun overlapping(points: List<PointXY>, d: Direction, gap: Double): Boolean {
        val a = points.map { across(it, d) }.sorted()
        return a.zipWithNext().any { (p, q) -> q - p < gap }
    }

    /**
     * x が [a, b] に掛かる外形の線分 (多角形は閉じる、1 点だけの外形は点) のうち、
     * 上側なら一番高い y、下側なら一番低い y。無ければ fallback。
     */
    fun edgeOver(outline: List<List<PointXY>>, a: Double, b: Double, up: Boolean, fallback: Double): Double {
        var edge = fallback
        fun take(y: Double) { edge = if (up) maxOf(edge, y) else minOf(edge, y) }
        for (poly in outline) {
            if (poly.size == 1) { if (poly[0].x in a..b) take(poly[0].y); continue }
            val n = if (poly.size == 2) 1 else poly.size
            for (i in 0 until n) {
                val p = poly[i]; val q = poly[(i + 1) % poly.size]
                val lo = maxOf(a, minOf(p.x, q.x)); val hi = minOf(b, maxOf(p.x, q.x))
                if (lo > hi) continue
                if (p.x == q.x) { take(p.y); take(q.y); continue }
                fun yAt(x: Double) = p.y + (q.y - p.y) * (x - p.x) / (q.x - p.x)
                take(yAt(lo)); take(yAt(hi))
            }
        }
        return edge
    }

    /**
     * 1 つの向きで群を置く。内側の旗から順に、横線の高さはその旗の引出線と横線の上 (下) にある外形の外 + clear、
     * 下側はさらに textBelow。2 本目からは前の旗より一段 (step) 以上外。
     */
    fun stack(
        points: List<PointXY>, widths: List<Double>, outline: List<List<PointXY>>, d: Direction,
        clear: Double, step: Double, textBelow: Double = 0.0,
    ): List<Flag> {
        val s = if (d.up) 1.0 else -1.0
        val gap = clear + if (d.up) 0.0 else textBelow
        val placed = mutableListOf<Flag>()
        var previous: Double? = null
        for (i in stackOrder(points, d)) {
            val p = points[i]
            fun flagAt(y: Double) = Flag(i, p, d.knee(p, y), d.right, widths[i])
            fun outside(f: Flag) = edgeOver(outline, minOf(p.x, f.lineStart.x), maxOf(p.x, f.lineEnd.x), d.up, p.y) + s * gap
            // 傾いた引出線は高くするほど横へ進むので、真上の外形の外に出るまで繰り返す (外へ単調に進む)
            var y = p.y + s * gap
            for (attempt in 0 until 64) {
                val next = outside(flagAt(y))
                if (if (d.up) next <= y + 1e-12 else next >= y - 1e-12) break
                y = next
            }
            previous?.let { y = if (d.up) maxOf(y, it + step) else minOf(y, it - step) }
            previous = y
            placed += flagAt(y)
        }
        return placed.sortedBy { it.index }
    }

    /** 旗が境目の線 (両方向に延長) を越えるか。控除の位置と同じ側に、折れ点・横線の両端・文字の上端があること。 */
    fun crossesSeam(f: Flag, seams: List<Pair<PointXY, PointXY>>, textHeight: Double): Boolean {
        if (seams.isEmpty()) return false
        val top = textHeight * 1.4
        val corners = listOf(f.knee, f.lineStart, f.lineEnd,
            PointXY(f.lineStart.x, f.knee.y + top), PointXY(f.lineEnd.x, f.knee.y + top))
        return seams.any { (a, b) ->
            fun side(p: PointXY) = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
            val own = side(f.point)
            corners.any { side(it) * own < 0 }
        }
    }

    /**
     * 旗 (引出線と、横線から文字の上端までの帯) が掛かる外形の数。
     * 2 点の外形は線分、それ以外は外接矩形で見る。
     */
    fun hits(f: Flag, boxes: List<List<PointXY>>, textHeight: Double): Int {
        val top = f.knee.y + textHeight * 1.4
        return boxes.count { b ->
            if (b.isEmpty()) return@count false
            if (b.size == 2) return@count segmentsMeet(f.point, f.knee, b[0], b[1]) ||
                segmentHitsBox(b[0], b[1], f.lineStart.x, f.knee.y, f.lineEnd.x, top)
            val x0 = b.minOf { it.x }; val x1 = b.maxOf { it.x }; val y0 = b.minOf { it.y }; val y1 = b.maxOf { it.y }
            val text = f.lineStart.x <= x1 && x0 <= f.lineEnd.x && f.knee.y <= y1 && y0 <= top
            text || segmentHitsBox(f.point, f.knee, x0, y0, x1, y1)
        }
    }

    private fun segmentsMeet(p1: PointXY, p2: PointXY, q1: PointXY, q2: PointXY): Boolean {
        fun side(a: PointXY, b: PointXY, c: PointXY) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        val d1 = side(q1, q2, p1); val d2 = side(q1, q2, p2)
        val d3 = side(p1, p2, q1); val d4 = side(p1, p2, q2)
        return d1 * d2 <= 0 && d3 * d4 <= 0 &&
            minOf(p1.x, p2.x) <= maxOf(q1.x, q2.x) && minOf(q1.x, q2.x) <= maxOf(p1.x, p2.x) &&
            minOf(p1.y, p2.y) <= maxOf(q1.y, q2.y) && minOf(q1.y, q2.y) <= maxOf(p1.y, p2.y)
    }

    private fun segmentHitsBox(p: PointXY, q: PointXY, x0: Double, y0: Double, x1: Double, y1: Double): Boolean {
        var t0 = 0.0; var t1 = 1.0
        val dx = q.x - p.x; val dy = q.y - p.y
        for ((num, den) in listOf(p.x - x0 to -dx, x1 - p.x to dx, p.y - y0 to -dy, y1 - p.y to dy)) {
            if (den == 0.0) { if (num < 0) return false; continue }
            val t = num / den
            if (den < 0) t0 = maxOf(t0, t) else t1 = minOf(t1, t)
            if (t0 > t1) return false
        }
        return true
    }

    /** 禁止に掛かる旗の数。0 なら向きとして採れる。 */
    fun forbidden(flags: List<Flag>, limits: Limits): Int = flags.count { f ->
        crossesSeam(f, limits.seams, limits.textHeight) ||
            f.lineStart.x < limits.paperLeft || f.lineEnd.x > limits.paperRight
    }

    /**
     * 1 つの群の向きを選んで置く。10 通りを決まった順に 1 回ずつ見る。
     * 禁止を満たす向きのうち固定物 (labels) を横切る数が最少のもの (同数なら順の早いもの)。
     * どの向きも禁止に掛かるときは、禁止に掛かる旗の少ないもの、次に横切る数の少ないもの。
     */
    fun choose(
        points: List<PointXY>, widths: List<Double>, outline: List<List<PointXY>>, labels: List<List<PointXY>>,
        limits: Limits, clear: Double, step: Double, preferUp: Boolean, textBelow: Double = 0.0,
        onTry: (Direction) -> Unit = {},
    ): List<Flag> {
        var best: List<Flag>? = null
        var bestScore = Int.MAX_VALUE to Int.MAX_VALUE
        for (d in directions(preferUp)) {
            onTry(d)
            val line = overlapping(points, d, limits.textHeight * 0.3)
            val flags = stack(points, widths, outline, d, clear, step, textBelow)
            if (line && d.degrees == 0) {
                val shifted = separateVertical(flags, d.up, limits.textHeight, outline, clear, textBelow, step)
                if (shifted != null && forbidden(shifted, limits) == 0 &&
                    shifted.all { hits(it, labels, limits.textHeight) == 0 }) return shifted
            }
            val score = (forbidden(flags, limits) + if (line) points.size else 0) to flags.sumOf { hits(it, labels, limits.textHeight) }
            if (score.first == 0 && score.second == 0) return flags
            if (score.first < bestScore.first || score.first == bestScore.first && score.second < bestScore.second) {
                best = flags; bestScore = score
            }
        }
        return best!!
    }

    // 横線を右へ出すので、同じ列の手前の旗を垂直に残し、奥の折れ点だけ左へ離す。
    private fun separateVertical(
        flags: List<Flag>, up: Boolean, height: Double, outline: List<List<PointXY>>,
        clear: Double, textBelow: Double, step: Double,
    ): List<Flag>? {
        val sign = if (up) 1.0 else -1.0
        val placed = mutableListOf<Flag>()
        val gap = height * 0.3
        val columns = mutableListOf<MutableList<Flag>>()
        for (flag in flags.sortedByDescending { it.point.x }) {
            val column = columns.lastOrNull()
            if (column == null || column.first().point.x - flag.point.x >= gap) columns.add(mutableListOf(flag))
            else column.add(flag)
        }
        for (f in columns.flatMap { column -> column.sortedByDescending { sign * it.point.y } }) {
            val last = placed.lastOrNull()
            val crowded = last?.takeIf { f.point.x > it.knee.x - gap }
            val x = crowded?.let { it.knee.x - height } ?: f.point.x
            if (f.point.x - x > height + gap) return null
            val edge = edgeOver(outline, x, x + f.width, up, f.point.y)
            val distance = sign * edge + clear + if (up) 0.0 else textBelow
            val y = sign * maxOf(distance, last?.let { sign * it.knee.y + step } ?: distance)
            // 手前の控除中心を通る高さで半文字分離す。ずらし過ぎる場合は次の候補へ。
            val kneeX = if (crowded != null && sign * (crowded.point.y - f.point.y) > 1e-9) {
                val ratio = (y - f.point.y) / (crowded.point.y - f.point.y)
                val target = f.point.x + (crowded.point.x - height / 2 - f.point.x) * ratio
                val adjusted = minOf(x, target).coerceAtLeast(f.point.x - 2 * height)
                if (f.point.x + (adjusted - f.point.x) / ratio > crowded.point.x - gap) return null
                adjusted
            } else x
            if (kneeX < x && sign * edgeOver(outline, kneeX, x, up, f.point.y) + clear +
                (if (up) 0.0 else textBelow) > sign * y) return null
            val next = f.copy(knee = PointXY(kneeX, y))
            if (placed.any { segmentsMeet(it.point, it.knee, next.point, next.knee) }) return null
            placed += next
        }
        return placed.sortedBy { it.index }
    }

    /** 全部の旗を群に分けて置く。後の群は、先に置いた旗の引出線と横線も横切る相手に数える。 */
    fun layout(
        points: List<PointXY>, widths: List<Double>, outline: List<List<PointXY>>, labels: List<List<PointXY>>,
        limits: Limits, clear: Double, step: Double, textBelow: Double = 0.0,
        preferUp: (Int) -> Boolean,
    ): List<Flag> {
        val placed = mutableListOf<Flag>()
        val stacks = groups(points, widths).flatMap { it.groupBy(preferUp).values }
        for (group in stacks) {
            val others = labels + placed.flatMap { listOf(listOf(it.point, it.knee), listOf(it.lineStart, it.lineEnd)) }
            val flags = choose(group.map { points[it] }, group.map { widths[it] }, outline, others, limits, clear, step,
                preferUp(group.first()), textBelow)
            placed += flags.map { it.copy(index = group[it.index]) }
        }
        return placed.sortedBy { it.index }
    }

    fun upper(y: Double, bottom: Double, top: Double) = y - bottom >= top - y
}
