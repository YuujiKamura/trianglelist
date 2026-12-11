package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

internal object RouteLayoutPlanner {
    private val origin = PointXY(0.0, 0.0)
    data class Placement(val indices: IntRange, val angle: Double, val offset: PointXY)
    data class Result(val plan: PaperLayoutPlanner.PaperLayoutPlan, val placements: List<Placement>)

    private data class Bounds(val left: Double, val right: Double, val bottom: Double, val top: Double) {
        val width get() = right - left
        val height get() = top - bottom
    }

    private fun bounds(points: List<PointXY>) = Bounds(
        points.minOf { it.x }, points.maxOf { it.x }, points.minOf { it.y }, points.maxOf { it.y },
    )

    private fun alignment(points: List<PointXY>): Double {
        val x = points.map { it.x }.average()
        val y = points.map { it.y }.average()
        val xx = points.sumOf { (it.x - x) * (it.x - x) }
        val yy = points.sumOf { (it.y - y) * (it.y - y) }
        val xy = points.sumOf { (it.x - x) * (it.y - y) }
        return -0.5 * atan2(2 * xy, xx - yy) * 180 / PI
    }

    fun isRoute(points: List<PointXY>, conventions: DrawingConventions = DrawingConventions.STANDARD): Boolean {
        if (points.isEmpty()) return false
        val angle = alignment(points)
        val b = bounds(points.map { it.rotate(origin, angle) })
        return b.width >= conventions.routeAspectRatio * maxOf(b.height, 1e-9)
    }

    private data class Run(val indices: IntRange, val angle: Double, val bounds: Bounds) {
        fun width(den: Double) = bounds.width * 1000 / den + 4
        fun height(den: Double) = bounds.height * 1000 / den + 4
    }

