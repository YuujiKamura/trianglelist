package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot

/**
 * 図面上に配置される全アノテーション（寸法値・番号丸など）の統一基底。
 * 種類を問わず同一の LabelPlacer.Item として 1 回の衝突判定に参加し、
 * 採用された候補インデックスを Move へ変換する責務だけを持つ。
 */
internal sealed interface PlacementAnnotation {
    val id: String
    fun toPlacerItem(): LabelPlacer.Item
    fun toMove(chosenIndex: Int, directMove: PlacementResult.DirectMove?): DimensionPlacer.Move?
}

internal class DimensionAnnotation(
    override val id: String,
    private val shape: Triangle,
    private val num: Int,
    private val side: Int,
    private val options: List<DimensionPlacer.Option>,
    private val initialIndex: Int,
    private val candidates: List<LabelPlacer.Candidate>,
    private val edge: Pair<PointXY, PointXY>,
    private val pairedLeaderId: String?,
    private val fixedFlags: CollisionField?,
) : PlacementAnnotation {

    override fun toPlacerItem(): LabelPlacer.Item = LabelPlacer.Item(
        id = id,
        candidates = candidates,
        initial = initialIndex,
        ownSegments = listOf(edge),
        pairedLeaderId = pairedLeaderId,
        fixedFlags = fixedFlags,
    )

    override fun toMove(chosenIndex: Int, directMove: PlacementResult.DirectMove?): DimensionPlacer.Move? {
        val from = DimensionPlacer.horizontal(shape, side)
        val to = options[chosenIndex]
        val toCode = directMove?.code ?: to.code
        val toLift = directMove?.lift ?: to.lift
        val toSlide = directMove?.slide ?: to.slide
        val origVert = DimensionPlacer.vertical(shape, side)
        val nextVert = directMove?.vertical
            ?: if (directMove?.flip == true || (directMove == null && to.flip)) DimensionPlacer.flipVertical(origVert) else null
        return if (
            from == toCode &&
            DimensionPlacer.lift(shape, side) == toLift &&
            DimensionPlacer.slide(shape, side) == toSlide &&
            nextVert == null
        ) {
            null
        } else {
            DimensionPlacer.Move(num, side, from, toCode, toLift, toSlide, vertical = nextVert)
        }
    }
}

internal class CircleAnnotation(
    override val id: String,
    private val num: Int,
    private val shape: Triangle,
    private val places: List<Pair<PointXY, DoubleArray?>>,
    private val candidates: List<LabelPlacer.Candidate>,
    private val fixedFlags: CollisionField?,
) : PlacementAnnotation {

    override fun toPlacerItem(): LabelPlacer.Item = LabelPlacer.Item(
        id = id,
        candidates = candidates,
        initial = 0,
        ownSegments = shape.edges().map { it.left to it.right },
        fixedFlags = fixedFlags,
    )

    override fun toMove(chosenIndex: Int, directMove: PlacementResult.DirectMove?): DimensionPlacer.Move? {
        if (directMove?.circle != null) {
            return DimensionPlacer.Move(num, DimensionPlacer.SIDE_CIRCLE, 0, 0, circle = directMove.circle, tip = directMove.tip)
        }
        if (chosenIndex == 0) return null
        val (pt, tip) = places[chosenIndex]
        return DimensionPlacer.Move(num, DimensionPlacer.SIDE_CIRCLE, 0, 0, circle = pt, tip = tip)
    }
}

/**
 * 辺 (from -> to) の両端点における三角形内角を比較し、
 * 鋭角端の反対側（角度が大きい頂点側）へのスライド方向符号を返す。
 * 十分な角度差がなければ 0 を返す。
 */
internal fun wideAngleSlideDirection(shape: Triangle, side: Int): Int {
    val (pFrom, pTo, pOpp) = when (side) {
        0 -> Triple(shape.pointAB, shape.point[0], shape.pointBC)
        1 -> Triple(shape.pointBC, shape.pointAB, shape.point[0])
        else -> Triple(shape.point[0], shape.pointBC, shape.pointAB)
    }
    fun angleAt(v: PointXY, a: PointXY, b: PointXY): Double {
        val ax = a.x - v.x; val ay = a.y - v.y
        val bx = b.x - v.x; val by = b.y - v.y
        val la = hypot(ax, ay); val lb = hypot(bx, by)
        if (la < 1e-6 || lb < 1e-6) return 180.0
        val c = ((ax * bx + ay * by) / (la * lb)).coerceIn(-1.0, 1.0)
        return acos(c) * 180.0 / kotlin.math.PI
    }
    val angFrom = angleAt(pFrom, pTo, pOpp)
    val angTo = angleAt(pTo, pFrom, pOpp)
    if (minOf(angFrom, angTo) >= 35.0 || abs(angFrom - angTo) <= 10.0) return 0
    // dimSlide > 0 は辺の向き (pFrom -> pTo) の正方向（pTo 側）へ寄せる。
    return if (angTo > angFrom) 1 else -1
}
