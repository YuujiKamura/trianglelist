package com.jpaver.trianglelist.drawing

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.DrawPrim
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.PaperLayout
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.flagOn
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * ADR 0013 の「いつも成り立つこと」と、契約 (Drawing.kt・Edit.kt の説明) を確かめる道具。
 * どの確かめも、違いを日本語で並べた一覧を返す。空なら守られている。
 * 位置や面積は実装の式を借りず、図形の角からここで求め直す。
 */

/** 座標と向きのずれの許し。 */
internal const val NEAR = 0.001

internal fun near(a: Double, b: Double, by: Double = NEAR) = abs(a - b) <= by
internal fun near(a: Point, b: Point, by: Double = NEAR) = hypot(a.x - b.x, a.y - b.y) <= by
private fun near(a: Point?, b: Point?) = if (a == null || b == null) a == b else near(a, b, NEAR)
internal fun turnNear(a: Double, b: Double, by: Double = NEAR) = abs(((a - b) % 360 + 540) % 360 - 180) <= by

internal fun PointXY.toPoint() = Point(x, y)
internal val CycleShape.corners get() = vertices().map { it.toPoint() }
internal fun turned(p: Point, degrees: Double) = (degrees * PI / 180).let { r -> Point(p.x * cos(r) - p.y * sin(r), p.x * sin(r) + p.y * cos(r)) }

/** 図形の中の位置 (A 辺の始点が原点、A 辺の向きが x)。 */
internal fun localIn(shape: CycleShape, p: Point): Point {
    val a = shape.getLine(0)
    val (ux, uy) = (a.right.x - a.left.x) / a.length to (a.right.y - a.left.y) / a.length
    val (dx, dy) = p.x - a.left.x to p.y - a.left.y
    return Point(dx * ux + dy * uy, dy * ux - dx * uy)
}

/** [localIn] の逆。 */
private fun worldFrom(shape: CycleShape, p: Point): Point {
    val a = shape.getLine(0)
    val (ux, uy) = (a.right.x - a.left.x) / a.length to (a.right.y - a.left.y) / a.length
    return Point(a.left.x + p.x * ux - p.y * uy, a.left.y + p.x * uy + p.y * ux)
}

/** 控除 1 つの、図面での姿 (実寸・上向き)。[turn] は四角だけが持つ。 */
internal data class Placed(val at: Point, val flag: Point, val turn: Double?)

/** 計算した図面の姿。 */
internal class Look(val drawing: Drawing) {
    val solved = solve(drawing)
    val corners: Map<ItemId, List<Point>> = drawing.figures.mapNotNull { f -> solved.shapes[f.id]?.let { f.id to it.corners } }.toMap()
    val deductions: Map<ItemId, Placed> = drawing.deductions.withIndex().associate { (i, d) -> d.id to placed(solved.deductions.get(i + 1)) }
}

private fun placed(d: com.jpaver.trianglelist.editmodel.Deduction) =
    Placed(Point(d.point.x, -d.point.y), Point(d.pointFlag.x, -d.pointFlag.y), if (d.type == "Box") -d.shapeAngle else null)

private fun CycleShape.holds(p: Point) = containsPoint(PointXY(p.x, p.y))

/** 点が図形の縁の上なら、中か外かは決めつけない (null)。 */
private fun CycleShape.surelyHolds(p: Point): Boolean? =
    listOf(0.0 to 0.0, 0.003 to 0.0, -0.003 to 0.0, 0.0 to 0.003, 0.0 to -0.003).map { (x, y) -> holds(Point(p.x + x, p.y + y)) }.toSet().singleOrNull()

/** 付く先の決まり (Seat の説明)。[on] に付いていて図面の [p] にある控除の、付いてよい図形。縁の上なら 2 つ以上になる。 */
internal fun mayBeOn(look: Look, on: ItemId?, p: Point): Set<ItemId?> {
    val found = mutableSetOf<ItemId?>()
    if (on != null) when (look.solved.shapes[on]?.surelyHolds(p)) { true -> return setOf(on); null -> found += on; false -> Unit }
    // 重なる所の順は今の画面と同じ (一覧の三角形、台形、台形の先の三角形)
    val ids = look.solved.shapes.entries.associate { it.value to it.key }
    for (s in look.solved.triangles.trilist + look.solved.mixed.all) when (s.surelyHolds(p)) { true -> return found + ids[s]; null -> found += ids[s]; false -> Unit }
    return found + on
}

private fun samePlace(a: Placed, b: Placed, by: Double = NEAR) =
    near(a.at, b.at, by) && near(a.flag, b.flag, by) && (a.turn == null) == (b.turn == null) && (a.turn == null || turnNear(a.turn, b.turn!!, by))

/** 自動の旗の先。今の画面が控除を置く時と同じ計算。 */
private fun autoFlag(shape: CycleShape, at: Point): Point =
    com.jpaver.trianglelist.editmodel.Deduction(point = PointXY(at.x, -at.y)).also { it.flagOn(shape, 1f) }.pointFlag.let { Point(it.x, -it.y) }

private fun sameCorners(a: List<Point>?, b: List<Point>?, by: Double = NEAR) =
    if (a == null || b == null) a == b else a.size == b.size && a.zip(b).all { (p, q) -> near(p, q, by) }

// ---- 図面そのものの決まり ----

internal val Figure.parent get() = joint?.parent

/** [id] と、その先につながる図形。 */
internal fun Drawing.branch(id: ItemId): Set<ItemId> {
    val found = mutableSetOf(id)
    for (f in figures) if (f.parent in found) found += f.id
    return found
}

/** 一覧の三角形 (自分も先祖も三角形) か。台形と、台形の先の三角形は、自分の向きも持てない。 */
internal fun Drawing.listed(id: ItemId): Boolean {
    var f = figures.firstOrNull { it.id == id }
    while (f != null) { if (f.isTrapezoid) return false; val up = f.parent; f = figures.firstOrNull { it.id == up } }
    return true
}

/** 図面 1 枚だけを見て分かる約束。 */
internal fun broken(d: Drawing): List<String> = buildList {
    val ids = d.figures.map { it.id } + d.deductions.map { it.id }
    if (ids.toSet().size != ids.size) add("印が重なる $ids")
    if (ids.any { it.value >= d.nextId }) add("次の印 ${d.nextId} がもう使われている $ids")
    d.figures.forEachIndexed { i, f ->
        val joint = f.joint
        val parent = joint?.let { j -> d.figures.take(i).firstOrNull { it.id == j.parent } }
        if (joint != null && parent == null) add("${f.id} の親 ${joint.parent} が前に無い")
        if (f.turn != 0f && joint != null && joint.fit != Joint.Fit.Apart) add("${f.id} は ${joint.fit} なのに自分の向き ${f.turn} を持つ")
        if (f.turn != 0f && !d.listed(f.id)) add("${f.id} は台形か台形の先なのに自分の向き ${f.turn} を持つ")
        if (f.isTrapezoid && (f.number != null || f.labels != Labels(station = f.labels.station, movedStation = f.labels.movedStation))) add("台形 ${f.id} が番号丸 ${f.number} か寸法の置き方 ${f.labels} を持つ")
        if (parent != null && !parent.usable && f.usable) add("${f.id} は図にならない親 ${parent.id} を持つのに図になる")
        val s = d.shapeOf(f.id) ?: return@forEachIndexed
        if (lengths(s).any { !(it > 0f && it.isFinite()) }) add("${f.id} の長さ $s")
        if (s is Shape.Triangle && !(s.a + s.b > s.c && s.b + s.c > s.a && s.c + s.a > s.b)) add("${f.id} が閉じない $s")
        if (joint != null && parent != null && joint.side !in 1..(if (parent.isTrapezoid) 3 else 2)) add("${f.id} の親に辺 ${joint.side} は無い")
    }
    for (x in d.deductions) if (x.seat.on != null && d.figures.none { it.id == x.seat.on && it.usable }) add("${x.id} の図形 ${x.seat.on} が無い")
}

