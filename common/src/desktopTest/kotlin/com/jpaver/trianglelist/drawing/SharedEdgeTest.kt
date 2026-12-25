package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.drawing.Joint.Fit
import com.jpaver.trianglelist.drawing.Shape.Trapezoid
import com.jpaver.trianglelist.drawing.Shape.Triangle
import com.jpaver.trianglelist.editmodel.CycleShape
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 共有する辺の長さは親だけが持つ (ADR 0013 決定 7)。 */
class SharedEdgeTest {
    private fun read(csv: String) = DrawingFile.read(CsvCodec.parse(csv))
    private fun text(d: Drawing) = CsvCodec.serialize(DrawingFile.write(d))
    private fun rows(d: Drawing) = DrawingFile.write(d).figureRows.map { it.chunks }

    // ---- 図にならない行 ----

    /** 閉じない行・A を親から取る行は、親が変わると図になる。それでも図にならない行のまま、値も残る。 */
    @Test
    fun anUnusableRowStaysUnusableWhateverItsParentBecomes() {
        val bad = mapOf(
            "閉じない" to "3,1,2,9,2,1,E", "A を取ると閉じない" to "3,0,1,1.2,2,1,E", "長い行" to "3,1,2,9,2,1,E,0,0,false,4,0,0,0,1,1,1,1,0,2,false,false,0,0,0,0,0,false,予備",
            "読めない" to "3,x,2,3,2,1,E", "知らない接続" to "3,3,3,3,2,77,E",
        )
        val shapes = listOf(Trapezoid(5f, 4f, 4f), Trapezoid(3f, 3f, 5f, ownSide = 1), Triangle(5f, 1.2f, 4.3f), Triangle(5f, 3f, 3f))
        for ((name, row) in bad) for (shape in shapes) for (childOfBad in listOf(false, true)) for (after in listOf(false, true)) {
            var csv = "1,6,5,4,-1,-1,A\n2,4,3,3,1,2,D\n$row\n"
            if (childOfBad) csv += "4,2,2,2,3,1,F\n"
            if (after) csv += "${if (childOfBad) 5 else 4},5,4,4,1,1,G\n"
            val before = read(csv)
            val label = "$name $shape $childOfBad $after"
            val unusable = before.figures.filter { it.form is Form.Unusable }
            assertEquals(if (childOfBad) 2 else 1, unusable.size, label)
            val d = before.doing(Edit.ChangeFigure(ItemId(2), shape, "", Joint(ItemId(1), if (shape is Triangle) 2 else if (after) 2 else 1)), label)
            assertEquals(unusable, d.figures.filter { it.form is Form.Unusable }, label)
            val solved = solve(d)
            assertEquals(d.figures.filter { it.usable }.map { it.id }, solved.shapes.keys.toList(), label)
            val again = read(text(d))
            assertEquals(d, again, label)
            assertEquals(text(d), text(again), label)
            // 元に戻せば、行も元のまま
            val back = d.doing(Edit.ChangeFigure(ItemId(2), Triangle(4f, 3f, 3f), "D", before.figures[1].joint), label)
            assertEquals(rows(before)[2], rows(back)[2], label)
        }
    }

    // ---- ファイルで長さがずれている図形 ----

    private val parents = mapOf(
        "三角形" to "1,6.0,5.0,4.0,-1,-1", "台形" to "Rectangle,1,5.0,6.0,4.0,-1,0,1,0,0",
        "台形の先の三角形" to "Rectangle,1,5.0,6.0,4.0,-1,0,1,0,0\n2,4.0,5.0,3.0,1,2",
        "短い台形" to "Rectangle,1,0.5,6.0,4.0,-1,0,0,0,0",
    )

