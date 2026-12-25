package com.jpaver.trianglelist.drawing

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.drawing.Joint.Fit
import com.jpaver.trianglelist.drawing.Shape.Trapezoid
import com.jpaver.trianglelist.drawing.Shape.Triangle
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.flagOn
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

internal val ROOT = ItemId(1)
internal val TARGET = ItemId(2)

internal fun Drawing.doing(e: Edit, name: String = ""): Drawing = assertIs<EditResult.Done>(edit(this, e), "$name $e").drawing
/** 親の印を [ids] で付け替えたもの。 */
internal fun Form.under(ids: Map<ItemId, ItemId>): Form = when (this) {
    is Form.Alone -> this
    is Form.Shared -> copy(parent = ids.getValue(parent))
    is Form.Own -> copy(parent = ids.getValue(parent))
    is Form.Unusable -> copy(parent = parent?.let(ids::getValue))
}

internal fun Drawing.figure(id: ItemId) = figures.first { it.id == id }
internal fun Drawing.deduction(id: ItemId) = deductions.first { it.id == id }

/** 図形の種類 × 親の種類 × 辺 × つなぎ方 × 寄せ × 先の図形 × 控除 × 向きを、全部並べたもの。 */
internal class Case(val name: String, val drawing: Drawing, val next: ItemId?, val hole: ItemId?, val free: ItemId?)

internal val kinds = listOf("三角形", "台形", "左横腹", "右横腹")
internal fun attachedShape(kind: String, a: Float): Shape = when (kind) {
    "三角形" -> Triangle(a, 4f, 4.5f)
    "台形" -> Trapezoid(a, a, 7f)
    else -> Trapezoid(3f, 3f, a, ownSide = if (kind == "左横腹") 1 else 3)
}

internal val roots = listOf(Triangle(6f, 5f, 4f), Trapezoid(6f, 5f, 4f, align = 0))
internal fun edgeOf(root: Shape, side: Int): Float = when (root) {
    is Triangle -> if (side == 1) root.b else root.c
    is Trapezoid -> if (side == 2) root.far else if (side == 1) root.length else kotlin.math.hypot(1f, 4f) // 左にそろえた台形
}

internal val joints = listOf(Fit.Shared to 2) + listOf(Fit.Stepped, Fit.Apart).flatMap { f -> (0..2).map { f to it } }

internal val cases: List<Case> by lazy { build().toList() }

/** 向きや控除が関わらない確かめに使う分。 */
internal val plain get() = cases.filter { it.hole == null && it.drawing.angle == 0f }

private fun build(): Sequence<Case> = sequence {
    for (root in roots) for (side in 1..(if (root is Triangle) 2 else 3)) for ((fit, place) in joints) for (kind in kinds)
        for (next in listOf("無し", "三角形", "台形", "離した三角形")) for (holes in listOf(false, true)) for (angle in listOf(0f, 40f)) {
            val edge = edgeOf(root, side)
            val a = if (fit == Fit.Shared) edge else 3.5f
            var d = Drawing(angle = angle).doing(Edit.AddFigure(root, "親"))
            d = d.doing(Edit.AddFigure(attachedShape(kind, a), "本体", Joint(ROOT, side, fit, place)))
            val target = d.shapeOf(TARGET)!!
            if (next != "無し") {
                // どの向きの台形でも空いている、先の辺
                val e = if (target is Triangle) target.c else (target as Trapezoid).far
                val apart = next == "離した三角形"
                d = d.doing(Edit.AddFigure(
                    if (next == "台形") Trapezoid(e, 2f, 5f) else Triangle(if (apart) 2.5f else e, 4f, 4f), "先",
                    Joint(TARGET, 2, if (apart) Fit.Apart else Fit.Shared),
                ))
            }
            val third = if (next == "無し") null else ItemId(3)
            var hole: ItemId? = null
            var free: ItemId? = null
            if (holes) {
                val c = inside(solve(d).shapes.getValue(TARGET))
                hole = ItemId(d.nextId)
                d = d.doing(Edit.AddDeduction("人孔", Hole.Box(0.6f, 0.4f), Point(c.x, c.y)))
                free = ItemId(d.nextId)
                d = d.doing(Edit.AddDeduction("桝", Hole.Circle(0.5f), Point(300.0, 200.0)))
            }
            yield(Case("親${root::class.simpleName} 辺$side $fit$place $kind 先=$next 控除=$holes 向き$angle", d, third, hole, free))
        }
}

/** 図形の中の、どの辺からも同じ距離ではない点。 */
internal fun inside(s: CycleShape): PointXY = s.centroid().let { c -> s.vertices()[0].let { v -> PointXY(c.x * 0.8 + v.x * 0.2, c.y * 0.8 + v.y * 0.2) } }

internal fun outline(d: Drawing): Map<ItemId, List<PointXY>> = solve(d).shapes.mapValues { (_, s) -> s.vertices().map { it.clone() } }
internal fun near(a: PointXY, b: PointXY, by: Double = 2e-3) = a.lengthTo(b) < by

/** 頂点の始まりは問わず、同じ形が同じ場所にあるか。 */
internal fun samePlace(a: List<PointXY>, b: List<PointXY>, by: Double = 2e-3) = a.size == b.size && a.all { p -> b.any { near(p, it, by) } }

internal fun placeOf(d: Drawing, id: ItemId): Triple<PointXY, Double, PointXY> {
    val s = solve(d)
    val shown = s.deductions.get(d.deductions.indexOfFirst { it.id == id } + 1)
    return Triple(shown.point, shown.shapeAngle, shown.pointFlag)
}

internal fun sameTurn(a: Double, b: Double) = abs(((a - b) % 360 + 540) % 360 - 180) < 0.01

class EditTest {
    private fun refused(d: Drawing, e: Edit, why: Refusal, name: String) = assertEquals(EditResult.Refused(why), edit(d, e), "$name $e")

