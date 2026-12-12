package com.jpaver.trianglelist

import com.jpaver.trianglelist.editmodel.DimOnPath
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.viewmodel.formattedString

private const val SIDE_SOKUTEN = 4

fun Triangle.setLengthStr() {
    strLengthA = lengthNotSized[0].formattedString(2)
    strLengthB = lengthNotSized[1].formattedString(2)
    strLengthC = lengthNotSized[2].formattedString(2)
}

/**
 * 寸法位置を再計算し、関連するポイントを更新する。
 */
internal fun Triangle.arrangeDims(isVertical: Boolean = false, isHorizontal: Boolean = true) {
    dim.arrangeDims(isVertical, isHorizontal)
    setDimPath(dim.height)
    setDimPoint()
}

/**
 * 測点名と同じく、文字の頭を図形の進む向き (終点の側) へ向ける辺の、頭を向ける点 (ADR 0011)。
 *  - side 0 (自分の A 辺): 自分の内側 (pointBC)。
 *  - side 1/2 に子がつながっていれば、子の A 辺でもあるので子の内側 (重心)。
 *  - 子のいない三角形 (路線の終点) の side 1/2: 終点の先 = 辺の外側 (自分の重心を辺の中点で折り返した点)。
 *  - それ以外は null (ビューの規則だけで決める)。
 * 縦に近い辺にだけ効く (DimensionLayout.reversed)。
 */
fun Triangle.sharedSideInside(side: Int): com.example.trilib.PointXY? {
    fun center(vs: List<com.example.trilib.PointXY>) =
        com.example.trilib.PointXY(vs.sumOf { it.x } / vs.size, vs.sumOf { it.y } / vs.size)
    if (side == 0) return pointBC
    if (side != 1 && side != 2) return null
    val child = (if (side == 1) node.b else node.c)?.takeIf { it.node.a === this }
    if (child != null) return child.vertices().takeIf { it.isNotEmpty() }?.let(::center)
    if (node.b != null || node.c != null) return null
    val (p, q) = if (side == 1) pointBC to pointAB else point[0] to pointBC
    val own = center(listOf(point[0], pointAB, pointBC))
    return com.example.trilib.PointXY(p.x + q.x - own.x, p.y + q.y - own.y)
}

fun Triangle.setDimPath(ts: Float = dimHeight) {
    dimHeight = ts
    dimOnPath[0] = DimOnPath(scaleFactor.toDouble(), pointAB, point[0], dim.vertical.a, dim.horizontal.a, ts.toDouble(), forward = pointBC)
    dimOnPath[1] = DimOnPath(scaleFactor.toDouble(), pointBC, pointAB, dim.vertical.b, dim.horizontal.b, ts.toDouble(), forward = sharedSideInside(1))
    dimOnPath[2] = DimOnPath(scaleFactor.toDouble(), point[0], pointBC, dim.vertical.c, dim.horizontal.c, ts.toDouble(), forward = sharedSideInside(2))
    pathS = DimOnPath(scaleFactor.toDouble(), pointAB, point[0], SIDE_SOKUTEN, dim.horizontal.s, ts.toDouble(), name, pointBC)
}

fun Triangle.controlDimHorizontal(side: Int) {
    dim.controlHorizontal(side)
    setDimPath()
    setDimPoint()
}

fun Triangle.controlDimVertical(side: Int) {
    dim.controlVertical(side)
    setDimPath()
    setDimPoint()
}

fun Triangle.setDimAlignByChild() = dim.setAlignByChild()

fun Triangle.setDimAligns(sa: Int, sb: Int, sc: Int, ha: Int, hb: Int, hc: Int) =
    dim.setAligns(sa, sb, sc, ha, hb, hc)

fun Triangle.setDimPoint() {
    dimpoint.a = dimOnPath[0].dimpoint
    dimpoint.b = dimOnPath[1].dimpoint
    dimpoint.c = dimOnPath[2].dimpoint
    dimpoint.s = pathS.dimpoint
} 