package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.RouteSimpleLayout.Band
import com.jpaver.trianglelist.datamanager.RouteSimpleLayout.PaperBox
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 割り付け「簡易」の段ごとの関数。下の段から順に、値を入れて値を見るだけで試す。
 * 段1 routeScale → 段2 routeCuts → 段3 routeSheets は、後ろの段の結果を受け取らない。
 */
class RouteSimpleLayoutTest {
    private val conventions = DrawingConventions.STANDARD
    private val area = RouteLayoutPlanner.usableArea(Paper.A3_LAND, 15.0, 270.0, conventions)
    private val eps = 1e-9

    // ---- 一番下: 箱の計算 ----

    @Test
    fun rotateBoundsMeasuresThePointsInTheRotatedFrame() {
        val square = listOf(PointXY(0.0, 0.0), PointXY(1.0, 0.0), PointXY(1.0, 1.0), PointXY(0.0, 1.0))
        val flat = RouteSimpleLayout.rotateBounds(square, 0.0)
        assertEquals(PaperBox(0.0, 1.0, 0.0, 1.0), flat)
        val turned = RouteSimpleLayout.rotateBounds(square, 45.0)
        assertEquals(sqrt(2.0), turned.width, 1e-9)
        assertEquals(sqrt(2.0), turned.height, 1e-9)
    }

    @Test
    fun tailMergeTriesADiagonalWhenTheJoinedBandDoesNotFitHorizontally() {
        val vertices = listOf(
            listOf(PointXY(0.0, 0.0), PointXY(5.0, 0.0), PointXY(0.0, 1.0)),
            listOf(PointXY(5.0, 0.0), PointXY(10.0, 0.0), PointXY(10.0, 1.0)),
        )
        val room = PaperLayoutPlanner.PaperRect(0.0, 84.0, 0.0, 84.0)
        val candidates = RouteSimpleLayout.tailMergeCandidates(vertices, 0..1, 100.0, room).toList()
        assertTrue(candidates.isNotEmpty())
        assertTrue(candidates.all { abs(it.angle) >= 30.0 })
        assertTrue(candidates.all { it.indices == 0..1 })
    }

    @Test
    fun triangleBoxIsTheRotatedVertexBoxOnPaperPlusTheMargin() {
        val triangle = listOf(PointXY(0.0, 0.0), PointXY(2.0, 0.0), PointXY(0.0, 1.0))
        val box = RouteSimpleLayout.triangleBox(triangle, 0.0, 3.0, 250.0)
        // 2 m は 1/250 で 8 mm、両側に 3 mm
        assertEquals(PaperBox(-3.0, 11.0, -3.0, 7.0), box)
        val upright = RouteSimpleLayout.triangleBox(triangle, 90.0, 0.0, 250.0)
        assertEquals(4.0, upright.width, eps)
        assertEquals(8.0, upright.height, eps)
    }

    @Test
    fun fitsComparesTheSizeWithTheArea() {
        val rect = PaperLayoutPlanner.PaperRect(0.0, 100.0, 0.0, 50.0)
        assertTrue(RouteSimpleLayout.fits(PaperBox(500.0, 600.0, -10.0, 40.0), rect))
        assertFalse(RouteSimpleLayout.fits(PaperBox(0.0, 100.1, 0.0, 10.0), rect))
        assertFalse(RouteSimpleLayout.fits(PaperBox(0.0, 10.0, 0.0, 50.1), rect))
    }

    @Test
    fun growIsTheBoxAroundBoth() {
        assertEquals(PaperBox(-1.0, 5.0, -2.0, 3.0),
            RouteSimpleLayout.grow(PaperBox(-1.0, 2.0, 0.0, 3.0), PaperBox(1.0, 5.0, -2.0, 1.0)))
    }

    @Test
    fun principalAngleTurnsTheRunHorizontal() {
        for (degrees in listOf(0.0, 30.0, 90.0, 135.0, -60.0)) {
            val r = degrees * PI / 180
            val points = (0..10).flatMap { i ->
                listOf(PointXY(i * cos(r), i * sin(r)), PointXY(i * cos(r) - 0.1 * sin(r), i * sin(r) + 0.1 * cos(r)))
            }
            val box = RouteSimpleLayout.rotateBounds(points, RouteSimpleLayout.principalAngle(points))
            assertTrue(box.height < 0.11, "$degrees°: ${box.height}")
        }
    }

