package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.ConnParam
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DxfPaperSpaceAutoLayoutTest {
    @Test
    fun shortLowerBandStartsOnTheNextSheetWithTheRestOfItsRoute() {
        val vertices = (0..5).map { index ->
            val x = index * 30.0
            listOf(PointXY(x, 0.0), PointXY(x + 29, 0.0), PointXY(x, 2.0))
        }
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 10.0, 270.0, 250.0,
            prepare = {},
            outline = { indices, _ ->
                val height = when {
                    indices.first == 0 -> 40.0
                    indices.count() > 1 -> 10.0
                    else -> 2.0
                }
                listOf(PointXY(0.0, 0.0), PointXY(indices.count() * 30.0, height))
            },
        )
        assertEquals(listOf(0..2, 3..5), result.placements.map { it.indices })
        assertEquals(listOf(1, 1), result.plan.sheets.map { it.bands.size })
    }

    @Test
    fun shortTailUsesThePreviousBandAngle() {
        val origin = PointXY(0.0, 0.0)
        val vertices = (0..2).map { index ->
            val x = index * 30.0
            listOf(PointXY(x, 0.0), PointXY(x + 29, 0.0), PointXY(x, 2.0))
        } + listOf(listOf(PointXY(180.0, 0.0), PointXY(180.0, 8.0), PointXY(181.0, 4.0)))
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 10.0, 270.0, 250.0,
            prepare = {},
            outline = { indices, angle ->
                indices.flatMap { vertices[it] }.map { it.rotate(origin, angle) }
            },
        )
        assertEquals(listOf(0..2, 3..3), result.placements.map { it.indices })
        assertEquals(result.placements.first().angle, result.placements.last().angle, 1e-6)
    }

    @Test
    fun singletonTailBorrowsFromThePreviousBandWhenBothPartsFit() {
        val vertices = (0..6).map { index ->
            val x = index * 30.0
            listOf(PointXY(x, 0.0), PointXY(x + 29, 0.0), PointXY(x, 2.0))
        }
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 10.0, 270.0, 250.0,
            prepare = {},
            outline = { indices, _ ->
                listOf(PointXY(0.0, 0.0), PointXY(indices.count() * 30.0, 40.0))
            },
        )
        assertEquals(listOf(2, 2, 3), result.placements.map { it.indices.count() }.sorted())
    }

    @Test
    fun seamOutlinesShareTheGapBetweenTwoBands() {
        val vertices = (0..5).map { index ->
            val x = index * 30.0
            listOf(PointXY(x, 0.0), PointXY(x + 29, 0.0), PointXY(x, 2.0))
        }
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 10.0, 270.0, 250.0,
            prepare = {},
            seamOutline = { indices, _ ->
                if (indices.first == 0) listOf(PointXY(91.0, -0.5))
                else listOf(PointXY(91.0, 23.125))
            },
            outline = { indices, _ -> listOf(PointXY(0.0, 0.0), PointXY(indices.count() * 30.0, 22.75)) },
        )
        assertEquals(listOf(0..2, 3..5), result.placements.map { it.indices })
        assertEquals(1, result.plan.sheets.size, result.plan.toString())
        val (upper, lower) = result.plan.sheets.single().bands
        assertTrue(upper.paperCenterY - upper.paperHeight / 2 >= lower.paperCenterY + lower.paperHeight / 2)
    }

    @Test
    fun minimumBandCountIsSharedEvenlyAcrossTheRoute() {
        val vertices = (0..13).map { index ->
            val x = index * 14.0
            listOf(PointXY(x, 0.0), PointXY(x + 14, 0.0), PointXY(x, 2.0))
        }
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 10.0, 270.0, 250.0,
            prepare = {},
            outline = { indices, _ ->
                listOf(PointXY(0.0, 0.0), PointXY(indices.count() * 14.0, 10.0))
            },
        )
        val widths = result.plan.sheets.flatMap { sheet -> sheet.bands.map { it.paperWidth } }
        assertEquals(3, widths.size)
        assertEquals(2, result.plan.sheets.size)
        val ratio = widths.max() / widths.min()
        assertTrue(ratio <= 1.3, "maximum/minimum band width was $ratio with widths $widths")
    }

    @Test
    fun drawingConventionsChangeDimensionHeightAndContinuationText() {
        val output = StringBuilder()
        val dxf = DxfFileWriter(
            trilist_ = buildRouteList(segmentCount = 64),
            conventions = DrawingConventions.STANDARD.copy(
                dimensionTextMm = 3f,
                nextRowText = "次の段へ",
                nextSheetText = "次の用紙 {page}/{total}",
            ),
        ).apply { writer = output }
        dxf.save()
        assertEquals(0.75, dxf.textscale_.toDouble(), 0.0001)
        assertTrue(Regex("""40\n *750\.0+\n1\n\d+\.\d+\n""").containsMatchIn(output))
        assertTrue("次の段へ" in output || "次の用紙 " in output)
    }

    @Test
    fun diagonalRouteDefaultsToClippedTwistedViewports() {
        val route = buildRouteList(segmentCount = 64)
        route.rotate(PointXY(0f, 0f), 35f, 1)
        val output = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = route).apply { writer = output }
        dxf.save()
        assertTrue(dxf.lastLayoutPlan!!.sheets.flatMap { it.bands }.any { it.twistAngleDeg != 0.0 })
        assertTrue(output.toString().contains("LWPOLYLINE"))
        assertTrue(output.toString().contains("65536"))
    }


    @Test
    fun oversizedTriangleUsesTheFirstFittingStandardScaleAndKeepsPaperTextHeight() {
        val route = buildRouteList(segmentCount = 1, segLen = 170f)
        val dxf = DxfFileWriter(trilist_ = route).apply { writer = StringBuilder() }
        dxf.save()
        assertEquals(500.0, dxf.lastLayoutPlan!!.scaleDen)
        assertEquals(1.25, dxf.textscale_.toDouble(), 0.0001)
    }

    @Test
    fun bandStackIsCenteredVerticallyInTheFreeArea() {
        val origin = PointXY(0.0, 0.0)
        val vertices = listOf(0.0, 10.0, 20.0).map { x ->
            listOf(PointXY(x, 0.0), PointXY(x + 10, 0.0), PointXY(x, 2.0))
        }
        val margin = 10.0
        val upperTitleBottom = 270.0
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, margin, upperTitleBottom, 250.0,
            prepare = {},
            outline = { indices, angle -> indices.flatMap { vertices[it] }.map { it.rotate(origin, angle) } },
        )
        val band = result.plan.sheets.single().bands.single()
        val top = minOf(Paper.A3_LAND.height - margin - 5, upperTitleBottom)
        val bottom = margin + 65
        assertEquals((top + bottom) / 2, band.paperCenterY, 1e-6)
    }

    @Test
    fun routeBandPointsFromFirstTriangleToLast() {
        val origin = PointXY(0.0, 0.0)
        val vertices = listOf(40.0, 20.0, 0.0).map { x ->
            listOf(PointXY(x, 0.0), PointXY(x + 10, 0.0), PointXY(x, 2.0))
        }
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 10.0, 270.0, 250.0,
            prepare = {},
            outline = { indices, angle -> indices.flatMap { vertices[it] }.map { it.rotate(origin, angle) } },
        )
        val band = result.placements.single()
        val first = vertices.first().first().rotate(origin, band.angle)
        val last = vertices.last().first().rotate(origin, band.angle)
        assertTrue(first.x < last.x)
    }

    @Test
    fun diagonalRouteUsesDisjointModelSpaceBandsWithNoViewportTwist() {
        val route = buildRouteList(segmentCount = 64)
        route.rotate(com.example.trilib.PointXY(0f, 0f), 35f, 1)
        val output = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = route).apply {
            writer = output
            routeLayoutMode = RouteLayoutMode.FILLET
        }
        dxf.save()
        val plan = dxf.lastLayoutPlan!!
        val bands = plan.sheets.flatMap { it.bands }
        assertTrue(bands.size > 1)
        assertTrue(bands.all { it.twistAngleDeg == 0.0 })
        for ((previous, next) in bands.zipWithNext()) {
            val previousRight = previous.viewCenterX + previous.paperWidth * plan.scaleDen / 2
            val nextLeft = next.viewCenterX - next.paperWidth * plan.scaleDen / 2
            assertTrue(previousRight < nextLeft)
        }
    }

    private fun buildRouteList(segmentCount: Int, segLen: Float = 10f, width: Float = 4f): TriangleList {
        val list = TriangleList()
        val diag = kotlin.math.hypot(segLen.toDouble(), width.toDouble()).toFloat()
        list.add(Triangle(width, segLen, diag, com.example.trilib.PointXY(0f, 0f), 180f), true)
        for (i in 1 until segmentCount) {
            val prev = list.getBy(list.size())
            if (i % 2 == 1) {
                list.add(Triangle(prev, ConnParam(2, 0, 2, diag), width, segLen), true)
            } else {
                list.add(Triangle(prev, ConnParam(1, 0, 2, width), segLen, diag), true)
            }
        }
        return list
    }

    @Test
    fun compactDrawingEmitsPaperSpaceMaskedTitleBlockAndSingleViewport() {
        val list = buildRouteList(segmentCount = 2, segLen = 8f, width = 6f)
        val sb = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = list).apply {
            writer = sb
            paper = Paper.A3_LAND
        }
        dxf.save()
        val out = sb.toString()

        assertEquals(1, dxf.lastLayoutPlan?.sheets?.size)
        assertEquals(1, dxf.lastLayoutPlan?.sheets?.first()?.bands?.size)
        assertTrue(out.contains("C-TTL-OUTR"), "missing C-TTL-OUTR layer")
        assertTrue(out.contains("C-TTL-MASK"), "missing C-TTL-MASK layer")
        assertTrue(out.contains("C-TTL-FRAM"), "missing C-TTL-FRAM layer")
        assertTrue(out.contains("TITLE_BLOCK_Layout1"), "missing ACAD_GROUP TITLE_BLOCK_Layout1")
        assertTrue(out.contains("SORTENTSTABLE"), "missing SORTENTSTABLE draw order")
        assertTrue(out.contains("VIEWPORTS"), "missing VIEWPORTS")
    }

    @Test
    fun longRouteAutoSplitsIntoMultiplePaperLayouts() {
        // 320m 路線 @ 1/250 → Layout1 + Layout2 以上
        val list = buildRouteList(segmentCount = 64, segLen = 10f, width = 4f)
        val sb = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = list).apply {
            writer = sb
            paper = Paper.A3_LAND
            customPrintScale = PrintScale(1f, 250f)
        }
        dxf.save()
        val out = sb.toString()

        val plan = dxf.lastLayoutPlan!!
        assertTrue(plan.sheets.size >= 2, "expected >=2 sheets, got ${plan.sheets.size}")
        assertTrue(out.contains("*Paper_Space0"), "missing *Paper_Space0 block for Layout2")
        assertTrue(out.contains("Layout2"), "missing Layout2 in ACAD_LAYOUT")
        assertTrue(out.contains("TITLE_BLOCK_Layout2"), "missing TITLE_BLOCK_Layout2 group")
        assertTrue(out.contains("1/${plan.sheets.size}"), "missing sheet 1/N label")
        assertTrue(out.contains("2/${plan.sheets.size}"), "missing sheet 2/N label")
    }
}
