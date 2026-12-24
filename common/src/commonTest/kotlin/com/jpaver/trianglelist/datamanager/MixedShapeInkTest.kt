package com.jpaver.trianglelist.datamanager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MixedShapeInkTest {
    private fun texts(rows: String): List<DrawPrim.Text> {
        val doc = CsvCodec.parse(rows)
        return MixedShapeInk.of(MixedShapes.of(doc, CsvCodec.build(doc)), 0.4f).filterIsInstance<DrawPrim.Text>()
            .map { it.copy(text = it.text.trim()) } // 数字は桁をそろえる空白が付く
    }

    @Test
    fun sharedWidthIsWrittenOnceAndAStepTwice() {
        assertEquals(1, texts("Rectangle,1,9.0,3.3,3.5,-1,0,1,0,0\nRectangle,2,8.0,3.5,3.2,1,2,1,1,0\n").count { it.text == "3.5" })
        val step = texts("Rectangle,1,9.0,3.3,3.5,-1,0,1,0,0\nRectangle,2,8.0,3.25,3.2,1,2,1,1,1\n").map { it.text }
        assertTrue("3.5" in step && "3.25" in step, "$step")
    }

    @Test
    fun aStepOnATriangleKeepsTheTwoLengthsOnOppositeSides() {
        val texts = texts("Rectangle,1,9.0,3.3,3.5,-1,0,1,0,0\n2,3.5,6.0,5.0,1,2,\nRectangle,3,2.0,4.8,4.7,2,1,1,0,1\n")
        val sides = listOf("6.0", "4.8").map { t -> texts.single { it.text == t }.alignV }
        assertEquals(2, sides.toSet().size, "$sides")
    }

    /** 数字の枠 (高さ size、1 文字の幅 0.6) と丸の隙間。負なら掛かっている。 */
    private fun gap(t: DrawPrim.Text, c: DrawPrim.Circle): Double {
        val a = t.angle * kotlin.math.PI / 180
        val d = t.pos.vectorTo(c.center)
        val x = d.x * kotlin.math.cos(a) + d.y * kotlin.math.sin(a)
        val y = -d.x * kotlin.math.sin(a) + d.y * kotlin.math.cos(a)
        val h = t.size.toDouble()
        val bottom = when (t.alignV) { 1 -> 0.0; 3 -> -h; else -> -h / 2 }
        val dx = maxOf(kotlin.math.abs(x) - t.text.length * 0.3 * h, 0.0)
        val dy = maxOf(bottom - y, y - (bottom + h), 0.0)
        return kotlin.math.hypot(dx, dy) - c.size
    }

    /** どちら向きに進む道でも、番号丸は延長の数字に掛からない。 */
    @Test
    fun theNumberCircleClearsTheLengthOfARoadInAnyDirection() {
        for (angle in 0 until 360 step 30) for (width in listOf(2.5, 3.3, 6.0)) for (length in listOf(5.0, 9.0)) {
            val rect = com.jpaver.trianglelist.editmodel.Rectangle(length, width, width, angle = angle.toDouble(), alignment = 1)
            rect.applyDimTextSize(0.4f)
            val prims = MixedShapeInk.of(MixedShapes(listOf(rect), emptyList()), 0.4f)
            val circle = prims.filterIsInstance<DrawPrim.Circle>().single()
            for (t in prims.filterIsInstance<DrawPrim.Text>().map { it.copy(text = it.text.trim()) }.filter { it.text.contains(".") })
                assertTrue(gap(t, circle) > 0.0, "$angle $width $length ${t.text} ${gap(t, circle)}")
        }
    }

    /** 横腹でつながる四角: 番号丸はどの数字にも掛からず、両端の幅は同じ向きに読める。 */
    @Test
    fun aCrossingRoadKeepsItsNumbersReadable() {
        for (own in listOf(1, 3)) for (size in listOf(0.3f, 0.45f, 0.6f)) for (angle in listOf(0, 50, 100, 150, 200, 250, 300, 350)) {
            val doc = CsvCodec.parse("ListAngle, $angle\nRectangle,1,9.0,3.3,3.5,-1,0,1,0,0\n2,3.5,6.0,5.0,1,2,\nRectangle,3,8.8,3.4,3.4,2,1,1,0,1,,,,,,,,,,2,$own\n")
            val prims = MixedShapeInk.of(MixedShapes.of(doc, CsvCodec.build(doc)), size)
            val circle = prims.filterIsInstance<DrawPrim.Circle>().single { it.triangle == 3 }
            val numbers = prims.filterIsInstance<DrawPrim.Text>().map { it.copy(text = it.text.trim()) }.filter { it.text.contains(".") }
            for (t in numbers) assertTrue(gap(t, circle) > 0.0, "$own $size $angle ${t.text} ${gap(t, circle)}")
            val ends = numbers.filter { it.text == "3.4" }
            assertEquals(2, ends.size)
            assertEquals(1.0, kotlin.math.cos((ends[0].angle - ends[1].angle) * kotlin.math.PI / 180), 1e-3, "$own $angle 向き")
        }
    }

    @Test
    fun theLengthLineIsTheCenterlineAndNothingSitsOnIt() {
        for (angle in listOf(0.0, 40.0, 90.0, 200.0)) for (b in listOf(3.3, 7.9)) {
            val rect = com.jpaver.trianglelist.editmodel.Rectangle(9.0, 3.3, b, angle = angle, alignment = 1)
            rect.applyDimTextSize(0.4f)
            val line = rect.getGuideLine()!!
            val (da, ab, bc, cd) = rect.vertices()
            assertEquals(0.0, line.left.lengthTo(da.calcMidPoint(ab)), 1e-3)
            assertEquals(0.0, line.right.lengthTo(bc.calcMidPoint(cd)), 1e-3)
            val prims = MixedShapeInk.of(MixedShapes(listOf(rect), emptyList()), 0.4f)
            fun offset(p: com.example.trilib.PointXY) =
                line.left.vectorTo(line.right).normalize().outerProduct(line.left.vectorTo(p))
            val circle = prims.filterIsInstance<DrawPrim.Circle>().single()
            assertTrue(kotlin.math.abs(offset(circle.center)) > circle.size, "$angle 番号丸")
            val widths = prims.filterIsInstance<DrawPrim.Text>().filter { it.text.trim().toDouble() in listOf(3.3, b) && it.triangle == 0 }
            assertTrue(widths.size >= 2, "$widths")
            for (t in widths) assertTrue(offset(t.pos) * offset(circle.center) < 0 && kotlin.math.abs(offset(t.pos)) > 0.4, "$angle ${t.text}")
        }
    }

    @Test
    fun sizesThatAreNotPositiveMakeNoShape() {
        val doc = CsvCodec.parse("Rectangle,1,-10.0,7.9,3.5,-1,0\nRectangle,2,5.0,0,3.5,-1,0\n")
        assertTrue(MixedShapes.of(doc, CsvCodec.build(doc)).isEmpty)
    }

    @Test
    fun numbersAndStationNamesStayWhiteOnScreen() {
        val doc = CsvCodec.parse("Rectangle, 1, 10.0, 4.0, 4.0, -1, 0, 1, 0, 0, No.0\n2, 4.0, 3.0, 3.0, 1, 2, No.1\n")
        val ink = MixedShapeInk.of(MixedShapes.of(doc, CsvCodec.build(doc)), 0.4f)

        assertTrue(ink.any { it is DrawPrim.Text && it.text == "No.1" })
        assertEquals(setOf(8), ink.filterIsInstance<DrawPrim.Text>().map { it.color }.toSet())
        assertEquals(setOf(8), ink.filterIsInstance<DrawPrim.Line>().filter { it.annotation }.map { it.color }.toSet())
        assertEquals(setOf(5), ink.filterIsInstance<DrawPrim.Circle>().map { it.color }.toSet())
    }

    /** 青い線は中心線と直角の印だけ。辺・測点の旗は白のまま。寄せ 0 は垂線が辺そのものなので青い線は無い。 */
    @Test
    fun onlyTheCentrelineIsBlue() {
        for (align in 0..2) for ((a, b) in listOf(5.0 to 5.0, 5.0 to 3.0)) {
            val doc = CsvCodec.parse("Rectangle,1,10,$a,$b,-1,0,$align,0,0,No.0\n2,$b,4,4,1,2,No.1\n")
            val shapes = MixedShapes.of(doc, CsvCodec.build(doc))
            val spine = shapes.rectangles.single().getSpine()
            val blue = MixedShapeInk.of(shapes, 0.5f).filterIsInstance<DrawPrim.Line>().filter { it.color == 5 }
            if (align == 0) assertEquals(0, blue.size)
            else {
                assertEquals(3, blue.size, "揃え$align")
                assertEquals(1, blue.count { it.p1.lengthTo(spine.left) < 1e-6 && it.p2.lengthTo(spine.right) < 1e-6 })
            }
        }
    }
}