    @Test
    fun bandAngleReadsTheBandFromItsFirstTriangleToItsLast() {
        for (kind in Kind.values()) {
            val vertices = route(kind, 12, 1.0).asReversed()
            val band = 0..vertices.lastIndex
            val angle = RouteSimpleLayout.bandAngle(vertices, band)
            fun centerX(i: Int) = vertices[i].map { it.rotate(PointXY(0.0, 0.0), angle) }.sumOf { it.x } / 3
            assertTrue(centerX(band.first) <= centerX(band.last), "$kind")
        }
    }

    // ---- 合成の路線 ----

    enum class Kind { STRAIGHT, L_SHAPE, WIDENING, WINDING }

    /** 中心線に沿って幅 width の帯を三角形で敷く。番号順は中心線の向き。 */
    private fun route(kind: Kind, count: Int, width: Double, step: Double = 2.0): List<List<PointXY>> {
        val segments = (count + 1) / 2
        val centers = (0..segments).map { i ->
            val t = i * step
            when (kind) {
                Kind.STRAIGHT, Kind.WIDENING -> PointXY(t, 0.0)
                Kind.L_SHAPE -> {
                    val corner = segments / 2 * step
                    if (t <= corner) PointXY(t, 0.0) else PointXY(corner, t - corner)
                }
                Kind.WINDING -> PointXY(t, 15 * sin(t / 12))
            }
        }
        val triangles = mutableListOf<List<PointXY>>()
        for (i in 0 until segments) {
            val p = centers[i]
            val q = centers[i + 1]
            val length = p.lengthTo(q)
            val nx = -(q.y - p.y) / length
            val ny = (q.x - p.x) / length
            fun w(at: Int) = if (kind == Kind.WIDENING) width * (1 + 3.0 * at / segments) else width
            val pl = PointXY(p.x - nx * w(i) / 2, p.y - ny * w(i) / 2)
            val pr = PointXY(p.x + nx * w(i) / 2, p.y + ny * w(i) / 2)
            val ql = PointXY(q.x - nx * w(i + 1) / 2, q.y - ny * w(i + 1) / 2)
            val qr = PointXY(q.x + nx * w(i + 1) / 2, q.y + ny * w(i + 1) / 2)
            triangles += listOf(pl, ql, pr)
            if (triangles.size < count) triangles += listOf(ql, qr, pr)
        }
        return triangles.take(count)
    }

    private data class Case(val kind: Kind, val count: Int, val width: Double, val marginMm: Double)

    private val cases = Kind.values().flatMap { kind ->
        listOf(5, 40, 200).flatMap { count ->
            listOf(1.0, 6.0).flatMap { width -> listOf(0.0, 5.0).map { Case(kind, count, width, it) } }
        }
    }

    private fun bandBox(vertices: List<List<PointXY>>, band: Band, margin: Double, den: Double) =
        band.indices.map { RouteSimpleLayout.triangleBox(vertices[it], band.angle, margin, den) }
            .reduce(RouteSimpleLayout::grow)

    // ---- 段1 縮尺 ----

    @Test
    fun routeScaleStopsAtTheRouteLimitAndCoarsensOnlyForATriangleThatCannotFit() {
        val longRoute = route(Kind.STRAIGHT, 400, 3.0, step = 4.0)
        assertEquals(250.0, RouteSimpleLayout.routeScale(longRoute, area, conventions, 0.0))
        val shortRoute = route(Kind.STRAIGHT, 6, 1.0)
        val den = RouteSimpleLayout.routeScale(shortRoute, area, conventions, 0.0)
        assertTrue(den < 250.0 && den in PaperLayoutPlanner.STANDARD_SCALES, "$den")
        // 1 つ粗い縮尺でなくても、その縮尺で全体が収まる
        assertTrue(RouteSimpleLayout.fits(bandBox(shortRoute, Band(shortRoute.indices, RouteSimpleLayout.bandAngle(shortRoute, shortRoute.indices)), 0.0, den), area))
        // 1 辺 200 m の三角形は 1/250 では収まらない
        val huge = listOf(listOf(PointXY(0.0, 0.0), PointXY(200.0, 0.0), PointXY(0.0, 150.0)),
            listOf(PointXY(200.0, 0.0), PointXY(400.0, 0.0), PointXY(200.0, 150.0)),
            listOf(PointXY(400.0, 0.0), PointXY(600.0, 0.0), PointXY(400.0, 150.0)))
        val coarse = RouteSimpleLayout.routeScale(huge, area, conventions, 0.0)
        assertTrue(coarse > 250.0 && coarse in PaperLayoutPlanner.STANDARD_SCALES, "$coarse")
        assertTrue(huge.all { RouteSimpleLayout.fits(RouteSimpleLayout.triangleBox(it,
            RouteSimpleLayout.principalAngle(it), 0.0, coarse), area) })
        // 指定の縮尺は上限で抑え、三角形が収まらなければ粗くする
        assertEquals(250.0, RouteSimpleLayout.routeScale(longRoute, area, conventions, 0.0, requestedDen = 500.0))
        assertEquals(100.0, RouteSimpleLayout.routeScale(longRoute, area, conventions, 0.0, requestedDen = 100.0))
        assertEquals(coarse, RouteSimpleLayout.routeScale(huge, area, conventions, 0.0, requestedDen = 100.0))
    }

