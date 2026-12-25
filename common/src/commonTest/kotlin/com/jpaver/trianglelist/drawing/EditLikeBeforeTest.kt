package com.jpaver.trianglelist.drawing

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedEdit
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.drawing.Joint.Fit
import com.jpaver.trianglelist.drawing.Shape.Trapezoid
import com.jpaver.trianglelist.drawing.Shape.Triangle
import com.jpaver.trianglelist.editmodel.ConnCode
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.viewmodel.InputParameter
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import com.jpaver.trianglelist.editmodel.Triangle as OldTriangle

/** 今の一覧 (TriangleList) と台形の編集 (MixedEdit) に同じ操作をした時と、頂点が同じ場所になるか。 */
class EditLikeBeforeTest {
    private fun jointOf(parent: ItemId, code: Int) = ConnCode.toConnParam(code, 0f)!!.let { Joint(parent, it.side, Fit.entries[it.type], it.lcr) }
    private fun codeOf(j: Joint) = ConnCode.fromParts(j.side, j.fit.type, j.place)
    private fun listOf(d: Drawing): TriangleList = CsvCodec.build(DrawingFile.write(d))

    /** 今の一覧は、直した図形の先でない図形を動かし忘れることがある。保存して開き直せば合うので、それと比べる。 */
    private fun reopened(list: TriangleList): TriangleList = CsvCodec.build(CsvCodec.bake(list, CsvCodec.parse("")))

    private fun same(list: TriangleList, d: Drawing, name: String) {
        val now = outline(d)
        assertEquals(list.size(), now.size, name)
        for ((i, f) in d.figures.withIndex()) {
            val was = list.getBy(i + 1).vertices()
            assertTrue(was.zip(now.getValue(f.id)).all { (p, q) -> near(p, q, 5e-3) }, "$name ${i + 1} 番\n前 $was\n今 ${now[f.id]}")
        }
    }

    private class Chain(val name: String, val drawing: Drawing)

    /** 3 つ続きの三角形。3 番は 2 番の先か、1 番のもう一方の辺。 */
    private fun chains() = sequence {
        for (first in 1..10) for (second in 1..10) for (fork in listOf(false, true)) for (angle in listOf(0f, 40f)) {
            val root = Triangle(6f, 5f, 4f)
            val j = jointOf(ROOT, first)
            var d = Drawing(angle = angle).doing(Edit.AddFigure(root, "1"))
            val child = Triangle(if (j.fit == Fit.Shared) edgeOf(root, j.side) else 3.5f, 4f, 4.5f)
            d = d.doing(Edit.AddFigure(child, "2", j))
            val (parent, shape) = if (fork) ROOT to root else TARGET to child
            val k = jointOf(parent, second)
            if (fork && k.side == j.side) continue
            d = d.doing(Edit.AddFigure(Triangle(if (k.fit == Fit.Shared) edgeOf(shape, k.side) else 3.2f, 4f, 3.8f), "3", k))
            yield(Chain("$first $second 枝=$fork 向き$angle", d))
        }
    }

    private fun Figure.params(number: Int, s: Triangle, joint: Joint? = this.joint) =
        InputParameter(name, "", number, s.a, s.b, s.c, joint?.parent?.value ?: -1, joint?.let { codeOf(it) } ?: -1)

    @Test
    fun changingATriangle() {
        var n = 0
        for (c in chains()) for ((i, f) in c.drawing.figures.withIndex()) for (k in 0..2) for (by in listOf(0f, 0.25f, -0.25f)) {
            val s = c.drawing.shapeOf(f.id) as Triangle
            val shape = when (k) { 0 -> s.copy(a = s.a + by); 1 -> s.copy(b = s.b + by); else -> s.copy(c = s.c + by) }
            val name = "${c.name} ${i + 1} $k $by"
            val list = listOf(c.drawing)
            same(list, c.drawing, "$name 直す前")
            assertTrue(list.resetFromParam(f.params(i + 1, shape)), name)
            val now = c.drawing.doing(Edit.ChangeFigure(f.id, shape, f.name, f.joint), name)
            same(reopened(list), now, name)
            n++
        }
        assertTrue(n > 5000, "$n")
    }

