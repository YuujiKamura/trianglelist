package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.hypot

data class DrawingConventions(
    val dimensionTextMm: Float = 2.5f,
    val minimumDimensionTextMm: Float = 1.8f,
    val routeScaleLimit: Double = 250.0,
    val denseRouteScaleLimit: Double = 150.0,
    val denseEdgeThresholdM: Double = 1.0,
    val mediumRouteScaleLimit: Double = 200.0,
    val largeRouteScaleLimit: Double = 250.0,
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
    // 余裕のある詳細帯で試す文字高。null なら指定された文字高だけを使う。
    val preferredDetailBandTextMm: Float? = 3.5f,
    // ユーザー指定の縮尺分母範囲 (null は自動)。最小分母 = 最大縮尺、最大分母 = 最小縮尺。
    val scaleMinDen: Double? = null,
    val scaleMaxDen: Double? = null,
) {
    /** 余裕のある詳細帯で試す文字高 (紙面 mm)。[baseMm] より大きい CAD 製図基準の段を大きい順に返す。 */
    fun detailBandTextSizesMm(baseMm: Float): List<Float> {
        val preferred = preferredDetailBandTextMm?.takeIf { it.isFinite() } ?: return emptyList()
        return PaperOutputForm.standardTextSizes.filter { it <= preferred && it > baseMm }.reversed()
    }

    fun effectiveScaleMinDen(): Double {
        val rawMin = scaleMinDen ?: PaperLayoutPlanner.STANDARD_SCALES.first()
        val rawMax = scaleMaxDen ?: maxOf(routeScaleLimit, rawMin)
        return minOf(rawMin, rawMax)
    }

    fun effectiveScaleMaxDen(): Double {
        val rawMin = scaleMinDen ?: PaperLayoutPlanner.STANDARD_SCALES.first()
        val rawMax = scaleMaxDen ?: maxOf(routeScaleLimit, rawMin)
        return maxOf(rawMin, rawMax)
    }

    fun routeInkMarginMm(dimensionTextPaperMm: Double): Double = dimensionTextPaperMm * routeInkMarginFactor

    /** 各三角形の分母上限。最短辺で分類し、面積から求めた最小高さが文字高を下回る縮尺も除く。 */
    internal fun routeScaleLimits(vertices: List<List<PointXY>>, textMm: Double = dimensionTextMm.toDouble()) =
        vertices.map { tri ->
            if (tri.size < 3) return@map routeScaleLimit
            val (a, b, c) = tri
            val ab = hypot(b.x - a.x, b.y - a.y)
            val bc = hypot(c.x - b.x, c.y - b.y)
            val ca = hypot(a.x - c.x, a.y - c.y)
            val shortest = minOf(ab, bc, ca)
            val twiceArea = kotlin.math.abs((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x))
            val height = twiceArea / maxOf(ab, bc, ca, 1e-12)
            // 回転・座標変換による境界上の丸め誤差を吸収する。
            val edgeLimit = when {
                shortest <= denseEdgeThresholdM + 1e-6 -> denseRouteScaleLimit
                shortest <= 1.5 + 1e-6 -> mediumRouteScaleLimit
                shortest <= 2.0 + 1e-6 -> largeRouteScaleLimit
                else -> routeScaleLimit
            }
            val minDen = effectiveScaleMinDen()
            val maxDen = effectiveScaleMaxDen()
            val limit = minOf(edgeLimit, maxDen).coerceAtLeast(minDen)
            if (height * 1000 >= textMm * limit) limit else
                PaperLayoutPlanner.STANDARD_SCALES.lastOrNull { it in minDen..limit && textMm * it <= height * 1000 }
                    ?: PaperLayoutPlanner.STANDARD_SCALES.firstOrNull { it >= minDen }
                    ?: minDen
        }

    fun effectiveRouteScaleLimit(vertices: List<List<PointXY>>): Double =
        routeScaleLimits(vertices).minOrNull() ?: effectiveScaleMaxDen()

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