    /** どの操作の後でも成り立つこと。 */
    private fun check(before: Drawing, e: Edit, name: String): EditResult.Done {
        val copy = before.copy()
        val done = assertIs<EditResult.Done>(edit(before, e), "$name $e")
        val d = done.drawing
        val label = "$name $e"
        assertEquals(copy, before, label)
        assertEquals(done, edit(before, e), "同じ操作は同じ結果 $label")
        assertEquals(before, History(before).record(d).undo().now, label)
        val ids = d.figures.map { it.id } + d.deductions.map { it.id }
        assertEquals(ids.size, ids.toSet().size, label)
        assertTrue(ids.all { it.value < d.nextId } && d.nextId >= before.nextId, label)
        val s = solve(d)
        assertEquals(d.figures.map { it.id }.toSet(), s.shapes.keys, label)
        for ((i, f) in d.figures.withIndex()) {
            val j = f.joint ?: continue
            val p = d.figures.indexOfFirst { it.id == j.parent }
            assertTrue(p in 0 until i, label)
            if (j.fit != Fit.Shared) continue
            // 親の辺をそのまま使う図形は、いつも親の辺にぴったり載る
            val edge = s.shapes.getValue(j.parent).getLine(j.side)
            val own = s.shapes.getValue(f.id).getLine(f.ownSide)
            assertTrue(samePlace(listOf(edge.left, edge.right), listOf(own.left, own.right)), "${f.id} $label")
        }
        for (h in d.deductions) h.seat.on?.let { on -> assertTrue(d.figures.any { it.id == on }, label) }
        reopens(d, label)
        return done
    }

    /** 保存して開き直しても同じ図面。印は振り直し、番号の付け方はファイルに残らない。 */
    private fun reopens(d: Drawing, label: String) {
        val again = DrawingFile.read(CsvCodec.parse(CsvCodec.serialize(DrawingFile.write(d))))
        val ids = (d.figures.map { it.id } + d.deductions.map { it.id }).withIndex().associate { (i, id) -> id to ItemId(i + 1) }
        fun Point.same(o: Point?) = o != null && abs(x - o.x) < 1e-6 && abs(y - o.y) < 1e-6
        assertEquals(d.figures.map { f -> f.copy(id = ids.getValue(f.id), form = f.form.under(ids), number = null, turn = 0f) },
            again.figures.map { it.copy(number = null, turn = 0f) }, "開き直す $label")
        for ((a, b) in d.figures.zip(again.figures)) {
            assertTrue(a.number?.same(b.number) ?: (b.number == null) && abs(a.turn - b.turn) < 1e-3, "開き直す $a $b $label")
        }
        assertEquals(d.copy(figures = listOf(), deductions = listOf(), nextId = 0, numbering = Numbering()), again.copy(figures = listOf(), deductions = listOf(), nextId = 0), label)
        val blank = Seat(null, Point(0.0, 0.0))
        assertEquals(d.deductions.map { it.copy(id = ids.getValue(it.id), seat = blank.copy(on = ids[it.seat.on])) }, again.deductions.map { it.copy(seat = blank.copy(on = it.seat.on)) }, "開き直す $label")
        for ((a, b) in d.deductions.zip(again.deductions)) {
            val (s, t) = a.seat to b.seat
            assertTrue(s.at.same(t.at) && sameTurn(s.turn, t.turn) && (s.flag?.same(t.flag) ?: (t.flag == null)), "開き直す $s $t $label")
        }
    }

    private fun changeOf(d: Drawing, id: ItemId, shape: Shape = d.shapeOf(id)!!, joint: Joint? = d.figure(id).joint, name: String = d.figure(id).name) =
        Edit.ChangeFigure(id, shape, name, joint)

    @Test
    fun changingNothingChangesNothing() {
        for (c in cases) for (f in c.drawing.figures) {
            assertEquals(c.drawing, check(c.drawing, changeOf(c.drawing, f.id), c.name).drawing, c.name)
            val named = check(c.drawing, changeOf(c.drawing, f.id, name = "改"), c.name).drawing
            assertEquals(c.drawing.copy(figures = c.drawing.figures.map { if (it.id == f.id) it.copy(name = "改") else it }), named, c.name)
        }
    }

    /** 図形のどの長さを変えても: 打った値になり、先の図形が追い、控除は図形の中の同じ場所にある。 */
    @Test
    fun everyLengthCanBeChanged() {
        var n = 0
        for (c in cases) for (f in c.drawing.figures) for (k in 0..2) for (by in listOf(0.25f, -0.25f)) {
            val d = c.drawing
            val shape = when (val s = c.drawing.shapeOf(f.id)!!) {
                is Triangle -> when (k) { 0 -> s.copy(a = s.a + by); 1 -> s.copy(b = s.b + by); else -> s.copy(c = s.c + by) }
                is Trapezoid -> when (k) { 0 -> s.copy(near = s.near + by); 1 -> s.copy(far = s.far + by); else -> s.copy(length = s.length + by) }
            }
            val name = "${c.name} ${f.id} $k $by"
            val done = check(d, changeOf(d, f.id, shape), name)
            val g = done.drawing.figure(f.id)
            // 斜めの横腹が 6 mm 足らず変わる直しは、延長の方を親の辺に合わせる
            if (shape is Trapezoid && shape.ownSide != 0) assertTrue((done.drawing.shapeOf(f.id) as Trapezoid).let { it.copy(length = shape.length) == shape && abs(it.length - shape.length) < 0.006f }, name)
            else assertEquals(shape, done.drawing.shapeOf(f.id), name)
            val parent = f.joint?.let { d.figure(it.parent) }
            // 親の辺に載る長さを変えた時だけ、つなぎ方が変わる
            val attached = when (shape) {
                is Triangle -> k == 0
                is Trapezoid -> if (shape.ownSide == 0) k == 0 else k == 2 || attachedChanged(shape, d.shapeOf(f.id) as Trapezoid)
            }
            val pushed = attached && f.joint?.fit == Fit.Shared && shape is Triangle && parent?.isTrapezoid == false
            if (attached && f.joint?.fit == Fit.Shared && !pushed) assertEquals(f.joint!!.copy(fit = Fit.Stepped, place = 1), g.joint, name)
            else assertEquals(f.joint, g.joint, name)
            if (pushed) assertEquals(shape.a, edgeOf(done.drawing.shapeOf(parent!!.id)!!, f.joint!!.side), name)
            else if (parent != null) assertEquals(parent, done.drawing.figure(parent.id), name)
            settled(d, done, name)
            n++
        }
        assertTrue(n > 5000, "$n")
    }