/** 親の辺をそのまま使う図形が、同じ辺に 2 つ以上重なる所。 */
internal fun crowded(d: Drawing) = d.figures.filter { it.usable }.mapNotNull { f -> f.joint?.takeIf { it.fit == Joint.Fit.Shared }?.let { it.parent to it.side } }.groupingBy { it }.eachCount().filter { it.value > 1 }.keys

/** 計算した結果が図面と合っているか。 */
internal fun solvedWrong(d: Drawing, look: Look = Look(d)): List<String> = buildList {
    val drawable = d.figures.filter { it.usable }
    if (look.solved.shapes.keys != drawable.map { it.id }.toSet()) add("図になる図形 ${drawable.map { it.id }} と計算した図形 ${look.solved.shapes.keys}")
    val numbers = drawable.mapNotNull { look.solved.numberOf(it.id) }
    if (numbers.sorted() != (1..drawable.size).toList()) add("番号 $numbers")
    if (look.solved.deductions.size() != d.deductions.size) { add("控除 ${d.deductions.size} 個が ${look.solved.deductions.size()} 個"); return@buildList }
    for (f in drawable) {
        val s = look.solved.shapes[f.id] ?: continue
        val corners = s.corners
        if (corners.any { !it.x.isFinite() || !it.y.isFinite() }) { add("${f.id} の角 $corners"); continue }
        // 角から測った長さが、打った長さ
        val shape = d.shapeOf(f.id)!!
        val sides = (0 until s.sideCount).map { s.getLine(it).length }
        val typed = if (shape is Shape.Triangle) sides.zip(lengths(shape)) else listOf(sides[0] to (shape as Shape.Trapezoid).near, sides[2] to shape.far)
        if (typed.any { (a, b) -> !near(a, b.toDouble()) }) add("${f.id} の辺 $sides が $shape と違う")
        if (f.name != s.name) add("${f.id} の名前 ${s.name}")
        if (f.color != null && f.color != s.mycolor) add("${f.id} の色 ${s.mycolor}")
        if (f.number != null && s is Triangle && !near(localIn(s, s.pointnumber.toPoint()), f.number!!)) add("${f.id} の番号丸 ${localIn(s, s.pointnumber.toPoint())} が ${f.number} と違う")
        val joint = f.joint ?: continue
        val edge = look.solved.shapes[joint.parent]?.getLine(joint.side) ?: continue
        if (joint.fit == Joint.Fit.Shared) {
            // 親の辺に、向きを逆にしてぴったり載る
            val own = s.getLine((shape as? Shape.Trapezoid)?.ownSide ?: 0)
            if (!near(own.left.toPoint(), edge.right.toPoint()) || !near(own.right.toPoint(), edge.left.toPoint())) add("${f.id} が親 ${joint.parent} の辺 ${joint.side} に載っていない ${own.left} ${own.right} / ${edge.left} ${edge.right}")
        }
        if (joint.fit != Joint.Fit.Shared && turnNear(turnOf(d, f.id).toDouble(), turnOf(d, joint.parent).toDouble())) {
            // 親の辺と平行で、寄せた端 (か真ん中) がそろう。離した図形は 1 m 外
            val own = s.getLine((shape as? Shape.Trapezoid)?.ownSide ?: 0)
            val (a, b) = edge.left.toPoint() to edge.right.toPoint()
            val (ux, uy) = (b.x - a.x) / edge.length to (b.y - a.y) / edge.length
            fun at(p: Point) = Point((p.x - a.x) * ux + (p.y - a.y) * uy, (p.y - a.y) * ux - (p.x - a.x) * uy)
            val (l, r) = at(own.left.toPoint()) to at(own.right.toPoint())
            val out = if (joint.fit == Joint.Fit.Apart) 1.0 else 0.0
            val place = joint.place
            val along = when (place) { 0 -> r.x; 1 -> (l.x + r.x - edge.length) / 2; else -> l.x - edge.length }
            if (!near(abs(l.y), out) || !near(l.y, r.y) || !near(along, 0.0)) add("${f.id} (${joint.fit} 寄せ ${joint.place}) が親の辺にそろっていない $l $r 辺 ${edge.length} 親 ${d.shapeOf(joint.parent)!!.javaClass.simpleName} 子 ${shape.javaClass.simpleName}")
        }
    }
    for (x in d.deductions) {
        val p = look.deductions.getValue(x.id)
        // 図形に付かない控除は、全体の向きを当てる前の座標を原点のまわりに回した所
        if (x.seat.on == null && !near(turned(x.seat.at, d.angle.toDouble()), p.at)) add("図面に置いた ${x.id} が ${turned(x.seat.at, d.angle.toDouble())} でなく ${p.at}")
        if (x.seat.on == null && x.seat.flag != null && !near(turned(x.seat.flag!!, d.angle.toDouble()), p.flag)) add("図面に置いた ${x.id} の旗が ${p.flag}")
        val shape = x.seat.on?.let { look.solved.shapes[it] } ?: continue
        if (p.turn != null && !turnNear(p.turn, x.seat.turn + shape.getLine(0).left.calcAngleWithXAxis(shape.getLine(0).right))) add("${x.id} の向き ${p.turn} が、図形に対する ${x.seat.turn} と違う")
        if (!near(localIn(shape, p.at), x.seat.at)) add("${x.id} の位置 ${localIn(shape, p.at)} が ${x.seat.at} と違う")
        if (x.seat.flag != null && !near(localIn(shape, p.flag), x.seat.flag!!)) add("${x.id} の旗 ${localIn(shape, p.flag)} が ${x.seat.flag} と違う")
    }
    for (x in d.deductions) mayBeOn(look, x.seat.on, look.deductions.getValue(x.id).at).let { if (x.seat.on !in it) add("${x.id} は $it に付くはずが ${x.seat.on} に付いている") }
    val again = Look(d)
    if (d.figures.any { !sameCorners(look.corners[it.id], again.corners[it.id], 0.0) } || look.deductions != again.deductions || look.solved.area != again.solved.area) add("もう一度計算すると違う結果")
}

// ---- 保存して開き直す ----

internal fun throughFile(d: Drawing): Drawing = DrawingFile.read(CsvCodec.parse(CsvCodec.serialize(DrawingFile.write(d))))

/** 印を並びの番号に置き換え、ファイルに残らない物を外す。 */
private fun byOrder(d: Drawing): Drawing {
    val order = (d.figures.map { it.id } + d.deductions.map { it.id }).withIndex().associate { (i, id) -> id to ItemId(i + 1) }
    fun of(id: ItemId) = order[id] ?: ItemId(-id.value)
    return d.copy(
        figures = d.figures.map { f -> f.copy(id = of(f.id), form = when (val v = f.form) { is Form.Shared -> v.copy(parent = of(v.parent)); is Form.Own -> v.copy(parent = of(v.parent)); is Form.Unusable -> v.copy(parent = v.parent?.let(::of)); else -> v }) },
        deductions = d.deductions.map { x -> x.copy(id = of(x.id), seat = x.seat.copy(on = x.seat.on?.let(::of))) },
        numbering = Numbering(), nextId = 0,
    )
}