    fun plan(
        vertices: List<List<PointXY>>,
        stations: Set<Int>,
        paper: Paper,
        margin: Double,
        upperTitleBottom: Double,
        requestedDen: Double?,
        prepare: (Double) -> Unit,
        conventions: DrawingConventions = DrawingConventions.STANDARD,
        cleanStationCut: (IntRange, Double) -> Boolean = { _, _ -> true },
        outline: (IntRange, Double) -> List<PointXY>,
    ): Result {
        val left = margin + 5
        val right = paper.width - left
        val top = minOf(paper.height - margin - 5, upperTitleBottom)
        val bottom = margin + 65
        val availableWidth = right - left
        val availableHeight = top - bottom
        require(availableWidth > 4 && availableHeight > 4) { "DXF route has no usable paper area" }
        require(requestedDen == null || requestedDen.isFinite() && requestedDen > 0)
        val indices = vertices.indices
        val centers = vertices.map { points ->
            PointXY(points.map { it.x }.average(), points.map { it.y }.average())
        }

        fun run(indices: IntRange): Run {
            var angle = alignment(indices.flatMap { vertices[it] })
            if (centers[indices.first].rotate(origin, angle).x > centers[indices.last].rotate(origin, angle).x) {
                angle += 180
            }
            return Run(indices, angle, bounds(outline(indices, angle)))
        }

        fun Run.fits(den: Double, maxHeight: Double = availableHeight) =
            width(den) <= availableWidth && height(den) <= maxHeight

        val allPoints = vertices.flatten()
        val whole = bounds(allPoints.map { it.rotate(origin, alignment(allPoints)) })
        val vertexDen = maxOf(whole.width * 1000 / (availableWidth - 4),
            whole.height * 1000 / (availableHeight - 4))
        val scaleLimit = conventions.routeScaleLimit
        val candidates = if (requestedDen == null) {
            PaperLayoutPlanner.STANDARD_SCALES.filter { it < scaleLimit && it >= vertexDen } + scaleLimit
        } else listOf(requestedDen.coerceAtMost(scaleLimit))
        var den = candidates.first()
        for (candidate in candidates) {
            den = candidate
            prepare(den)
            if (den == scaleLimit || requestedDen != null) break
            val full = run(indices)
            if (full.fits(den)) break
        }

        // Choose one scale for all sheets, including any triangle that needs a band of its own.
        if (den >= scaleLimit || requestedDen != null) {
            val standardScales = PaperLayoutPlanner.STANDARD_SCALES.iterator()
            while (!run(indices).fits(den) && indices.any { !run(it..it).fits(den) }) {
                den = standardScales.asSequence().firstOrNull { it > den } ?: den * 2
                prepare(den)
            }
        }

        val sheets = mutableListOf<List<PaperLayoutPlanner.ViewportBand>>()
        val placements = mutableListOf<Placement>()
        var cursor = 0
        var nextModelLeft = 0.0

        fun takeRun(maxHeight: Double): Run? {
            if (cursor > indices.last || maxHeight <= 4) return null
            var longest: Run? = null
            val fitting = mutableListOf<Run>()
            val maxDiagonal = hypot(availableWidth - 4, maxHeight - 4) * den / 1000
            var envelope = bounds(vertices[cursor])
            for (end in cursor..indices.last) {
                val next = bounds(vertices[end])
                envelope = Bounds(
                    minOf(envelope.left, next.left), maxOf(envelope.right, next.right),
                    minOf(envelope.bottom, next.bottom), maxOf(envelope.top, next.top),
                )
                // PCA changes when the run grows. Only stop once even a rotation cannot fit.
                if (maxOf(envelope.width, envelope.height) > maxDiagonal) break
                val candidate = run(cursor..end)
                if (!candidate.fits(den, maxHeight)) continue
                longest = candidate
                fitting += candidate
            }
            val last = longest ?: return null
            if (last.indices.last == indices.last) return last
            val station = fitting.lastOrNull {
                it.indices.last + 1 in stations && it.indices.last > cursor &&
                    last.width(den) - it.width(den) <= 15.0
            } ?: return last
            if (cleanStationCut(station.indices, station.angle)) return station
            val stationPoint = centers[station.indices.last + 1]
            return fitting.asSequence()
                .filter { it.indices.last != station.indices.last && it.indices.last < indices.last }
                .map { it to centers[it.indices.last + 1].lengthTo(stationPoint) * 1000 / den }
                .filter { it.second <= 15.0 }
                .sortedBy { it.second }
                .map { it.first }
                .firstOrNull { cleanStationCut(it.indices, it.angle) } ?: station
        }

        fun place(run: Run, rowTop: Double): PaperLayoutPlanner.ViewportBand {
            val width = run.width(den)
            val height = run.height(den)
            val offset = PointXY(nextModelLeft + 2 * den / 1000 - run.bounds.left, -run.bounds.bottom)
            val centerX = nextModelLeft * 1000 + width * den / 2
            val centerY = run.bounds.height * 500
            placements += Placement(run.indices, run.angle, offset)
            nextModelLeft += (width + conventions.detachedBandGapMm) * den / 1000
            cursor = run.indices.last + 1
            return PaperLayoutPlanner.ViewportBand(
                (left + right) / 2, rowTop - height / 2, width, height,
                centerX, centerY, height * den, 0.0,
            )
        }

        while (cursor <= indices.last) {
            check(sheets.size < conventions.maxSheets) { "DXF auto-layout exceeds ${conventions.maxSheets} sheets at 1/$den" }
            val first = checkNotNull(takeRun(availableHeight)) {
                "DXF triangle ${cursor + 1} and its annotations exceed the band at 1/$den"
            }
            val bands = mutableListOf(place(first, top))
            val secondTop = top - first.height(den) - conventions.bandGapMm
            takeRun(secondTop - bottom)?.let { bands += place(it, secondTop) }
            // Center the stack in the free area, so a short last sheet is not pinned under the title.
            val stackBottom = bands.minOf { it.paperCenterY - it.paperHeight / 2 }
            val drop = (stackBottom - bottom) / 2
            sheets += bands.map { it.copy(paperCenterY = it.paperCenterY - drop) }
        }
        val plan = PaperLayoutPlanner.PaperLayoutPlan(den, sheets.mapIndexed { index, bands ->
            PaperLayoutPlanner.SheetPlan("Layout${index + 1}", index + 1, sheets.size, bands)
        })
        return Result(plan, placements)
    }
}
