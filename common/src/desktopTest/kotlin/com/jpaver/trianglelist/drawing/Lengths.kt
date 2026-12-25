package com.jpaver.trianglelist.drawing

import kotlin.math.hypot
import kotlin.math.sqrt

/*
 * 図形の寸法を読む・作る所は、ここにまとめる (親の辺をそのまま使う図形の長さの持ち方が変わっても、直すのはここだけにする)。
 */

internal fun lengths(s: Shape) = when (s) {
    is Shape.Triangle -> listOf(s.a, s.b, s.c)
    is Shape.Trapezoid -> listOf(s.near, s.far, s.length)
}

/** 0.01 m 単位で見て同じ長さ。 */
internal const val SAME = 0.006

/** 台形の横腹 [side] (1 か 3) の長さ。 */
internal fun slope(s: Shape.Trapezoid, side: Int): Double {
    val x = when (s.align) { 1 -> (s.near + s.far) / 2.0; 2 -> s.far.toDouble(); else -> s.near.toDouble() }
    return hypot(s.length.toDouble(), x - if (side == 1) s.near else s.far)
}

/** 辺の長さ。無い辺は null。 */
internal fun sideLength(s: Shape, side: Int): Double? = when (s) {
    is Shape.Triangle -> when (side) { 1 -> s.b.toDouble(); 2 -> s.c.toDouble(); else -> null }
    is Shape.Trapezoid -> when (side) { 1, 3 -> slope(s, side); 2 -> s.far.toDouble(); else -> null }
}

/** 親の辺に載る自分の辺の長さ。 */
internal fun ownLength(s: Shape): Double = when (s) {
    is Shape.Triangle -> s.a.toDouble()
    is Shape.Trapezoid -> if (s.ownSide == 0) s.near.toDouble() else slope(s, s.ownSide)
}

/** 親の辺 [edge] に載る寸法。斜めの横腹が載らなければ null。 */
internal fun onEdge(s: Shape, edge: Double): Shape? = when (s) {
    is Shape.Triangle -> s.copy(a = edge.toFloat())
    is Shape.Trapezoid -> if (s.ownSide == 0) s.copy(near = edge.toFloat()) else {
        val shift = slope(s.copy(length = 0f), s.ownSide)
        if (edge > shift) s.copy(length = sqrt(edge * edge - shift * shift).toFloat()) else null
    }
}

/** 親の辺をそのまま使う図形なのに、寸法が親の辺と違う物。edit で作った図面では、いつも空。 */
internal fun sharedWrong(d: Drawing): Set<ItemId> = d.figures.filter { f ->
    f.usable && f.joint?.fit == Joint.Fit.Shared && !near(ownLength(d.shapeOf(f.id)!!), sideLength(d.shapeOf(f.joint!!.parent)!!, f.joint!!.side)!!)
}.map { it.id }.toSet()

/** 親の辺を使う図形の寸法を、親の辺の長さに合わせる。 */
internal fun fitted(d: Drawing, s: Shape, j: Joint?): Shape {
    if (j == null || j.fit != Joint.Fit.Shared) return s
    // 打った長さがある辺はその値 (画面も親の表の値を入れる)。台形の横腹だけは角から測る
    val parent = d.shapeOf(j.parent) ?: return s
    val edge = when {
        parent is Shape.Triangle -> if (j.side == 1) parent.b else parent.c
        parent is Shape.Trapezoid && j.side == 2 -> parent.far
        else -> solve(d).shapes.getValue(j.parent).getLine(j.side).length.toFloat()
    }
    return when (s) {
        is Shape.Triangle -> if (s.b + s.c > edge && kotlin.math.abs(s.b - s.c) < edge) s.copy(a = edge) else Shape.Triangle(edge, Math.round(edge * 90) / 100f, Math.round(edge * 80) / 100f)
        is Shape.Trapezoid -> if (s.ownSide == 0) s.copy(near = edge) else {
            // 横腹が親の辺に載る。延長は、斜めの分を引いた長さ
            val x = when (s.align) { 1 -> (s.near + s.far) / 2.0; 2 -> s.far.toDouble(); else -> s.near.toDouble() }
            val shift = if (s.ownSide == 1) x - s.near else x - s.far
            s.copy(length = kotlin.math.sqrt(edge.toDouble() * edge - shift * shift).toFloat())
        }
    }
}
