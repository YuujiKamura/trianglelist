package com.jpaver.trianglelist.editmodel

import com.example.trilib.PointXY
import com.jpaver.trianglelist.angleUnconnectedSide
import com.jpaver.trianglelist.pointUnconnectedSide

/*
 * 控除がどの図形に乗るかは、ここで置いた位置から決める。図形は三角形・台形の区別なく渡す。
 * 接続先 (Deduction.overlap_to) は置いた時の番号の控えで、図形を直すと古くなるので、面積の計算には使わない。
 */

/** 控除の中心を、図形と同じ座標 (実寸・上向き) にしたもの。控除は [viewscale] 倍・下向きで持っている。 */
fun Deduction.placeInModel(viewscale: Float): PointXY = PointXY(point.x / viewscale, -point.y / viewscale)

/** 点 [p] (実寸) の下の図形。無ければ null。 */
fun List<CycleShape>.under(p: PointXY): CycleShape? = firstOrNull { it.containsPoint(p) }

/** 点 [p] (実寸) の控除を受け持つ図形。どれにも乗っていなければ、中心が一番近い図形 (割り付けで控除を載せる帯の決め方と同じ)。 */
fun List<CycleShape>.ownerOf(p: PointXY): CycleShape? = under(p) ?: minByOrNull { it.centroid().lengthTo(p) }

/** [shape] (実寸) の空いている辺の外へ旗を出し、長方形の向きをその辺に合わせる。 */
fun Deduction.flagOn(shape: CycleShape, viewscale: Float) {
    val p = placeInModel(viewscale)
    val flag: PointXY
    if (shape is Rectangle) {
        // 横の縁のうち近い方。横腹でつながる台形は、つながっていない側。
        // 真ん中に置いた時は端数で左右が入れ替わらないよう、差が 0.001 以内なら番号の小さい辺にする
        val leg = listOf(1, 3).filter { shape.nodeA == null || it != shape.ownSide }.map { shape.getLine(it) }
            .map { edge -> edge to kotlin.math.abs((edge.right - edge.left).outerProduct(p - edge.left)) / edge.length }
            .reduce { a, b -> if (b.second < a.second - 0.001) b else a }.first
        flag = p.mirroredAndScaledPoint(leg.left, leg.right, 1.0)
        shapeAngle = -leg.getAngle()
    } else if (shape is Triangle) {
        flag = shape.pointUnconnectedSide(p, 1.0)
        shapeAngle = shape.angleUnconnectedSide().toDouble()
    } else return
    pointFlag = PointXY(flag.x * viewscale, -flag.y * viewscale)
}

/** 図形外では控除の右上に旗を置く。 */
fun Deduction.flagOutside(viewscale: Float) {
    pointFlag = PointXY(point.x + viewscale, point.y - viewscale)
}
