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
        val longRoute = route(Kind.STRAIGHT, 400, 1.0)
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
    fun routeSheetsPutsOneBandOnEachSheetInOrder() {
        val bands = listOf(Band(0..3, 0.0), Band(4..9, 10.0), Band(10..10, 20.0))
        assertEquals(bands.map { listOf(it) }, RouteSimpleLayout.routeSheets(bands))
        assertEquals(emptyList(), RouteSimpleLayout.routeSheets(emptyList()))
    }

    @Test
    fun theInkMarginIsTheDimensionTextTimesTheFactor() {
        val c = DrawingConventions(dimensionTextMm = 3.0f, routeInkMarginFactor = 2.0)
        assertEquals(6.0, c.routeInkMarginMm(3.0), eps)
        assertEquals(RoutePacking.SIMPLE, DrawingConventions.STANDARD.routePacking)
        assertTrue(abs(DrawingConventions.STANDARD.routeInkMarginFactor) > 0)
    }
}
