package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaperLayoutPlannerTest {

    @Test
    fun compactDrawingProducesSingleSheetSingleBandNoTwist() {
        // 15m × 12m のコンパクトな図形 (mm)
        val pts = listOf(
            PointXY(0.0, 0.0),
            PointXY(15000.0, 0.0),
            PointXY(15000.0, 12000.0),
            PointXY(0.0, 12000.0),
        )
        val plan = PaperLayoutPlanner.plan(pts, Paper.A3_LAND)
        assertEquals(1, plan.sheets.size)
        assertEquals(1, plan.sheets[0].bands.size)
        assertEquals("Layout1", plan.sheets[0].layoutName)
        assertEquals(0.0, plan.sheets[0].bands[0].twistAngleDeg, 1e-6)
        assertTrue(plan.scaleDen in 50.0..100.0, "expected compact scale 50..100, got ${plan.scaleDen}")
    }

    @Test
    fun elongatedTiltedRouteSplitsIntoTwoBandsWithTwist() {
        // 140m × 4m の 15° 傾いた細長路線 (mm)
        val rad = 15.0 * kotlin.math.PI / 180.0
        val ca = cos(rad)
        val sa = sin(rad)
        val pts = mutableListOf<PointXY>()
        for (i in 0..14) {
            val u = i * 10000.0
            for (v in listOf(-2000.0, 2000.0)) {
                pts.add(PointXY(u * ca - v * sa, u * sa + v * ca))
            }
        }
        val plan = PaperLayoutPlanner.plan(pts, Paper.A3_LAND)
        assertEquals(1, plan.sheets.size, "140m route should fit on 1 sheet with 2 bands")
        assertEquals(2, plan.sheets[0].bands.size, "expected 2 bands on Layout1")
        assertTrue(plan.scaleDen in 200.0..300.0, "expected readable scale 200..300, got ${plan.scaleDen}")
        val twist = plan.sheets[0].bands[0].twistAngleDeg
        assertTrue(abs(twist - (-15.0)) < 1.0, "expected twist near -15 deg, got $twist")
        // 上段の paperCenterY > 下段の paperCenterY
        assertTrue(plan.sheets[0].bands[0].paperCenterY > plan.sheets[0].bands[1].paperCenterY)
        // どちらの帯も表題欄 (x=[315..405], y=[15..75]) に侵入しないこと
        for (band in plan.sheets[0].bands) {
            val right = band.paperCenterX + band.paperWidth / 2.0
            val bottom = band.paperCenterY - band.paperHeight / 2.0
            assertTrue(
                bottom >= 75.0 - 1e-6 || right <= 315.0 + 1e-6,
                "帯が表題欄に被っている: right=$right bottom=$bottom"
            )
        }
    }

    @Test
    fun veryLongRouteSplitsAcrossMultipleLayouts() {
        // 320m × 4m の長大路線 → 1/250 指定で複数シート (Layout1, Layout2, ...)
        val pts = (0..32).flatMap { i ->
            listOf(PointXY(i * 10000.0, 0.0), PointXY(i * 10000.0, 4000.0))
        }
        val plan = PaperLayoutPlanner.plan(pts, Paper.A3_LAND, requestedScaleDen = 250.0)
        assertTrue(plan.sheets.size >= 2, "320m @ 1/250 should produce >=2 sheets, got ${plan.sheets.size}")
        assertEquals("Layout1", plan.sheets[0].layoutName)
        assertEquals("Layout2", plan.sheets[1].layoutName)
        assertEquals(plan.sheets.size, plan.sheets[0].totalSheets)
    }
    @Test
    fun corridorScaleIsCappedEvenWhenExplicitlyRequested() {
        val points = listOf(PointXY(0.0, 0.0), PointXY(900000.0, 0.0), PointXY(900000.0, 4000.0))
        assertEquals(250.0, PaperLayoutPlanner.plan(points, Paper.A3_LAND, 500.0).scaleDen)
    }

    @Test
    fun longCorridorUsesMoreThanTwentySheetsOrReportsSafetyLimit() {
        fun corridor(length: Double) = listOf(
            PointXY(0.0, 0.0), PointXY(length, 0.0), PointXY(length, 4000.0), PointXY(0.0, 4000.0),
        )
        assertTrue(PaperLayoutPlanner.plan(corridor(5000000.0), Paper.A3_LAND).sheets.size > 20)
        kotlin.test.assertFailsWith<IllegalStateException> {
            PaperLayoutPlanner.plan(corridor(50000000.0), Paper.A3_LAND)
        }
    }

    @Test
    fun nearbyStationSetsBandEndWithoutChangingVertexScale() {
        val points = (0..30).flatMap { i ->
            listOf(PointXY(i * 10000.0, 0.0), PointXY(i * 10000.0, 4000.0))
        }
        val baseline = PaperLayoutPlanner.plan(points, Paper.A3_LAND)
        val first = baseline.sheets.first().bands.first()
        val end = first.viewCenterX + first.paperWidth * baseline.scaleDen / 2
        val station = PointXY(end - 1000.0, 2000.0)
        val withStation = PaperLayoutPlanner.plan(points, Paper.A3_LAND) {
            PaperLayoutPlanner.Content(stationsMm = listOf(station))
        }
        val snapped = withStation.sheets.first().bands.first()
        assertEquals(baseline.scaleDen, withStation.scaleDen)
        assertEquals(station.x, snapped.viewCenterX + snapped.paperWidth * withStation.scaleDen / 2, 1e-6)
    }
}
