package com.jpaver.trianglelist.drawing

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.centimetres
import com.jpaver.trianglelist.editmodel.flagOn
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * [Drawing] から計算した物。画面・題名・計算書・図面は全部ここから読む。
 * [triangles] [mixed] [deductions] は今の描画と出力がそのまま受け取れる形 (控除は実寸・下向き)。
 */
class Solved(
    val drawing: Drawing,
    val triangles: TriangleList,
    val mixed: MixedShapes,
    val deductions: DeductionList,
    val shapes: Map<ItemId, CycleShape>,
    val figureArea: Double,
    val deductionArea: Double,
) {
    val area: Double get() = figureArea - deductionArea

    /** 画面に出る番号 (1 から)。図にならない行には無い。 */
    fun numberOf(id: ItemId): Int? = shapes[id]?.mynumber
}

/** 図形の中の位置と、図面の座標 (実寸・上向き) の行き来。原点は A 辺の始点、x は A 辺の向き。 */
class Frame(val origin: Point, val angle: Double) {
    private val cos = cos(angle * PI / 180)
    private val sin = sin(angle * PI / 180)

    fun toDrawing(local: Point): Point =
        Point(origin.x + local.x * cos - local.y * sin, origin.y + local.x * sin + local.y * cos)

    fun toLocal(p: Point): Point {
        val x = p.x - origin.x
        val y = p.y - origin.y
        return Point(x * cos + y * sin, y * cos - x * sin)
    }
}

fun CycleShape.frame(): Frame = getLine(0).let { Frame(Point(it.left.x, it.left.y), it.left.calcAngleWithXAxis(it.right)) }

/** どの図形にも付かない物の座標。図面全体の向きを当てる前が、図形の中の位置に当たる。 */
val Drawing.frame: Frame get() = Frame(Point(0.0, 0.0), angle.toDouble())

/** 図形 [id] の座標。null (図面に置いた物) と、図にならない行は図面の座標。 */
fun Solved.frameOf(id: ItemId?): Frame = shapes[id]?.frame() ?: drawing.frame

/** 縁の上とみなす幅 (m)。前の版は座標を Float で書くので、読み書きの誤差で付く先が変わらないだけの幅を取る。 */
private const val EDGE = 1e-4

private fun CycleShape.holds(p: PointXY) = containsPoint(p) || edgeDistance(p) <= EDGE

/** 点 [p] (図面の座標) の下の図形。縁の上も乗っているとみなす。重なる所は一覧の三角形、台形、台形の先の三角形の順。 */
fun Solved.figureAt(p: Point): ItemId? {
    val at = PointXY(p.x, p.y)
    val shape = (triangles.trilist + mixed.all).firstOrNull { it.holds(at) }
    return shapes.entries.firstOrNull { it.value === shape }?.key
}

/**
 * 控除の付く先を [Seat] の決まりに合わせる。図面での位置・向き・旗は変えない。
 * 付く先が変わる時は、自動の旗も今の場所に固定する (新しい先でも自動の場所と同じなら、自動のまま)。
 */
internal fun reseat(solved: Solved, deduction: Deduction): Deduction {
    val seat = deduction.seat
    val now = seat.on?.takeIf { it in solved.shapes }
    val from = solved.frameOf(seat.on)
    val at = from.toDrawing(seat.at)
    if (now != null && solved.shapes.getValue(now).holds(PointXY(at.x, at.y))) return deduction
    val on = solved.figureAt(at) ?: now
    if (on == seat.on) return deduction
    val to = solved.frameOf(on)
    val flag = seat.flag?.let(from::toDrawing) ?: automaticFlag(at, solved.shapes[now])
    return deduction.copy(seat = Seat(
        on, tidy(to.toLocal(at)), tidyAngle(seat.turn + from.angle - to.angle),
        if (isAutomatic(flag, at, solved.shapes[on])) null else tidy(to.toLocal(flag)),
    ))
}

/** 旗が自動の位置にあるとみなす差 (m)。 */
private const val SAME = 2e-3

/** 旗の先 [flag] が、[shape] に乗る控除 [at] の自動の場所にあるか。 */
internal fun isAutomatic(flag: Point, at: Point, shape: CycleShape?): Boolean =
    automaticFlag(at, shape).let { abs(flag.x - it.x) <= SAME && abs(flag.y - it.y) <= SAME }