    /** 付いていた図形の中に残る控除は何も変わらない。外へ出た物は知らされ、別の図形に付いても図面の同じ場所にある。 */
    private fun settled(before: Drawing, done: EditResult.Done, name: String) {
        val after = solve(done.drawing)
        assertEquals(before.deductions.map { it.id }, done.drawing.deductions.map { it.id }, name)
        for (h in before.deductions) {
            val now = done.drawing.deduction(h.id)
            assertEquals(h, now.copy(seat = h.seat), name)
            val on = h.seat.on
            if (on == null) { assertEquals(h, now, name); continue }
            val shape = after.shapes.getValue(on)
            val at = shape.frame().toDrawing(h.seat.at)
            val stays = shape.containsPoint(PointXY(at.x, at.y))
            assertEquals(!stays, h.id in done.outside, "$name $at")
            val other = if (stays) null else after.shapes.entries.firstOrNull { it.value.containsPoint(PointXY(at.x, at.y)) }?.key
            if (other == null) { assertEquals(h, now, name); continue }
            assertEquals(other, now.seat.on, name)
            sameHole(done.drawing.copy(deductions = before.deductions), done.drawing, h.id, name)
        }
    }

    private fun attachedChanged(a: Trapezoid, b: Trapezoid): Boolean {
        fun shift(s: Trapezoid) = when (s.align) { 1 -> (s.far - s.near) / 2; 2 -> if (s.ownSide == 1) s.far - s.near else 0f; else -> if (s.ownSide == 1) 0f else s.near - s.far }
        fun leg(s: Trapezoid) = kotlin.math.hypot(shift(s), s.length)
        return abs(leg(a) - leg(b)) >= 0.006f
    }

    @Test
    fun aDeductionLeftOutsideIsReportedAndStays() {
        for (root in roots) {
            var d = Drawing().doing(Edit.AddFigure(root))
            val f = solve(d).shapes.getValue(ROOT).frame()
            // A 辺から遠い所。小さくすると外へ出る
            val c = solve(d).shapes.getValue(ROOT).vertices().last().let { v -> solve(d).shapes.getValue(ROOT).centroid().let { PointXY(it.x * 0.2 + v.x * 0.8, it.y * 0.2 + v.y * 0.8) } }
            d = d.doing(Edit.AddDeduction("桝", Hole.Circle(0.3f), Point(c.x, c.y)))
            val seat = d.deductions.single().seat
            assertTrue(near(PointXY(f.toDrawing(seat.at).x, f.toDrawing(seat.at).y), c))
            val small = if (root is Triangle) Triangle(6f, 3.1f, 3.1f) else Trapezoid(6f, 5f, 0.5f, 0)
            val done = check(d, changeOf(d, ROOT, small), "$root")
            assertEquals(d.deductions, done.drawing.deductions)
            assertEquals(listOf(d.deductions.single().id), done.outside, "$root")
            // もう外にある物は、繰り返して知らせない
            assertEquals(emptyList(), check(done.drawing, changeOf(done.drawing, ROOT, name = "改"), "$root").outside)
        }
    }

    /** 旗が自動の控除も、付く先が変わる時は旗が図面の元の場所に残る。 */
    @Test
    fun aDeductionLeftToTheNextFigureJoinsIt() {
        var d = Drawing(angle = 30f).doing(Edit.AddFigure(Trapezoid(4f, 4f, 6f))).doing(Edit.AddFigure(Trapezoid(4f, 4f, 6f), "", Joint(ROOT, 2)))
        val s = solve(d).shapes.getValue(ROOT)
        val at = s.getLine(2).let { it.left.calcMidPoint(it.right) }.let { m -> s.centroid().let { c -> PointXY(m.x * 0.8 + c.x * 0.2 + 0.3, m.y * 0.8 + c.y * 0.2) } }
        d = d.doing(Edit.AddDeduction("桝", Hole.Box(0.4f, 0.3f), Point(at.x, at.y)))
        val id = d.deductions.single().id
        assertEquals(ROOT, d.deductions.single().seat.on)
        val done = check(d, changeOf(d, ROOT, Trapezoid(4f, 4f, 4f)), "")
        assertEquals(TARGET, done.drawing.deductions.single().seat.on)
        settled(d, done, "")
        assertEquals(listOf(id), done.outside)
        // 図面に置いた控除の所へ図形が来れば、それに付く。付いていた図形から出たのではないので知らせない
        val free = Drawing().doing(Edit.AddFigure(Trapezoid(4f, 4f, 2f))).doing(Edit.AddDeduction("桝", Hole.Box(0.4f, 0.3f), Point(-2.0, -3.0)))
        val y = if (solve(free).shapes.getValue(ROOT).centroid().y > 0) 3.0 else -3.0
        val beside = free.doing(Edit.ChangeDeduction(free.deductions.single().id, "桝", Hole.Box(0.4f, 0.3f), Point(solve(free).shapes.getValue(ROOT).centroid().x, y)))
        assertEquals(null, beside.deductions.single().seat.on)
        val grown = check(beside, changeOf(beside, ROOT, Trapezoid(4f, 4f, 6f)), "")
        assertEquals(ROOT, grown.drawing.deductions.single().seat.on)
        assertEquals(emptyList(), grown.outside)
        sameHole(beside, grown.drawing, beside.deductions.single().id, "")
    }

    @Test
    fun wrongSizesAreRefusedEverywhere() {
        val bad = listOf(0f, -0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MAX_VALUE)
        for (c in plain) for (f in c.drawing.figures) for (v in bad) for (k in 0..2) {
            val shape = when (val s = c.drawing.shapeOf(f.id)!!) {
                is Triangle -> when (k) { 0 -> s.copy(a = v); 1 -> s.copy(b = v); else -> s.copy(c = v) }
                is Trapezoid -> when (k) { 0 -> s.copy(near = v); 1 -> s.copy(far = v); else -> s.copy(length = v) }
            }
            refused(c.drawing, changeOf(c.drawing, f.id, shape), Refusal.BadSize, c.name)
            refused(c.drawing, Edit.AddFigure(shape, "", Joint(f.id, 2, Fit.Stepped)), Refusal.BadSize, c.name)
        }
        for (s in listOf(Triangle(9f, 4f, 5f), Triangle(1f, 9f, 5f), Triangle(1f, 3f, 5f)))
            for (c in plain) refused(c.drawing, changeOf(c.drawing, TARGET, s), Refusal.NotATriangle, c.name)
    }

