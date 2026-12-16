package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.hypot

data class DrawingConventions(
    val dimensionTextMm: Float = 2.5f,
    val minimumDimensionTextMm: Float = 1.8f,
    val routeScaleLimit: Double = 250.0,
    val denseRouteScaleLimit: Double = 150.0,
    val denseEdgeThresholdM: Double = 0.85,
    val denseEdgeMinCount: Int = 3,
    val denseEdgeMinRatio: Double = 0.20,
    val routeAspectRatio: Double = 2.2,
    val maxSheets: Int = 100,
    val layoutMode: RouteLayoutMode = RouteLayoutMode.VIEWPORT,
    val bandGapMm: Double = 4.0,
    val detachedBandGapMm: Double = 10.0,
    val legacyBandGapMm: Double = 8.0,
    val nextSheetText: String = "{page}/{total}へ続く",
    val previousSheetText: String = "{page}/{total}からの続き",
    val nextRowText: String = "下段へ続く",
    val previousRowText: String = "上段からの続き",
    val seamTextMm: Double = 3.5,
    val seamPaddingMm: Double = 1.5,
    val seamClearanceMm: Double = 2.0,
    val seamExtensionMm: Double = 12.0,
    val seamSlideLimitMm: Double = 30.0,
    val repeatSeamDimension: Boolean = true,
    val minimumBandWidthFraction: Double = 1.0 / 3,
    val minimumBandTriangles: Int = 3,
    val bandBalanceWeight: Double = 1.0,
    val stationCutWeight: Double = 0.0015,
    val cleanCutWeight: Double = 0.003,
    val routeFrameClearanceMm: Double = 5.0,
    val routeHeadingWeight: Double = 0.8,
    val routeEmptyAreaWeight: Double = 0.6,
    val routeStartText: String = "始点",
    val routeEndText: String = "終点",
    // 路線の割り付けの詰め方。SIMPLE は前から足して用紙に収まらなくなった所で切る (既定、2026-12-13)。
    val routePacking: RoutePacking = RoutePacking.SIMPLE,
    // true の場合は紙面1枚あたり切り身1枚のみを配置し、多段詰め・可変縮尺詰めを行わない。
    val singleBandPerSheet: Boolean = false,
    // SIMPLE で三角形の頂点の外形に足す、寸法・番号丸・旗の張り出し (寸法文字の紙面の高さ × 係数)。
    val routeInkMarginFactor: Double = 8.0,
) {
    fun routeInkMarginMm(dimensionTextPaperMm: Double): Double = dimensionTextPaperMm * routeInkMarginFactor

    /** 短辺が密集する路線では文字が重なりやすいため、帯分割を増やしてでも縮尺上限を 1/150 に抑える。 */
    fun effectiveRouteScaleLimit(vertices: List<List<PointXY>>): Double {
        if (vertices.isEmpty()) return routeScaleLimit
        var shortCount = 0
        for (tri in vertices) {
            if (tri.size < 2) continue
            var minEdge = Double.POSITIVE_INFINITY
            for (i in tri.indices) {
                val a = tri[i]
                val b = tri[(i + 1) % tri.size]
                val len = hypot(b.x - a.x, b.y - a.y)
                if (len < minEdge) minEdge = len
            }
            if (minEdge <= denseEdgeThresholdM) shortCount++
        }
        val dense = shortCount >= denseEdgeMinCount && shortCount.toDouble() / vertices.size >= denseEdgeMinRatio
        return if (dense) minOf(routeScaleLimit, denseRouteScaleLimit) else routeScaleLimit
    }

    companion object {
        val STANDARD = DrawingConventions()
    }
}

enum class RoutePacking {
    /** 前から足していき、用紙に収まらなくなった所で切る。1枚に1帯。 */
    SIMPLE,
    /** 2段組み・帯幅のそろえ・測点での切断を費用で選ぶ (7.76 の RouteLayoutPlanner.plan)。 */
    PACKED,
}
