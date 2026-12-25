package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.datamanager.CsvCodec
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertTrue

/** 操作の種類 × 図形の種類 × つなぎ方 × 控除の有無 × 図面の向きを総当たりし、ADR 0013 の「いつも成り立つこと」を確かめる。 */
class EveryCombinationTest {
    private class Case(val label: String, val drawing: Drawing, val target: ItemId, val parent: ItemId?, val child: ItemId?)

    private val triangle = Shape.Triangle(6f, 5f, 4.5f)
    private fun trapezoid(align: Int, own: Int = 0) = Shape.Trapezoid(4f, 3f, 5f, align, own)

    private fun done(d: Drawing, e: Edit): Drawing = when (val r = edit(d, e)) {
        is EditResult.Done -> r.drawing
        is EditResult.Refused -> error("前提の図面が作れない: $e → ${r.reason}")
    }

    private enum class Holes(val text: String) { None("控除なし"), Circle("円"), Box("四角"), Flag("旗を動かした四角"), Outside("図形の外"), Stuck("付いた図形からはみ出した四角") }

    private val fits = listOf(Joint.Fit.Shared, Joint.Fit.Stepped, Joint.Fit.Apart)

    /** 親 → 見る図形 → その先の図形。 */
    private val cases: List<Case> by lazy {
        val all = mutableListOf<Case>()
        val joints = fits.flatMap { fit -> (if (fit == Joint.Fit.Shared) listOf(2) else listOf(0, 1, 2)).map { fit to it } }
        val links: List<Triple<Shape?, Int, Pair<Joint.Fit, Int>>> = listOf(Triple(null, 0, Joint.Fit.Shared to 2)) +
            listOf(triangle, trapezoid(1)).flatMap { p -> (1..if (p is Shape.Trapezoid) 3 else 2).flatMap { side -> joints.map { Triple(p, side, it) } } }
        for ((parentShape, side, fit) in links) {
            val shapes = listOf<Shape>(triangle) + (0..2).flatMap { a -> (if (parentShape == null) listOf(0) else listOf(0, 1, 3)).map { trapezoid(a, it) } }
            for (shape in shapes) for (holes in Holes.values()) for (angle in listOf(0f, 37f)) {
                val label = "親 $parentShape 辺 $side ${fit.first} 寄せ ${fit.second}・$shape・${holes.text}・向き $angle"
                var d = Drawing(title = Title("市道1号", "中央橋", "架空建設", "1/1"), angle = angle)
                if (parentShape != null) d = d.with(parentShape, "親")
                val parent = d.figures.lastOrNull()?.id
                d = d.with(shape, "見る", parent?.let { Joint(it, side, fit.first, fit.second) })
                val target = d.figures.last().id
                d = d.with(triangle, "先", Joint(target, if (shape is Shape.Trapezoid) 2 else 1))
                val child = d.figures.last().id
                if (holes != Holes.None) for (id in listOf(target, child)) {
                    val c = solve(d).shapes.getValue(id).centroid()
                    val at = if (holes == Holes.Outside || holes == Holes.Stuck) Point(c.x + 50, c.y + 50) else Point(c.x + 0.1, c.y - 0.1)
                    d = d.hole("桝", if (holes == Holes.Circle) Hole.Circle(0.6f) else Hole.Box(0.8f, 0.5f), at, 15.0,
                        Point(c.x + 3, c.y + 1).takeIf { holes == Holes.Flag }, id.takeIf { holes == Holes.Stuck })
                }
                all += Case(label, d, target, parent, child)
            }
        }
        all
    }