    /** 親の辺を伸ばすと先の三角形が閉じなくなる時は、親の直しごと断る。 */
    @Test
    fun aChangeThatBreaksAFollowerIsRefused() {
        var d = Drawing().doing(Edit.AddFigure(Triangle(6f, 5f, 4f)))
        d = d.doing(Edit.AddFigure(Triangle(4f, 2f, 2.5f), "", Joint(ROOT, 2)))
        refused(d, changeOf(d, ROOT, Triangle(6f, 5f, 4.6f)), Refusal.NotATriangle, "")
        // 子の A を直して親の三角形が閉じなくなる時も
        refused(d, changeOf(d, TARGET, Triangle(12f, 9f, 9f)), Refusal.NotATriangle, "")
        // 斜めの横腹で付く台形は、辺が短くなりすぎると載らない
        var r = Drawing().doing(Edit.AddFigure(Triangle(6f, 5f, 4f)))
        r = r.doing(Edit.AddFigure(Trapezoid(6f, 3f, kotlin.math.sqrt(7f), 0, ownSide = 3), "", Joint(ROOT, 2)))
        assertEquals(Fit.Shared, r.figure(TARGET).joint!!.fit)
        refused(r, changeOf(r, ROOT, Triangle(6f, 5f, 2.9f)), Refusal.BadSize, "")
    }

    @Test
    fun wrongJointsAreRefused() {
        for (c in cases) {
            val d = c.drawing
            val t = d.figure(TARGET)
            fun change(id: ItemId, j: Joint?) = changeOf(d, id, joint = j)
            refused(d, change(TARGET, null), Refusal.BadSide, c.name)
            for (own in listOf(TARGET, c.next).filterNotNull()) refused(d, change(TARGET, Joint(own, 1)), Refusal.ParentNotBefore, c.name)
            refused(d, change(ROOT, Joint(TARGET, 1)), Refusal.ParentNotBefore, c.name)
            for (id in listOf(TARGET)) refused(d, change(id, Joint(ItemId(99), 1)), Refusal.NoSuchParent, c.name)
            for (side in listOf(-1, 0, 4) + if (d.shapeOf(ROOT) is Triangle) listOf(3) else listOf()) {
                refused(d, change(TARGET, t.joint!!.copy(side = side)), Refusal.BadSide, c.name)
                refused(d, Edit.AddFigure(d.shapeOf(TARGET)!!, "", Joint(ROOT, side)), Refusal.BadSide, c.name)
            }
            for (place in listOf(-1, 3)) refused(d, change(TARGET, t.joint!!.copy(place = place)), Refusal.BadSide, c.name)
            refused(d, Edit.AddFigure(d.shapeOf(TARGET)!!, "", null), Refusal.NoSuchParent, c.name)
            refused(d, Edit.AddFigure(d.shapeOf(TARGET)!!, "", Joint(ItemId(99), 1)), Refusal.NoSuchParent, c.name)
            // 親の辺をそのまま使う図形は、1 つの辺に 1 つだけ
            val again = Edit.AddFigure(attachedShape("台形", edgeOf(d.shapeOf(ROOT)!!, t.joint!!.side)), "", Joint(ROOT, t.joint!!.side))
            if (t.joint!!.fit == Fit.Shared) refused(d, again, Refusal.SideTaken, c.name) else check(d, again, c.name)
            val own = t.ownSide
            if (own != 0) refused(d, Edit.AddFigure(Triangle(3f, 3f, 3f), "", Joint(TARGET, own)), Refusal.SideTaken, c.name)
            for (s in listOf(Trapezoid(3f, 3f, 3f, align = 3), Trapezoid(3f, 3f, 3f, ownSide = 2)))
                refused(d, Edit.AddFigure(s, "", Joint(ROOT, 1)), Refusal.BadSide, c.name)
        }
    }

    /** つなぎ先・辺・つなぎ方をどれに替えても、図形の種類を替えても、控除は図形の中の同じ場所のまま。 */
    @Test
    fun everyJointCanBecomeEveryOther() {
        var n = 0
        for (c in cases) if (c.drawing.angle == 0f) {
            val d = c.drawing
            val root = d.shapeOf(ROOT)!!
            for (side in 1..(if (root is Triangle) 2 else 3)) for ((fit, place) in joints) for (kind in kinds) {
                val shape = attachedShape(kind, if (fit == Fit.Shared) edgeOf(root, side) else 3.5f)
                val edit = changeOf(d, TARGET, shape, Joint(ROOT, side, fit, place))
                val done = check(d, edit, c.name)
                val now = done.drawing
                assertEquals(Joint(ROOT, side, fit, place), now.figure(TARGET).joint, c.name)
                settled(d, done, "${c.name} → $side $fit$place $kind")
                assertEquals(d.figure(ROOT), now.figure(ROOT), c.name)
                n++
            }
        }
        assertTrue(n > 10000, "$n")
    }

