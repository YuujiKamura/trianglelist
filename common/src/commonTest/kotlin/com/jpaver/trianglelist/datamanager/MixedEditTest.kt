package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.datamanager.MixedEdit.Error
import com.jpaver.trianglelist.datamanager.MixedEdit.Line
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MixedEditTest {
    private class State(val list: TriangleList, val doc: CsvCodec.CsvDoc) {
        val mixed = MixedShapes.of(doc, list)
        val total = list.size() + mixed.size
        fun next(o: MixedEdit.Outcome): State = State(list, checkNotNull(o.doc) { "${o.error}" })
        fun add(trapezoid: Boolean, line: Line) = MixedEdit.add(doc, list, trapezoid, line)
        fun replace(n: Int, line: Line) = MixedEdit.replace(doc, list, n, line)
        /** 書いて読み直しても同じ図 */
        fun checkSaved() {
            val text = CsvCodec.serialize(CsvCodec.bake(list, doc))
            val back = CsvCodec.parse(text)
            val again = MixedShapes.of(back, CsvCodec.build(back))
            assertEquals(mixed.size, again.size, text)
            for (s in mixed.all) for ((p, q) in s.vertices().zip(again.numbered(s.mynumber)!!.vertices())) {
                assertTrue(p.lengthTo(q) < 0.02, "$text\n${s.mynumber} $p $q")
            }
        }
    }
    private fun state(rows: String) = CsvCodec.parse(rows).let { State(CsvCodec.build(it), it) }
    private val road = "Rectangle,1,9.0,3.3,3.5,-1,0,1,0,0,No.0\nRectangle,2,8.0,3.5,3.2,1,2,1,1,0,No.1\n"
    private val mixed = "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,3.0,1,1\nRectangle,3,8.0,4.0,3.0,1,2,1,0,0\n4,3.0,3.0,3.0,3,2\n"

    /** 親の種類 × 辺と形 × 足す種類 × 幅が親の辺と同じか。足したものは選んだ辺の上にあり、保存しても変わらない。 */
    @Test
    fun everyParentEdgeAndConnectionCanBeAdded() {
        var n = 0
        for (rows in listOf(road, mixed)) for (parent in 1..state(rows).total) for (code in 1..MixedEdit.CODE_D)
            for (trapezoid in listOf(true, false)) for (step in listOf(0f, 0.6f)) {
                val s = state(rows)
                val p = MixedEdit.shapeAt(parent, s.list, s.mixed)!!
                val name = "$parent $code $trapezoid $step"
                // 一覧の三角形どうしは一覧の側で足す
                if (!trapezoid && parent <= s.list.size()) continue
                val side = MixedEdit.sideOf(code)
                val edge = MixedEdit.edgeLength(p, side)
                if (edge == null) {
                    assertTrue(code == MixedEdit.CODE_D && p !is Rectangle, name)
                    assertEquals(Error.SIDE, s.add(trapezoid, Line(3f, 3f, 3f, "", parent, code)).error, name)
                    continue
                }
                val a = edge - step
                val t = s.next(s.add(trapezoid, Line(a, if (trapezoid) 10f else a, a, "枝", parent, code)))
                assertEquals(s.total + 1, t.total, name)
                val shape = t.mixed.numbered(t.total)!!
                assertEquals(trapezoid, shape is Rectangle, name)
                assertEquals("枝", shape.name, name)
                assertEquals(parent, shape.node.a?.mynumber, name)
                if (code == MixedEdit.CODE_D || code >= 3 || step == 0f) assertEquals(code, MixedEdit.codeOf(shape), name)
                if (code < 9 || code == MixedEdit.CODE_D) {
                    val e = p.getLine(side)
                    val along = e.left.vectorTo(e.right).normalize()
                    for (v in shape.vertices().take(2)) assertTrue(abs(along.outerProduct(e.left.vectorTo(v))) < 0.02, "$name 辺から離れた $v")
                }
                // もとの図形は動かない
                for (old in s.mixed.all) assertTrue(old.centroid().lengthTo(t.mixed.numbered(old.mynumber)!!.centroid()) < 1e-3, name)
                t.checkSaved()
                n++
            }
        assertTrue(n > 100, "$n")
    }

    @Test
    fun addedSectionCarriesOnTheRoad() {
        var s = state(road)
        assertEquals(2, MixedEdit.nextSide(s.mixed.numbered(2)!!, s.mixed))
        s = s.next(s.add(true, Line(3.2f, 10f, 3.5f, "No.2", 2, 2)))
        val r = s.mixed.numbered(3) as Rectangle
        assertEquals(1, r.alignment)
        assertEquals(0, r.cParam_.type)
        assertEquals(33.5f, r.getArea(), 0.01f)
        assertEquals(3, MixedEdit.nextSide(s.mixed.numbered(2)!!, s.mixed).let { if (it == 1) 3 else it }, "C はふさがった")
    }

    @Test
    fun changingAWidthMovesWhatFollows() {
        var s = state(road)
        s = s.next(s.replace(1, Line(3.3f, 9f, 4.0f, "No.0", 0, 0)))
        val second = s.mixed.numbered(2) as Rectangle
        assertEquals(4.0, second.widthA, 1e-3)
        assertEquals(0, second.cParam_.type)
        // 起点側の幅だけ変えれば段差になる
        s = s.next(s.replace(2, Line(3.0f, 8f, 3.2f, "No.1", 1, 2)))
        assertEquals(1, (s.mixed.numbered(2) as Rectangle).cParam_.type)
        // 段差のある図形は、親の幅を変えても自分の幅のまま
        s = s.next(s.replace(1, Line(3.3f, 9f, 5.0f, "No.0", 0, 0)))
        assertEquals(3.0, (s.mixed.numbered(2) as Rectangle).widthA, 1e-3)
        s.checkSaved()
    }

    /** 親の種類 × 辺と寄せ × 先に付いた図形: 入れ替えても、逆向きにしても、保存しても、どの図形も動かない。 */
    @Test
    fun turningKeepsEveryShapeWhereItIs() {
        fun outline(s: State) = s.mixed.all.sortedBy { it.mynumber }.map { sh -> sh.vertices().map { it } }
        fun same(a: State, b: State, name: String) {
            assertEquals(a.total, b.total, name)
            for ((x, y) in outline(a).zip(outline(b))) for (p in x) assertTrue(y.any { it.lengthTo(p) < 0.02 }, "$name $p は $y に無い")
        }
        var turnedCount = 0
        var refused = 0
        for (rows in listOf(road, mixed)) for (parent in 1..state(rows).total) for (code in 1..MixedEdit.CODE_D)
            for (children in listOf(listOf(), listOf(1), listOf(2), listOf(3), listOf(1, 2), listOf(1, 3), listOf(1, 2, 3))) for (tri in listOf(true, false)) {
                val s = state(rows)
                val p = MixedEdit.shapeAt(parent, s.list, s.mixed)!!
                val edge = MixedEdit.edgeLength(p, MixedEdit.sideOf(code)) ?: continue
                val name = "親$parent 接$code 先$children $tri"
                val a = if (code in 1..2 || code == MixedEdit.CODE_D) edge else edge + 0.8f
                var t = s.next(s.add(true, Line(a, a + 2f, a, "", parent, code)))
                val n = t.total
                for (c in children) t = t.next(t.add(!tri, Line(if (c == 2) a else a + 2f, if (tri) a + 1f else 3f, if (tri) a + 1f else 2f, "", n, if (c == 3) MixedEdit.CODE_D else c)))
                val turned = MixedEdit.turn(t.doc, t.list, n)
                if (1 in children && 3 in children) { assertEquals(Error.TURN, turned.error, name); refused++; continue }
                val u = t.next(turned)
                val r = u.mixed.numbered(n) as Rectangle
                assertEquals(a.toDouble(), r.height, 0.011, name)
                assertEquals(a + 2.0, r.widthA, 0.011, name)
                assertEquals(MixedEdit.codeOf(t.mixed.numbered(n)!!), MixedEdit.codeOf(r), name)
                same(t, u, name); u.checkSaved()
                if (2 !in children && children.isEmpty()) { val v = u.next(MixedEdit.reverse(u.doc, u.list, n)); same(t, v, "$name 逆"); v.checkSaved() }
                val back = MixedEdit.turn(u.doc, u.list, n)
                same(t, u.next(back), "$name 戻す")
                turnedCount++
            }
        assertTrue(turnedCount > 200 && refused > 50, "$turnedCount $refused")
    }

    /** 横腹でつながる台形: 両端の幅が違っても、選んだ横腹が親の辺に載り、外側へ広がる。 */
    @Test
    fun theLegLiesOnTheParentEdge() {
        for (own in listOf(1, 3)) for (align in 0..2) for (type in 0..1) for (lcr in 0..2) for (side in 1..2) {
            val s = state("1,6.0,5.0,4.0,-1,-1\nRectangle,2,3.8,3.0,2.4,1,$side,$align,0,$type,,,,,,,,,,$lcr,$own\n")
            val name = "$own $align $type $lcr $side"
            val r = s.mixed.rectangles.single()
            val edge = s.list.getBy(1).getLine(side)
            val leg = r.getLine(own)
            val out = s.list.getBy(1).outwardPerpUnit(side)
            for (p in listOf(leg.left, leg.right)) assertEquals(0.0, edge.left.vectorTo(p).innerProduct(out), 1e-3, name)
            assertTrue(r.vertices().all { edge.left.vectorTo(it).innerProduct(out) > -1e-3 }, name)
            if (type == 0) assertEquals(edge.length, leg.length, 1e-3, name)
            else when (lcr) {
                0 -> assertEquals(0.0, leg.right.lengthTo(edge.left), 1e-3, name)
                2 -> assertEquals(0.0, leg.left.lengthTo(edge.right), 1e-3, name)
                else -> assertEquals(0.0, leg.left.calcMidPoint(leg.right).lengthTo(edge.left.calcMidPoint(edge.right)), 1e-3, name)
            }
            assertEquals(3.0, r.getLine(0).length, 1e-3, name); assertEquals(2.4, r.getLine(2).length, 1e-3, name)
            // 面積は表に書く長さ (0.01 m 単位) から求める
            assertEquals(2.7f * kotlin.math.round(r.height.toFloat() * 100) / 100, r.getArea(), 0.0051f, name)
            s.checkSaved()
        }
    }

    @Test
    fun aShallowBoxBehindATriangleIsACrossingRoad() {
        fun add(parent: Int, a: Float, b: Float, c: Float) = state(mixed).let { s -> s.next(s.add(true, Line(a, b, c, "", parent, 2))).mixed.numbered(5) as Rectangle }
        assertEquals(3, add(4, 8.8f, 3.4f, 8.8f).ownSide)
        assertEquals(0, add(3, 8.8f, 3.4f, 8.8f).ownSide, "道の続きは短くても区間")
        assertEquals(0, add(4, 7.9f, 2.4f, 3.5f).ownSide, "すりつけ")
        assertEquals(0, add(4, 3.0f, 9f, 3.0f).ownSide)
    }

    @Test
    fun editingATurnedShapeKeepsItOnTheEdge() {
        var s = state("1,6.0,5.0,4.0,-1,-1\nRectangle,2,5.0,3.0,3.0,1,1,1,0,0,,,,,,,,,,,3\n")
        s = s.next(s.replace(2, Line(3.5f, 5f, 3.5f, "市道", 1, 1)))
        val r = s.mixed.rectangles.single()
        assertEquals(listOf(3, 0), listOf(r.ownSide, r.cParam_.type))
        assertEquals(17.5f, r.getArea(), 0.01f)
        s = s.next(s.replace(2, Line(3.5f, 8f, 3.5f, "市道", 1, 5)))
        assertEquals(28f, s.mixed.rectangles.single().getArea(), 0.01f)
        s.checkSaved()
    }

    @Test
    fun removingRenumbersAndKeepsParents() {
        val s = state(road + "Rectangle,3,2.0,1.0,1.0,1,1,1,1,1,枝\nRectangle,4,5.0,3.2,3.2,2,2,1,1,0,No.2\n")
        assertEquals(Error.HAS_CHILDREN, MixedEdit.remove(s.doc, s.list, 2).error)
        val t = s.next(MixedEdit.remove(s.doc, s.list, 3))
        assertEquals(listOf("No.0", "No.1", "No.2"), (1..3).map { t.mixed.numbered(it)!!.name })
        assertEquals(2, t.mixed.numbered(3)!!.node.a?.mynumber)
        assertTrue(t.mixed.numbered(3)!!.centroid().lengthTo(s.mixed.numbered(4)!!.centroid()) < 1e-3)
        t.checkSaved()
    }

    @Test
    fun wrongLinesAreRefused() {
        val s = state(mixed)
        fun error(t: Boolean, a: Float, b: Float, c: Float, parent: Int = 3, code: Int = 2) = s.add(t, Line(a, b, c, "", parent, code)).error
        for (bad in listOf(0f, -1f, Float.NaN)) for (t in listOf(true, false)) {
            assertEquals(Error.SIZE, error(t, bad, 3f, 3f)); assertEquals(Error.SIZE, error(t, 3f, bad, 3f)); assertEquals(Error.SIZE, error(t, 3f, 3f, bad))
        }
        assertEquals(Error.TRIANGLE, error(false, 3f, 1f, 1f))
        assertEquals(Error.PARENT, error(true, 3f, 3f, 3f, parent = 99))
        assertEquals(Error.PARENT, s.replace(3, Line(3f, 3f, 3f, "", 4, 1)).error, "自分の先の図形にはつなげない")
        assertEquals(Error.PARENT, s.replace(3, Line(3f, 3f, 3f, "", 3, 1)).error)
        assertEquals(Error.SIDE, s.replace(3, Line(3f, 3f, 3f, "", 1, 0)).error)
    }
}
