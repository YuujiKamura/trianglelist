package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.ConnParam
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DxfPaperSpaceAutoLayoutTest {
    @Test
    fun shortFirstEdgeSharesItsBandWithNeighbours() {
        val route = buildLeaningRouteList(16, 180f, firstWidth = 1f)
        val dxf = DxfFileWriter(trilist_ = route).apply {
            writer = StringBuilder()
            areaTablePages = false // 図の割り付けだけを見る
            routeLayoutMode = RouteLayoutMode.FILLET
        }
        dxf.save()
        val bands = dxf.lastLayoutPlan!!.sheets.single().bands
        assertEquals(2, bands.size)
        assertEquals((0..15).toList(), dxf.lastRoutePlacements.flatMap { it.toList() })
        assertTrue(dxf.lastRoutePlacements.all { it.count() >= 2 })
        assertTrue(bands.first().viewHeight / bands.first().paperHeight <= 150.0 + 1e-6)
    }

    @Test
    fun oneShortEdgeOnlyRestrictsItsOwnExportedBand() {
        val route = buildLeaningRouteList(40, 180f, firstWidth = 1f)
        val dxf = DxfFileWriter(trilist_ = route).apply { writer = StringBuilder() }
        dxf.save()
        val bands = dxf.lastLayoutPlan!!.sheets.flatMap { it.bands }
        val limits = DrawingConventions.STANDARD.routeScaleLimits(dxf.lastRouteVertices)
        assertEquals(1, limits.count { it <= 150.0 })
        assertEquals(limits.indices.toList(), dxf.lastRoutePlacements.flatMap { it.toList() })
        assertEquals(dxf.lastRoutePlacements.size, bands.size)
        for ((range, band) in dxf.lastRoutePlacements.zip(bands)) {
            val den = band.viewHeight / band.paperHeight
            assertTrue(den >= 50.0 - 1e-6 && den <= range.minOf { limits[it] } + 1e-6, "$range 1/$den")
        }
        assertTrue(bands.any { it.viewHeight / it.paperHeight > 200.0 + 1e-6 })
    }

    @Test
    fun denseRouteKeepsReadableScaleOnEveryExportedBand() {
        // 通常上限に戻すと、20mmでは末尾統合で1/250、70mmでは帯詰めで1/200になる。
        for (gap in listOf(20.0, 70.0)) {
            val dxf = DxfFileWriter(
                trilist_ = buildRouteList(44, width = 0.7f),
                conventions = DrawingConventions(bandGapMm = gap),
            ).apply { writer = StringBuilder() }
            dxf.save()
            val plan = dxf.lastLayoutPlan!!
            assertEquals(150.0, plan.scaleDen)
            val bands = plan.sheets.flatMap { it.bands }
            assertTrue(bands.size > 1)
            for (band in bands) assertEquals(150.0, band.viewHeight / band.paperHeight, 1e-6, "gap=$gap")
        }
    }

    @Test
    fun shortRouteFitsAtOneToFiftyWithMeasuredAnnotations() {
        for (angle in listOf(0f, 35f)) {
            val route = buildRouteList(4, segLen = 8.6f)
            route.rotate(PointXY(0f, 0f), angle, 1)
            val dxf = DxfFileWriter(trilist_ = route).apply { writer = StringBuilder(); areaTablePages = false }
            dxf.save()
            val plan = dxf.lastLayoutPlan!!
            assertEquals(50.0, plan.scaleDen)
            val band = plan.sheets.single().bands.single()
            assertEquals(50.0, band.viewHeight / band.paperHeight, 1e-6)
            assertEquals(0.125, dxf.textscale_.toDouble(), 1e-6)
        }
    }

    @Test
    fun aSingleBandIncludesTheFramedStartAndEndSignsInItsViewport() {
        val output = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = buildRouteList(segmentCount = 8)).apply {
            writer = output
            areaTablePages = false
            customPrintScale = PrintScale(1f, 250f)
            routeLayoutMode = RouteLayoutMode.FILLET
        }
        dxf.save()
        val plan = dxf.lastLayoutPlan!!
        val band = plan.sheets.single().bands.single()
        val entities = records(output).map { it.toMap() }
        val signs = entities.filter { it[0] == "TEXT" && it[1] in setOf("始点", "終点") }
        assertEquals(listOf("始点", "終点"), signs.map { it[1] })
        val lines = entities.filter { it[0] == "LINE" && it[67] == "1" }
        for (sign in signs) {
            assertEquals("1", sign[67])
            val x = sign.getValue(11).toDouble()
            val y = sign.getValue(21).toDouble()
            assertEquals(3.5, sign.getValue(40).toDouble(), 0.0001)
            val halfHeight = (3.5 / 2 + 1.5)
            val frameEdges = lines.filter { line ->
                val x1 = line.getValue(10).toDouble()
                val x2 = line.getValue(11).toDouble()
                val y1 = line.getValue(20).toDouble()
                val y2 = line.getValue(21).toDouble()
                abs(y1 - y2) < 1e-6 && abs(abs(y1 - y) - halfHeight) < 1e-4 &&
                    abs((x1 + x2) / 2 - x) < 1e-4 && abs(x1 - x2) > 0
            }
            assertEquals(2, frameEdges.size, sign[1])
            for (edge in frameEdges) {
                assertTrue(abs(edge.getValue(10).toDouble() - band.paperCenterX) <= band.paperWidth / 2)
                assertTrue(abs(edge.getValue(11).toDouble() - band.paperCenterX) <= band.paperWidth / 2)
                assertTrue(abs(edge.getValue(20).toDouble() - band.paperCenterY) <= band.paperHeight / 2)
            }
        }
    }

    @Test
    fun aSplitRouteSignsOnlyTheFirstAndLastBandsAsRouteEndpoints() {
        val output = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = buildRouteList(segmentCount = 96)).apply { writer = output; areaTablePages = false }
        dxf.save()
        val bands = dxf.lastLayoutPlan!!.sheets.sumOf { it.bands.size }
        assertTrue(bands > 1)
        val entities = records(output).map { it.toMap() }
        val signs = entities.filter { it[0] == "TEXT" && it[1] in setOf("始点", "終点") }
        assertEquals(listOf("始点", "終点"), signs.map { it.getValue(1) }.sorted())
        assertTrue(signs.all { it[67] == "1" })
        val blocks = entities.filter { it[0] == "BLOCK_RECORD" }.associate { it.getValue(2) to it.getValue(5) }
        val pages = dxf.lastLayoutPlan!!.sheets.size
        assertTrue(pages >= 3)
        assertTrue(dxf.lastLayoutPlan!!.sheets.first().bands.isEmpty())
        val index = entities.filter { it[0] == "TEXT" && it[330] == blocks["*Paper_Space"] }
        assertTrue(index.any { it[1] == "割付図" })
        var nextBand = 0
        for (page in 2..pages) {
            val rows = dxf.lastLayoutPlan!!.sheets[page - 1].bands.size
            val start = dxf.lastRoutePlacements[nextBand].first + 1
            nextBand += rows
            val end = dxf.lastRoutePlacements[nextBand - 1].last + 1
            assertTrue(index.any { it[1] == "三角形 $start～$end" })
            assertTrue(index.any { it[1] == "Page $page" })
            val owner = blocks.getValue("*Paper_Space${page - 2}")
            val expected = listOf(
                if (page == 2) "始点" else "${page - 1}/${pages}からの続き",
                if (page == pages) "終点" else "${page + 1}/${pages}へ続く",
            )
            for (label in listOf("上段からの続き", "下段へ続く")) {
                assertEquals(rows - 1, entities.count { it[0] == "TEXT" && it[1] == label && it[330] == owner })
            }
            for (label in expected) {
                val mark = entities.single { it[0] == "TEXT" && it[1] == label }
                assertEquals("1", mark[67], label)
                assertEquals(owner, mark[330], label)
            }
        }
    }

    @Test
    fun marksThatWouldUseTheDrawingFrameClearanceRequireAnotherBand() {
        val vertices = List(4) { index ->
            val x = index * 23.0
            listOf(PointXY(x, 0.0), PointXY(x + 21, 0.0), PointXY(x, 2.0))
        }
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 15.0, 270.0, 250.0,
            prepare = {},
            seamOutline = { _, _ -> listOf(PointXY(-6.0, 0.0)) },
            outline = { indices, _ -> listOf(PointXY(0.0, 0.0), PointXY(indices.count() * 22.5, 8.0)) },
        )
        val bands = result.plan.sheets.flatMap { it.bands }
        assertEquals(2, bands.size)
        assertTrue(bands.all { it.paperCenterX - it.paperWidth / 2 >= 20.0 })
        assertTrue(bands.all { it.paperCenterX + it.paperWidth / 2 <= 400.0 })
    }

    @Test
    fun nearbyDeductionFlagsHaveSeparateLabelsInTheSameBand() {
        val route = buildRouteList(segmentCount = 64)
        val point = route.getBy(10).pointcenter
        val deductions = DeductionList().apply {
            for ((index, name) in listOf("Valve", "Hydrant").withIndex()) {
                val offset = index * 0.05
                add(Deduction(index + 1, name, 0.7f, type = "Circle",
                    point = PointXY(point.x + offset, -point.y),
                    pointFlag = PointXY(point.x + 2 + offset, -point.y - 3)))
            }
        }
        val output = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = route, dedlist_ = deductions).apply {
            writer = output
            routeLayoutMode = RouteLayoutMode.FILLET
            viewscale_ = 1f
        }
        dxf.save()
        val labels = records(output).map { it.toMap() }.filter {
            it[0] == "TEXT" && it[62] == "1" && it[72] == "0" &&
                listOf("Valve", "Hydrant").any { name -> name in it[1].orEmpty() }
        }
        assertEquals(2, labels.size)
        val (a, b) = labels
        fun left(record: Map<Int, String>) = record.getValue(11).toDouble()
        fun low(record: Map<Int, String>) = record.getValue(21).toDouble()
        fun height(record: Map<Int, String>) = record.getValue(40).toDouble()
        fun right(record: Map<Int, String>) = left(record) +
            TextFit.estimateWidth(record.getValue(1), CapHeight(height(record).toFloat()))
        assertTrue(right(a) <= left(b) || right(b) <= left(a) ||
            low(a) + height(a) <= low(b) || low(b) + height(b) <= low(a))
    }

    @Test
    fun theLastTriangleNumberIsInItsViewportAndTheQuantityRowIsOnTheTablePage() {
        val output = StringBuilder()
        DxfFileWriter(trilist_ = buildRouteList(segmentCount = 64)).apply { writer = output }.save()
        val records = records(output)
        val entities = records.map { it.toMap() }
        val label = entities.single { it[0] == "TEXT" && it[1] == "64" && it[62] == "5" }
        val row = entities.single { it[0] == "TEXT" && it[1] == "64" && it[62] != "5" }
        val circle = entities.single {
            it[0] == "CIRCLE" && it[62] == "5" && it[10] == label[11] && it[20] == label[21]
        }
        assertEquals(label[8], circle[8])
        assertTrue(label.getValue(8).startsWith("C-ROUTE-ANNOT-"))
        val handles = entities.filter { it[0] == "LAYER" }.associate { it[2] to it[5] }
        assertEquals("1", row[67])
        val labelHandle = handles[label[8]]
        val viewports = records.filter { vp ->
            val paperH = vp.firstOrNull { it.first == 41 }?.second?.toDoubleOrNull() ?: 0.0
            val viewH = vp.firstOrNull { it.first == 45 }?.second?.toDoubleOrNull() ?: 0.0
            vp.first() == (0 to "VIEWPORT") &&
                vp.any { it.first == 69 && it.second.toInt() >= 2 } &&
                paperH > 0.0 && (viewH / paperH) > 1.5
        }
        assertTrue(viewports.size > 1)
        assertEquals(1, viewports.count { !it.contains(331 to labelHandle) })
    }

    @Test
    fun anUnevenBendIsSplitIntoTwoStraightBands() {
        val centers = (0..3).map { PointXY(it * 15.0, 0.0) } +
            (0..5).map { PointXY(53.0 + (it + 0.5) * 9, (it + 0.5) * 12) }
        val vertices = centers.map { center ->
            listOf(center.plus(-4.0, -2.0), center.plus(4.0, -2.0), center.plus(0.0, 4.0))
        }
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 10.0, 270.0, 250.0,
            prepare = {},
            outline = { indices, angle ->
                indices.flatMap { vertices[it] }.map { it.rotate(PointXY(0.0, 0.0), angle) }
            },
        )
        assertEquals(listOf(0..3, 4..9), result.placements.map { it.indices })
    }

    private fun records(output: CharSequence): List<List<Pair<Int, String>>> = buildList {
        var record = mutableListOf<Pair<Int, String>>()
        for ((rawCode, value) in output.lineSequence().chunked(2).filter { it.size == 2 }) {
            val code = rawCode.trim().toInt()
            if (code == 0 && record.isNotEmpty()) {
                add(record)
                record = mutableListOf()
            }
            record += code to value.trim()
        }
        add(record)
    }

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
    fun aSheetStacksAsManyRowsAsItsUsableHeightHolds() {
        // Three bands of 16 mm height fit one A3 sheet; the route must not spill onto a second sheet.
        val vertices = (0..13).map { index ->
            val x = index * 14.0
            listOf(PointXY(x, 0.0), PointXY(x + 14, 0.0), PointXY(x, 2.0))
        }
        val result = RouteLayoutPlanner.plan(
            vertices, emptySet(), Paper.A3_LAND, 10.0, 270.0, 250.0,
            prepare = {},
            outline = { indices, _ ->
                listOf(PointXY(0.0, 0.0), PointXY(indices.count() * 14.0, 4.0))
            },
        )
        assertEquals(1, result.plan.sheets.size)
        assertEquals(3, result.plan.sheets.single().bands.size)
        val bands = result.plan.sheets.single().bands.sortedByDescending { it.paperCenterY }
        bands.zipWithNext().forEach { (upper, lower) ->
            val gap = (upper.paperCenterY - upper.paperHeight / 2) - (lower.paperCenterY + lower.paperHeight / 2)
            assertTrue(gap >= 0.0, "rows overlap by ${-gap} mm")
        }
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
        // Three 40 mm rows fit one A3 sheet now that a sheet is not capped at two rows.
        assertEquals(1, result.plan.sheets.size)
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
                routeStartText = "路線の起点",
                routeEndText = "路線の終端",
            ),
        ).apply { writer = output }
        dxf.save()
        assertEquals(0.75, dxf.textscale_.toDouble(), 0.0001)
        assertTrue(Regex("""40\n *750\.0+\n1\n\d+\.\d+\n""").containsMatchIn(output))
        assertTrue("次の段へ" in output || "次の用紙 " in output)
        val texts = records(output).map { it.toMap() }.filter { it[0] == "TEXT" }.map { it[1] }
        assertEquals(setOf("路線の起点", "路線の終端"), texts.filterNotNull().filter { it in setOf("路線の起点", "路線の終端") }.toSet())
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
        val output = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = route, conventions = DrawingConventions(routePacking = RoutePacking.PACKED)).apply {
            writer = output
            routeLayoutMode = RouteLayoutMode.FILLET
        }
        dxf.save()
        val (start, end) = records(output).map { it.toMap() }
            .filter { it[0] == "TEXT" && it[1] in setOf("始点", "終点") }
        assertTrue(abs(start.getValue(11).toDouble() - end.getValue(11).toDouble()) > 300.0)
        assertEquals(500.0, dxf.lastLayoutPlan!!.scaleDen)
        assertEquals(1.25, dxf.textscale_.toDouble(), 0.0001)
    }

    @Test
    fun simplePackingCoarsensAnOversizedTriangleUntilItsInkMarginFitsAndKeepsPaperTextHeight() {
        val route = buildRouteList(segmentCount = 1, segLen = 170f)
        val output = StringBuilder()
        val dxf = DxfFileWriter(trilist_ = route).apply {
            writer = output
            routeLayoutMode = RouteLayoutMode.FILLET
        }
        dxf.save()
        // 170 m は 1/500 で 340 mm、四方に寸法文字 2.5 mm × 8 の余白を足すと用紙の空き (372 mm) を超える
        assertEquals(600.0, dxf.lastLayoutPlan!!.scaleDen)
        assertEquals(1.5, dxf.textscale_.toDouble(), 0.0001)
        assertEquals(listOf(0..0), dxf.lastRoutePlacements)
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

    /**
     * 測点名の文字の頭は、どの向きの路線でも、どの方式でも、その測点の三角形 (次の番号 = 終点の側) を向く。
     * 自動割り付けは逆さの文字を起こすが、測点名まで起こすと辺のわずかな傾きで頭が前後に入れ替わる
     * (2026-12-12 実例の本線で No.0〜3 と No.4〜11 が逆向きになった)。
     * 軸: 路線の初期角 0..345 度 (15 度刻み) x 方式 (VIEWPORT / FILLET) x 測点の三角形の接続 (B 辺 / C 辺)。
     */
    @Test
    fun everyStationNameFacesItsOwnTriangleWhateverTheRouteAngleAndLayout() {
        val failures = mutableListOf<String>()
        for (deg in 0 until 360 step 15) for (mode in RouteLayoutMode.values()) {
            val list = buildRouteList(segmentCount = 40, startAngle = deg.toFloat())
            val named = (2..38 step 3).toList()
            for (n in named) list.getBy(n).name = "No.$n"
            val output = StringBuilder()
            DxfFileWriter(trilist_ = list).apply {
                writer = output
                routeLayoutMode = mode
            }.save()
            val texts = records(output).map { it.toMap() }
                .filter { it[0] == "TEXT" && it[67] != "1" }
            fun at(t: Map<Int, String>): Pair<Double, Double> {
                val x = t[11]?.toDouble() ?: t.getValue(10).toDouble()
                val y = t[21]?.toDouble() ?: t.getValue(20).toDouble()
                return x to y
            }
            for (n in named) {
                val station = texts.filter { it[1] == "No.$n" }
                if (station.isEmpty()) { failures += "deg=$deg $mode No.$n: 無い"; continue }
                for (t in station) {
                    val (x, y) = at(t)
                    val circle = texts.filter { it[1] == "$n" }.map(::at)
                        .minByOrNull { (cx, cy) -> (cx - x) * (cx - x) + (cy - y) * (cy - y) }!!
                    val head = ((t[50]?.toDouble() ?: 0.0) + 90.0) * kotlin.math.PI / 180.0
                    val dot = kotlin.math.cos(head) * (circle.first - x) + kotlin.math.sin(head) * (circle.second - y)
                    if (dot <= 0.0) failures += "deg=$deg $mode No.$n rot=${t[50]}"
                }
            }
        }
        assertTrue(failures.isEmpty(), "測点名の頭が自分の三角形を向かない: ${failures.size} 件 ${failures.take(10)}")
    }

    /**
     * 寸法値の向きは図形を組むときに用紙の右向きを渡して決まる (ADR 0011)。用紙の上で [-60, 120) 度
     * (下辺か右辺から読める)。A 辺だけは進む向き (区間を置いた用紙では右) に頭を向けるので -90 度前後。
     * どちらでもない逆さ (120 度超、-135 度未満) が無いことを確かめる。
     * 軸: 路線の初期角 0..359 度 (1 度刻み) x 方式 (VIEWPORT / FILLET)。
     */
    @Test
    fun everyDimensionReadsAlongTheRouteFromStartToEnd() {
        val failures = mutableListOf<String>()
        val dimension = Regex("""\s*\d+\.\d+""")
        for (deg in 0 until 360 step 1) for (mode in RouteLayoutMode.values()) {
            val output = StringBuilder()
            val dxf = DxfFileWriter(trilist_ = buildLeaningRouteList(segmentCount = 40, startAngle = deg.toFloat())).apply {
                writer = output
                routeLayoutMode = mode
            }
            dxf.save()
            val twists = dxf.lastLayoutPlan!!.sheets.flatMap { it.bands }.map { it.twistAngleDeg }
            for (t in records(output).map { it.toMap() }) {
                if (t[0] != "TEXT" || t[67] == "1" || !dimension.matches(t[1] ?: "")) continue
                val band = t[8]?.removePrefix("C-ROUTE-ANNOT-")?.toIntOrNull() ?: continue
                val twist = if (mode == RouteLayoutMode.VIEWPORT) twists[band - 1] else 0.0
                val paper = (((t[50]?.toDouble() ?: 0.0) + twist) % 360 + 540) % 360 - 180
                if (paper > 120.0 + 1e-6 || paper < -135.0 - 1e-6) failures += "deg=$deg $mode '${t[1]}' 紙=%.1f band=$band xy=${t[10]},${t[20]} v=${t[73]}".format(paper)
            }
        }
        assertTrue(failures.isEmpty(), "進む向きに揃わない寸法: ${failures.size} 件 ${failures.take(10)}")
    }

    /** 幅が少しずつ変わり、境目の辺が左右どちらにも数度傾く路線 (実例の本線と同じ作り) */
    private fun buildLeaningRouteList(segmentCount: Int, startAngle: Float, segLen: Float = 10f, firstWidth: Float? = null): TriangleList {
        fun width(i: Int) = 3.45f + 0.6f * (((i * 7) % 5) - 2) / 2f
        val list = TriangleList()
        var w = firstWidth ?: width(0)
        list.add(Triangle(w, segLen, kotlin.math.hypot(segLen.toDouble(), w.toDouble()).toFloat(),
            com.example.trilib.PointXY(0f, 0f), startAngle), true)
        for (i in 1 until segmentCount) {
            val prev = list.getBy(list.size())
            if (i % 2 == 1) {
                w = width(i)
                list.add(Triangle(prev, 2, w, segLen), true)
            } else {
                list.add(Triangle(prev, 1, segLen, kotlin.math.hypot(segLen.toDouble(), w.toDouble()).toFloat()), true)
            }
        }
        return list
    }

    private fun buildRouteList(segmentCount: Int, segLen: Float = 10f, width: Float = 4f, startAngle: Float = 180f): TriangleList {
        val list = TriangleList()
        val diag = kotlin.math.hypot(segLen.toDouble(), width.toDouble()).toFloat()
        list.add(Triangle(width, segLen, diag, com.example.trilib.PointXY(0f, 0f), startAngle), true)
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
            areaTablePages = false
        }
        dxf.save()
        val out = sb.toString()

        assertEquals(1, dxf.lastLayoutPlan?.sheets?.size)
        assertEquals(1, dxf.lastLayoutPlan?.sheets?.first()?.bands?.size)
        assertTrue(out.contains("C-TTL-OUTR"), "missing C-TTL-OUTR layer")
        // CADWe'll paints every white fill black (ACI 7/255, true color ignored), so no title mask:
        // the drawing viewport is clipped around the title block instead.
        assertTrue(!out.contains("C-TTL-MASK"), "title mask must not be written")
        val band = dxf.lastLayoutPlan!!.sheets.first().bands.first()
        val titleLeft = Paper.A3_LAND.width * 0.75
        val titleTop = (dxf.outerMarginCm + 6.0) * 10.0
        assertTrue(dxf.titleNotchClip(band, titleLeft, titleTop) == null, "compact band should stay off the title block: $band")
        assertTrue(out.contains("C-TTL-FRAM"), "missing C-TTL-FRAM layer")
        assertTrue(out.contains("TITLE_BLOCK_Layout1"), "missing ACAD_GROUP TITLE_BLOCK_Layout1")
        assertTrue(out.contains("SORTENTSTABLE"), "missing SORTENTSTABLE draw order")
        assertTrue(out.contains("VIEWPORTS"), "missing VIEWPORTS")
    }

    @Test
    fun titleNotchClipCutsTheTitleCornerOutOfABandThatReachesIt() {
        val dxf = DxfFileWriter(trilist_ = buildRouteList(segmentCount = 2, segLen = 8f, width = 6f))
        fun band(l: Double, b: Double, r: Double, t: Double) =
            PaperLayoutPlanner.ViewportBand((l + r) / 2, (b + t) / 2, r - l, t - b, 0.0, 0.0, 1.0, 0.0)
        // reaches into the bottom-right title block: L with the corner at the title's top-left
        val l = dxf.titleNotchClip(band(10.0, 10.0, 410.0, 250.0), 315.0, 67.5)!!
        assertEquals(listOf(10.0 to 10.0, 315.0 to 10.0, 315.0 to 67.5, 410.0 to 67.5, 410.0 to 250.0, 10.0 to 250.0),
            l.map { it.x to it.y })
        // clear of it on either axis: no clip
        assertEquals(null, dxf.titleNotchClip(band(10.0, 10.0, 300.0, 250.0), 315.0, 67.5))
        assertEquals(null, dxf.titleNotchClip(band(10.0, 80.0, 410.0, 250.0), 315.0, 67.5))
        // wholly inside the title column or below its top: nothing sensible to notch
        assertEquals(null, dxf.titleNotchClip(band(320.0, 10.0, 410.0, 250.0), 315.0, 67.5))
        assertEquals(null, dxf.titleNotchClip(band(10.0, 10.0, 410.0, 60.0), 315.0, 67.5))
    }

    @Test
    fun textStylesNameAHorizontalFontNotTheVerticalAtFont() {
        // "@MS Gothic" is the vertical-writing face: CADWe'll lays every full-width glyph on its side.
        val list = buildRouteList(segmentCount = 2, segLen = 8f, width = 6f)
        val sb = StringBuilder()
        DxfFileWriter(trilist_ = list).apply {
            writer = sb
            paper = Paper.A3_LAND
        }.save()
        val out = sb.toString()

        assertTrue(out.contains("1000\nMS Gothic\n"), "STYLE xdata should name MS Gothic")
        assertTrue(!Regex("1000\\n\\s*@").containsMatchIn(out), "a STYLE names a vertical @ font")
    }

    @Test
    fun everyTriangleFillColourHasALightIndexColourNotBlack() {
        // CADWe'll ignores the 420 true colour and paints a hatch from its 62 index colour:
        // ACI 7 / 250 / 255 come out solid black, so the pale fills must name a light ACI.
        for (colorIdx in 0..4) {
            val sb = StringBuilder()
            val dxf = DxfFileWriter(trilist_ = buildRouteList(segmentCount = 1, segLen = 8f, width = 6f)).apply { writer = sb; paper = Paper.A3_LAND }
            dxf.save()
            sb.setLength(0)
            dxf.writeHatch(
                listOf(com.example.trilib.PointXY(0f, 0f), com.example.trilib.PointXY(4f, 0f), com.example.trilib.PointXY(0f, 3f)),
                dxf.getHatchColor(colorIdx), colorIdx, 1f,
            )
            val aci = Regex("(?m)^\\s*62\\s*\\n\\s*(\\d+)").find(sb)?.groupValues?.get(1)?.toInt()
            assertTrue(aci != null, "colorIdx=$colorIdx wrote no 62")
            assertTrue(aci !in setOf(7, 250, 255), "colorIdx=$colorIdx fills with ACI $aci, which CADWe'll paints black")
        }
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
