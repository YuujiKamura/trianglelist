package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.ceil

/** Trace the upper and lower extents of the drawing in narrow paper-space strips. */
internal fun routeClipPolygon(outlines: List<List<PointXY>>): List<PointXY> {
    data class Outline(val edges: List<Pair<PointXY, PointXY>>, val left: Double, val right: Double)
    data class Strip(val left: Double, val right: Double, val bottom: Double, val top: Double)

    val margin = 2.0
    val shapes = outlines.map { points ->
        Outline(
            points.indices.map { points[it] to points[(it + 1) % points.size] },
            points.minOf { it.x }, points.maxOf { it.x },
        )
    }
    val left = shapes.minOf { it.left } - margin
    val right = shapes.maxOf { it.right } + margin
    val count = ceil((right - left) / 2.0).toInt()
    val breaks = (0..count).map { left + (right - left) * it / count }
    val strips = breaks.zipWithNext().map { (start, end) ->
        val low = start - margin
        val high = end + margin
        val heights = shapes.filter { it.left <= high && it.right >= low }.flatMap { shape ->
            shape.edges.flatMap { (a, b) ->
                val (p, q) = if (a.x <= b.x) a to b else b to a
                when {
                    p.x > high || q.x < low -> emptyList()
                    p.x == q.x -> listOf(p.y, q.y)
                    else -> {
                        fun height(x: Double) = p.y + (q.y - p.y) * (x - p.x) / (q.x - p.x)
                        listOf(height(maxOf(low, p.x)), height(minOf(high, q.x)))
                    }
                }
            }
        }
        heights.takeIf { it.isNotEmpty() }?.let { Strip(start, end, it.min() - margin, it.max() + margin) }
    }
    val nextOccupied = strips.toMutableList()
    for (index in nextOccupied.lastIndex - 1 downTo 0) {
        nextOccupied[index] = nextOccupied[index] ?: nextOccupied[index + 1]
    }
    val top = mutableListOf<PointXY>()
    val bottom = mutableListOf<PointXY>()

    fun appendEdge(edge: MutableList<PointXY>, start: Double, end: Double, y: Double) {
        if (edge.lastOrNull()?.y == y) {
            edge[edge.lastIndex] = PointXY(end, y)
        } else {
            edge += PointXY(start, y)
            edge += PointXY(end, y)
        }
    }

    var previous = checkNotNull(strips.first())
    for ((index, positions) in breaks.zipWithNext().withIndex()) {
        val (start, end) = positions
        val next = checkNotNull(nextOccupied[index])
        // Connect disconnected marks with one simple polygon.
        val local = strips[index]?.takeIf { it.bottom < previous.top && it.top > previous.bottom }
            ?: Strip(start, end, minOf(previous.bottom, next.bottom), maxOf(previous.top, next.top))
        appendEdge(top, start, end, local.top)
        appendEdge(bottom, start, end, local.bottom)
        previous = local
    }
    return bottom + top.asReversed()
}

/** Shared edge of two triangles (two coincident vertices), or null. */
internal fun sharedEdge(a: List<PointXY>, b: List<PointXY>, tolerance: Double = 1e-3): Pair<PointXY, PointXY>? {
    val shared = a.filter { p -> b.any { q -> kotlin.math.abs(p.x - q.x) < tolerance && kotlin.math.abs(p.y - q.y) < tolerance } }
    return if (shared.size >= 2) shared[0] to shared[1] else null
}

/**
 * Cut [polygon] along the line through a seam edge, keeping the side of [keep], with the line moved
 * [slack] toward the other side. Skipped when it would cut any of [own] points, so far parts of a
 * curved run are never removed, and when the line crosses the outline more than twice.
 */
internal fun cutAtSeam(
    polygon: List<PointXY>, edge: Pair<PointXY, PointXY>, keep: PointXY, own: List<PointXY>, slack: Double,
): List<PointXY> {
    val (a, b) = edge
    val dx = b.x - a.x
    val dy = b.y - a.y
    val length = kotlin.math.sqrt(dx * dx + dy * dy)
    if (length < 1e-9) return polygon
    val sign = if ((dx * (keep.y - a.y) - dy * (keep.x - a.x)) >= 0) 1.0 else -1.0
    fun side(p: PointXY) = sign * (dx * (p.y - a.y) - dy * (p.x - a.x)) / length + slack
    if (own.any { side(it) < 0 }) return polygon
    // A cut line crossing the outline more than twice would leave a self-touching polygon.
    val crossings = polygon.indices.count { (side(polygon[it]) >= 0) != (side(polygon[(it + 1) % polygon.size]) >= 0) }
    if (crossings != 2) return polygon
    val out = mutableListOf<PointXY>()
    for (i in polygon.indices) {
        val p = polygon[i]
        val q = polygon[(i + 1) % polygon.size]
        val sp = side(p)
        val sq = side(q)
        if (sp >= 0) out += p
        if ((sp >= 0) != (sq >= 0)) {
            val t = sp / (sp - sq)
            out += PointXY(p.x + (q.x - p.x) * t, p.y + (q.y - p.y) * t)
        }
    }
    return if (out.size >= 3) out else polygon
}

/** Intersections include partial labels and leaders that cross the clip with both endpoints outside. */
internal class RouteClipIntersections(private val clip: List<PointXY>) {
    private val bounds = Bounds(clip)
    private val edges = clip.indices.map { Edge(clip[it], clip[(it + 1) % clip.size]) }

    fun intersects(outline: List<PointXY>): Boolean {
        if (!bounds.intersects(Bounds(outline))) return false
        if (outline.any { contains(clip, it) }) return true
        if (outline.size > 2 && clip.any { contains(outline, it) }) return true
        return outline.indices.any { i ->
            val edge = Edge(outline[i], outline[(i + 1) % outline.size])
            edges.any(edge::intersects)
        }
    }

    private fun contains(polygon: List<PointXY>, point: PointXY): Boolean {
        var inside = false
        var previous = polygon.last()
        for (current in polygon) {
            if ((previous.y > point.y) != (current.y > point.y)) {
                val x = current.x + (previous.x - current.x) * (point.y - current.y) / (previous.y - current.y)
                if (point.x < x) inside = !inside
            }
            previous = current
        }
        return inside
    }

    private data class Bounds(val left: Double, val right: Double, val bottom: Double, val top: Double) {
        constructor(points: List<PointXY>) : this(
            points.minOf { it.x }, points.maxOf { it.x }, points.minOf { it.y }, points.maxOf { it.y },
        )
        fun intersects(other: Bounds) =
            left <= other.right && other.left <= right && bottom <= other.top && other.bottom <= top
    }

    private class Edge(val a: PointXY, val b: PointXY) {
        val bounds = Bounds(minOf(a.x, b.x), maxOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.y, b.y))

        fun intersects(other: Edge): Boolean {
            if (!bounds.intersects(other.bounds)) return false
            return side(other.a) * side(other.b) <= 0 && other.side(a) * other.side(b) <= 0
        }

        private fun side(p: PointXY) = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
    }
}