    /** 親か辺だけを替えて長さを打ち替えなければ、親の辺は変えずに、動かした図形が新しい辺に合う。打ち替えた時は今の動き。 */
    @Test
    fun movingToAnotherEdgeFitsThatEdge() {
        var n = 0
        for (root in roots) for (from in 1..(if (root is Triangle) 2 else 3)) for (to in 1..(if (root is Triangle) 2 else 3)) for (fit in Fit.entries)
            for (kind in kinds) for (other in listOf(false, true)) for (typed in listOf(0f, 0.004f, 0.3f)) {
                val a = if (fit == Fit.Shared) edgeOf(root, from) else 3.5f
                // 2 番は別の親にする三角形
                var d = Drawing(angle = 20f).doing(Edit.AddFigure(root)).doing(Edit.AddFigure(Triangle(2.5f, 4.2f, 3.7f), "", Joint(ROOT, if (from == 1) 2 else 1, Fit.Stepped)))
                d = d.doing(Edit.AddFigure(attachedShape(kind, a), "", Joint(ROOT, from, fit)))
                val id = ItemId(3)
                val parent = if (other) TARGET else ROOT
                if (!other && from == to || other && to == 3) continue
                val joint = Joint(parent, to)
                val shape = attachedShape(kind, a + typed)
                val name = "$root $from → $parent $to $fit $kind $typed"
                val edge = edgeOf(d.shapeOf(parent)!!, to)
                val now = check(d, changeOf(d, id, shape, joint), name).drawing
                val f = now.figure(id)
                if (typed < 0.006f || abs(a + typed - edge) < 0.006f) {
                    val fitted = when (shape) {
                        is Triangle -> shape.copy(a = edge)
                        is Trapezoid -> if (shape.ownSide == 0) shape.copy(near = edge) else shape.copy(length = edge)
                    }
                    assertEquals(joint to fitted, f.joint to now.shapeOf(id), name)
                    assertEquals(d.figure(parent), now.figure(parent), name)
                } else if (kind == "三角形" && d.shapeOf(parent) is Triangle) {
                    assertEquals(joint to shape, f.joint to now.shapeOf(id), name)
                    assertEquals(a + typed, edgeOf(now.shapeOf(parent)!!, to), name)
                } else assertEquals(Joint(parent, to, Fit.Stepped, 1) to shape, f.joint to now.shapeOf(id), name)
                n++
            }
        assertTrue(n > 500, "$n")
        // 合わせると閉じなくなる時は断る
        val d = Drawing().doing(Edit.AddFigure(Triangle(6f, 5f, 2f))).doing(Edit.AddFigure(Triangle(2f, 1.5f, 1.5f), "", Joint(ROOT, 2)))
        refused(d, changeOf(d, TARGET, joint = Joint(ROOT, 1)), Refusal.NotATriangle, "")
    }

    /** 左右の横腹から同じ距離に置いた控除の自動の旗は、図面をどう回しても、図形の中の同じ場所にある。 */
    @Test
    fun theFlagStaysOnTheSameSideAllTheWayRound() {
        for (far in listOf(4f, 3f, 5.5f)) for (hung in listOf(false, true)) for (along in listOf(0.25, 0.5, 0.8)) for (aside in listOf(0.0, 0.0004, -0.0004, 0.3, -0.3)) {
            var d = Drawing().doing(Edit.AddFigure(Trapezoid(4f, 4f, 6f)))
            if (hung) d = d.doing(Edit.AddFigure(Trapezoid(4f, far, 5f), "", Joint(ROOT, 2)))
            else d = d.doing(changeOf(d, ROOT, Trapezoid(4f, far, 5f)))
            val s = solve(d).shapes.getValue(d.figures.last().id)
            val (a, c) = s.getLine(0) to s.getLine(2)
            val from = a.left.calcMidPoint(a.right)
            val to = c.left.calcMidPoint(c.right)
            val across = a.left.vectorTo(a.right).normalize().scale(aside)
            val at = PointXY(from.x + (to.x - from.x) * along + across.x, from.y + (to.y - from.y) * along + across.y)
            d = d.doing(Edit.AddDeduction("桝", Hole.Box(0.4f, 0.3f), Point(at.x, at.y)))
            val id = d.deductions.single().id
            fun flag(x: Drawing) = placeOf(x, id).third.let { solve(x).frameOf(d.deductions.single().seat.on).toLocal(Point(it.x, -it.y)) }
            val first = flag(d)
            if (abs(aside) < 0.001) {
                val leg = s.getLine(1)
                val old = PointXY(at.x, at.y).mirroredAndScaledPoint(leg.left, leg.right, 1.0)
                assertTrue(near(old, placeOf(d, id).third.let { PointXY(it.x, -it.y) }), "番号の小さい辺 $far $hung $along $aside")
            }
            for (k in 1..72) {
                d = d.doing(Edit.TurnAll(5f))
                val now = flag(d)
                assertTrue(abs(now.x - first.x) < 2e-3 && abs(now.y - first.y) < 2e-3, "$far $hung $along $aside ${k * 5} 度 $first $now")
            }
        }
    }

    @Test
    fun onlyFiguresWithoutFollowersCanBeRemoved() {
        for (c in cases) {
            val d = c.drawing
            refused(d, Edit.RemoveFigure(ROOT), Refusal.HasChildren, c.name)
            if (c.next != null) {
                refused(d, Edit.RemoveFigure(TARGET), Refusal.HasChildren, c.name)
                val e = check(d, Edit.RemoveFigure(c.next), c.name)
                assertEquals(d.copy(figures = d.figures.dropLast(1)), e.drawing, c.name)
                continue
            }
            val e = check(d, Edit.RemoveFigure(TARGET), c.name)
            assertEquals(listOfNotNull(c.hole), e.outside, c.name)
            assertEquals(listOf(d.figure(ROOT)), e.drawing.figures, c.name)
            for (h in d.deductions) {
                // 消した場所に別の図形が重なっていれば、それに付く
                val on = solve(e.drawing).figureAt(solve(d).frameOf(h.seat.on).toDrawing(h.seat.at))
                assertEquals(on, e.drawing.deduction(h.id).seat.on, c.name)
                sameHole(d, e.drawing, h.id, c.name)
            }
            refused(e.drawing, Edit.RemoveFigure(ROOT), Refusal.LastFigure, c.name)
            // 印は使い回さない
            assertEquals(d.nextId, e.drawing.doing(Edit.AddFigure(Triangle(3f, 3f, 3f), "", Joint(ROOT, 1, Fit.Stepped))).figures.last().id.value, c.name)
        }
        // 先頭でも、何も付いていなければ消せる
        val two = Drawing(figures = listOf(Figure(ItemId(1), formOf(Triangle(3f, 3f, 3f), null)), Figure(ItemId(2), formOf(Triangle(4f, 4f, 4f), null))), nextId = 3)
        assertEquals(listOf(ItemId(2)), check(two, Edit.RemoveFigure(ItemId(1)), "").drawing.figures.map { it.id })
    }

    private fun sameHole(a: Drawing, b: Drawing, id: ItemId, name: String) {
        val (p, t, f) = placeOf(a, id)
        val (q, u, g) = placeOf(b, id)
        assertTrue(near(p, q) && near(f, g), "$name $id 位置 $p $q 旗 $f $g")
        assertTrue(sameTurn(t, u), "$name $id 向き $t $u")
    }