/** 動かしていない旗の先 (図面の座標)。どの図形にも付いていない控除は、今の画面と同じく原点。 */
internal fun automaticFlag(at: Point, shape: CycleShape?): Point {
    if (shape == null) return Point(0.0, 0.0)
    val probe = com.jpaver.trianglelist.editmodel.Deduction(point = PointXY(at.x, -at.y))
    probe.flagOn(shape, 1f)
    val flag = Point(probe.pointFlag.x, -probe.pointFlag.y)
    return if (flag.x.isFinite() && flag.y.isFinite()) flag else at // 辺の真上では折り返せない
}

/** 座標の行き来で付く端数を落とす。読んで書いて読んでも同じ値になる。 */
private fun tidy(v: Double) = round(v * 1e9) / 1e9 + 0.0
internal fun tidy(p: Point) = Point(tidy(p.x), tidy(p.y))

/** -180 より大きく 180 以下にする。 */
internal fun tidyAngle(degrees: Double): Double =
    tidy(degrees % 360).let { tidy(if (it <= -180) it + 360 else if (it > 180) it - 360 else it) }

private fun CycleShape.edgeDistance(p: PointXY): Double {
    val v = vertices()
    return v.indices.minOf { i ->
        val a = v[i]
        val side = a.vectorTo(v[(i + 1) % v.size])
        val t = (a.vectorTo(p).innerProduct(side) / side.innerProduct(side)).coerceIn(0.0, 1.0)
        p.lengthTo(a + side.scale(t))
    }
}

/**
 * 図面を計算する。同じ [Drawing] からは必ず同じ結果が出る。
 * 番号は 1 からのまま。[Numbering] は図面に書く時に当てる物 (DrawingFileWriter の開始番号と逆順) なので、ここでは当てない。
 */
fun solve(drawing: Drawing): Solved {
    val doc = DrawingFile.figureDoc(drawing)
    val triangles = CsvCodec.build(doc)
    val mixed = MixedShapes.of(doc, triangles)
    val others = mixed.all.associateBy { it.mynumber }
    val shapes = LinkedHashMap<ItemId, CycleShape>()
    var number = triangles.size()
    CsvCodec.figures(doc).forEachIndexed { i, row ->
        if (row.drawn) shapes[drawing.figures[i].id] = row.listNumber?.let { triangles.getBy(it) } ?: others.getValue(++number)
    }
    for (figure in drawing.figures) {
        val to = figure.number ?: continue
        val shape = shapes[figure.id] as? Triangle ?: continue
        shape.pointnumber = shape.frame().toDrawing(to).let { PointXY(it.x, it.y) }
        shape.pointNumber.flag.isMovedByUser = true
        shape.pointNumber.flag.isAutoAligned = false
    }
    val deductions = CsvCodec.buildDeductions(doc.copy(dedRows = DrawingFile.deductionRows(drawing, shapes)))
    return Solved(
        drawing, triangles, mixed, deductions, shapes,
        shapes.values.sumOf { it.hundredths() } / 100.0, deductions.dedlist_.sumOf { it.hundredths() } / 100.0,
    )
}

/*
 * 面積 (0.01 m2 単位) は計算書 (XLSX) の式と同じ: 0.01 m に丸めた長さから求め、1 つずつ 0.01 m2 に四捨五入してから足す。
 * Triangle.getArea と Deduction.getArea は丸める前の長さを Float で計算するので、0.01 m2 ずれることがある。
 */
private fun CycleShape.hundredths(): Long = when (this) {
    is Triangle -> {
        val (a, b, c) = length.map { centimetres(it.toDouble()).toDouble() }
        floor(sqrt(((a + b + c) * (b + c - a) * (c + a - b) * (a + b - c)).coerceAtLeast(0.0)) / 400 + 0.5).toLong()
    }
    is com.jpaver.trianglelist.editmodel.Deduction -> {
        val x = centimetres(lengthX.toDouble())
        if (type == "Box") (x * centimetres(lengthY.toDouble()) + 50) / 100 else (x * x * 785 + 50000) / 100000 // 3.14 × (x ÷ 2)2
    }
    else -> (getArea().toDouble() * 100).roundToLong()
}
