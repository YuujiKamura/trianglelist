package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouteClipSeamTest {
    private val square = listOf(PointXY(0.0, 0.0), PointXY(10.0, 0.0), PointXY(10.0, 10.0), PointXY(0.0, 10.0))

    @Test
    fun sharedEdgeFindsTwoCoincidentVertices() {
        val a = listOf(PointXY(0.0, 0.0), PointXY(4.0, 0.0), PointXY(0.0, 3.0))
        val b = listOf(PointXY(4.0, 0.0), PointXY(0.0, 3.0), PointXY(4.0, 3.0))
        assertNotNull(sharedEdge(a, b))
        assertNull(sharedEdge(a, listOf(PointXY(4.0, 0.0), PointXY(9.0, 9.0), PointXY(8.0, 1.0))))
    }

    @Test
    fun seamCutRemovesTheNeighbourSideAndKeepsTheSlack() {
        val edge = PointXY(6.0, 0.0) to PointXY(6.0, 10.0)
        val own = listOf(PointXY(1.0, 1.0), PointXY(6.0, 0.0), PointXY(6.0, 10.0))
        val cut = cutAtSeam(square, edge, keep = PointXY(2.0, 5.0), own = own, slack = 0.3)
        assertEquals(6.3, cut.maxOf { it.x }, 1e-9)
        assertEquals(0.0, cut.minOf { it.x }, 1e-9)
    }

    @Test
    fun seamCutIsSkippedWhenItWouldCutOwnGeometry() {
        val edge = PointXY(6.0, 0.0) to PointXY(6.0, 10.0)
        val own = listOf(PointXY(1.0, 1.0), PointXY(9.0, 9.0))
        val cut = cutAtSeam(square, edge, keep = PointXY(2.0, 5.0), own = own, slack = 0.3)
        assertTrue(cut == square)
    }

    @Test
    fun seamCutIsSkippedWhenTheLineCrossesTheOutlineMoreThanTwice() {
        val u = listOf(
            PointXY(0.0, 0.0), PointXY(10.0, 0.0), PointXY(10.0, 10.0), PointXY(7.0, 10.0),
            PointXY(7.0, 3.0), PointXY(3.0, 3.0), PointXY(3.0, 10.0), PointXY(0.0, 10.0),
        )
        val edge = PointXY(0.0, 6.0) to PointXY(1.0, 6.0)
        val cut = cutAtSeam(u, edge, keep = PointXY(5.0, 1.0), own = listOf(PointXY(5.0, 1.0)), slack = 0.0)
        assertTrue(cut == u)
    }
}