    /** 入れ替えられるのは、両端の幅が同じでつながっている台形だけ。形も場所も、控除・旗・番号丸も動かない。 */
    @Test
    fun swappingWidthAndLengthMovesNothing() {
        var n = 0
        var reversed = 0
        for (c in cases) for (extra in listOf(listOf(), listOf(1), listOf(3), listOf(1, 3))) {
            var d = c.drawing
            refused(d, Edit.SwapWidthAndLength(ROOT), Refusal.CannotSwap, c.name)
            val s = d.shapeOf(TARGET)
            if (s is Trapezoid) for (side in extra) if (side != s.ownSide) d = d.doing(Edit.AddFigure(Triangle(3f, 3f, 3f), "", Joint(TARGET, side, Fit.Stepped, 1)))
            val e = Edit.SwapWidthAndLength(TARGET)
            if (s !is Trapezoid || (s.ownSide == 0 && extra.size == 2)) { refused(d, e, Refusal.CannotSwap, c.name); continue }
            val before = outline(d)
            val now = check(d, e, c.name).drawing
            val after = outline(now)
            for ((id, v) in before) assertTrue(samePlace(v, after.getValue(id)), "${c.name} $extra $id\n$v\n${after[id]}")
            for (h in d.deductions) sameHole(d, now, h.id, c.name)
            val again = check(now, e, c.name).drawing
            for ((id, v) in before) assertTrue(samePlace(v, outline(again).getValue(id)), "${c.name} $extra $id 戻す")
            for (h in d.deductions) sameHole(d, again, h.id, c.name)
            for ((x, own) in listOf(d to s.ownSide, now to (now.shapeOf(TARGET) as Trapezoid).ownSide)) {
                val r = Edit.ReverseDirection(TARGET)
                if (own == 0 || x.figures.any { it.joint?.parent == TARGET && it.joint!!.side == 2 }) { refused(x, r, Refusal.CannotSwap, c.name); continue }
                // 向きを替えると先に付けられる図形が変わる
                val y = check(x, r, c.name).drawing
                for ((id, v) in before) assertTrue(samePlace(v, outline(y).getValue(id)), "${c.name} $extra $id 逆")
                for (h in d.deductions) sameHole(d, y, h.id, "${c.name} 逆")
                reversed++
            }
            refused(d.copy(figures = d.figures.map { if (it.id == TARGET) it.copy(form = formOf(s.copy(far = s.far + 0.1f), it.joint)) else it }), e, Refusal.CannotSwap, c.name)
            n++
        }
        assertTrue(n > 1000 && reversed > 100, "$n $reversed")
    }

    /** 両端の幅が違う横腹つなぎも、寄せによらず向きを逆にできる。 */
    @Test
    fun reversingAnUnevenTrapezoidMovesNothing() {
        for (root in roots) for (own in listOf(1, 3)) for (align in 0..2) for ((fit, place) in joints) for (child in listOf(0, own, 4 - own, 2)) {
            val name = "$root $own $align $fit $place $child"
            var d = Drawing(angle = 25f).doing(Edit.AddFigure(root)).doing(Edit.AddFigure(Trapezoid(3f, 2.4f, 4f, align, own), "", Joint(ROOT, 2, if (fit == Fit.Shared) Fit.Stepped else fit, place)))
            val c = solve(d).shapes.getValue(TARGET).centroid()
            d = d.doing(Edit.AddDeduction("桝", Hole.Box(0.5f, 0.3f), Point(c.x, c.y)))
            if (child == own) continue
            if (child != 0) d = d.doing(Edit.AddFigure(Triangle(2f, 2f, 2f), "", Joint(TARGET, child, Fit.Stepped, 0)))
            if (child == 2) { refused(d, Edit.ReverseDirection(TARGET), Refusal.CannotSwap, name); continue }
            val now = check(d, Edit.ReverseDirection(TARGET), name).drawing
            for ((id, v) in outline(d)) assertTrue(samePlace(v, outline(now).getValue(id)), "$name $id")
            sameHole(d, now, d.deductions.single().id, name)
            val back = check(now, Edit.ReverseDirection(TARGET), name).drawing
            assertEquals(d.figures, back.figures, name)
            sameHole(d, back, d.deductions.single().id, name)
        }
        for (id in listOf(ROOT, TARGET)) refused(cases.first().drawing, Edit.ReverseDirection(id), Refusal.CannotSwap, "")
    }

    @Test
    fun thePlaceGoesRoundAndTheAreaStays() {
        for (c in cases) {
            refused(c.drawing, Edit.NextPlace(ROOT), Refusal.BadSide, c.name)
            val j = c.drawing.figure(TARGET).joint!!
            if (j.fit == Fit.Shared) { refused(c.drawing, Edit.NextPlace(TARGET), Refusal.BadSide, c.name); continue }
            var d = c.drawing
            val seen = mutableListOf<List<PointXY>>()
            for (k in 1..3) {
                d = check(d, Edit.NextPlace(TARGET), c.name).drawing
                assertEquals((j.place - k + 3) % 3, d.figure(TARGET).joint!!.place, c.name)
                assertEquals(solve(c.drawing).area, solve(d).area, 0.001, c.name)
                outline(d).getValue(TARGET).let { v -> assertFalse(seen.any { samePlace(it, v) }, c.name); seen += v }
            }
            assertEquals(c.drawing, d, c.name)
        }
    }

    @Test
    fun turningTheWholeDrawingTurnsEverythingTogether() {
        val o = PointXY(0.0, 0.0)
        for (c in cases) for (by in listOf(30f, -95f)) {
            val d = c.drawing
            val now = check(d, Edit.TurnAll(by), c.name).drawing
            assertEquals(d.copy(angle = d.angle + by), now, c.name)
            for ((id, v) in outline(d)) assertTrue(v.map { it.rotate(o, by.toDouble()) }.zip(outline(now).getValue(id)).all { (p, q) -> near(p, q) }, "${c.name} $id")
            // 今の画面で回した時と同じ (MainActivity.fabRotate)
            val was = solve(d).deductions.clone().also { it.rotate(o, -by) }
            for ((i, h) in d.deductions.withIndex()) {
                val (q, u, g) = placeOf(now, h.id)
                val w = was.get(i + 1)
                assertTrue(near(w.point, q) && near(w.pointFlag, g), "${c.name} ${h.id}")
                if (w.type == "Box") assertTrue(sameTurn(w.shapeAngle, u), "${c.name} ${w.shapeAngle} $u")
            }
        }
        for (v in listOf(Float.NaN, Float.POSITIVE_INFINITY)) refused(Drawing(), Edit.TurnAll(v), Refusal.BadSize, "")
    }

