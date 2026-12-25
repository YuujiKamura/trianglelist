package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.editmodel.Rectangle
import kotlin.math.abs

/**
 * 図形の寸法と置き方。親の辺をそのまま使う図形 ([Shared]) は、その辺の長さを持たない (ADR 0013 決定 7)。
 * 全部の長さが入った [Shape] は [Drawing.shapeOf] で読み、[formOf] で戻す。
 */
sealed interface Form {
    /** 独立。 */
    data class Alone(val shape: Shape) : Form

    /** 親の辺をそのまま使う。[place] は、ファイルにある値を書き戻すためだけに持つ。 */
    data class Shared(val parent: ItemId, val side: Int, val rest: Rest, val place: Int = 2) : Form

    /** 自分の長さを持って親の辺に付く。 */
    data class Own(val parent: ItemId, val side: Int, val gap: Gap, val shape: Shape, val place: Int) : Form

    /**
     * 長さが読めない・閉じないなどで図にならない行 (親がそういう行の時も)。親を直しても、図にはならないまま。
     * [Figure.unread] に元の行を丸ごと持ち、番号には数える。
     */
    data class Unusable(val parent: ItemId?) : Form
}

/** 自分の長さを持つ理由。[Joint.Fit] の同じ名前の物。 */
enum class Gap(val fit: Joint.Fit) { Stepped(Joint.Fit.Stepped), Apart(Joint.Fit.Apart), Loose(Joint.Fit.Loose) }

/** 親の辺に載る長さを除いた寸法。名前の意味は [Shape] と同じ。 */
sealed interface Rest {
    data class Triangle(val b: Float, val c: Float) : Rest

    /** 起点側の底辺で付く台形。 */
    data class Trapezoid(val far: Float, val length: Float, val align: Int) : Rest

    /** 横腹で付く台形。延長は、親の辺から斜めの分を引いたもの。 */
    data class Flank(val near: Float, val far: Float, val align: Int, val ownSide: Int) : Rest
}

fun formOf(shape: Shape, joint: Joint?): Form = when (joint?.fit) {
    null -> Form.Alone(shape)
    Joint.Fit.Shared -> Form.Shared(joint.parent, joint.side, shape.rest(), joint.place)
    else -> Form.Own(joint.parent, joint.side, Gap.entries.first { it.fit == joint.fit }, shape, joint.place)
}

private fun Shape.rest(): Rest = when (this) {
    is Shape.Triangle -> Rest.Triangle(b, c)
    is Shape.Trapezoid -> if (ownSide == 0) Rest.Trapezoid(far, length, align) else Rest.Flank(near, far, align, ownSide)
}

/** 親の辺 [edge] に載せた寸法。横腹が、斜めの分より短い辺には載らないので null。 */
internal fun Shape.on(edge: Float): Shape? = rest().on(edge)

private fun Rest.on(edge: Float): Shape? = when (this) {
    is Rest.Triangle -> Shape.Triangle(edge, b, c)
    is Rest.Trapezoid -> Shape.Trapezoid(edge, far, length, align)
    is Rest.Flank -> {
        val parent = Rectangle(1.0, edge.toDouble(), edge.toDouble())
        val on = Rectangle(0.0, near.toDouble(), far.toDouble(), nodeA = parent, side = 2, alignment = align).also { it.ownSide = ownSide }
        Shape.Trapezoid(near, far, on.height.toFloat(), align, ownSide).takeIf { it.length > 0f }
    }
}

/** 辺 [side] (1=B 2=C 3=台形の D) の長さ。無い辺は null。 */
internal fun Shape.edge(side: Int): Float? = when (this) {
    is Shape.Triangle -> when (side) { 1 -> b; 2 -> c; else -> null }
    is Shape.Trapezoid -> when (side) {
        2 -> far
        1, 3 -> Rectangle(length.toDouble(), near.toDouble(), far.toDouble(), alignment = align).also { it.ownSide = side }.attachedLength.toFloat()
        else -> null
    }
}

/** 親の辺に載る自分の辺の長さ。 */
internal val Shape.attached: Float get() = when (this) {
    is Shape.Triangle -> a
    is Shape.Trapezoid -> if (ownSide == 0) near else edge(ownSide)!!
}

/** 全部の図形の寸法。親の辺をそのまま使う図形は、親から長さを読む。図にならない行は無い。 */
internal fun List<Figure>.shapes(): Map<ItemId, Shape> = HashMap<ItemId, Shape>().also { all ->
    for (f in this) all[f.id] = f.shapeOn(all) ?: continue
}

private fun Figure.shapeOn(parents: Map<ItemId, Shape>): Shape? = when (form) {
    is Form.Alone -> form.shape
    is Form.Own -> form.shape
    is Form.Shared -> parents[form.parent]?.edge(form.side)?.let { form.rest.on(it) }
    is Form.Unusable -> null
}

/** 座標から測った長さをファイルに書いた時の、端数の幅 (m)。 */
private const val NOISE = 1e-4f

/**
 * [Gap.Loose] の図形のうち、親の辺をそのまま使う図になる物を [Form.Shared] にする。
 * ファイルを読む時と操作の後の両方で通すので、開き直しても変わらない。
 */
internal fun List<Figure>.joined(): List<Figure> {
    val shapes = HashMap<ItemId, Shape>()
    return map { figure ->
        var f = figure
        val own = f.form as? Form.Own
        if (own?.gap == Gap.Loose) {
            val on = shapes[own.parent]?.edge(own.side)?.let { edge -> own.shape.on(edge) }
            // 台形は、載る限りいつも親の辺の長さで描かれる。三角形は書いてある A で描かれる
            if (on != null && (on is Shape.Trapezoid || abs(on.attached - own.shape.attached) <= NOISE)) {
                val (column, length) = own.shape.sharedCell()
                f = f.copy(form = formOf(on, f.joint!!.copy(fit = Joint.Fit.Shared)), unread = f.unread + (column to "$length"))
            }
        }
        f.shapeOn(shapes)?.let { shapes[f.id] = it }
        // 描くのに使われない列の値は、親の辺と同じになったら要らない
        // 自分の A を使う三角形は常に接続列を書き出す
        if (f.form is Form.Own && 18 in f.unread) return@map f.copy(unread = f.unread - 18)
        val shared = f.form as? Form.Shared ?: return@map f
        val shape = shapes[f.id] ?: return@map f
        val (column, length) = shape.sharedCell()
        val saved = f.unread[column]?.toFloatOrNull() ?: return@map f
        val stale = saved == length || shape is Shape.Triangle && (
            shapes[shared.parent] is Shape.Triangle || (18 in f.unread && abs(saved - length) > NOISE)
        )
        if (stale) f.copy(unread = f.unread - column) else f
    }
}

/** 親の辺から決まる長さの、ファイルの列と値。 */
internal fun Shape.sharedCell(): Pair<Int, Float> = when (this) {
    is Shape.Triangle -> 1 to a
    is Shape.Trapezoid -> if (ownSide == 0) 3 to near else 2 to length
}