    /** つなぎ方を替える。長さは新しい親の辺に合わせて打ったとする。 */
    @Test
    fun rejoiningATriangle() {
        for (c in chains()) for (code in 1..10) for (typed in listOf(true, false)) {
            val f = c.drawing.figure(TARGET)
            val j = jointOf(ROOT, code)
            val free = c.drawing.figures.none { it.id != TARGET && it.joint?.parent == ROOT && it.joint!!.side == j.side }
            if (!free) continue
            val shape = (c.drawing.shapeOf(TARGET) as Triangle).let { if (typed && j.fit == Fit.Shared) it.copy(a = edgeOf(roots[0], j.side)) else it }
            // 辺だけを替えた時は、今と違って親の辺を変えず、新しい辺に合わせる
            val before = if (j.fit == Fit.Shared && j.side != f.joint!!.side) shape.copy(a = edgeOf(roots[0], j.side)) else shape
            val list = listOf(c.drawing)
            val name = "${c.name} → $code $typed"
            assertTrue(list.resetFromParam(f.params(2, before, j)), name)
            // 離した図形の寄せは、つなぎ方の番号に入らない (今は前の寄せが残る)
            val place = if (j.fit == Fit.Apart) list.getBy(2).cParam_.lcr else j.place
            same(reopened(list), c.drawing.doing(Edit.ChangeFigure(TARGET, shape, f.name, j.copy(place = place)), name), name)
        }
    }

    @Test
    fun addingATriangle() {
        for (c in chains()) for (parent in 1..3) for (code in 1..10) for (by in listOf(0f, -0.5f)) {
            val j = jointOf(ItemId(parent), code)
            if (c.drawing.figures.any { it.joint?.parent == j.parent && it.joint!!.side == j.side }) continue
            val shape = Triangle(edgeOf(c.drawing.shapeOf(j.parent)!!, j.side) + by, 4f, 4f)
            val list = listOf(c.drawing)
            val name = "${c.name} + $parent $code $by"
            val p = list.getBy(parent)
            val added = OldTriangle(p, InputParameter("4", "", 4, shape.a, shape.b, shape.c, parent, code))
            added.angleInLocal_ = p.angleInLocal_
            list.add(added, true)
            val now = c.drawing.doing(Edit.AddFigure(shape, "4", j), name)
            same(reopened(list), now, name)
            list.remove(4)
            same(reopened(list), now.doing(Edit.RemoveFigure(ItemId(4))), "$name 消す")
        }
    }

    @Test
    fun turningAndPlacingATriangle() {
        for (c in chains()) {
            for (part in listOf(false, true)) for (number in 1..3) {
                val list = listOf(c.drawing)
                val f = c.drawing.figures[number - 1]
                val apart = part && f.joint?.fit == Fit.Apart
                // 今は、離した図形より後の番号を、つながっていなくても全部回す
                if (apart && number == 2 && c.drawing.figures[2].joint!!.parent == ROOT) continue
                list.rotate(PointXY(0f, 0f), 30f, number, part)
                same(list, c.drawing.doing(if (apart) Edit.TurnPart(f.id, 30f) else Edit.TurnAll(30f)), "${c.name} 回す $number $part")
            }
            for (number in 2..3) {
                val list = listOf(c.drawing)
                list.lastTapNumber = number
                val moved = list.rotateCurrentTriLCR()
                val e = edit(c.drawing, Edit.NextPlace(ItemId(number)))
                val name = "${c.name} 寄せ $number"
                if (moved == null) assertEquals(EditResult.Refused(Refusal.BadSide), e, name)
                else same(list, assertIs<EditResult.Done>(e, name).drawing, name)
            }
        }
    }

    // ---- 台形と、台形の先 ----

    private class Before(val doc: CsvCodec.CsvDoc) {
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        fun places() = (1..list.size() + mixed.size).map { MixedEdit.shapeAt(it, list, mixed)!!.vertices() }
    }

    private fun same(before: Before, d: Drawing, name: String) {
        val now = solve(d)
        val places = before.places()
        assertEquals(places.size, now.shapes.size, name)
        for ((id, s) in now.shapes) assertTrue(samePlace(places[s.mynumber - 1], s.vertices(), 0.02), "$name $id\n前 ${places[s.mynumber - 1]}\n今 ${s.vertices()}")
    }

    private fun lineOf(s: Shape, name: String, parent: Int, code: Int) = when (s) {
        is Triangle -> MixedEdit.Line(s.a, s.b, s.c, name, parent, code)
        is Trapezoid -> MixedEdit.Line(s.near, s.length, s.far, name, parent, code)
    }

    private fun compare(d: Drawing, was: MixedEdit.Outcome, now: EditResult, before: Before, name: String, counts: MutableMap<String, Int>) {
        val doc = was.doc
        if (doc == null || now is EditResult.Refused) {
            assertTrue(doc == null && now is EditResult.Refused, "$name 前 ${was.error} 今 $now")
            counts["断る"] = (counts["断る"] ?: 0) + 1
            return
        }
        same(Before(CsvCodec.bake(before.list, doc)), (now as EditResult.Done).drawing, name)
        counts["同じ"] = (counts["同じ"] ?: 0) + 1
    }