    /** 書いてある長さが親の辺と違っても、読んだだけでは図も、書き戻す長さも変わらない。 */
    @Test
    fun aLengthThatDiffersFromTheParentIsKept() {
        val seen = mutableMapOf<String, Int>()
        for ((name, parent) in parents) for (side in 1..(if (parent.lines().last().startsWith("R")) 3 else 2)) for (by in listOf(0f, 0.00005f, 0.003f, 0.5f, -0.5f)) for (place in 0..2)
            for (kind in listOf("三角形", "三角形 完全", "台形", "左横腹", "右横腹")) for (child in listOf(false, true)) {
                val n = parent.lines().size
                val top = read(parent)
                val edge = top.shapeOf(ItemId(n))!!.edge(side)!!
                val own = edge + by
                val row = when (kind) {
                    "三角形" -> "${n + 1},$own,4.0,4.5,$n,$side,E"
                    "三角形 完全" -> "${n + 1},$own,4.0,4.5,$n,$side,E,0,0,false,4,0,0,0,3,1,1,$side,0,$place,false,false,0,0,0,0,0,false"
                    "台形" -> "Rectangle,${n + 1},3.0,$own,2.0,$n,$side,$place,0,0,E"
                    else -> "Rectangle,${n + 1},$own,3.0,1.2,$n,$side,$place,0,0,E,,,,,,,,,,${if (kind == "左横腹") 1 else 3}"
                }
                val csv = "$parent\n$row\n" + if (child) "${n + 2},${if (kind.startsWith("三")) 4.5 else 2.0},3.0,3.5,${n + 1},2,F\n" else ""
                val label = "$name 辺$side $by 寄せ$place $kind 先$child"
                val doc = CsvCodec.parse(csv)
                val d = read(csv)
                val f = d.figures[n]
                // 今のアプリと同じ所に同じ形
                val list = CsvCodec.build(doc)
                val was = (list.trilist + com.jpaver.trianglelist.datamanager.MixedShapes.of(doc, list).all).sortedBy { it.mynumber }
                val now = solve(d).shapes.values.sortedBy { it.mynumber }
                fun same(a: List<CycleShape>, b: List<CycleShape>) = a.size == b.size && a.zip(b).all { (s, t) -> s.vertices().zip(t.vertices()).all { (p, q) -> near(p, q, 1e-3) } && abs(s.getArea() - t.getArea()) < 1e-3 }
                assertTrue(same(was, now), "$label\n${was.map { it.vertices() }}\n${now.map { it.vertices() }}")
                // 図面の値も、描かれている長さ
                if (!f.usable) {
                    assertEquals(doc.figureRows[n].chunks, rows(d)[n], label)
                    assertEquals(d, read(text(d)), label)
                    continue
                }
                val shape = solve(d).shapes.getValue(f.id)
                // 閉じない三角形では頂点の計算前に戻るため、構築時の A を読む
                val attached = if (shape is com.jpaver.trianglelist.editmodel.Triangle) shape.lengthA_.toDouble() else shape.getLine(f.ownSide).length
                assertTrue(abs(d.shapeOf(f.id)!!.attached - attached) < 1e-3, "$label ${d.shapeOf(f.id)} ${shape.getLine(f.ownSide).length}")
                val lengths = if (kind.startsWith("三")) 1..3 else 2..4
                for ((a, b) in doc.figureRows.zip(rows(d))) if (a.chunks[0] == doc.figureRows[n].chunks[0]) for (i in lengths)
                    assertTrue(abs(a.chunks[i].toFloat() - b[i].toFloat()) <= 1e-4f, "$label $a $b")
                assertEquals(d, read(text(d)), label)
                assertEquals(text(d), text(read(text(d))), label)
                assertEquals(EditResult.Done(d), edit(d, Edit.ChangeFigure(f.id, d.shapeOf(f.id)!!, f.name, f.joint)), label)
                seen.merge("${f.form::class.simpleName} ${f.joint!!.fit}", 1, Int::plus)
                // 親の長さを変えても、開き直して同じ
                val p = d.figures[n - 1]
                for (more in listOf(0.5f, by, 0.0001f)) {
                    val s = when (val s = d.shapeOf(p.id)!!) { is Triangle -> s.copy(b = s.b + more, c = s.c + more); is Trapezoid -> s.copy(far = s.far + more, length = s.length + more) }
                    val e = edit(d, Edit.ChangeFigure(p.id, s, p.name, p.joint)) as? EditResult.Done ?: continue
                    assertEquals(e.drawing, read(text(e.drawing)), "$label 親 $more")
                }
            }
        println(seen)
        assertTrue(seen.getValue("Shared Shared") > 100 && seen.getValue("Own Loose") > 100, "$seen")
    }

    // ---- 寄せ ----

