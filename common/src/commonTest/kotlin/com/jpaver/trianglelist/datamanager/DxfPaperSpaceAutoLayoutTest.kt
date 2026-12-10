package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.ConnParam
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DxfPaperSpaceAutoLayoutTest {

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