    @Test
    fun everySyntheticRouteGetsAScaleAtWhichEachTriangleFitsAlone() {
        for (c in cases) {
            val vertices = route(c.kind, c.count, c.width)
            val den = RouteSimpleLayout.routeScale(vertices, area, conventions, c.marginMm)
            assertTrue(den <= 250.0 || vertices.any { t ->
                !RouteSimpleLayout.fits(RouteSimpleLayout.triangleBox(t, RouteSimpleLayout.principalAngle(t), c.marginMm, 250.0), area)
            }, "$c: 1/$den")
            assertTrue(vertices.all { t ->
                RouteSimpleLayout.fits(RouteSimpleLayout.triangleBox(t, RouteSimpleLayout.principalAngle(t), c.marginMm, den), area)
            }, "$c: 1/$den")
        }
    }

    // ---- 段2 切れ目 ----

    @Test
    fun routeThatFitsOnOneSheetReturnsAsOneBand() {
        val vertices = route(Kind.STRAIGHT, 6, 1.0)
        val den = RouteSimpleLayout.routeScale(vertices, area, conventions, 0.0)

        val bands = RouteSimpleLayout.routeCuts(vertices, den, area, 0.0)

        assertEquals(1, bands.size)
        assertEquals(vertices.indices, bands.single().indices)
        assertTrue(RouteSimpleLayout.fits(
            bandBox(vertices, bands.single(), 0.0, den), area))
    }

    @Test
    fun routeCutsCoverEveryTriangleOnceInOrderAndEveryBandFitsAndIsAsLongAsPossible() {
        for (c in cases) {
            val vertices = route(c.kind, c.count, c.width)
            val den = RouteSimpleLayout.routeScale(vertices, area, conventions, c.marginMm)
            val bands = RouteSimpleLayout.routeCuts(vertices, den, area, c.marginMm)
            // 欠けと重複が 0、番号順
            assertEquals(vertices.indices.toList(), bands.flatMap { it.indices.toList() }, "$c")
            for ((i, band) in bands.withIndex()) {
                assertEquals(RouteSimpleLayout.bandAngle(vertices, band.indices), band.angle, "$c band $i")
                assertTrue(RouteSimpleLayout.fits(bandBox(vertices, band, c.marginMm, den), area), "$c band $i")
                // 次の三角形を足すと収まらない所で切っている
                if (i < bands.lastIndex) {
                    val longer = band.indices.first..band.indices.last + 1
                    val grown = Band(longer, RouteSimpleLayout.bandAngle(vertices, longer))
                    assertFalse(RouteSimpleLayout.fits(bandBox(vertices, grown, c.marginMm, den), area), "$c band $i")
                }
            }
        }
    }

    @Test
    fun aLargerMarginNeverNeedsFewerBands() {
        for (c in cases.filter { it.marginMm == 0.0 }) {
            val vertices = route(c.kind, c.count, c.width)
            val den = RouteSimpleLayout.routeScale(vertices, area, conventions, 5.0)
            val tight = RouteSimpleLayout.routeCuts(vertices, den, area, 0.0)
            val loose = RouteSimpleLayout.routeCuts(vertices, den, area, 5.0)
            assertTrue(loose.size >= tight.size, "$c: ${tight.size} -> ${loose.size}")
        }
    }