/** 印の番号だけが違う 2 枚の違い。座標と向きは [NEAR] まで、ほかは完全一致。 */
internal fun different(was: Drawing, now: Drawing): List<String> = buildList {
    val (a, b) = byOrder(was) to byOrder(now)
    fun <T> check(what: String, x: T, y: T) { if (x != y) add("$what $x → $y") }
    check("見出し", a.title, b.title); check("全体の向き", a.angle, b.angle); check("文字", a.text, b.text); check("読まない行", a.unread, b.unread)
    check("図形の数", a.figures.size, b.figures.size); check("控除の数", a.deductions.size, b.deductions.size)
    for ((f, g) in a.figures.zip(b.figures)) {
        check("図形", f.copy(number = null, turn = 0f), g.copy(number = null, turn = 0f))
        if (!near(f.number, g.number)) add("${f.id} の番号丸 ${f.number} → ${g.number}")
        if (!turnNear(f.turn.toDouble(), g.turn.toDouble())) add("${f.id} の向き ${f.turn} → ${g.turn}")
    }
    for ((x, y) in a.deductions.zip(b.deductions)) {
        val bare = Seat(null, Point(0.0, 0.0))
        check("控除", x.copy(seat = bare), y.copy(seat = bare)); check("${x.id} の図形", x.seat.on, y.seat.on)
        if (!near(x.seat.at, y.seat.at)) add("${x.id} の位置 ${x.seat.at} → ${y.seat.at}")
        if (!near(x.seat.flag, y.seat.flag)) add("${x.id} の旗 ${x.seat.flag} → ${y.seat.flag}")
        if (!turnNear(x.seat.turn, y.seat.turn)) add("${x.id} の向き ${x.seat.turn} → ${y.seat.turn}")
    }
}

/** 開き直しても同じか。前の版の読み方で開いても、同じ図になるか。 */
internal fun reopenedWrong(d: Drawing, times: Int = 1, look: Look = Look(d)): List<String> = buildList {
    val text = CsvCodec.serialize(DrawingFile.write(d))
    // 自動の場所 (0.002 以内) に手で置いた旗は、開き直すと自動になる
    val was = d.copy(deductions = d.deductions.map { x ->
        val p = look.deductions.getValue(x.id)
        val auto = x.seat.on?.let { look.solved.shapes[it] }?.let { autoFlag(it, p.at) } ?: Point(0.0, 0.0)
        if (abs(auto.x - p.flag.x) <= 0.002 && abs(auto.y - p.flag.y) <= 0.002) x.copy(seat = x.seat.copy(flag = null)) else x
    })
    var now = d
    for (n in 1..times) {
        now = throughFile(now)
        val wrong = different(was, now)
        if (wrong.isNotEmpty()) { addAll(wrong.map { "$n 回開き直し: $it" }); break }
    }
    val doc = CsvCodec.parse(text)
    val list = CsvCodec.build(doc)
    val old = CsvCodec.buildMixed(doc, list)
    val drawable = d.figures.filter { it.usable }
    if (old.size() != drawable.size) add("前の版では図形が ${old.size()} 個 (${drawable.size} 個のはず)")
    else drawable.forEachIndexed { i, f ->
        val corners = old.get(i + 1).corners
        if (!sameCorners(look.corners[f.id], corners, 0.01)) add("前の版では ${f.id} が動く ${look.corners[f.id]} → $corners")
    }
    val deductions = CsvCodec.buildDeductions(doc)
    if (deductions.size() != d.deductions.size) add("前の版では控除が ${deductions.size()} 個 (${d.deductions.size} 個のはず)")
    else d.deductions.forEachIndexed { i, x ->
        val (want, got) = look.deductions.getValue(x.id) to placed(deductions.get(i + 1))
        if (!samePlace(want, got, 0.01)) add("前の版では ${x.id} が動く $want → $got")
    }
}

// ---- 合計 ----

private fun cm(v: Double) = BigDecimal(Math.round(v * 100)).movePointLeft(2)
private fun BigDecimal.cents() = setScale(2, RoundingMode.HALF_UP)

/** 計算書の式 (XlsxWriter) を、図面に打たれた長さから 1 行ずつ求めた合計。 */
internal fun workbookTotal(d: Drawing, solved: Solved? = null): BigDecimal = workbookRows(d, solved).let { (f, h) -> f.fold(BigDecimal.ZERO, BigDecimal::add) - h.fold(BigDecimal.ZERO, BigDecimal::add) }

/** 図形と控除の 1 行ずつ。 */
internal fun workbookRows(d: Drawing, solved: Solved?): Pair<List<BigDecimal>, List<BigDecimal>> {
    val figures = d.figures.filter { it.usable }.map { f ->
        val s = d.shapeOf(f.id)!!
        // 計算書は、親の辺を使う台形の幅だけは計算した長さを書く (5 mm の端数で丸めが割れるのを合わせる)
        val rectangle = solved?.shapes?.get(f.id) as? com.jpaver.trianglelist.editmodel.Rectangle
        val (x, y, z) = (rectangle?.let { listOf(it.widthA, it.widthB, it.height) } ?: lengths(s).map { it.toDouble() }).map(::cm)
        when (s) {
            is Shape.Triangle -> {
                val half = (x + y + z).toDouble() / 2
                BigDecimal(sqrt(half * (half - x.toDouble()) * (half - y.toDouble()) * (half - z.toDouble())).toString()).cents()
            }
            is Shape.Trapezoid -> ((x + y) * z).divide(BigDecimal(2)).cents()
        }
    }
    val holes = d.deductions.map {
        when (val h = it.hole) {
            is Hole.Circle -> cm(h.diameter.toDouble()).divide(BigDecimal(2)).pow(2).multiply(BigDecimal("3.14")).cents()
            is Hole.Box -> cm(h.width.toDouble()).multiply(cm(h.height.toDouble())).cents()
        }
    }
    return figures to holes
}

/** 図面 (PaperLayout) に書かれた合計。題名の面積と、面積計算表の最後の行。 */
internal fun paperTotals(solved: Solved): List<BigDecimal> {
    val layout = PaperLayout.compute("k", DxfFileWriter(solved.triangles.clone()).apply {
        traps_ = solved.mixed.rectangles
        trapTris_ = solved.mixed.triangles
        dedlist_ = solved.deductions.clone()
        viewscale_ = 1f
        setNames("工事", "路線", "業者", "1")
        setStartNumber(solved.drawing.numbering.start)
        isReverse_ = solved.drawing.numbering.reversed
    })
    val texts = layout.paperSheets.flatMap { it.parts }.flatMap { it.prims }.filterIsInstance<DrawPrim.Text>().map { it.text }
    val title = texts.firstNotNullOfOrNull { Regex("面積: A=(-?[0-9.]+)").find(it) }
    val table = texts[texts.indexOfLast { it.startsWith("合計") } + 1]
    return listOf(BigDecimal(title!!.groupValues[1]).cents(), BigDecimal(table).cents())
}

/** 長さが全部 0.01 m 単位か。細かい長さでは、計算書は丸めてから、今の題名と図面 (Triangle.getArea) は丸めずに面積を出す。 */
internal fun written(d: Drawing) = (d.figures.mapNotNull { d.shapeOf(it.id) }.flatMap(::lengths) + d.deductions.flatMap { x -> x.hole.let { if (it is Hole.Box) listOf(it.width, it.height) else listOf((it as Hole.Circle).diameter) } })
    .all { "$it".toBigDecimal().stripTrailingZeros().scale() <= 2 }

/** 題名・計算書・図面の合計。[paper] は紙面の組み立てまで行う (遅い)。 */
internal fun splitRows(d: Drawing, solved: Solved): List<String> {
    val (figures, holes) = workbookRows(d, solved)
    val rows = d.figures.filter { it.usable }.zip(figures).map { (f, b) -> Triple("${solved.numberOf(f.id)} 番 ${d.shapeOf(f.id)}", solved.shapes.getValue(f.id).getArea(), b) } +
        d.deductions.withIndex().zip(holes).map { (x, b) -> Triple("${x.value.name} ${x.value.hole}", solved.deductions.get(x.index + 1).getArea(), b) }
    return rows.filter { (_, a, b) -> !near(a.toDouble(), b.toDouble(), 0.004) }.map { (what, a, b) -> "$what 図面 $a 計算書 $b" }
}

