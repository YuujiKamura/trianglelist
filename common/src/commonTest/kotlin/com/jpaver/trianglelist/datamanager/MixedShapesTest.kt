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

    /** 台形から始まる道を ListAngle で回しても、形はそのまま。90 度を越えた所で反対側へ飛ばない。 */
    @Test
    fun turningTheDrawingOnlyTurnsIt() {
        for (align in 0..2) for ((a, b) in listOf(5.0 to 5.0, 5.0 to 3.0, 3.0 to 5.0)) for (next in listOf("Rectangle,2,8,$b,4,1,2,$align,1,0", "2,$b,4,4,1,2")) {
            fun corners(turn: Int): List<com.example.trilib.PointXY> {
                val doc = CsvCodec.parse("Rectangle,1,10,$a,$b,-1,0,$align,0,0,No.0\n$next\nListAngle, ${turn.toFloat()}\n")
                return MixedShapes.of(doc, CsvCodec.build(doc)).all.flatMap { it.vertices() }
            }
            val straight = corners(0)
            for (turn in -180..360 step 15) corners(turn).zip(straight).forEach { (got, p) ->
                val want = p.rotate(com.example.trilib.PointXY(0f, 0f), turn.toDouble())
                assertTrue(got.lengthTo(want) < 0.01, "揃え$align 幅$a→$b 次=$next 回転$turn: $got ではなく $want")
            }
        }
    }

    /** 縦に近い幅の数字は、図をどちらへ回しても始まりと終わりで頭が進む向きにそろう。揃え方 × 幅の増減 × 回転の全組。 */
    @Test
    fun bothWidthsHeadTheWayTheRoadRuns() {
        for (align in 0..2) for ((a, b) in listOf(5.0 to 5.0, 5.0 to 3.0, 3.0 to 5.0)) for (turn in 0 until 360 step 15) {
            val doc = CsvCodec.parse("Rectangle,1,10,$a,$b,-1,0,$align,0,0,No.0\nListAngle, ${turn.toFloat()}\n")
            val rect = MixedShapes.of(doc, CsvCodec.build(doc)).rectangles.single()
            val (from, to) = rect.calcPoint().let { it.a.left.calcMidPoint(it.a.right) to it.b.left.calcMidPoint(it.b.right) }
            val specs = rect.emitDimensionSpecs(1f).filter { it.side == 0 || it.side == 2 }
            assertEquals(2, specs.size)
            for (s in specs) {
                val r = s.angle * kotlin.math.PI / 180
                val head = -kotlin.math.sin(r) * (to.x - from.x) + kotlin.math.cos(r) * (to.y - from.y)
                // 横に近い幅は逆立ちしない方を優先する (ADR 0011)
                if (kotlin.math.abs(kotlin.math.sin(r)) > 0.71) assertTrue(head > 0, "揃え$align 幅$a→$b 回転$turn 辺${s.side}: ${s.angle}")
                else assertTrue(kotlin.math.cos(r) > 0, "逆立ち 回転$turn 辺${s.side}: ${s.angle}")
            }
        }
    }
}
