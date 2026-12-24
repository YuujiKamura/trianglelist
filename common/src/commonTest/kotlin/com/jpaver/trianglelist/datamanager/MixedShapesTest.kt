package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MixedShapesTest {
    private val csv = """
        koujiname, k
        rosenname, r
        gyousyaname, g
        zumennum, 1/1
        Rectangle,1,2.4,7.90,3.50,-1,0,1,0,0
        Rectangle,2,7.6,3.25,3.25,1,2,1,1,1
        3,3.25,3.0,3.0,2,2
    """.trimIndent()

    @Test
    fun rectanglesAndTheTrianglesBeyondThemAreNumberedAfterTheList() {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        assertEquals(0, list.size(), "台形の先の三角形は一覧に入らない")
        val mixed = MixedShapes.of(doc, list)
        assertEquals(listOf(1, 2), mixed.rectangles.map { it.mynumber })
        assertEquals(listOf(3), mixed.triangles.map { it.mynumber })
        assertTrue(mixed.triangles.single().node.a is Rectangle)
        val s = 3.25 / 2 + 3.0
        val expected = (7.90 + 3.50) / 2 * 2.4 + 3.25 * 7.6 + kotlin.math.sqrt(s * (s - 3.25) * (s - 3) * (s - 3))
        assertEquals(expected.toFloat(), mixed.area(), 0.02f)
        assertEquals(4 + 4 + 3, mixed.vertices().size)
    }

    @Test
    fun aDrawingOfTrianglesOnlyHasNoMixedShapes() {
        val doc = CsvCodec.parse("koujiname, k\n1,5,5,5,-1,-1\n2,5,4,4,1,1")
        assertTrue(MixedShapes.of(doc, CsvCodec.build(doc)).isEmpty)
    }

    @Test
    fun numbersFollowTheRowsAcrossKinds() {
        val doc = CsvCodec.parse("Rectangle,1,9.0,3.3,3.5,-1,0,1,0,0\n2,3.5,6.0,5.0,1,2,\nRectangle,3,2.0,4.8,4.7,2,1,1,0,1\n")
        val mixed = MixedShapes.of(doc, CsvCodec.build(doc))
        assertEquals(listOf(1, 3), mixed.rectangles.map { it.mynumber })
        assertEquals(listOf(2), mixed.triangles.map { it.mynumber })
        for (n in 1..3) assertEquals(n, mixed.at(mixed.numbered(n)!!.centroid())?.mynumber)
        assertEquals(null, mixed.at(com.example.trilib.PointXY(-100f, -100f)))
    }
}