internal fun totalsWrong(d: Drawing, paper: Boolean, solved: Solved = solve(d)): List<String> = buildList {
    val book = workbookTotal(d, solved)
    if (!near(solved.area, book.toDouble(), 0.0051)) add("合計 ${solved.area} が計算書の $book と違う")
    // ADR 0013: 今の題名と図面は 1 つずつの面積の式が違い、0.01 ずれる物がある。その個数分の差だけは分かっている
    val split = splitRows(d, solved).size * 0.01 + 0.0051
    val old = solved.triangles.getArea().toDouble() + solved.mixed.area() - solved.deductions.getArea()
    if (written(d) && !near(solved.area, old, split)) add("合計 ${solved.area} が今の題名の $old と違う")
    if (paper && d.figures.any { it.usable }) paperTotals(solved).let { if (it.toSet().size != 1 || written(d) && it.any { t -> !near(t.toDouble(), book.toDouble(), split) }) add("図面の合計 $it が計算書の $book と違う") }
}

// ---- 操作 ----

/** 中の一覧まで写した控え。後で元が書き換わっていないかを見る。 */
internal fun Drawing.kept() = copy(
    figures = figures.map { it.copy(unread = it.unread.toMap()) }, deductions = deductions.map { it.copy(unread = it.unread.toMap()) },
    unread = Unread(unread.before.toList(), unread.after.toList()),
)

private fun sameShape(a: Shape?, b: Shape?): Boolean = when (a) {
    is Shape.Triangle -> b is Shape.Triangle && lengths(a).zip(lengths(b)).all { (p, q) -> near(p.toDouble(), q.toDouble(), 1e-4) }
    is Shape.Trapezoid -> b is Shape.Trapezoid && a.align == b.align && a.ownSide == b.ownSide && lengths(a).zip(lengths(b)).all { (p, q) -> near(p.toDouble(), q.toDouble(), 1e-4) }
    null -> b == null
}

/** 親 [j] の辺に、打った長さのまま載るか。 */
internal fun fits(d: Drawing, s: Shape, j: Joint) = d.shapeOf(j.parent)?.let { sideLength(it, j.side) }?.let { abs(it - ownLength(s)) < SAME }

/** 足した・直した図形がどうなるはずか。[parent] は、親の寸法も変わる時だけ。 */
private class Want(val shape: Shape, val joint: Joint?, val parent: Shape? = null)

/** 親か辺を替えて (初めてつなぐ時も)、載る長さは打ち替えていないか。この時は、親でなく動かした図形を合わせる。 */
private fun movedOnly(was: Drawing, id: ItemId?, shape: Shape, j: Joint): Boolean {
    val f = was.figures.firstOrNull { it.id == id } ?: return false
    return (f.joint?.parent != j.parent || f.joint?.side != j.side) && near(ownLength(shape), ownLength(was.shapeOf(f.id)!!), SAME - 1e-6)
}

private fun want(was: Drawing, id: ItemId, shape: Shape, j: Joint?): Want {
    if (j == null) return Want(if (shape is Shape.Trapezoid) shape.copy(ownSide = 0) else shape, null)
    if (j.fit != Joint.Fit.Shared) return Want(shape, j)
    val up = was.shapeOf(j.parent)!!
    val place = was.figures.firstOrNull { it.id == id }?.joint?.takeIf { it.parent == j.parent && it.side == j.side && it.fit == Joint.Fit.Shared }?.place ?: 2
    if (fits(was, shape, j)!!) return Want(shape, j.copy(place = place)) // 辺の長さとの 0.006 までの差は [sharedWrong] で見る
    if (movedOnly(was, id, shape, j)) return Want(onEdge(shape, sideLength(up, j.side)!!)!!, j.copy(place = 2))
    if (shape !is Shape.Triangle || up !is Shape.Triangle) return Want(shape, j.copy(fit = Joint.Fit.Stepped, place = 1))
    return Want(shape, j.copy(place = place), if (j.side == 1) up.copy(b = shape.a) else up.copy(c = shape.a))
}

/** 図面全体の向きからの、実際の向きの差。離していない図形は、つながっている先と一緒に回る。 */
private fun turnOf(d: Drawing, id: ItemId): Float = d.figure(id).let { f -> if (f.joint == null || f.joint!!.fit == Joint.Fit.Apart) f.turn else turnOf(d, f.joint!!.parent) }
private fun mayTurn(d: Drawing, id: ItemId) = d.figure(id).joint?.fit == Joint.Fit.Apart && d.listed(id)

/** 名前などの、ファイルに残る形。 */
private fun clean(s: String) = s.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').replace(',', '，').trim()

/** 直しを待っている所。落ちた数に入れず、別に数える。 */
internal val known = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
private fun known(what: String) { known.getOrPut(what) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet() }

