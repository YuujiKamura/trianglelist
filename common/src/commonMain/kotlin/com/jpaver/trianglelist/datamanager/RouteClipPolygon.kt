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