    @Test
    fun onlyAnApartFigureTurnsWithWhatFollowsIt() {
        for (c in cases) {
            val d = c.drawing
            refused(d, Edit.TurnPart(ROOT, 30f), Refusal.NotApart, c.name)
            val f = d.figure(TARGET)
            if (f.joint!!.fit != Fit.Apart || f.isTrapezoid || d.shapeOf(ROOT) !is Triangle) {
                refused(d, Edit.TurnPart(TARGET, 30f), Refusal.NotApart, c.name)
                continue
            }
            val now = check(d, Edit.TurnPart(TARGET, 30f), c.name).drawing
            assertEquals(30f, now.figure(TARGET).turn, c.name)
            val (a, b) = outline(d) to outline(now)
            assertTrue(samePlace(a.getValue(ROOT), b.getValue(ROOT)), c.name)
            // 本体も先の図形も、同じ点のまわりに同じだけ回る
            for (id in listOf(TARGET, c.next).filterNotNull()) assertTrue(
                a.getValue(id).map { it.rotate(PointXY(0.0, 0.0), 30.0) }.zip(b.getValue(id)).all { (p, q) -> near(p, q) }, "${c.name} $id ${a[id]} ${b[id]}")
            assertEquals(d.deductions, now.deductions, c.name)
            c.free?.let { sameHole(d, now, it, c.name) }
            val back = check(now, Edit.TurnPart(TARGET, -30f), c.name).drawing
            assertEquals(d, back, c.name)
            // 回した後に親を直しても、向きは残る
            assertEquals(now.figures.map { it.turn }, check(now, changeOf(now, ROOT, Triangle(6f, 5.5f, 4.5f)), c.name).drawing.figures.map { it.turn }, c.name)
            // 離すのをやめると向きの差は無くなり、先の図形も一緒に戻る
            val joined = check(now, changeOf(now, TARGET, joint = f.joint!!.copy(fit = Fit.Stepped)), c.name).drawing
            assertTrue(joined.figures.all { it.turn == 0f }, c.name)
        }
    }

    /** 足した控除の向きと旗は、今の [flagOn] と同じ。どれにも乗らなければ、図面に置いたまま。 */
    @Test
    fun aDeductionSitsOnTheFigureUnderIt() {
        for (c in cases) if (c.hole == null) for (hole in listOf(Hole.Circle(0.4f), Hole.Box(0.6f, 0.3f))) for (id in c.drawing.figures.map { it.id }) {
            val d = c.drawing
            val shape: CycleShape = solve(d).shapes.getValue(id)
            val at = inside(shape)
            val done = check(d, Edit.AddDeduction("桝", hole, Point(at.x, at.y)), c.name).drawing
            val h = done.deductions.single()
            val on = solve(d).shapes.entries.first { it.key == h.seat.on }
            assertTrue(on.value.containsPoint(at), c.name)
            assertEquals(null, h.seat.flag, c.name)
            val old = com.jpaver.trianglelist.editmodel.Deduction(point = PointXY(at.x, -at.y)).also { it.flagOn(on.value, 1f) }
            val (p, t, f) = placeOf(done, h.id)
            assertTrue(near(old.point, p) && near(old.pointFlag, f), "${c.name} ${old.pointFlag} $f")
            if (hole is Hole.Box) assertTrue(sameTurn(old.shapeAngle, t), "${c.name} ${old.shapeAngle} $t")
            // 旗を自動の場所に戻せば、自動に戻る
            assertEquals(done, check(done.doing(Edit.MoveFlag(h.id, Point(1.0, 1.0))), Edit.MoveFlag(h.id, Point(f.x, -f.y)), c.name).drawing, c.name)
            // 直しても場所を言わなければ動かない
            val changed = check(done, Edit.ChangeDeduction(h.id, "人孔", Hole.Box(0.5f, 0.5f)), c.name).drawing.deductions.single()
            assertEquals(h.copy(name = "人孔", hole = Hole.Box(0.5f, 0.5f)), changed, c.name)
            // 図形の外へ置き直す
            val away = check(done, Edit.ChangeDeduction(h.id, "桝", hole, Point(-300.0, 50.0)), c.name).drawing
            assertEquals(null, away.deductions.single().seat.on, c.name)
            assertTrue(near(placeOf(away, h.id).first, PointXY(-300.0, -50.0)), c.name)
            assertTrue(sameTurn(placeOf(away, h.id).second, 0.0), c.name)
            for (x in listOf(done, away)) {
                val moved = check(x, Edit.MoveFlag(h.id, Point(7.0, 8.0)), c.name).drawing
                assertTrue(near(placeOf(moved, h.id).third, PointXY(7.0, -8.0)), c.name)
                assertEquals(x.deductions.single().seat.at, moved.deductions.single().seat.at, c.name)
                val turned = check(x, Edit.TurnDeduction(h.id, 15.0), c.name).drawing
                if (hole is Hole.Circle) assertEquals(x, turned, c.name)
                else {
                    val was = solve(x).deductions.get(1).clone().also { it.rotateShape(it.point, -15.0) }
                    assertTrue(sameTurn(placeOf(turned, h.id).second, was.shapeAngle), c.name)
                }
                assertEquals(d.copy(nextId = x.nextId), check(x, Edit.RemoveDeduction(h.id), c.name).drawing, c.name)
            }
        }
    }