    /** 親と子がどの種類でも、寄せの 0 は親の辺の始点の側、2 は終点の側。 */
    @Test
    fun placeMeansTheSameForEveryFigure() {
        val roots = listOf(listOf(Triangle(6f, 5f, 4f)), listOf(Trapezoid(6f, 5f, 4f)), listOf(Trapezoid(6f, 5f, 4f), Triangle(5f, 5f, 4f)), listOf(Triangle(6f, 5f, 4f), Trapezoid(4f, 5f, 4f)))
        for (chain in roots) for (kind in kinds) for (fit in listOf(Fit.Stepped, Fit.Apart)) for (place in 0..2) for (side in 1..(if (chain.last() is Triangle) 2 else 3)) {
            var d = Drawing(angle = 25f)
            for (s in chain) d = d.doing(Edit.AddFigure(s, "", if (d.figures.isEmpty()) null else Joint(ItemId(1), 2)))
            val parent = d.figures.last().id
            d = d.doing(Edit.AddFigure(attachedShape(kind, 2.5f), "", Joint(parent, side, fit, place)))
            for (x in listOf(d, read(text(d)))) {
                val f = x.figures.last()
                assertEquals(place, f.joint!!.place)
                val edge = solve(x).shapes.getValue(parent).getLine(side)
                val own = solve(x).shapes.getValue(f.id).getLine(f.ownSide)
                val along = edge.left.vectorTo(edge.right).normalize()
                fun at(p: com.example.trilib.PointXY) = edge.left.vectorTo(p).innerProduct(along)
                val (a, b) = listOf(at(own.left), at(own.right)).sorted()
                val gap = edge.length - (b - a)
                assertEquals(gap * place / 2, a, 0.002, "$chain $kind $fit $place $side")
            }
        }
    }

    // ---- 枝分かれ ----

    /** 1 の B に 2、C に 3、その先に 4 と控除。1 か 2 か 3 の長さを変えると、写す手間なしに全部が付いてくる。 */
    @Test
    fun branchesFollowTheirParents() {
        var done = 0
        var refused = 0
        for (root in roots) for (second in kinds) for (third in kinds) for (fourth in kinds) for (on in 2..3) for (angle in listOf(0f, 40f)) {
            var d = Drawing(angle = angle).doing(Edit.AddFigure(root))
            fun add(kind: String, parent: Int, side: Int) {
                val edge = d.shapeOf(ItemId(parent))!!.edge(side)!!
                d = d.doing(Edit.AddFigure(if (kind == "三角形") Triangle(edge, edge * 0.8f, edge * 0.9f) else attachedShape(kind, edge), "$kind", Joint(ItemId(parent), side)))
            }
            add(second, 1, 1); add(third, 1, 2); add(fourth, on, 2)
            for (id in 1..4) solve(d).shapes.getValue(ItemId(id)).let { inside(it) }.let { d = d.doing(Edit.AddDeduction("桝$id", Hole.Circle(0.2f), Point(it.x, it.y))) }
            assertTrue(d.figures.drop(1).all { it.form is Form.Shared })
            for (id in 1..3) for (k in 1..2) for (by in listOf(0.3f, -0.3f)) {
                val f = d.figure(ItemId(id))
                val s = when (val s = d.shapeOf(f.id)!!) { is Triangle -> if (k == 1) s.copy(b = s.b + by) else s.copy(c = s.c + by); is Trapezoid -> if (k == 1 && f.ownSide == 0) s.copy(length = s.length + by) else s.copy(far = s.far + by) }
                val label = "$root $second $third $fourth/$on $angle $id $k $by"
                val result = edit(d, Edit.ChangeFigure(f.id, s, f.name, f.joint))
                if (result is EditResult.Refused) { refused++; assertTrue(result.reason == Refusal.NotATriangle || result.reason == Refusal.BadSize, label); continue }
                val now = assertIs<EditResult.Done>(result).drawing
                done++
                // 直した図形のほかは、持っている値が 1 つも変わらない
                assertEquals(d.figures.filter { it.id != f.id }, now.figures.filter { it.id != f.id }, label)
                val shapes = solve(now).shapes
                for (c in now.figures.drop(1)) if (c.form is Form.Shared) {
                    val edge = shapes.getValue(c.joint!!.parent).getLine(c.joint!!.side)
                    val own = shapes.getValue(c.id).getLine(c.ownSide)
                    assertTrue(samePlace(listOf(edge.left, edge.right), listOf(own.left, own.right)), "$label ${c.id}")
                    assertTrue(abs(now.shapeOf(c.id)!!.attached - own.length) < 1e-3, "$label ${c.id}")
                }
                for ((a, b) in d.deductions.zip(now.deductions)) if (a.seat.on == b.seat.on) assertEquals(a.seat.at, b.seat.at, label)
                val again = read(text(now))
                assertEquals(now.figures.map { it.form }, again.figures.map { it.form }, label)
                assertEquals(solve(now).area, solve(again).area, label)
            }
        }
        println("$done 通り、断る $refused")
        assertTrue(done > 1500, "$done")
    }
}
