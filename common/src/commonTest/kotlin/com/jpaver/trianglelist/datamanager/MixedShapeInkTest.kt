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

    /** 付け根の数字は自分の三角形の側に出し、親の幅の数字と 1 つに見えないようにする。描いても図形は変えない。 */
    @Test
    fun theBaseLengthStandsOnItsOwnSideOfTheEdge() {
        for (turn in 0..345 step 15) for (lcr in 0..2) for ((b, c) in listOf("6.4" to "3.0", "5.0" to "5.0", "3.0" to "6.4")) for (size in listOf(0.2f, 0.45f)) {
            val doc = CsvCodec.parse("Rectangle,1,9.1,3.3,3.2,-1,0,1,0,0,No.3\n2,3.65,$b,$c,1,2,,0,0,0,4,,,,,,,2,1,$lcr\nListAngle, ${turn.toFloat()}\n")
            val shapes = MixedShapes.of(doc, CsvCodec.build(doc))
            val child = shapes.triangles.single()
            val before = child.dimVertical to child.dimSlide
            val texts = MixedShapeInk.of(shapes, size).filterIsInstance<DrawPrim.Text>().map { it.copy(text = it.text.trim()) }
            val (p, q, r) = child.vertices()
            fun side(t: DrawPrim.Text): Double {
                val rad = t.angle * kotlin.math.PI / 180
                val up = when (t.alignV) { 1 -> 0.5; 3 -> -0.5; else -> 0.0 } * size
                val m = t.pos.plus(-up * kotlin.math.sin(rad), up * kotlin.math.cos(rad))
                return q.minus(p).outerProduct(m.minus(p)) * q.minus(p).outerProduct(r.minus(p))
            }
            val label = "回転$turn 寄せ$lcr B=$b 文字$size"
            assertTrue(side(texts.single { it.text == "3.65" }) > 0, label)
            assertTrue(side(texts.single { it.text == "3.2" }) < 0, "$label 親")
            assertEquals(before, child.dimVertical to child.dimSlide, label)
        }
    }

    /** 親の辺と長さが違う付け根は、その長さを画面にも書く。同じ長さなら親の側にあるので書かない。 */
    @Test
    fun aBaseThatDiffersFromTheParentEdgeShowsItsLength() {
        for (type in 0..2) for (lcr in 0..2) for (width in listOf("3.2", "3.65")) {
            val doc = CsvCodec.parse("Rectangle,1,9.1,3.3,3.2,-1,0,1,0,0,No.3\n2,$width,6.4,3.0,1,2,,0,0,0,4,,,,,,,2,$type,$lcr\n")
            val shapes = MixedShapes.of(doc, CsvCodec.build(doc))
            val child = shapes.triangles.single()
            val shown = MixedShapeInk.of(shapes, 0.1f).filterIsInstance<DrawPrim.Text>().count { it.text.trim().toDoubleOrNull() == 3.65 }
            val differs = child.cParam_.type != 0 && width == "3.65"
            assertEquals(if (differs) 1 else 0, shown, "type=$type lcr=$lcr 幅=$width 実際の接続=${child.cParam_}")
        }
    }

    /**
     * 二重断面 (長さの違う辺につなぐ) では、親の寸法は親の内側、子の寸法は子の内側に出す。
     * 親の種類 × 子の種類 × つなぐ辺 × 寄せ × 回転の全組。
     */
    @Test
    fun atAStepEachLengthStandsInsideItsOwnShape() {
        val bad = mutableListOf<String>()
        val parents = mapOf(
            "台形" to ("Rectangle,1,9,7,6,-1,0,1,0,0" to listOf(2)),
            "一覧の三角形" to ("1,7,6,6.5,-1,-1" to listOf(1, 2)),
            "台形の先の三角形" to ("Rectangle,1,9,7,7,-1,0,1,0,0\n2,7,6,6.5,1,2" to listOf(1, 2)),
        )
        for ((name, p) in parents) for (side in p.second) for (child in listOf("三角形", "台形")) for (lcr in 0..2) for (turn in 0..345 step 15) {
            val n = p.first.lines().size
            val row = if (child == "台形") "Rectangle,${n + 1},5,4,4,$n,$side,$lcr,0,1" else "${n + 1},4,4.5,4.2,$n,$side,,0,0,0,4,,,,,,,$side,1,$lcr"
            val doc = CsvCodec.parse(p.first + "\n" + row + "\nListAngle, ${turn.toFloat()}\n")
            val list = CsvCodec.build(doc)
            val shapes = MixedShapes.of(doc, list)
            val label = "$name 辺$side 子=$child 寄せ$lcr 回転$turn"
            if (name == "一覧の三角形" && child == "三角形") continue // 一覧どうしは TriangleList の決まり (別のテスト)
            val parent: com.jpaver.trianglelist.editmodel.CycleShape = if (name == "一覧の三角形") list.getBy(1) else shapes.all.single { it.mynumber == n }
            val own = shapes.all.single { it.mynumber == n + 1 }
            val edge = parent.getLine(side)
            fun sideOf(q: com.example.trilib.PointXY) = edge.right.minus(edge.left).outerProduct(q.minus(edge.left))
            fun centre(vs: List<com.example.trilib.PointXY>) = com.example.trilib.PointXY(vs.sumOf { it.x } / vs.size, vs.sumOf { it.y } / vs.size)
            val size = 0.3f
            val texts = MixedShapeInk.of(shapes, size).filterIsInstance<DrawPrim.Text>().toMutableList()
            if (parent is com.jpaver.trianglelist.editmodel.Triangle && name == "一覧の三角形") parent.apply { dim.arrangeDims(isVertical = true) }.dimensionPlacement(side, null).let { // 画面へ置く時と同じ決め方
                texts += DrawPrim.Text(if (side == 1) parent.strLengthB else parent.strLengthC, it.dimpoint, 8, size, 1, it.verticalDxf, it.angle, 1f)
            }
            fun middle(t: DrawPrim.Text): com.example.trilib.PointXY {
                val rad = t.angle * kotlin.math.PI / 180
                val up = when (t.alignV) { 1 -> 0.5; 3 -> -0.5; else -> 0.0 } * size
                return t.pos.plus(-up * kotlin.math.sin(rad), up * kotlin.math.cos(rad))
            }
            // 境目の辺に一番近い、その長さの数字
            fun near(value: Double) = texts.filter { it.triangle == 0 && it.text.trim().toDoubleOrNull() == value }.map(::middle)
                .minByOrNull { kotlin.math.abs(sideOf(it)) }
            val length = if (name == "台形") 6.0 else if (side == 1) 6.0 else 6.5
            val mine = near(4.0); val theirs = near(length)
            if (mine == null || sideOf(mine) * sideOf(centre(own.vertices())) <= 0) bad += "$label 子の 4.0 が${if (mine == null) "無い" else "外"}"
            if (theirs == null || sideOf(theirs) * sideOf(centre(parent.vertices())) <= 0) bad += "$label 親の $length が${if (theirs == null) "無い" else "外"}"
        }
        assertEquals(emptyList(), bad.groupBy { it.substringBefore(" 寄せ") + it.substringAfterLast("回転").dropWhile(Char::isDigit) }.map { "${it.key} ×${it.value.size}" })
    }
}