    @Test
    fun wrongDeductionsAreRefused() {
        val d = cases.first { it.hole != null }.drawing
        val id = d.deductions.first().id
        val here = Point(0.0, 0.0)
        fun both(name: String, hole: Hole, why: Refusal) {
            refused(d, Edit.AddDeduction(name, hole, here), why, "")
            refused(d, Edit.ChangeDeduction(id, name, hole), why, "")
        }
        for (name in listOf("", " ", "\n")) both(name, Hole.Circle(1f), Refusal.NoName)
        for (v in listOf(0f, -1f, 0.09f, Float.NaN, Float.POSITIVE_INFINITY)) {
            both("桝", Hole.Circle(v), Refusal.BadSize); both("桝", Hole.Box(v, 1f), Refusal.BadSize); both("桝", Hole.Box(1f, v), Refusal.BadSize)
        }
        for (v in listOf(Double.NaN, Double.POSITIVE_INFINITY, 1e300)) for (p in listOf(Point(v, 0.0), Point(0.0, v))) {
            refused(d, Edit.AddDeduction("桝", Hole.Circle(1f), p), Refusal.BadSize, "")
            refused(d, Edit.ChangeDeduction(id, "桝", Hole.Circle(1f), p), Refusal.BadSize, "")
            refused(d, Edit.MoveFlag(id, p), Refusal.BadSize, "")
            refused(d, Edit.MoveNumber(ROOT, p), Refusal.BadSize, "")
        }
        refused(d, Edit.TurnDeduction(id, Double.NaN), Refusal.BadSize, "")
    }

    @Test
    fun numbersLabelsAndColoursAreKept() {
        for (c in cases) for (f in c.drawing.figures) {
            val d = c.drawing
            assertEquals(f.copy(color = 2), check(d, Edit.Paint(f.id, 2), c.name).drawing.figure(f.id), c.name)
            val labels = Labels(Triple(1, 2, 3), Triple(1, 3, 1), movedB = true, station = 2)
            if (f.isTrapezoid) {
                refused(d, Edit.MoveNumber(f.id, Point(1.0, 1.0)), Refusal.NotATriangle, c.name)
                refused(d, Edit.PlaceLabels(f.id, labels), Refusal.NotATriangle, c.name)
                assertEquals(Labels(station = 2, movedStation = true), check(d, Edit.PlaceLabels(f.id, Labels(station = 2, movedStation = true)), c.name).drawing.figure(f.id).labels, c.name)
                continue
            }
            assertEquals(labels, check(d, Edit.PlaceLabels(f.id, labels), c.name).drawing.figure(f.id).labels, c.name)
            // 片方だけの置き方は、既定で埋める
            val half = check(d, Edit.PlaceLabels(f.id, Labels(horizontal = Triple(1, 2, 3))), c.name).drawing.figure(f.id).labels
            assertEquals(Labels(Triple(1, 2, 3), Triple(if (f.id == ROOT) 1 else 3, 1, 1)), half, c.name)
            assertEquals(Triple(0, 0, 0), check(d, Edit.PlaceLabels(f.id, Labels(vertical = Triple(1, 3, 1))), c.name).drawing.figure(f.id).labels.horizontal, c.name)
            val moved = check(d, Edit.MoveNumber(f.id, Point(1.0, 2.0)), c.name).drawing
            assertTrue(near(solve(moved).shapes.getValue(f.id).pointNumberAnchor(), PointXY(1.0, 2.0)), c.name)
            assertEquals(d, check(moved, Edit.MoveNumber(f.id, null), c.name).drawing, c.name)
        }
    }

    @Test
    fun whatIsNotThereCannotBeEdited() {
        val broken = Figure(ItemId(50), Form.Unusable(null), unread = mapOf(0 to "9"))
        val d = cases.first { it.hole != null }.drawing.let { it.copy(figures = it.figures + broken, nextId = 60) }
        for (id in listOf(ItemId(50), ItemId(99), d.deductions.first().id)) for (e in listOf(
            Edit.ChangeFigure(id, roots[0], "", null), Edit.RemoveFigure(id), Edit.SwapWidthAndLength(id), Edit.ReverseDirection(id), Edit.NextPlace(id), Edit.Paint(id, 1),
            Edit.MoveNumber(id, null), Edit.PlaceLabels(id, Labels()), Edit.TurnPart(id, 1f),
        )) refused(d, e, Refusal.NoSuchItem, "")
        for (e in listOf(
            Edit.ChangeDeduction(ROOT, "桝", Hole.Circle(1f)), Edit.RemoveDeduction(ROOT), Edit.MoveFlag(ROOT, Point(0.0, 0.0)), Edit.TurnDeduction(ROOT, 1.0),
        )) refused(d, e, Refusal.NoSuchItem, "")
        refused(d, Edit.AddFigure(roots[0], "", Joint(ItemId(50), 1)), Refusal.NoSuchParent, "")
        assertEquals(broken, d.doing(Edit.Paint(ROOT, 1)).figures.last())
    }

    @Test
    fun theTitleAndSizesAreSet() {
        val d = cases.first().drawing
        assertEquals(Title("市道1号", "a，b", "", "1 2"), check(d, Edit.SetTitle(Title("市道1号 ", "a,b", "", "1\n2")), "").drawing.title)
        assertEquals("a，b c", check(d, changeOf(d, ROOT, name = " a,b\r\nc "), "").drawing.figure(ROOT).name)
        assertEquals("a，b c", check(d, Edit.AddDeduction(" a,b\nc ", Hole.Circle(1f), Point(9.0, 9.0)), "").drawing.deductions.last().name)
        assertEquals(Numbering(5, true), check(d, Edit.SetNumbering(Numbering(5, true)), "").drawing.numbering)
        assertEquals(TextSize(20f, 3f, 2f), check(d, Edit.SetTextSize(TextSize(20f, 3f, 2f)), "").drawing.text)
        for (t in listOf(TextSize(0f), TextSize(Float.NaN), TextSize(paperMm = 1.7f), TextSize(listScale = -1f))) refused(d, Edit.SetTextSize(t), Refusal.BadSize, "")
    }

    @Test
    fun historyPutsBackWholeDrawings() {
        val all = (0..5).map { Drawing(angle = it.toFloat()) }
        var h = all.drop(1).fold(History(all[0])) { a, d -> a.record(d) }
        assertEquals(h, h.record(all[5]))
        for (k in 4 downTo 0) { h = h.undo(); assertEquals(all[k], h.now) }
        assertEquals(h, h.undo())
        for (k in 1..5) { h = h.redo(); assertEquals(all[k], h.now) }
        assertEquals(h, h.redo())
        val back = h.undo().undo()
        assertEquals(back, back.record(back.now))
        assertEquals(emptyList(), back.record(Drawing(angle = 9f)).future)
        assertEquals(all.subList(2, 5), all.drop(1).fold(History(all[0])) { a, d -> a.record(d, 3) }.past)
        assertEquals(emptyList(), History(all[0]).record(all[1], 0).past)
    }
}