/** その操作が変えてよい物だけが変わったか。 */
internal fun editWrong(was: Drawing, edit: Edit, done: EditResult.Done): List<String> = buildList {
    val now = done.drawing
    val (before, after) = Look(was) to Look(now)
    addAll(broken(now) - broken(was).toSet())
    (crowded(now) - crowded(was)).let { if (it.isNotEmpty()) add("同じ辺に 2 つ付いた $it") }
    addAll(solvedWrong(now, after) - solvedWrong(was, before).toSet())
    (sharedWrong(now) - sharedWrong(was)).let { if (it.isNotEmpty()) add("親の辺と寸法が違う $it") }
    if (now.nextId < was.nextId) add("次の印が戻った ${was.nextId} → ${now.nextId}")

    /** 図面全体の値で、変えてよい物だけを揃えてから比べる。 */
    fun only(what: String, a: Drawing, b: Drawing) { if (a != b) add("$what のほかも変わった: $a → $b") }
    /**
     * 直接直した控除 [except] のほかは、付いた図形の中の同じ所に居る。付く先が変わったら (Seat の決まり)、図面での位置・向き・旗が同じ。
     * 図面の上で動かない操作 ([Edit.SwapWidthAndLength] など) と、消した図形に付いていた控除は、図面での場所が同じ。
     */
    fun seats(except: Set<ItemId>) {
        for (x in was.deductions) {
            if (x.id in except) continue
            val y = now.deductions.firstOrNull { it.id == x.id } ?: run { add("控除 ${x.id} が消えた"); null } ?: continue
            val (p, q) = before.deductions.getValue(x.id) to after.deductions.getValue(x.id)
            val shape = x.seat.on?.let { after.solved.shapes[it] }
            val fixed = x.seat.on != null && (shape == null || renames(edit) == x.seat.on) // 図面での場所を保つ
            val at = if (fixed) p.at else if (shape != null) worldFrom(shape, x.seat.at) else turned(x.seat.at, now.angle.toDouble())
            val may = mayBeOn(after, x.seat.on.takeIf { shape != null }, at)
            if (y.seat.on !in may) add("控除 ${x.id} は $may に付くはずが ${y.seat.on} に付いた (前は ${x.seat.on})")
            if (!near(q.at, at)) add("控除 ${x.id} の位置が $at でなく ${q.at} (${x.seat} → ${y.seat})")
            if (y.seat.on == x.seat.on && !fixed) { if (x.seat != y.seat && !(x.seat.copy(flag = null) == y.seat && near(p.flag.takeIf { shape == null } ?: worldFrom(shape!!, x.seat.flag!!), q.flag, 0.003))) add("控除 ${x.id} の付き方が変わった ${x.seat} → ${y.seat}"); continue }
            if (fixed) { if (!samePlace(p, if (y.seat.on == x.seat.on && x.seat.flag == null) q.copy(flag = p.flag) else q, 0.003)) add("付く先が変わった控除 ${x.id} が動いた $p → $q"); continue }
            if (shape == null) { if (!near(q.flag, turned(turned(p.flag, -was.angle.toDouble()), now.angle.toDouble()), 0.003)) add("付く先が変わった控除 ${x.id} の旗が動いた ${p.flag} → ${q.flag}"); continue }
            // 自動だった旗は、図形と一緒に動いた後の自動の場所。新しい先でもそこが自動の場所 (0.002 以内) なら、自動のままでよい
            val old = before.solved.shapes.getValue(x.seat.on!!)
            val flags = x.seat.flag?.let { listOf(worldFrom(shape, it)) } ?: listOf(autoFlag(shape, at))
            if (flags.none { near(q.flag, it, 0.003) }) add("付く先が変わった控除 ${x.id} の旗が $flags でなく ${q.flag}")
            if (p.turn != null && !turnNear(q.turn!!, p.turn + shape.getLine(0).getAngle() - old.getLine(0).getAngle())) add("付く先が変わった控除 ${x.id} の向き ${p.turn} → ${q.turn}")
        }
    }
    fun others(except: Set<ItemId>) {
        val (a, b) = listOf(was, now).map { d -> d.figures.filter { it.id !in except } to d.deductions.filter { it.id !in except }.map { it.copy(seat = Seat(null, Point(0.0, 0.0))) } }
        seats(except)
        if (a.first != b.first) add("ほかの図形が変わった ${a.first - b.first.toSet()} → ${b.first - a.first.toSet()}")
        if (a.second != b.second) add("ほかの控除が変わった ${a.second - b.second.toSet()} → ${b.second - a.second.toSet()}")
    }
    fun frame() = only("図形と控除", was.copy(figures = emptyList(), deductions = emptyList(), nextId = 0), now.copy(figures = emptyList(), deductions = emptyList(), nextId = 0))
    fun still(except: Set<ItemId> = emptySet()) {
        for ((id, c) in before.corners) if (id !in except && !sameCorners(c, after.corners[id])) add("$id が動いた $c → ${after.corners[id]}")
        for ((id, p) in before.deductions) if (id !in except && was.deduction(id).seat.on !in except && after.deductions[id]?.let { samePlace(p, if (was.deduction(id).seat.flag == null) it.copy(flag = p.flag) else it) } == false) add("控除 $id が動いた $p → ${after.deductions[id]}")
    }
    /** 形は変わらず、場所と向きだけが変わる。 */
    fun congruent() {
        if (!near(before.solved.area, after.solved.area, 0.0)) add("面積 ${before.solved.area} → ${after.solved.area}")
        for ((id, c) in before.corners) {
            val e = after.corners[id] ?: continue
            for (i in c.indices) for (j in 0 until i) if (!near(hypot(c[i].x - c[j].x, c[i].y - c[j].y), hypot(e[i].x - e[j].x, e[i].y - e[j].y))) { add("$id の形が変わった"); return@congruent }
        }
        for (x in was.deductions) {
            if (now.deductions.first { it.id == x.id }.seat.on != x.seat.on) continue // 付く先が変わった物は seats で見る
            val on = x.seat.on?.let { before.solved.shapes[it] to after.solved.shapes[it] } ?: continue
            val (p, q) = before.deductions.getValue(x.id) to after.deductions.getValue(x.id)
            if (!near(localIn(on.first!!, p.at), localIn(on.second!!, q.at)) || !near(localIn(on.first!!, p.flag), localIn(on.second!!, q.flag), 0.003)) add("控除 ${x.id} が図形の中で動いた")
            val (l, m) = on.first!!.getLine(0).getAngle() to on.second!!.getLine(0).getAngle()
            if (p.turn != null && !turnNear(p.turn - l, q.turn!! - m)) add("控除 ${x.id} の図形に対する向き ${p.turn - l} → ${q.turn - m}")
        }
    }
    /** 呼び方だけが変わり、図面の上では何も動かない。A 辺が移るので、図形の中の位置は変わってよい。 */
    fun sameOnTheDrawing(id: ItemId) {
        frame(); others(was.branch(id))
        if (was.figures.map { it.id } != now.figures.map { it.id } || was.deductions.map { it.copy(seat = Seat(it.seat.on, Point(0.0, 0.0))) } != now.deductions.map { it.copy(seat = Seat(it.seat.on, Point(0.0, 0.0))) }) add("並びか控除が変わった")
        if (!near(before.solved.area, after.solved.area, 0.0)) add("面積 ${before.solved.area} → ${after.solved.area}")
        for ((i, c) in before.corners) {
            val e = after.corners[i]
            if (e == null || c.size != e.size || c.any { p -> e.none { near(p, it) } } || e.any { p -> c.none { near(p, it) } }) add("$i の形か場所が変わった $c → $e")
        }
        for ((i, s) in before.solved.shapes) if (was.figure(i).number != null && s is Triangle && !near(s.pointnumber.toPoint(), (after.solved.shapes[i] as Triangle).pointnumber.toPoint())) add("$i の番号丸が動いた")
        for ((i, p) in before.deductions) after.deductions.getValue(i).let { q -> if (!samePlace(p, if (was.deduction(i).seat.flag == null) q.copy(flag = p.flag) else q)) add("控除 $i が動いた $p → $q") }
    }
    fun figure(id: ItemId, change: (Figure) -> Figure) {
        val (f, g) = was.figure(id) to now.figure(id)
        if (change(f) != g) add("$id が ${change(f)} でなく $g")
    }
    /** この操作で、付いていた図形の外へ出た物 (別の図形に付け直した物も) は必ず知らせ、ほかは知らせない。 */
    fun outsideIsTrue() {
        for (x in was.deductions) {
            val on = x.seat.on ?: continue
            val inside = before.solved.shapes.getValue(on).surelyHolds(before.deductions.getValue(x.id).at)
            val still = after.solved.shapes[on].let { if (it == null) false else it.surelyHolds(after.deductions.getValue(x.id).at) }
            val told = x.id in done.outside
            if (inside == true && still == false && !told) add("外へ出た控除 ${x.id} を知らせない")
            if ((inside == false || still == true) && told) add("外へ出ていない控除 ${x.id} を知らせた")
        }
        if (done.outside.toSet().size != done.outside.size || done.outside.any { i -> was.deductions.none { it.id == i } }) add("知らせた物 ${done.outside}")
    }
    /** 先の図形 [ids] は、親の辺に従う寸法と、離した図形の向きのほかは変わらない。 */
    fun followers(ids: Set<ItemId>, root: ItemId) {
        val degrees = turnOf(now, root) - turnOf(was, root)
        for (id in ids) {
            val (f, h) = was.figure(id) to now.figure(id)
            if (!f.usable) { if (f != h) add("図にならない $id が変わった"); continue }
            val turn = when { !mayTurn(now, id) -> 0f; mayTurn(was, id) -> f.turn + degrees; else -> turnOf(now, h.joint!!.parent) }
            if (f.copy(form = Form.Unusable(null), turn = 0f) != h.copy(form = Form.Unusable(null), turn = 0f)) add("先の $id が変わった $f → $h")
            if (!turnNear(turn.toDouble(), h.turn.toDouble())) add("先の $id の向きが $turn でなく ${h.turn}")
            val (old, new) = listOf(was, now).map { d -> sideLength(d.shapeOf(f.joint!!.parent)!!, f.joint!!.side)!! }
            if (f.joint!!.fit != Joint.Fit.Shared || near(old, new, 1e-6)) { if (was.shapeOf(f.id) != now.shapeOf(h.id)) add("先の $id の寸法 ${was.shapeOf(f.id)} → ${now.shapeOf(h.id)}") }
            else {
                val (s, t) = was.shapeOf(f.id)!! to now.shapeOf(h.id)!!
                val same = when (s) { // 従うのは 1 つの長さだけ
                    is Shape.Triangle -> t is Shape.Triangle && s.copy(a = t.a) == t
                    is Shape.Trapezoid -> t is Shape.Trapezoid && (if (s.ownSide == 0) s.copy(near = t.near) else s.copy(length = t.length)) == t
                }
                if (!same || !near(ownLength(t), new)) add("先の $id が親の辺 $new に合っていない $s → $t")
            }
        }
    }
    /** 足した・直した図形 [g] と、一緒に変わった親。変わった図形を返す。 */
    fun attached(g: Figure, shape: Shape, joint: Joint?): Set<ItemId> {
        val w = want(was, g.id, shape, joint)
        if (g.joint != w.joint) add("つなぎが ${w.joint} でなく ${g.joint}")
        val typed = lengths(w.shape).zip(now.shapeOf(g.id)?.let(::lengths).orEmpty())
        val s = w.shape
        // 三角形の先に付いた、幅より延長が短い四角は、横腹で付いた形に書き換わる (同じ形)
        val turnedOver = edit is Edit.AddFigure && s is Shape.Trapezoid && s.ownSide == 0 && w.joint?.let { was.shapeOf(it.parent) } is Shape.Triangle && abs(s.near - s.far) < SAME && s.length < s.near - SAME
        if (turnedOver) (s as Shape.Trapezoid).let { if (!near(ownLength(now.shapeOf(g.id)!!), s.near.toDouble(), SAME) || (now.shapeOf(g.id) as Shape.Trapezoid).let { t -> t.ownSide != 3 || t.near != s.length || t.far != s.length }) add("横腹で付くはずの四角 $s → ${now.shapeOf(g.id)}") }
        else if (now.shapeOf(g.id)?.javaClass != s.javaClass || typed.any { (a, b) -> !near(a.toDouble(), b.toDouble(), if (w.joint?.fit == Joint.Fit.Shared) SAME else 0.0) } ||
            s is Shape.Trapezoid && (now.shapeOf(g.id) as Shape.Trapezoid).let { it.align != s.align || it.ownSide != s.ownSide }) add("寸法が $s でなく ${now.shapeOf(g.id)}")
        val turn = when {
            joint == null -> if (shape is Shape.Trapezoid) 0f else was.figures.firstOrNull { it.id == g.id }?.turn ?: 0f
            !mayTurn(now, g.id) -> 0f
            was.figures.any { it.id == g.id } && mayTurn(was, g.id) && was.figure(g.id).joint!!.let { it.parent == joint.parent && it.side == joint.side } -> was.figure(g.id).turn
            else -> turnOf(was, joint.parent)
        }
        if (!turnNear(turn.toDouble(), g.turn.toDouble())) add("${g.id} の向きが $turn でなく ${g.turn}")
        if (w.parent == null) return now.branch(g.id) + g.id
        val p = joint!!.parent
        val (f, h) = was.figure(p) to now.figure(p)
        if (!sameShape(w.parent, now.shapeOf(h.id)) || f.copy(form = Form.Unusable(null)) != h.copy(form = Form.Unusable(null))) add("親が ${w.parent} でなく $h (前は $f)")
        return was.branch(p) + now.branch(p)
    }
    if (edit !is Edit.ChangeFigure && edit !is Edit.AddFigure && edit !is Edit.RemoveFigure && done.outside.isNotEmpty()) add("形を変えないのに、はみ出したと知らせた ${done.outside}")

    when (edit) {
        is Edit.AddFigure -> {
            frame(); outsideIsTrue()
            val new = now.figures.lastOrNull()
            if (now.figures.size != was.figures.size + 1 || new == null) add("図形が ${was.figures.size} → ${now.figures.size}")
            else {
                val touched = attached(new, edit.shape, edit.joint)
                others(touched); still(touched)
                if (new.copy(form = Form.Unusable(null), turn = 0f) != Figure(new.id, Form.Unusable(null), name = clean(edit.name))) add("足した物 $edit → $new")
                new.joint?.parent?.let { p -> followers(touched - new.id - p, p) }
                if (new.id.value < was.nextId) add("使った印 ${new.id} をまた使った")
            }
        }
        is Edit.ChangeFigure -> {
            frame(); outsideIsTrue()
            val (f, g) = was.figure(edit.id) to now.figure(edit.id)
            val touched = attached(g, edit.shape, edit.joint) + was.branch(edit.id)
            others(touched); still(touched)
            val own = now.branch(edit.id)
            followers(own - edit.id, edit.id)
            edit.joint?.parent?.let { p -> followers(touched - own - p, p) }
            val rest = if (was.shapeOf(f.id)!!.javaClass == edit.shape.javaClass) f
                else f.copy(number = null, labels = Labels(station = f.labels.station, movedStation = f.labels.movedStation), unread = f.unread.filterKeys { it >= 28 })
            if (rest.copy(form = Form.Unusable(null), turn = 0f, name = clean(edit.name)) != g.copy(form = Form.Unusable(null), turn = 0f)) add("直した図形のほかの値 $f → $g")
        }
        is Edit.RemoveFigure -> {
            frame(); outsideIsTrue(); others(setOf(edit.id))
            if (now.figures.any { it.id == edit.id } || now.figures.size != was.figures.size - 1) add("消えていない ${edit.id}")
            if (now.deductions.map { it.copy(seat = Seat(null, Point(0.0, 0.0))) } != was.deductions.map { it.copy(seat = Seat(null, Point(0.0, 0.0))) }) add("控除まで変わった")
            still(setOf(edit.id))
        }
        is Edit.SwapWidthAndLength -> {
            sameOnTheDrawing(edit.id)
            val (s, t) = was.shapeOf(edit.id) as Shape.Trapezoid to now.shapeOf(edit.id) as Shape.Trapezoid
            if (!near(t.length.toDouble(), s.near.toDouble()) || !near(t.near.toDouble(), s.length.toDouble())) add("入れ替わっていない $s → $t")
        }
        is Edit.ReverseDirection -> {
            sameOnTheDrawing(edit.id)
            val (s, t) = was.shapeOf(edit.id) as Shape.Trapezoid to now.shapeOf(edit.id) as Shape.Trapezoid
            if (!near(s.near.toDouble(), t.far.toDouble()) || !near(s.far.toDouble(), t.near.toDouble()) || s == t && s.near != s.far) add("向きが逆になっていない $s → $t")
        }
        is Edit.NextPlace -> {
            outsideIsTrue(); frame(); others(setOf(edit.id)); congruent(); still(was.branch(edit.id))
            val place = was.figure(edit.id).joint!!.place
            if (now.figure(edit.id).joint!!.place == place) add("寄せが変わらない")
            figure(edit.id) { f -> f.copy(form = (f.form as Form.Own).copy(place = now.figure(edit.id).joint!!.place)) }
        }
        is Edit.Paint -> { frame(); others(setOf(edit.id)); still(); figure(edit.id) { it.copy(color = edit.color) } }
        is Edit.MoveNumber -> {
            frame(); others(setOf(edit.id)); still()
            figure(edit.id) { it.copy(number = now.figure(edit.id).number) }
            if ((edit.to == null) != (now.figure(edit.id).number == null)) add("番号丸 ${edit.to} → ${now.figure(edit.id).number}")
            edit.to?.let { to -> if (!near(localIn(after.solved.shapes.getValue(edit.id), to), now.figure(edit.id).number!!)) add("番号丸が $to でなく ${now.figure(edit.id).number}") }
        }
        is Edit.PlaceLabels -> { frame(); others(setOf(edit.id)); still(); figure(edit.id) { it.copy(labels = edit.labels) } }
        is Edit.TurnAll -> {
            only("向き", was, now.copy(angle = was.angle)); seats(emptySet()); congruent()
            for ((id, c) in before.corners) if (!sameCorners(c.map { turned(it, edit.degrees.toDouble()) }, after.corners[id], 0.01)) add("$id が ${edit.degrees} 度回っていない $c → ${after.corners[id]}")
            for ((id, p) in before.deductions) after.deductions.getValue(id).let { q ->
                if (!near(turned(p.at, edit.degrees.toDouble()), q.at, 0.01) || !near(turned(p.flag, edit.degrees.toDouble()), q.flag, 0.01)) add("控除 $id が ${edit.degrees} 度回っていない $p → $q")
            }
        }
        is Edit.TurnPart -> {
            val branch = was.branch(edit.id)
            frame(); others(branch); congruent(); still(branch)
            for (id in branch) figure(id) { it.copy(turn = now.figure(id).turn) }
            for (id in was.branch(edit.id)) if (was.shapeOf(id) != null) {
                val (l, m) = before.solved.shapes.getValue(id).getLine(0).getAngle() to after.solved.shapes.getValue(id).getLine(0).getAngle()
                if (!turnNear(l + edit.degrees, m, 0.01)) add("$id が ${edit.degrees} 度回っていない $l → $m")
            }
        }
        is Edit.AddDeduction -> {
            frame(); still()
            val new = now.deductions.lastOrNull()
            if (now.deductions.size != was.deductions.size + 1 || new == null) add("控除が ${was.deductions.size} → ${now.deductions.size}")
            else {
                others(setOf(new.id))
                if (new.name != clean(edit.name) || new.hole != edit.hole) add("足した物 $edit → $new")
                if (!near(after.deductions.getValue(new.id).at, edit.at)) add("${edit.at} に置いたのに ${after.deductions[new.id]}")
                setOf(after.solved.figureAt(edit.at)).let { if (new.seat.on !in it) add("$it でなく ${new.seat.on} に付いた") }
                if (new.id.value < was.nextId) add("使った印 ${new.id} をまた使った")
            }
        }
        is Edit.ChangeDeduction -> {
            frame(); others(setOf(edit.id)); still(setOf(edit.id))
            val (x, y) = was.deduction(edit.id) to now.deduction(edit.id)
            if (y.name != clean(edit.name) || y.hole != edit.hole) add("直した物 $edit → $y")
            if (edit.at == null && (x.seat.at != y.seat.at || x.seat.on != y.seat.on)) add("場所を変えないのに ${x.seat} → ${y.seat}")
            // 人が動かした時は、その場所の図形を選び直す
            edit.at?.let { at -> setOf(after.solved.figureAt(at)).let { if (y.seat.on !in it) add("$it でなく ${y.seat.on} に付いた") } }
            edit.at?.let { if (!near(after.deductions.getValue(edit.id).at, it)) add("$it に動かしたのに ${after.deductions[edit.id]}") }
        }
        is Edit.RemoveDeduction -> {
            frame(); others(setOf(edit.id)); still(setOf(edit.id))
            if (now.deductions.any { it.id == edit.id } || now.deductions.size != was.deductions.size - 1) add("消えていない ${edit.id}")
        }
        is Edit.MoveFlag -> {
            frame(); others(setOf(edit.id)); still(setOf(edit.id))
            val (x, y) = was.deduction(edit.id) to now.deduction(edit.id)
            if (x.copy(seat = x.seat.copy(flag = null)) != y.copy(seat = y.seat.copy(flag = null))) add("旗のほかも変わった $x → $y")
            if (!near(after.deductions.getValue(edit.id).flag, edit.to, 0.003)) add("旗を ${edit.to} へ動かしたのに ${after.deductions[edit.id]}")
        }
        is Edit.TurnDeduction -> {
            frame(); others(setOf(edit.id)); still(setOf(edit.id))
            val (x, y) = was.deduction(edit.id) to now.deduction(edit.id)
            if (x.hole is Hole.Circle && x != y) add("円の向きが変わった $x → $y")
            if (x.copy(seat = x.seat.copy(turn = 0.0)) != y.copy(seat = y.seat.copy(turn = 0.0))) add("向きのほかも変わった $x → $y")
            val (p, q) = before.deductions.getValue(edit.id) to after.deductions.getValue(edit.id)
            if (p.turn != null && !turnNear(p.turn + edit.degrees, q.turn!!)) add("${edit.degrees} 度回っていない ${p.turn} → ${q.turn}")
        }
        is Edit.SetTitle -> only("見出し", was.copy(title = edit.title.run { Title(clean(project), clean(route), clean(company), clean(sheet)) }), now)
        is Edit.SetNumbering -> only("番号", was.copy(numbering = edit.numbering), now)
        is Edit.SetTextSize -> only("文字", was.copy(text = edit.text), now)
    }
}

