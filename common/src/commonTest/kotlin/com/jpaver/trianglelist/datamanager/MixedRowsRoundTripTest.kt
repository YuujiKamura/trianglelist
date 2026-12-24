package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 台形の混ざった図面を、アプリの保存 (bake) と読み込みで何往復しても同じ図面であること。
 * 行の親番号は図形の通し番号、一覧 (TriangleList) の親番号は一覧の中の番号で、台形が前にあるとずれる。
 */
class MixedRowsRoundTripTest {
    private val head = "koujiname, k\nrosenname, r\ngyousyaname, g\nzumennum, 1/1\n"

    private val drawings = mapOf(
        "台形だけ" to "Rectangle,1,2.4,7.90,3.50,-1,0,1,0,0,No.0\nRectangle,2,7.6,3.25,3.25,1,2,1,1,1,No.0+2.4\n" +
            "Rectangle,3,10,3.25,3.30,2,2,1,1,0,No.0+10",
        "台形とその先の三角形" to "Rectangle,1,9.1,3.30,3.20,-1,0,1,0,0,No.3\n" +
            "2,3.65,6.40,3.00,1,2,No.3+9.1,,,,,,,,,,,2,1,2\n3,6.40,6.63,8.0,2,1\nRectangle,4,3.4,8.80,8.80,3,2,1,0,1",
        "台形の横の三角形" to "Rectangle,1,10,4,8,-1,0,1,0,0\n2,10.2,7,6,1,1\n3,10.2,7,6,1,3\n4,7,5,5,3,1",
        "三角形の一覧と台形" to "1,6,8,7,-1,-1,A\n2,8,5,6,1,1\nRectangle,3,5,7,4,1,2,1,0,0,B\n4,5,5,5,2,1\n5,4,3,3,3,2\n6,5,4,4,4,2",
        "台形が一覧より前" to "Rectangle,1,5,4,4,-1,0,1,0,0,No.0\n2,6,8,7,-1,-1\n3,5,5,4,-1,-1\n4,8,6,5,2,1\nRectangle,5,2,6,5,4,1,1,0,0\n6,5,4,4,4,2",
    )

    private class Drawing(val doc: CsvCodec.CsvDoc, val list: TriangleList) {
        val mixed = MixedShapes.of(doc, list)
        fun shapes() = (1..list.size()).map { list.getBy(it) } + mixed.all
        fun corners() = shapes().map { it.vertices() }
        fun corners(shapes: MixedShapes) = shapes.all.map { it.vertices() }
        fun next(): Drawing = load(CsvCodec.serialize(CsvCodec.bake(list, doc)))
        fun area() = list.getArea() + mixed.area()
    }

    private companion object {
        fun load(csv: String) = CsvCodec.parse(csv).let { Drawing(it, CsvCodec.build(it)) }
    }

    private fun assertSameCorners(expected: List<List<PointXY>>, actual: List<List<PointXY>>, message: String) {
        assertEquals(expected.size, actual.size, message)
        expected.zip(actual).forEachIndexed { i, (e, a) ->
            assertEquals(e.size, a.size, "$message ${i + 1}")
            e.zip(a).forEach { (p, q) ->
                assertTrue(abs(p.x - q.x) < 0.01 && abs(p.y - q.y) < 0.01, "$message ${i + 1} 番目の図形: $e / $a")
            }
        }
    }

    @Test
    fun savingAndLoadingAgainAndAgainKeepsTheDrawing() {
        for ((name, rows) in drawings) for (angle in listOf(0f, 30f)) {
            val first = load("$head$rows\nListAngle, $angle\n")
            var drawing = first
            var text = ""
            repeat(4) { round ->
                val label = "$name angle=$angle ${round + 1} 回目"
                val saved = CsvCodec.serialize(CsvCodec.bake(drawing.list, drawing.doc))
                if (round > 0) assertEquals(text, saved, label)
                text = saved
                drawing = drawing.next()
                assertSameCorners(first.corners(), drawing.corners(), label)
                assertEquals(first.shapes().map { it.name }, drawing.shapes().map { it.name }, label)
                assertEquals(first.shapes().map { it.mynumber }, drawing.shapes().map { it.mynumber }, label)
                assertEquals(first.shapes().map { it.parentnumber }, drawing.shapes().map { it.parentnumber }, label)
                assertEquals(first.area(), drawing.area(), 0.001f, label)
            }
        }
    }

    @Test
    fun theWebSaveKeepsTheDrawingToo() {
        for ((name, rows) in drawings) {
            val first = load("$head$rows\n")
            var doc = first.doc
            repeat(3) {
                val list = CsvCodec.build(doc)
                doc = CsvCodec.parse(CsvCodec.serialize(CsvCodec.bakeMixed(CsvCodec.buildMixed(doc, list), doc, list.angle, list.scale)))
                val again = Drawing(doc, CsvCodec.build(doc))
                assertSameCorners(first.corners(), again.corners(), "$name ${it + 1} 回目")
                assertEquals(first.shapes().map { s -> s.name }, again.shapes().map { s -> s.name }, name)
            }
        }
    }