    @Test
    fun splitHalvesABandAndEachHalfReadsForward() {
        val vertices = route(Kind.WINDING, 40, 1.0)
        val halves = RouteSimpleLayout.split(vertices, Band(4..13, 0.0))
        assertEquals(listOf(4..8, 9..13), halves.map { it.indices })
        halves.forEach { assertEquals(RouteSimpleLayout.bandAngle(vertices, it.indices), it.angle) }
        assertEquals(listOf(Band(7..7, 1.0)), RouteSimpleLayout.split(vertices, Band(7..7, 1.0)))
    }

    // ---- 段3 用紙 ----

    @Test
    fun routeSheetsAcceptsExactFitsAndPreservesOrder() {
        fun pages(height: Double) = RouteSimpleLayout.routeSheets(listOf(6, 3, 2), height, 1.0) { it.toDouble() }
        assertEquals(listOf(listOf(6, 3), listOf(2)), pages(10.0))
        assertEquals(listOf(listOf(6), listOf(3, 2)), pages(9.99))
        assertTrue(RouteSimpleLayout.routeSheets(emptyList<Double>(), 10.0, 1.0) { it }.isEmpty())
    }

    @Test
    fun theInkMarginIsTheDimensionTextTimesTheFactor() {
        val c = DrawingConventions(dimensionTextMm = 3.0f, routeInkMarginFactor = 2.0)
        assertEquals(6.0, c.routeInkMarginMm(3.0), eps)
        assertEquals(RoutePacking.SIMPLE, DrawingConventions.STANDARD.routePacking)
        assertTrue(abs(DrawingConventions.STANDARD.routeInkMarginFactor) > 0)
    }

    // ---- 段4 のあと: 測った帯を用紙に置く ----

    @Test
    fun routePlanCentersTheStackInTheUsableArea() {
        val den = 250.0
        val measured = listOf(
            RouteSimpleLayout.Measured(Band(0..3, 10.0), PaperBox(0.0, 40.0, 0.0, 5.0), PaperBox(-2.0, 42.0, -3.0, 6.0)),
            RouteSimpleLayout.Measured(Band(4..4, 20.0), PaperBox(10.0, 20.0, 1.0, 4.0), PaperBox(10.0, 20.0, 1.0, 4.0)),
        )
        val result = RouteSimpleLayout.routePlan(den, Paper.A3_LAND, area, conventions, measured)
        assertEquals(den, result.plan.scaleDen)
        assertEquals("Layout1", result.plan.sheets.single().layoutName)
        assertEquals(2, result.plan.sheets.single().bands.size)
        assertEquals(listOf(0..3, 4..4), result.placements.map { it.indices })
        assertEquals(listOf(10.0, 20.0), result.placements.map { it.angle })
        val (first, second) = result.plan.sheets.single().bands
        // 紙面の帯はインクの外形 + 余白、用紙の空きの上下中央
        assertEquals(44.0 * 4 + RouteLayoutPlanner.bandPaddingMm, first.paperWidth, eps)
        assertEquals(9.0 * 4 + RouteLayoutPlanner.bandPaddingMm, first.paperHeight, eps)
        assertEquals(conventions.bandGapMm, first.paperCenterY - first.paperHeight / 2 -
            second.paperCenterY - second.paperHeight / 2, eps)
        assertEquals(area.top - first.paperCenterY - first.paperHeight / 2,
            second.paperCenterY - second.paperHeight / 2 - area.bottom, eps)
        assertEquals(first.paperHeight * den, first.viewHeight, eps)
        // モデル空間で切り身を離して置く。2 本目は 1 本目の右
        val offsets = result.placements.map { it.offset }
        assertEquals(PointXY(2 * den / 1000 + 2.0, 3.0), offsets[0])
        assertTrue(offsets[1].x + 10.0 > offsets[0].x + 42.0)
        // 用紙からはみ出す帯でも落ちずに中央に置く
        val wide = RouteSimpleLayout.Measured(Band(0..0, 0.0), PaperBox(0.0, 500.0, 0.0, 1.0), PaperBox(0.0, 500.0, 0.0, 1.0))
        val over = RouteSimpleLayout.routePlan(den, Paper.A3_LAND, area, conventions, listOf(wide))
        assertEquals(Paper.A3_LAND.width / 2.0, over.plan.sheets.single().bands.single().paperCenterX, eps)
    }

