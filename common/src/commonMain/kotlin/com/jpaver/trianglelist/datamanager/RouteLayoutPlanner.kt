package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

internal object RouteLayoutPlanner {
    const val bandPaddingMm = 4.0
    private val origin = PointXY(0.0, 0.0)
    data class Placement(val indices: IntRange, val angle: Double, val offset: PointXY)
    data class Result(val plan: PaperLayoutPlanner.PaperLayoutPlan, val placements: List<Placement>)

    private data class Bounds(val left: Double, val right: Double, val bottom: Double, val top: Double) {
        val width get() = right - left
        val height get() = top - bottom

        fun including(other: Bounds) = Bounds(
            minOf(left, other.left), maxOf(right, other.right),
            minOf(bottom, other.bottom), maxOf(top, other.top),
        )

        fun widthOnPaper(den: Double) = width * 1000 / den + bandPaddingMm
        fun heightOnPaper(den: Double) = height * 1000 / den + bandPaddingMm
    }

    private fun bounds(points: List<PointXY>) = Bounds(
        points.minOf { it.x }, points.maxOf { it.x }, points.minOf { it.y }, points.maxOf { it.y },
    )

    private fun alignment(points: List<PointXY>): Double {
        val x = points.sumOf { it.x } / points.size
        val y = points.sumOf { it.y } / points.size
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

    private data class Band(val indices: IntRange, val angle: Double, val length: Double, val short: Boolean)

    private data class Run(val band: Band, val angle: Double, val bounds: Bounds, val ink: Bounds)

    private data class Sheet(
        // Rows from the top of the sheet down. As many as the usable height holds.
        val rows: List<Run>,
        val next: Sheet?,
        val count: Int,
        val singletons: Int,
        val cost: Double,
    )

    private data class SearchState(
        val start: Int,
        val remainingBands: Int,
        val previousAngle: Double?,
        val leadingShort: Band?,
    )

    fun usableArea(
        paper: Paper,
        margin: Double,
        upperTitleBottom: Double,
        conventions: DrawingConventions,
    ): PaperLayoutPlanner.PaperRect {
        val inset = margin + conventions.routeFrameClearanceMm
        return PaperLayoutPlanner.PaperRect(
            inset, paper.width - inset, maxOf(inset, margin + 65), minOf(paper.height - inset, upperTitleBottom),
        )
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
        cleanCut: (IntRange, Double) -> Boolean = { _, _ -> true },
        seamOutline: (IntRange, Double) -> List<PointXY> = { _, _ -> emptyList() },
        outline: (IntRange, Double) -> List<PointXY>,
    ): Result {
        val (left, right, bottom, top) = usableArea(paper, margin, upperTitleBottom, conventions)
        val availableWidth = right - left
        val availableHeight = top - bottom
        require(availableWidth > 4 && availableHeight > 4) { "DXF route has no usable paper area" }
        require(requestedDen == null || requestedDen.isFinite() && requestedDen > 0)
        val indices = vertices.indices
        val centers = vertices.map { points ->
            PointXY(points.map { it.x }.average(), points.map { it.y }.average())
        }

        fun forwardAngle(range: IntRange, angle: Double): Double =
            if (centers[range.first].rotate(origin, angle).x <= centers[range.last].rotate(origin, angle).x) angle
            else angle + 180

        val allPoints = vertices.flatten()
        val routeAngle = forwardAngle(indices, alignment(allPoints))
        fun band(range: IntRange, den: Double): Band {
            val points = range.flatMap { vertices[it] }
            val angle = forwardAngle(range, alignment(points))
            val widthMm = bounds(points.map { it.rotate(origin, angle) }).width * 1000 / den
            val short = range.count() < conventions.minimumBandTriangles ||
                widthMm < (availableWidth - 4) * conventions.minimumBandWidthFraction
            return Band(range, angle, widthMm, short && range != indices)
        }

        fun measure(band: Band, angle: Double, den: Double): Run {
            val core = bounds(outline(band.indices, angle))
            if (core.widthOnPaper(den) > availableWidth || core.heightOnPaper(den) > availableHeight) {
                return Run(band, angle, core, core)
            }
            val seam = seamOutline(band.indices, angle)
            return Run(band, angle, core, if (seam.isEmpty()) core else core.including(bounds(seam)))
        }

        fun Run.fits(den: Double) =
            ink.widthOnPaper(den) <= availableWidth && ink.heightOnPaper(den) <= availableHeight

        val whole = bounds(allPoints.map { it.rotate(origin, alignment(allPoints)) })
        val vertexDen = maxOf(whole.width * 1000 / (availableWidth - 4),
            whole.height * 1000 / (availableHeight - 4))
        val scaleLimit = conventions.effectiveRouteScaleLimit(vertices)
        val scaleCandidates = if (requestedDen == null) {
            PaperLayoutPlanner.STANDARD_SCALES.filter { it < scaleLimit && it >= vertexDen } + scaleLimit
        } else listOf(requestedDen.coerceAtMost(scaleLimit))
        var den = scaleCandidates.first()
        for (candidate in scaleCandidates) {
            den = candidate
            prepare(den)
            if (den == scaleLimit || requestedDen != null) break
            val full = band(indices, den)
            if (measure(full, full.angle, den).fits(den)) break
        }

        // Choose one scale for all sheets, including any triangle that needs a band of its own.
        if (den >= scaleLimit || requestedDen != null) {
            val standardScales = PaperLayoutPlanner.STANDARD_SCALES.iterator()
            fun needsCoarserScale(): Boolean {
                val full = band(indices, den)
                if (measure(full, full.angle, den).fits(den)) return false
                return indices.any {
                    val single = band(it..it, den)
                    !measure(single, routeAngle, den).fits(den) && !measure(single, single.angle, den).fits(den)
                }
            }
            while (needsCoarserScale()) {
                den = standardScales.asSequence().firstOrNull { it > den } ?: den * 2
                prepare(den)
            }
        }

        fun betweenRows(upper: Run, lower: Run): Double {
            val belowUpper = (upper.bounds.bottom - upper.ink.bottom) * 1000 / den
            val aboveLower = (lower.ink.top - lower.bounds.top) * 1000 / den
            // Continuation marks can use the spare gap before they add to the stack's height.
            return (conventions.bandGapMm - belowUpper - aboveLower).coerceAtLeast(0.0)
        }

        val maxDiagonal = hypot(availableWidth - 4, availableHeight - 4) * den / 1000
        val vertexBounds = vertices.map(::bounds)
        val candidates = List(vertices.size) { start ->
            var envelope = vertexBounds[start]
            val fitting = mutableListOf<Band>()
            for (end in start..indices.last) {
                envelope = envelope.including(vertexBounds[end])
                // PCA changes when the run grows. Only stop once even a rotation cannot fit.
                if (maxOf(envelope.width, envelope.height) > maxDiagonal) break
                val candidate = band(start..end, den)
                if (candidate.short || candidate.length + 4 <= availableWidth) fitting += candidate
            }
            fitting
        }
        val measured = mutableMapOf<Pair<IntRange, Double>, Run>()
        fun resolve(band: Band, adjacentAngle: Double?): Run {
            val angle = if (band.short) forwardAngle(band.indices, adjacentAngle ?: routeAngle) else band.angle
            return measured.getOrPut(band.indices to angle) { measure(band, angle, den) }
        }

        // Suffix lower bounds avoid evaluating cuts that cannot reach the minimum band count.
        val end = vertices.size
        val impossible = end + 1
        fun minimumBands(allowShort: Boolean): IntArray {
            val minimum = IntArray(end + 1) { impossible }
            minimum[end] = 0
            for (start in indices.reversed()) {
                for (band in candidates[start].asReversed()) {
                    val count = 1 + minimum[band.indices.last + 1]
                    if (count >= minimum[start]) continue
                    // A short band's fit depends on its eventual neighbor's angle.
                    if (if (band.short) allowShort else resolve(band, null).fits(den)) minimum[start] = count
                }
            }
            return minimum
        }

        val routeLength = if (centers.size == 1) whole.width else {
            fun endOverhang(index: Int, neighbor: Int): Double {
                val center = centers[index]
                val inward = centers[neighbor].minus(center)
                val length = center.lengthTo(centers[neighbor])
                if (length == 0.0) return 0.0
                return vertices[index].maxOf { point ->
                    ((center.x - point.x) * inward.x + (center.y - point.y) * inward.y) / length
                }
            }
            centers.zipWithNext { a, b -> a.lengthTo(b) }.sum() +
                endOverhang(0, 1) + endOverhang(indices.last, indices.last - 1)
        }
        val cleanCuts = mutableMapOf<Pair<IntRange, Double>, Boolean>()
        val shapeCosts = mutableMapOf<Pair<IntRange, Double>, Double>()
        val modelArea = availableWidth * availableHeight * (den / 1000) * (den / 1000)
        fun shapeCost(run: Run): Double = shapeCosts.getOrPut(run.band.indices to run.angle) {
            val range = run.band.indices
            val heading = if (conventions.routeHeadingWeight == 0.0) 0.0
                else routeHeadingDeviation(centers, range, run.angle)
            val emptyArea = if (conventions.routeEmptyAreaWeight == 0.0) 0.0
                else routeEmptyArea(range.map { vertices[it] }, run.angle) / modelArea
            heading * conventions.routeHeadingWeight + emptyArea * conventions.routeEmptyAreaWeight
        }
        fun select(count: Int, minimum: IntArray, allowShort: Boolean): Sheet? {
            if (count < minimum[0]) return null
            val target = routeLength * 1000 / den / count
            val memo = mutableMapOf<SearchState, Sheet?>()
            fun baseCost(run: Run): Double {
                val difference = (run.bounds.width * 1000 / den - target) / availableWidth
                val missesStation = run.band.indices.last + 1 < end && stations.isNotEmpty() &&
                    run.band.indices.last + 1 !in stations
                return conventions.bandBalanceWeight * difference * difference + shapeCost(run) +
                    if (missesStation) conventions.stationCutWeight else 0.0
            }
            fun cleanCost(run: Run): Double {
                if (run.band.indices.last + 1 == end || conventions.cleanCutWeight == 0.0) return 0.0
                val clean = cleanCuts.getOrPut(run.band.indices to run.angle) { cleanCut(run.band.indices, run.angle) }
                return if (clean) 0.0 else conventions.cleanCutWeight
            }
            fun search(start: Int, remaining: Int, previousAngle: Double?, leading: Band? = null): Sheet? {
                if (start >= end || remaining < minimum[start] || remaining > end - start) return null
                val state = SearchState(start, remaining, if (allowShort) previousAngle else null, leading)
                if (state in memo) return memo[state]
                var best: Sheet? = null
                var bestCost = Double.POSITIVE_INFINITY
                fun consider(rows: List<Run>, next: Sheet?) {
                    val upper = rows.first()
                    val sheets = 1 + (next?.count ?: 0)
                    val singletons = (next?.singletons ?: 0) + if (upper.band.indices.count() == 1) 1 else 0
                    if (sheets > conventions.maxSheets) return
                    val current = best
                    if (current != null && (sheets > current.count ||
                            sheets == current.count && singletons > current.singletons)) return
                    val preceding = leading?.let { resolve(it, upper.angle) }
                    if (preceding != null && !preceding.fits(den)) return
                    val cost = rows.sumOf(::baseCost) + (next?.cost ?: 0.0)
                    val sameSize = current != null && current.count == sheets && current.singletons == singletons
                    if (sameSize && conventions.cleanCutWeight >= 0.0 && cost >= bestCost) return
                    val total = cost + rows.sumOf(::cleanCost)
                    val combined = total + (preceding?.let(::cleanCost) ?: 0.0)
                    if (!sameSize || combined < bestCost) {
                        best = Sheet(rows, next, sheets, singletons, total)
                        bestCost = combined
                    }
                }

                for (first in candidates[start]) {
                    val split = first.indices.last + 1
                    if (remaining - 1 < minimum[split] || first.short && !allowShort) continue
                    val leadingShort = first.short && previousAngle == null
                    val upper = if (leadingShort) null else resolve(first, previousAngle)
                    if (upper != null && !upper.fits(den)) continue
                    val next = search(split, remaining - 1, upper?.angle ?: routeAngle, first.takeIf { leadingShort })
                    if (next != null || split == end && remaining == 1) {
                        val row = upper ?: resolve(first, next?.rows?.first()?.angle)
                        if (row.fits(den)) consider(listOf(row), next)
                    }
                    if (remaining < 2 || split == end) continue
                    // Stack further rows while the usable height holds them; close the sheet after any row.
                    fun stack(rows: List<Run>, height: Double, at: Int, left: Int) {
                        if (rows.size > 1) {
                            val tail = search(at, left, rows.last().angle)
                            if (tail != null || at == end && left == 0) consider(rows, tail)
                        }
                        if (left < 1 || at == end) return
                        for (next in candidates[at]) {
                            val after = next.indices.last + 1
                            if (next.short || left - 1 < minimum[after]) continue
                            val lower = resolve(next, null)
                            if (!lower.fits(den)) continue
                            val row = if (rows.size == 1 && upper == null) resolve(first, lower.angle) else rows.last()
                            if (!row.fits(den)) continue
                            val base = if (rows.size == 1) row.ink.heightOnPaper(den) else height
                            val grown = base + lower.ink.heightOnPaper(den) + betweenRows(row, lower)
                            if (grown > availableHeight) continue
                            stack(rows.dropLast(1) + row + lower, grown, after, left - 1)
                        }
                    }
                    stack(listOf(upper ?: resolve(first, null)), 0.0, split, remaining - 1)
                }
                memo[state] = best
                return best
            }
            return search(0, count, null)
        }

        val minimum = minimumBands(allowShort = true)
        val regularMinimum = minimumBands(allowShort = false)
        val firstSheet = (minimum[0]..minOf(end, 2 * conventions.maxSheets)).firstNotNullOfOrNull { count ->
            select(count, regularMinimum, allowShort = false) ?: select(count, minimum, allowShort = true)
        } ?: error("DXF route cannot fit in ${conventions.maxSheets} sheets at 1/$den")

        val sheets = mutableListOf<List<PaperLayoutPlanner.ViewportBand>>()
        val placements = mutableListOf<Placement>()
        var nextModelLeft = 0.0
        fun place(run: Run, rowTop: Double): PaperLayoutPlanner.ViewportBand {
            val occupied = run.ink
            val width = occupied.widthOnPaper(den)
            val height = occupied.heightOnPaper(den)
            val offset = PointXY(nextModelLeft + 2 * den / 1000 - occupied.left, -occupied.bottom)
            val centerX = nextModelLeft * 1000 + width * den / 2
            val centerY = occupied.height * 500
            val shiftX = (occupied.left + occupied.right - run.bounds.left - run.bounds.right) * 500 / den
            val maxShift = (availableWidth - width) / 2
            val paperX = paper.width / 2 + shiftX.coerceIn(-maxShift, maxShift)
            placements += Placement(run.band.indices, run.angle, offset)
            nextModelLeft += (width + conventions.detachedBandGapMm) * den / 1000
            return PaperLayoutPlanner.ViewportBand(
                paperX, rowTop - height / 2, width, height,
                centerX, centerY, height * den, 0.0,
            )
        }

        for (sheet in generateSequence(firstSheet) { it.next }) {
            val bands = mutableListOf<PaperLayoutPlanner.ViewportBand>()
            var rowTop = top
            sheet.rows.forEachIndexed { index, run ->
                if (index > 0) rowTop -= bands.last().paperHeight + betweenRows(sheet.rows[index - 1], run)
                bands += place(run, rowTop)
            }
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