/** 図面の上では何も動かさず、図形の呼び方だけを変える操作の相手。 */
private fun renames(edit: Edit): ItemId? = (edit as? Edit.SwapWidthAndLength)?.id ?: (edit as? Edit.ReverseDirection)?.id

/** [must] は、断らなければいけない理由 (どれか 1 つを返せばよい。空なら断る必要が無い)。[may] は、断ってもよい理由。 */
internal class Reasons(val must: Set<Refusal>, val may: Set<Refusal> = emptySet())

internal fun reasons(d: Drawing, edit: Edit): Reasons {
    fun ok(v: Float) = v > 0f && v <= 100_000f
    fun wide(v: Float) = v >= 0.1f && ok(v) // 台形と控除の下限
    fun ok(p: Point?) = p == null || abs(p.x) <= 1e7 && abs(p.y) <= 1e7
    fun ok(h: Hole) = when (h) { is Hole.Circle -> wide(h.diameter); is Hole.Box -> wide(h.width) && wide(h.height) }
    val must = mutableSetOf<Refusal>()
    val may = mutableSetOf<Refusal>()
    fun unless(good: Boolean, why: Refusal) { if (!good) must += why }
    fun size(s: Shape) {
        if (!lengths(s).all { if (s is Shape.Triangle) ok(it) else wide(it) }) must += Refusal.BadSize
        else if (s is Shape.Triangle && !(s.a + s.b > s.c && s.b + s.c > s.a && s.c + s.a > s.b)) must += Refusal.NotATriangle
    }
    fun joint(s: Shape, j: Joint?, own: ItemId?) {
        if (j == null) return
        val at = d.figures.indexOfFirst { it.id == j.parent && it.usable }
        if (at < 0) { must += Refusal.NoSuchParent; if (j.parent.value == d.nextId) may += Refusal.ParentNotBefore; return } // まだ無い図形。これから足す自分の印と同じ
        if (own != null && at >= d.figures.indexOfFirst { it.id == own }) must += Refusal.ParentNotBefore
        val parent = d.figures[at]
        val up = d.shapeOf(parent.id)!!
        if (j.side !in 1..(if (up is Shape.Trapezoid) 3 else 2) || j.place !in 0..2) { must += Refusal.BadSide; return }
        val was = own?.let { d.figure(it).joint }
        val moved = was?.parent != j.parent || was.side != j.side
        // 親が自分の親に付いている横腹には、つなげない
        if (moved && up is Shape.Trapezoid && parent.joint != null && up.ownSide == j.side) must += Refusal.SideTaken
        if (j.fit != Joint.Fit.Shared || must.isNotEmpty()) return
        val only = !fits(d, s, j)!! && movedOnly(d, own, s, j)
        val fits = fits(d, s, j)!! || only
        if (only) when (val t = onEdge(s, sideLength(up, j.side)!!)) {
            null -> must += Refusal.BadSize
            is Shape.Triangle -> if (!(t.a + t.b > t.c && t.b + t.c > t.a && t.c + t.a > t.b)) must += Refusal.NotATriangle
            is Shape.Trapezoid -> if (!lengths(t).all(::wide)) must += Refusal.BadSize
        }
        if (!fits && (s !is Shape.Triangle || up !is Shape.Triangle)) return // 段差になる
        if ((moved || was!!.fit != Joint.Fit.Shared) && d.figures.any { it.id != own && it.usable && it.parent == j.parent && it.joint!!.side == j.side && it.joint!!.fit == Joint.Fit.Shared }) must += Refusal.SideTaken
        if (s is Shape.Trapezoid && s.ownSide != 0) may += Refusal.BadSize // 斜めの横腹は、少しの差でも合わせられないことがある
        if (!fits) { // 親の辺が変わるので、親やその先が閉じなくなることがある
            val p = (up as Shape.Triangle).let { if (j.side == 1) it.copy(b = s.let(::ownLength).toFloat()) else it.copy(c = ownLength(s).toFloat()) }
            if (!(p.a + p.b > p.c && p.b + p.c > p.a && p.c + p.a > p.b)) must += Refusal.NotATriangle
            may += setOf(Refusal.NotATriangle, Refusal.BadSize)
        }
    }
    val id = when (edit) {
        is Edit.ChangeFigure -> edit.id; is Edit.RemoveFigure -> edit.id; is Edit.SwapWidthAndLength -> edit.id; is Edit.ReverseDirection -> edit.id; is Edit.NextPlace -> edit.id
        is Edit.Paint -> edit.id; is Edit.MoveNumber -> edit.id; is Edit.PlaceLabels -> edit.id; is Edit.TurnPart -> edit.id
        is Edit.ChangeDeduction -> edit.id; is Edit.RemoveDeduction -> edit.id; is Edit.MoveFlag -> edit.id; is Edit.TurnDeduction -> edit.id
        else -> null
    }
    val onHole = edit is Edit.ChangeDeduction || edit is Edit.RemoveDeduction || edit is Edit.MoveFlag || edit is Edit.TurnDeduction
    // 相手が無ければ、ほかの値がどうでもその理由
    if (id != null && (if (onHole) d.deductions.none { it.id == id } else d.figures.none { it.id == id && it.usable })) return Reasons(setOf(Refusal.NoSuchItem))
    when (edit) {
        is Edit.AddFigure -> { size(edit.shape); joint(edit.shape, edit.joint, null); if (edit.joint == null && d.figures.any { it.usable }) must += Refusal.NoSuchParent }
        is Edit.ChangeFigure -> {
            size(edit.shape); joint(edit.shape, edit.joint, edit.id)
            val f = d.figure(edit.id)
            // 先の図形が閉じなくなる、付いている辺が無くなる
            val children = d.figures.filter { it.parent == edit.id && it.usable }
            if (children.isNotEmpty()) may += setOf(Refusal.NotATriangle, Refusal.BadSize)
            if (children.any { sideLength(edit.shape, it.joint!!.side) == null }) must += Refusal.BadSide
            if (edit.shape is Shape.Trapezoid && edit.joint != null && children.any { it.joint!!.side == edit.shape.ownSide } && (d.shapeOf(f.id) as? Shape.Trapezoid)?.ownSide != edit.shape.ownSide) must += Refusal.SideTaken
            if (f.joint != null && edit.joint == null) must += Refusal.BadSide // 離すと原点へ飛ぶ
        }
        is Edit.RemoveFigure -> { unless(d.figures.none { it.parent == edit.id }, Refusal.HasChildren); unless(d.figures.count { it.usable } > 1, Refusal.LastFigure) }
        is Edit.SwapWidthAndLength, is Edit.ReverseDirection -> {
            val f = d.figure(id!!)
            val s = d.shapeOf(f.id) as? Shape.Trapezoid
            unless(s != null && f.joint != null && if (edit is Edit.SwapWidthAndLength) abs(s.near - s.far) < SAME else s.ownSide != 0, Refusal.CannotSwap)
            // 先の図形が付いていると、付け替えられる辺が無いことがある
            if (s != null && d.figures.any { it.parent == id }) may += Refusal.CannotSwap
        }
        is Edit.NextPlace -> d.figure(edit.id).let { f -> if (f.joint == null || f.joint!!.fit == Joint.Fit.Shared || fits(d, d.shapeOf(f.id)!!, f.joint!!)!!) must += Refusal.BadSide }
        is Edit.MoveNumber -> { unless(ok(edit.to), Refusal.BadSize); unless(d.shapeOf(edit.id) is Shape.Triangle, Refusal.NotATriangle) }
        is Edit.PlaceLabels -> unless(d.shapeOf(edit.id) !is Shape.Trapezoid || edit.labels == Labels(station = edit.labels.station, movedStation = edit.labels.movedStation), Refusal.NotATriangle)
        is Edit.TurnAll -> unless(edit.degrees.isFinite(), Refusal.BadSize)
        is Edit.TurnPart -> { unless(edit.degrees.isFinite(), Refusal.BadSize); unless(d.listed(edit.id) && d.figure(edit.id).joint?.fit == Joint.Fit.Apart, Refusal.NotApart) }
        is Edit.AddDeduction -> { unless(edit.name.isNotBlank(), Refusal.NoName); unless(ok(edit.hole) && ok(edit.at), Refusal.BadSize) }
        is Edit.ChangeDeduction -> { unless(edit.name.isNotBlank(), Refusal.NoName); unless(ok(edit.hole) && ok(edit.at), Refusal.BadSize) }
        is Edit.MoveFlag -> unless(ok(edit.to), Refusal.BadSize)
        is Edit.TurnDeduction -> unless(edit.degrees.isFinite(), Refusal.BadSize)
        is Edit.SetTextSize -> unless(listOf(edit.text.screen, edit.text.paperMm, edit.text.listScale).all { it == null || it > 0f && it.isFinite() } && (edit.text.paperMm ?: 2f) >= 1.8f, Refusal.BadSize)
        is Edit.Paint, is Edit.RemoveDeduction, is Edit.SetTitle, is Edit.SetNumbering -> Unit
    }
    return Reasons(must, may)
}