    /** [c] に行う操作。だめな値も入れる。 */
    private fun edits(c: Case): List<Edit> = buildList {
        val f = c.drawing.figure(c.target)
        val shape = c.drawing.shapeOf(f.id)!!
        val missing = ItemId(9999)
        val bad = listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)
        fun change(s: Shape, j: Joint? = f.joint, name: String = f.name) = add(Edit.ChangeFigure(c.target, s, name, j))
        for (on in listOf(c.target, c.child!!)) for (side in 0..4) for (s in listOf(triangle, trapezoid(1))) for (fit in fits) {
            val joint = Joint(on, side, fit, 1)
            add(Edit.AddFigure(if (side in 1..2) fitted(c.drawing, s, joint) else s, "足す", joint))
        }
        add(Edit.AddFigure(triangle, "独立")); add(Edit.AddFigure(triangle, "", Joint(missing, 1)))
        for (v in bad) { add(Edit.AddFigure(triangle.copy(b = v))); add(Edit.AddFigure(trapezoid(1).copy(length = v))) }
        add(Edit.AddFigure(Shape.Triangle(1f, 2f, 3f)))
        change(shape, name = "名前だけ")
        when (shape) {
            is Shape.Triangle -> {
                change(shape.copy(b = shape.b + 0.7f)); change(shape.copy(c = shape.c - 0.333f)); change(shape.copy(b = 99f)); for (v in bad) change(shape.copy(c = v))
            }
            is Shape.Trapezoid -> {
                change(shape.copy(far = shape.far + 1.234f)); change(shape.copy(length = shape.length + 1)); for (a in 0..2) change(shape.copy(align = a)); for (v in bad) change(shape.copy(far = v))
            }
        }
        change(if (shape is Shape.Triangle) trapezoid(1) else triangle, f.joint?.copy(fit = Joint.Fit.Stepped))
        change(shape, null)
        change(shape, Joint(c.child, 2)); change(shape, Joint(c.target, 2)); change(shape, Joint(missing, 1))
        c.parent?.let { p -> for (side in 1..3) for (fit in fits) for (place in 0..2) {
            if (side == 3 && c.drawing.shapeOf(p) is Shape.Triangle) change(shape, Joint(p, side, fit, place))
            else change(fitted(c.drawing, shape, Joint(p, side, fit, place)), Joint(p, side, fit, place))
        } }
        c.parent?.let { p -> // 親を直しても、先の図形と控除は付いて来る
            when (val s = c.drawing.shapeOf(p)) {
                is Shape.Triangle -> { add(Edit.ChangeFigure(p, s.copy(b = 4f), "親", null)); add(Edit.ChangeFigure(p, s.copy(a = 5f, c = 5.5f), "親", null)) }
                is Shape.Trapezoid -> { add(Edit.ChangeFigure(p, s.copy(far = 4.5f), "親", null)); add(Edit.ChangeFigure(p, s.copy(near = 5f, length = 6f), "親", null)) }
                null -> Unit
            }
        }
        for (id in listOf(c.target, c.child, c.parent ?: missing, missing)) {
            add(Edit.RemoveFigure(id)); add(Edit.SwapWidthAndLength(id)); add(Edit.ReverseDirection(id)); add(Edit.NextPlace(id)); add(Edit.Paint(id, 2))
            add(Edit.MoveNumber(id, Point(1.0, 2.0))); add(Edit.MoveNumber(id, null)); add(Edit.MoveNumber(id, Point(Double.NaN, 0.0)))
            val s = c.drawing.shapeOf(id)
            add(Edit.PlaceLabels(id, if (s is Shape.Triangle) Labels(Triple(1, 2, 3), Triple(3, 1, 3), movedB = true, station = 2, movedStation = true) else Labels(station = 2)))
            add(Edit.PlaceLabels(id, Labels(Triple(1, 1, 1), Triple(1, 1, 1))))
            for (v in listOf(5f, -123.4f, 180f, Float.NaN)) add(Edit.TurnPart(id, v))
        }
        for (v in listOf(5f, -123.4f, 180f, 360f, Float.NaN)) add(Edit.TurnAll(v))
        for ((id, s) in solve(c.drawing).shapes) s.centroid().let { p -> for (h in listOf(Hole.Circle(0.5f), Hole.Box(0.4f, 0.9f))) add(Edit.AddDeduction("桝$id".take(1), h, Point(p.x, p.y))) }
        add(Edit.AddDeduction("外", Hole.Circle(0.5f), Point(90.0, 90.0))); add(Edit.AddDeduction("", Hole.Circle(0.5f), Point(0.0, 0.0)))
        for (v in bad) { add(Edit.AddDeduction("桝", Hole.Circle(v), Point(0.0, 0.0))); add(Edit.AddDeduction("桝", Hole.Box(1f, v), Point(0.0, 0.0))) }
        add(Edit.AddDeduction("桝", Hole.Circle(1f), Point(Double.NaN, 0.0)))
        for (id in c.drawing.deductions.map { it.id } + missing) {
            add(Edit.ChangeDeduction(id, "直す", Hole.Box(0.3f, 0.7f))); add(Edit.ChangeDeduction(id, "直す", Hole.Circle(0.3f), Point(1.0, 1.0))); add(Edit.ChangeDeduction(id, "直す", Hole.Circle(0f)))
            add(Edit.ChangeDeduction(id, "", Hole.Circle(1f))); add(Edit.RemoveDeduction(id)); add(Edit.MoveFlag(id, Point(2.0, 3.0))); add(Edit.MoveFlag(id, Point(Double.NaN, 3.0)))
            add(Edit.TurnDeduction(id, 15.0)); add(Edit.TurnDeduction(id, Double.NaN))
        }
        add(Edit.SetTitle(Title("a", "b", "c", "d"))); add(Edit.SetNumbering(Numbering(50, true))); add(Edit.SetTextSize(TextSize(12f, 3f, 1f)))
    }

    private fun check(failures: MutableList<Pair<String, List<String>>>, count: Int, atLeast: Int) {
        println("直し待ち $known")
        println("${javaClass.simpleName}: $count 件、失敗 ${failures.size}")
        assertTrue(count >= atLeast, "$count 件しか無い")
        assertTrue(failures.isEmpty(), summary(failures.toList(), count))
    }

    /** 前提の図面そのもの。10 回開き直しても、紙面まで組んでも合計が同じ。 */
    @Test
    fun everyStartingDrawingIsSoundAndReopensTenTimes() {
        val failures = Collections.synchronizedList(mutableListOf<Pair<String, List<String>>>())
        cases.parallelStream().forEach { c -> drawingWrong(c.drawing, times = 10).let { if (it.isNotEmpty()) failures += c.label to it } }
        check(failures, cases.size, 1000)
    }

    /** 題名・計算書・図面 (紙面の表) の合計。 */
    @Test
    fun theTotalsOnPaperAreTheSame() {
        val failures = Collections.synchronizedList(mutableListOf<Pair<String, List<String>>>())
        val some = cases.filter { it.drawing.angle == 0f }
        some.parallelStream().forEach { c ->
            for (n in listOf(Numbering(), Numbering(50, true))) {
                val wrong = try { totalsWrong(c.drawing.copy(numbering = n), paper = true) } catch (e: Throwable) { listOf("例外 $e ${e.stackTrace.take(3)}") }
                if (wrong.isNotEmpty()) failures += "${c.label} $n" to wrong
            }
        }
        check(failures, some.size * 2, 1000)
    }

    /** 総当たり。操作の後の図面も、保存して開き直して同じ。 */
    @Test
    fun everyEditOnEveryFigureKeepsTheRules() {
        val failures = Collections.synchronizedList(mutableListOf<Pair<String, List<String>>>())
        val count = AtomicInteger()
        val refused = AtomicInteger()
        cases.parallelStream().forEach { c ->
            for (e in edits(c)) {
                count.incrementAndGet()
                val (next, wrong) = step(c.drawing, e)
                if (next === c.drawing) refused.incrementAndGet()
                val all = wrong.ifEmpty { if (next === c.drawing) wrong else drawingWrong(next) }
                if (all.isNotEmpty()) failures += "${c.label}\n    $e" to all
            }
        }
        println("断られた ${refused.get()}")
        check(failures, count.get(), 100_000)
    }

    /** 断られてはいけない、ふつうの操作。何でも断る実装が通らないように数える。 */
    @Test
    fun ordinaryEditsAreAccepted() {
        val failures = mutableListOf<Pair<String, List<String>>>()
        var count = 0
        for (c in cases) {
            val f = c.drawing.figure(c.target)
            val edits = mutableListOf(
                Edit.AddFigure(trapezoid(1), "台形", Joint(c.child!!, 1, Joint.Fit.Stepped, 1)),
                Edit.ChangeFigure(c.target, c.drawing.shapeOf(f.id)!!, "名前だけ", f.joint), Edit.RemoveFigure(c.child), Edit.Paint(c.target, 3), Edit.MoveNumber(c.child, Point(1.0, 1.0)), Edit.PlaceLabels(c.target, Labels(station = 1)),
                Edit.TurnAll(5f), Edit.AddDeduction("桝", Hole.Circle(0.5f), Point(90.0, 90.0)), Edit.SetTitle(Title("a")), Edit.SetNumbering(Numbering(5)), Edit.SetTextSize(TextSize(9f)),
            )
            if (f.joint?.fit == Joint.Fit.Stepped && !fits(c.drawing, c.drawing.shapeOf(f.id)!!, f.joint!!)!!) edits += Edit.NextPlace(c.target)
            if (f.joint?.fit == Joint.Fit.Apart && c.drawing.listed(c.target)) edits += Edit.TurnPart(c.target, 5f)
            for (x in c.drawing.deductions) edits += listOf(Edit.ChangeDeduction(x.id, "直す", Hole.Box(1f, 1f)), Edit.RemoveDeduction(x.id), Edit.MoveFlag(x.id, Point(1.0, 1.0)), Edit.TurnDeduction(x.id, 5.0))
            for (e in edits) { count++; (edit(c.drawing, e) as? EditResult.Refused)?.let { failures += "${c.label}\n    $e" to listOf("断られた ${it.reason}") } }
        }
        check(failures, count, 5000)
    }

    @Test
    fun drawingsFromOldFilesReopenTheSame() {
        val failures = OldFiles.texts.keys.mapNotNull { name ->
            val wrong = try { drawingWrong(OldFiles.open(name), times = 10, paper = true) + openedWrong(CsvCodec.parse(OldFiles.text(name)), OldFiles.open(name)) } catch (e: Throwable) { listOf("例外 $e ${e.stackTrace.take(3)}") }
            (name to wrong).takeIf { wrong.isNotEmpty() }
        }
        check(failures.toMutableList(), OldFiles.texts.size, 9)
    }

    /** 乱数で組んだ図面。操作を通さず、読み書きと計算だけを見る。 */
    @Test
    fun drawingsMadeByHandReopenTheSame() {
        val failures = Collections.synchronizedList(mutableListOf<Pair<String, List<String>>>())
        val count = 3000
        (1..count).toList().parallelStream().forEach { seed ->
            val wrong = try { drawingOf(seed).let { d -> drawingWrong(d, times = 10, paper = seed % 10 == 0).let { w -> if (w.isEmpty()) w else w + "$d" } } } catch (e: Throwable) { listOf("例外 $e ${e.stackTrace.take(3)}") }
            if (wrong.isNotEmpty()) failures += "種 $seed" to wrong
        }
        check(failures, count, 3000)
    }

    /** 前の版が書いた行を開いた図面 (使えない行、後ろの親、読まない列、台形が先) から始める。 */
    @Test
    fun drawingsFromOldFilesKeepTheRulesToo() {
        val failures = mutableListOf<Pair<String, List<String>>>()
        var count = 0
        for ((name, start) in OldFiles.drawings()) {
            for (seed in 0 until 400) {
                count++
                val e = moveOn(start, seed)
                val (next, wrong) = step(start, e)
                val all = wrong.ifEmpty { if (next === start) wrong else drawingWrong(next) }
                if (all.isNotEmpty()) failures += "$name $seed\n    $e" to all
            }
        }
        check(failures, count, 2000)
    }

    /** 名前に入れにくい字 (カンマ、改行、前後の空白) でも、図形が増えず、開き直して同じ。 */
    @Test
    fun awkwardNamesReopenTheSame() {
        val failures = mutableListOf<Pair<String, List<String>>>()
        var count = 0
        for (name in listOf("a,b", "a\nb", " a ", "a\r\nb", "\"a\"", "Rectangle", "ListAngle", "－１")) for (e in listOf(
            Edit.AddFigure(triangle, name, Joint(ItemId(1), 1)), Edit.AddFigure(trapezoid(1), name, Joint(ItemId(1), 1)), Edit.SetTitle(Title(name, name, name, name)), Edit.AddDeduction(name, Hole.Circle(1f), Point(0.0, 0.0)),
        )) {
            count++
            val d = done(done(Drawing(), Edit.AddFigure(triangle)), e)
            reopenedWrong(d, 2).let { if (it.isNotEmpty()) failures += "$e" to it }
        }
        check(failures, count, 30)
    }
}