    @Test
    fun aTriangleIsAttachedToTheShapeItsRowNames() {
        val drawing = load(head + drawings.getValue("台形が一覧より前"))
        assertEquals(4, drawing.list.size(), "台形につながらない三角形は一覧に入る")
        assertEquals(listOf(-1, -1, 1, 3), (1..4).map { drawing.list.getBy(it).parentnumber })
        assertEquals(listOf(6f, 5f, 8f, 5f), (1..4).map { drawing.list.getBy(it).lengthA })
    }

    @Test
    fun parentNumbersFollowTheShapesWhenTheListChanges() {
        for ((name, rows) in drawings) {
            // 足す: 一覧の最後の三角形の C へ
            val before = load("$head$rows\n")
            if (before.list.size() == 0) before.list.add(Triangle(5f, 5f, 5f, PointXY(0f, 0f), 180f), true)
            val parent = before.list.getBy(before.list.size())
            before.list.add(Triangle(parent, 2, 4f, 4f), true)
            val expected = (1..before.list.size()).map { before.list.getBy(it) }
            val kept = MixedShapes.of(CsvCodec.bake(before.list, before.doc), before.list)
            val after = before.next()
            val listed = (1..after.list.size()).map { after.list.getBy(it) }
            assertEquals(expected.map { it.parentnumber }, listed.map { it.parentnumber }, name)
            // 足した分は回転の復元を通っていないので、長さとつながりで比べる
            assertEquals(expected.map { listOf(it.lengthA, it.lengthB, it.lengthC) }, listed.map { listOf(it.lengthA, it.lengthB, it.lengthC) }, name)
            assertEquals(kept.all.map { it.parentnumber }, after.mixed.all.map { it.parentnumber }, name)
            assertEquals(before.mixed.size, after.mixed.size, name)
            assertSameCorners(before.corners(before.mixed), kept.all.map { it.vertices() }, "$name 足した直後")
            assertSameCorners(before.corners(before.mixed), after.corners(after.mixed), "$name 読み直した後")
        }
    }

    @Test
    fun deletingAListedTriangleDoesNotMoveTheOthersToAnotherParent() {
        // 最後の一覧の三角形 (行 6) を消す。台形 5 は行 4 につながったまま
        val drawing = load(head + drawings.getValue("台形が一覧より前"))
        val expected = drawing.mixed.rectangles.map { it.vertices() }
        drawing.list.remove(4)
        val after = drawing.next()
        assertEquals(listOf(-1, -1, 1), (1..after.list.size()).map { after.list.getBy(it).parentnumber })
        assertSameCorners(expected, after.mixed.rectangles.map { it.vertices() }, "台形は動かない")
        // 台形の親 (行 4) も消すと、台形は別の図形へ移らず独立になる
        after.list.remove(3)
        val alone = after.next()
        assertEquals(listOf(-1, -1), alone.mixed.rectangles.map { it.parentnumber })
        assertEquals(listOf("1", "2", "3", "4"), alone.doc.figureRows.map { it.chunks[if (it.chunks[0] == "Rectangle") 1 else 0] })
    }

    @Test
    fun drawingsWithoutTrapezoidsKeepListNumbersEvenWithAnOrphanRow() {
        // 親が見つからない行は組まれず、番号にも数えない (昔からの読み方)
        val d = load("${head}1,6,8,7,-1,-1\n2,5,5,5,9,1\n3,8,5,6,1,1\n4,5,5,5,2,1\n")
        assertEquals(listOf(-1, 1, 2), (1..d.list.size()).map { d.list.getBy(it).parentnumber })
        assertEquals("2,5,5,5,9,1", d.next().doc.figureRows[1].chunks.joinToString(","))
        assertEquals(listOf("1", "2", "2", "3"), d.next().doc.figureRows.map { it.chunks[0] })
        assertEquals(listOf("-1", "9", "1", "2"), d.next().doc.figureRows.map { it.chunks[4] })
    }

    @Test
    fun aNumericStationNameIsNotReadAsAColour() {
        val row = "Rectangle,1,5,4,4,-1,0,1,0,0,7,,,,3"
        val shape = load("$head$row\n").mixed.rectangles.single()
        assertEquals("7", shape.name)
        assertEquals(3, shape.mycolor)
    }

    @Test
    fun theTopOfATrapezoidAndItsPlaceOnTheParentAreIndependent() {
        // 列 19 = 親の辺のどちらに寄せるか。上底は中央のまま、右端でそろう
        val d = load("${head}Rectangle,1,10,4,8,-1,0,1,0,0\nRectangle,2,2,3,1,1,2,1,1,1,,,,,,,,,,2\n")
        val (da, ab, bc, cd) = d.mixed.rectangles[1].vertices()
        assertTrue((da - d.mixed.rectangles[0].vertices()[3]).let { abs(it.x) + abs(it.y) } < 0.001)
        assertEquals(da.lengthTo(cd), ab.lengthTo(bc), 0.001, "左右の脚が同じ長さ")
        assertSameCorners(d.corners(), d.next().corners(), "往復")
    }
}