/** 操作 1 つを行い、守られなかった事を返す。続きに使う図面も返す。 */
internal fun step(was: Drawing, edit: Edit): Pair<Drawing, List<String>> {
    val kept = was.kept()
    val result = try { edit(was, edit) } catch (e: Throwable) { return was to listOf("例外 $e ${e.stackTrace.firstOrNull()}") }
    val wrong = mutableListOf<String>()
    if (was != kept) wrong += "元の図面が書き換わった $kept → $was"
    when (result) {
        is EditResult.Refused -> {
            val why = reasons(was, edit)
            if (result.reason !in why.must + why.may) wrong += if (why.must.isEmpty()) "断る理由が無いのに断った ${result.reason}" else "断った理由が ${why.must} でなく ${result.reason}"
            return was to wrong
        }
        is EditResult.Done -> {
            reasons(was, edit).must.let { if (it.isNotEmpty()) wrong += "断るはずの操作が通った $it" }
            if (wrong.isNotEmpty()) return result.drawing to wrong
            wrong += try { editWrong(was, edit, result) } catch (e: Throwable) { listOf("計算の例外 $e ${e.stackTrace.take(3)}") }
            if (was != kept) wrong += "計算で元の図面が書き換わった"
            return result.drawing to wrong
        }
    }
}

/** 1 枚の図面についての確かめ全部。 */
internal fun drawingWrong(d: Drawing, times: Int = 1, paper: Boolean = false): List<String> = try {
    val look = Look(d)
    broken(d) + solvedWrong(d, look) + reopenedWrong(d, times, look) + totalsWrong(d, paper, look.solved)
} catch (e: Throwable) { listOf("例外 $e ${e.stackTrace.take(3)}") }
