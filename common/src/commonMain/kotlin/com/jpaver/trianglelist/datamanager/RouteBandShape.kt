package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Choose the exposed side whose outward normal most closely follows the route out of the band. */
internal fun routeTerminalEdges(
    triangle: List<PointXY>,
    outward: PointXY,
    connections: List<Pair<PointXY, PointXY>>,
): List<Pair<PointXY, PointXY>> {
    val center = PointXY(triangle.map { it.x }.average(), triangle.map { it.y }.average())
    val sides = triangle.indices.map { i -> triangle[i] to triangle[(i + 1) % triangle.size] }
        .filter { (a, b) -> a.lengthTo(b) >= 1e-9 }
    fun matches(a: PointXY, b: PointXY) = a.lengthTo(b) < 1e-3
    val exposed = sides.filterNot { (a, b) ->
        connections.any { (c, d) -> matches(a, c) && matches(b, d) || matches(a, d) && matches(b, c) }
    }
    return exposed.ifEmpty { sides }.sortedByDescending { (a, b) ->
        val tangent = b.minus(a)
        val midpoint = a.plus(b).scale(0.5)
        val side = midpoint.minus(center)
        val normalX = -tangent.y
        val normalY = tangent.x
        val sign = if (normalX * side.x + normalY * side.y >= 0) 1 else -1
        sign * (normalX * outward.x + normalY * outward.y) / a.lengthTo(b)
    }
}

/** Length-weighted RMS deviation of the route's headings, in units of a right angle. */
internal fun routeHeadingDeviation(centers: List<PointXY>, indices: IntRange, angle: Double): Double {
    val radians = angle * PI / 180
    val c = cos(radians)
    val s = sin(radians)
    var length = 0.0
    var weightedSquares = 0.0
    for (index in indices.first until indices.last) {
        val delta = centers[index + 1].minus(centers[index])
        val step = hypot(delta.x, delta.y)
        val turn = atan2(delta.x * s + delta.y * c, delta.x * c - delta.y * s) / (PI / 2)
        length += step
        weightedSquares += step * turn * turn
    }
    return if (length > 0.0) sqrt(weightedSquares / length) else 0.0
}

/** Estimate the area of the aligned bounding rectangle left empty by the union of the triangles. */
internal fun routeEmptyArea(triangles: List<List<PointXY>>, angle: Double): Double {
    val origin = PointXY(0.0, 0.0)
    val aligned = triangles.map { triangle -> triangle.map { it.rotate(origin, angle) } }
    val left = aligned.minOf { triangle -> triangle.minOf { it.x } }
    val right = aligned.maxOf { triangle -> triangle.maxOf { it.x } }
    val bottom = aligned.minOf { triangle -> triangle.minOf { it.y } }
    val top = aligned.maxOf { triangle -> triangle.maxOf { it.y } }
    if (left == right || top == bottom) return 0.0

    // Merge vertical slices before integrating so that overlapping triangles count only once.
    val sliceCount = 24
    val step = (right - left) / sliceCount
    var covered = 0.0
    for (slice in 0 until sliceCount) {
        val x = left + (slice + 0.5) * step
        val spans = aligned.mapNotNull { triangle ->
            var low = Double.POSITIVE_INFINITY
            var high = Double.NEGATIVE_INFINITY
            for (i in triangle.indices) {
                val a = triangle[i]
                val b = triangle[(i + 1) % triangle.size]
                if ((a.x <= x) == (b.x <= x)) continue
                val y = a.y + (b.y - a.y) * (x - a.x) / (b.x - a.x)
                low = minOf(low, y)
                high = maxOf(high, y)
            }
            if (low < high) low to high else null
        }.sortedBy { it.first }
        var upper = bottom
        for ((low, high) in spans) {
            covered += (high - maxOf(low, upper)).coerceAtLeast(0.0) * step
            upper = maxOf(upper, high)
        }
    }
    return ((right - left) * (top - bottom) - covered).coerceAtLeast(0.0)
}