    @Test
    fun changingWhatHangsOnATrapezoid() {
        val counts = mutableMapOf<String, Int>()
        for (c in cases) if (c.hole == null) {
            val d = c.drawing
            val numbers = solve(d)
            val before = Before(DrawingFile.write(d))
            same(before, d, "${c.name} 直す前")
            for (f in d.figures) {
                val number = numbers.numberOf(f.id)!!
                if (number <= before.list.size()) continue
                val shape = before.mixed.numbered(number)!!
                val name = "${c.name} ${f.id}"
                compare(d, MixedEdit.turn(before.doc, before.list, number), edit(d, Edit.SwapWidthAndLength(f.id)), before, "$name 入れ替え", counts)
                compare(d, MixedEdit.reverse(before.doc, before.list, number), edit(d, Edit.ReverseDirection(f.id)), before, "$name 逆", counts)
                if (f.id != ROOT) compare(d, MixedEdit.remove(before.doc, before.list, number), edit(d, Edit.RemoveFigure(f.id)), before, "$name 消す", counts)
                val parent = f.joint?.let { numbers.numberOf(it.parent)!! } ?: 0
                val listed = f.joint != null && !f.isTrapezoid && !d.figure(f.joint!!.parent).isTrapezoid
                for (k in 0..2) for (by in listOf(0f, 0.25f, -0.25f)) {
                    // 三角形どうしは、台形の先でも、親の辺が一緒に変わる方にそろえた
                    if (listed && k == 0 && f.joint!!.fit == Fit.Shared) continue
                    val s = when (val s = d.shapeOf(f.id)!!) {
                        is Triangle -> when (k) { 0 -> s.copy(a = s.a + by); 1 -> s.copy(b = s.b + by); else -> s.copy(c = s.c + by) }
                        is Trapezoid -> when (k) { 0 -> s.copy(near = s.near + by); 1 -> s.copy(far = s.far + by); else -> s.copy(length = s.length + by) }
                    }
                    val line = lineOf(s, f.name, parent, MixedEdit.codeOf(shape))
                    compare(d, MixedEdit.replace(before.doc, before.list, number, line), edit(d, Edit.ChangeFigure(f.id, s, f.name, f.joint)), before, "$name $k $by", counts)
                }
            }
        }
        assertTrue(counts.getValue("同じ") > 5000 && counts.getValue("断る") > 500, "$counts")
    }

    @Test
    fun addingOnEveryEdge() {
        val counts = mutableMapOf<String, Int>()
        for (c in cases) if (c.hole == null) {
            val d = c.drawing
            val numbers = solve(d)
            val before = Before(DrawingFile.write(d))
            for (p in d.figures) for (code in 1..MixedEdit.CODE_D) for (kind in listOf("三角形", "台形", "浅い台形")) for (by in listOf(0f, 0.5f)) {
                val side = MixedEdit.sideOf(code)
                val parent = numbers.numberOf(p.id)!!
                if (kind == "三角形" && !p.isTrapezoid) continue // 一覧の側で足す
                if (side == (p.ownSide)) continue // 親に付いている辺
                if (d.figures.any { it.joint?.parent == p.id && it.joint!!.side == side }) continue
                val edge = MixedEdit.edgeLength(numbers.shapes.getValue(p.id), side) ?: 3f
                val a = edge + by
                val align = (d.shapeOf(p.id) as? Trapezoid)?.align ?: 1 // 今は、足す側で決めている
                val shape = when (kind) { "三角形" -> Triangle(a, 5f, 5f); "台形" -> Trapezoid(a, 4f, 9f, align); else -> Trapezoid(a, a, 1.5f, align) }
                val j = if (code == MixedEdit.CODE_D) Joint(p.id, 3) else jointOf(p.id, code).let { if (kind == "三角形") it.copy(place = 2 - it.place) else it } // 台形に付く三角形は、番号の寄せが左右逆
                compare(d, MixedEdit.add(before.doc, before.list, kind != "三角形", lineOf(shape, "枝", parent, code)),
                    edit(d, Edit.AddFigure(shape, "枝", j)), before, "${c.name} + ${p.id} $code $kind $by", counts)
            }
        }
        assertTrue(counts.getValue("同じ") > 5000 && counts.getValue("断る") > 500, "$counts")
    }

    @Test
    fun aTrapezoidFollowsTheTriangleItHangsOn() {
        for (c in cases) if (c.hole == null && c.drawing.shapeOf(ROOT) is Triangle) for (by in listOf(0.25f, -0.25f)) for (k in 1..2) {
            val d = c.drawing
            val s = (d.shapeOf(ROOT) as Triangle).let { if (k == 1) it.copy(b = it.b + by) else it.copy(c = it.c + by) }
            val doc = DrawingFile.write(d)
            val list = CsvCodec.build(doc)
            assertTrue(list.resetFromParam(d.figure(ROOT).params(1, s)))
            val before = Before(CsvCodec.bake(list, MixedEdit.followParents(CsvCodec.bake(list, doc), list)))
            same(before, d.doing(Edit.ChangeFigure(ROOT, s, "親", null)), "${c.name} $k $by")
        }
    }
}