    @Test
    fun fitBandsToSheetsShrinksSpilledFragmentToStayOnSameSheet() {
        val baseDen = 150.0
        val availH = area.top - area.bottom
        val pad = RouteLayoutPlanner.bandPaddingMm
        // 1 本目は 1/150 で用紙高さの約 70% を占有、2 本目は 1/150 だと溢れるが 1/250 なら同じ用紙に入る
        val h1Model = (availH * 0.70 - pad) * baseDen / 1000.0
        val h2Model = (availH * 0.35 - pad) * baseDen / 1000.0
        val measured = listOf(
            RouteSimpleLayout.Measured(Band(0..4, 0.0), PaperBox(0.0, 20.0, 0.0, h1Model), PaperBox(0.0, 20.0, 0.0, h1Model)),
            RouteSimpleLayout.Measured(Band(5..7, 0.0), PaperBox(0.0, 10.0, 0.0, h2Model), PaperBox(0.0, 10.0, 0.0, h2Model)),
        )
        val scales = RouteSimpleLayout.packingScales(conventions.routeScaleLimit, baseDen, conventions)
        val fitted = RouteSimpleLayout.fitBandsToSheets(measured, baseDen, area, conventions, scales)
        assertEquals(baseDen, fitted[0].scaleDen)
        assertTrue((fitted[1].scaleDen ?: 0.0) > baseDen, "spilled fragment should use coarser scale: ${fitted[1].scaleDen}")
        assertTrue((fitted[1].scaleDen ?: 0.0) <= conventions.routeScaleLimit)

        val result = RouteSimpleLayout.routePlan(baseDen, Paper.A3_LAND, area, conventions, fitted)
        assertEquals(1, result.plan.sheets.size)
        val (b1, b2) = result.plan.sheets.single().bands
        assertEquals(b1.paperHeight * baseDen, b1.viewHeight, eps)
        assertEquals(b2.paperHeight * fitted[1].scaleDen!!, b2.viewHeight, eps)
    }

    @Test
    fun denseRouteKeepsScaleWhenLastBandCouldBeShrunk() {
        val vertices = List(8) { i ->
            val x = i * 10.0
            listOf(PointXY(x, 0.0), PointXY(x + 10.0, 0.0), PointXY(x, 0.5))
        }
        val den = RouteSimpleLayout.routeScale(vertices, area, conventions, 0.0)
        assertEquals(150.0, den)
        val measured = listOf(0.70, 0.35).mapIndexed { i, fraction ->
            val h = ((area.top - area.bottom) * fraction - RouteLayoutPlanner.bandPaddingMm) * den / 1000
            val box = PaperBox(0.0, 20.0, 0.0, h)
            RouteSimpleLayout.Measured(Band(i * 4 until i * 4 + 4, 0.0), box, box)
        }
        val scales = RouteSimpleLayout.packingScales(conventions.effectiveRouteScaleLimit(vertices), den, conventions)
        assertTrue(scales.isEmpty())
        val fitted = RouteSimpleLayout.fitBandsToSheets(measured, den, area, conventions, scales)
        assertEquals(listOf(den, den), fitted.map { it.scaleDen })
        assertEquals(2, RouteSimpleLayout.routePlan(den, Paper.A3_LAND, area, conventions, fitted).plan.sheets.size)
    }

