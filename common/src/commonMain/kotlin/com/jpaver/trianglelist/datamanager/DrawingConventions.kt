package com.jpaver.trianglelist.datamanager

data class DrawingConventions(
    val dimensionTextMm: Float = 2.5f,
    val minimumDimensionTextMm: Float = 1.8f,
    val routeScaleLimit: Double = 250.0,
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
    /**
     * 文字は紙の下辺か右辺から読める向きに置く。縦は右辺から (下から上へ) 読み、
     * 垂直から左上->右下へこの角度までも右辺から読む側に寄せる。読める範囲は (-90+これ, 90+これ] 度。
     * 出典: JIS B 0001:2019 の寸法数値の向き (MONOist「3D CADとJIS製図(8)」の抜粋で確認、原文は未確認)。
     */
    val readableFromRightSlackDeg: Double = 30.0,
) {
    companion object {
        val STANDARD = DrawingConventions()
    }
}