    @Test
    fun fitBandsToSheetsRespectsRouteScaleLimitWhenStillOverflowing() {
        val baseDen = 150.0
        val availH = area.top - area.bottom
        val pad = RouteLayoutPlanner.bandPaddingMm
        // 1 本目がほぼ満杯で、2 本目は上限 1/250 でも前ページに入らない
        val h1Model = (availH * 0.90 - pad) * baseDen / 1000.0
        val h2Model = (availH * 0.50 - pad) * baseDen / 1000.0
        val measured = listOf(
            RouteSimpleLayout.Measured(Band(0..4, 0.0), PaperBox(0.0, 20.0, 0.0, h1Model), PaperBox(0.0, 20.0, 0.0, h1Model)),
            RouteSimpleLayout.Measured(Band(5..7, 0.0), PaperBox(0.0, 10.0, 0.0, h2Model), PaperBox(0.0, 10.0, 0.0, h2Model)),
        )
        val scales = RouteSimpleLayout.packingScales(conventions.routeScaleLimit, baseDen, conventions)
        val fitted = RouteSimpleLayout.fitBandsToSheets(measured, baseDen, area, conventions, scales)
        assertEquals(listOf(baseDen, baseDen), fitted.map { it.scaleDen })
        val result = RouteSimpleLayout.routePlan(baseDen, Paper.A3_LAND, area, conventions, fitted)
        assertEquals(2, result.plan.sheets.size)
    }
    @Test
    fun classifyBeforeCuttingAndKeepOneShortEdgeLocal() {
        fun triangle(w: Double) = listOf(PointXY(0.0, 0.0), PointXY(10.0, 0.0), PointXY(0.0, w))
        val policy = conventions.copy(routeScaleLimit = 300.0)
        val widths = listOf(1.0, 1.001, 1.5, 1.501, 2.0, 2.001)
        assertEquals(listOf(150.0, 200.0, 200.0, 250.0, 250.0, 300.0),
            policy.routeScaleLimits(widths.map(::triangle)))
        val flat = listOf(PointXY(0.0, 0.0), PointXY(10.0, 0.0), PointXY(5.0, 0.26))
        assertEquals(100.0, policy.effectiveRouteScaleLimit(listOf(flat)))
        val vertices = route(Kind.STRAIGHT, 80, 3.0, 5.0).toMutableList()
        vertices[0] = triangle(1.0)
        val limits = conventions.routeScaleLimits(vertices)
        assertEquals(150.0, limits.min())
        val groups = RouteSimpleLayout.groupedCuts(vertices, limits, area, 0.0, conventions)
        assertEquals(vertices.indices.toList(), groups.flatMap { it.first.indices.toList() })
        assertTrue(groups.first().first.indices.count() > 1)
        assertTrue(groups.first().second <= 150.0)
        assertTrue(groups.drop(1).any { it.second == 250.0 })
    }

    @Test
    fun alternatingScaleLimitsDoNotForceBreaksAndLastTriangleGetsANeighbour() {
        val vertices = route(Kind.STRAIGHT, 11, 3.0, 10.0)
        val limits = List(vertices.size) { if (it % 2 == 0) 150.0 else 250.0 }
        val groups = RouteSimpleLayout.groupedCuts(vertices, limits, area, 0.0, conventions)
        assertEquals(vertices.indices.toList(), groups.flatMap { it.first.indices.toList() })
        assertEquals(2, groups.size)
        assertTrue(groups.all { (band, den) -> band.indices.count() >= 2 && den <= 150.0 })
    }

    /** 二帯の候補は、入らない切れ目を先に除いても、全部の切れ目を試した時と同じになる。 */
    @Test
    fun twoBandCandidates_matchTryingEveryCut() {
        val area = PaperLayoutPlanner.PaperRect(0.0, 390.0, 0.0, 250.0)
        val scales = listOf(100.0, 150.0)
        var found = 0
        for (count in listOf(2, 7, 20, 40, 60, 90, 130)) for (bend in listOf(0.0, 6.0, 15.0)) {
            fun center(i: Int) = PointXY(i * 1.0, bend * kotlin.math.sin(i / 12.0))
            val vertices = (0 until count).map { i ->
                val side = if (i % 2 == 0) 1.5 else -1.5
                listOf(center(i), center(i + 2), PointXY(center(i + 1).x, center(i + 1).y + side))
            }
            val expected = scales.flatMap { upper ->
                scales.mapNotNull { lower ->
                    (1 until count).mapNotNull { split ->
                        val entries = listOf((0 until split) to upper, (split until count) to lower).map { (range, den) ->
                            val band = RouteSimpleLayout.Band(range, RouteSimpleLayout.bandAngle(vertices, range))
                            Triple(band, den, RouteSimpleLayout.bandPaperSize(
                                RouteSimpleLayout.rotateBounds(range.flatMap { vertices[it] }, band.angle), den))
                        }
                        if (entries.any { it.third.first > 390.0 } || entries.sumOf { it.third.second } + 4.0 > 250.0) null
                        else kotlin.math.abs(entries[0].third.first - entries[1].third.first) to entries.map { it.first to it.second }
                    }.minByOrNull { it.first }?.second
                }
            }
            assertEquals(expected, RouteSimpleLayout.twoBandCandidates(vertices, area, 4.0, scales), "$count 個 曲がり $bend")
            found += expected.size
        }
        assertTrue(found > 10, "候補のある路線が少なすぎる: $found")
    }
}
