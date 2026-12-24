package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * モデル空間の実寸図形（mm 単位）から、ペーパー空間の自動レイアウト（縮尺・ビューポート帯・
 * 複数レイアウトシート）を算出する純計算プランナー。
 *
 * - コンパクトな図形: 回転なし（twist = 0°）、1シート 1ビューポート。
 * - 細長い路線図形（長辺/短辺 >= 2.2）: 主軸方向（PCA）を水平に寝かせる twist 角（DXF 51）を
 *   算出し、1シート2段または複数シート（Layout1, Layout2, ...）へ自動分割する。
 */
/** 図面を用紙に割り付けられない。画面に理由を出して、アプリは落とさない。 */
class DxfLayoutException(message: String) : IllegalStateException(message)

object PaperLayoutPlanner {

    data class ViewportBand(
        val paperCenterX: Double,
        val paperCenterY: Double,
        val paperWidth: Double,
        val paperHeight: Double,
        val viewCenterX: Double,
        val viewCenterY: Double,
        val viewHeight: Double,
        val twistAngleDeg: Double,
    )

    data class SheetPlan(
        val layoutName: String,
        val sheetNumber: Int,
        val totalSheets: Int,
        val bands: List<ViewportBand>,
    )

    data class PaperLayoutPlan(
        val scaleDen: Double,
        val sheets: List<SheetPlan>,
    )

    data class PaperRect(val left: Double, val right: Double, val bottom: Double, val top: Double)

    data class Content(
        val labelOutlinesMm: List<List<PointXY>> = emptyList(),
        val stationsMm: List<PointXY> = emptyList(),
        val geometryOutlinesMm: List<List<PointXY>> = emptyList(),
    )

    internal val STANDARD_SCALES = listOf(50.0, 100.0, 150.0, 200.0, 250.0, 300.0, 400.0, 500.0, 600.0, 1000.0, 2000.0)

    /** 外形だけで収まらない縮尺を除外する。幅・高さはモデルmm、利用可能寸法は紙面mm。 */
    internal fun minimumDen(widthMm: Double, heightMm: Double, availableW: Double, availableH: Double) =
        max(widthMm / availableW, heightMm / availableH)

    internal fun singleSheetScales(minDen: Double, maxDen: Double = Double.POSITIVE_INFINITY) =
        STANDARD_SCALES.filter { it >= minDen && it <= maxDen }

    /**
     * [den] で用紙に入らない時に、次に試す縮尺の分母 (小さい順)。1/2000 より先は 2500・3000・4000・5000・6000・10000・20000 と続ける。
     * [geometryDen] は図形だけなら入る分母。文字は紙の上で同じ大きさのままなので、図形を十分小さくしても入らなければ打ち切る。
     */
    internal fun coarserScales(den: Double, geometryDen: Double): Sequence<Double> =
        (STANDARD_SCALES.asSequence() + generateSequence(1000.0) { it * 10 }
            .flatMap { unit -> sequenceOf(2.5, 3.0, 4.0, 5.0, 6.0, 10.0, 20.0).map { it * unit } })
            .filter { it > den && it >= geometryDen }
            .takeWhile { it <= max(STANDARD_SCALES.last(), geometryDen * 10) }

    /**
     * @param modelPointsMm モデル空間の全頂点（mm 単位）。空の場合は用紙中央1枚を返す。
     * @param paper 出力用紙（mm 単位）。
     * @param requestedScaleDen 明示指定の縮尺分母（null の場合は自動選定）。
     * @param outerMarginMm 外枠マージン（mm、既定 15mm = outerMarginCm 1.5cm）。
     */
    fun plan(
        modelPointsMm: List<PointXY>,
        paper: Paper,
        requestedScaleDen: Double? = null,
        outerMarginMm: Double = 15.0,
        upperTitle: PaperRect? = null,
        splitLongRoutes: Boolean = true,
        conventions: DrawingConventions = DrawingConventions.STANDARD,
        placeLabels: (Double) -> Content = { Content() },
    ): PaperLayoutPlan {
        val usableLeft = outerMarginMm + 5.0
        val usableRight = paper.width.toDouble() - outerMarginMm - 5.0
        val usableBottom = outerMarginMm + 5.0
        val paperTop = paper.height.toDouble() - outerMarginMm - 5.0
        val usableTop = min(paperTop, upperTitle?.bottom ?: (paperTop - 37.0))
        val usableW = max(20.0, usableRight - usableLeft)
        val usableH = max(20.0, usableTop - usableBottom)
        val usableCenterX = (usableLeft + usableRight) / 2.0
        val usableCenterY = (usableBottom + usableTop) / 2.0

        // 既存 6 行表題欄の占有領域: x=[paperW*0.75 .. paperW-margin], y=[margin .. margin+60]
        val titleLeft = paper.width.toDouble() * 0.75
        val titleTop = outerMarginMm + 60.0
        val safeAboveTitleBottom = min(usableTop - 20.0, titleTop + 5.0)
        val safeAboveTitleH = max(20.0, usableTop - safeAboveTitleBottom)
        val lowerTitle = PaperRect(titleLeft - 2.0, usableRight + 5.0, usableBottom - 5.0, titleTop + 2.0)
        val obstacles = listOfNotNull(lowerTitle, upperTitle)

        require(requestedScaleDen == null || requestedScaleDen.isFinite() && requestedScaleDen > 0)
        require(modelPointsMm.all { it.x.isFinite() && it.y.isFinite() }) { "Non-finite DXF vertex" }
        if (modelPointsMm.isEmpty()) {
            val den = requestedScaleDen ?: 100.0
            placeLabels(den)
            val band = ViewportBand(
                paperCenterX = usableCenterX,
                paperCenterY = usableCenterY,
                paperWidth = usableW,
                paperHeight = usableH,
                viewCenterX = paper.width * den / 2.0,
                viewCenterY = paper.height * den / 2.0,
                viewHeight = usableH * den,
                twistAngleDeg = 0.0,
            )
            return PaperLayoutPlan(den, listOf(SheetPlan("Layout1", 1, 1, listOf(band))))
        }

        // 1. 重心と 2D PCA 主軸角
        val cx = modelPointsMm.sumOf { it.x } / modelPointsMm.size
        val cy = modelPointsMm.sumOf { it.y } / modelPointsMm.size
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for (p in modelPointsMm) {
            val dx = p.x - cx
            val dy = p.y - cy
            sxx += dx * dx
            sxy += dx * dy
            syy += dy * dy
        }
        var axisRad = 0.5 * atan2(2.0 * sxy, sxx - syy)
        // 主軸の向きを -90°..+90° に正規化
        var axisDeg = axisRad * 180.0 / PI
        while (axisDeg > 90.0) axisDeg -= 180.0
        while (axisDeg <= -90.0) axisDeg += 180.0
        axisRad = axisDeg * PI / 180.0

        fun projectBounds(angleRad: Double): BoundsUV {
            val ca = cos(angleRad)
            val sa = sin(angleRad)
            var minU = Double.POSITIVE_INFINITY
            var maxU = Double.NEGATIVE_INFINITY
            var minV = Double.POSITIVE_INFINITY
            var maxV = Double.NEGATIVE_INFINITY
            for (p in modelPointsMm) {
                val dx = p.x - cx
                val dy = p.y - cy
                val u = dx * ca + dy * sa
                val v = -dx * sa + dy * ca
                if (u < minU) minU = u
                if (u > maxU) maxU = u
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
            return BoundsUV(minU, maxU, minV, maxV)
        }

        val pcaBounds = projectBounds(axisRad)
        val rawSpanU = pcaBounds.maxU - pcaBounds.minU
        val rawSpanV = max(1e-6, pcaBounds.maxV - pcaBounds.minV)
        val aspect = rawSpanU / rawSpanV

        // 細長路線でない（アスペクト比 < 2.2）なら回転なしの通常 1 枚レイアウト
        val useAlignedAxis = splitLongRoutes && aspect >= conventions.routeAspectRatio
        val effectiveAxisRad = if (useAlignedAxis && abs(axisDeg) >= 3.0) axisRad else 0.0
        val effectiveAxisDeg = effectiveAxisRad * 180.0 / PI
        val twistDeg = if (abs(effectiveAxisDeg) < 1e-6) 0.0 else -effectiveAxisDeg

        val b = projectBounds(effectiveAxisRad)
        // 寸法値・番号サークル用の余白 (各方向 12%、最低 2000mm)
        val widthU = b.maxU - b.minU
        val heightV = b.maxV - b.minV
        val spanU = widthU + max(4000.0, widthU * 0.12)
        val spanV = heightV + max(4000.0, heightV * 0.36)

        fun uvToModel(u: Double, v: Double): PointXY {
            val ca = cos(effectiveAxisRad)
            val sa = sin(effectiveAxisRad)
            return PointXY(
                cx + u * ca - v * sa,
                cy + u * sa + v * ca,
            )
        }

        // Scale selection uses vertex extents and a fixed allowance for annotations.
        val bandGapMm = conventions.legacyBandGapMm
        val safeTwoBandH = (safeAboveTitleH - bandGapMm) / 2.0
        val fullTwoBandH = (usableH - bandGapMm) / 2.0
        val geomDen = minimumDen(widthU, heightV, max(10.0, usableW - 4.0), max(10.0, usableH - 4.0))
        val singleDen = if (useAlignedAxis) max(spanU / usableW, spanV / safeAboveTitleH) else geomDen
        val minDen = conventions.effectiveScaleMinDen()
        val limit = conventions.effectiveScaleMaxDen()
        val effectiveSingleDen = maxOf(singleDen, minDen)
        val corridorScales = (listOf(200.0).filter { it in minDen..limit } + limit).distinct()
        val scaleDen = if (useAlignedAxis) {
            requestedScaleDen?.coerceIn(minDen, limit)
                ?: STANDARD_SCALES.firstOrNull { it <= limit && it >= effectiveSingleDen }
                ?: corridorScales.firstOrNull { spanV / it <= safeTwoBandH && spanU / it <= usableW * 1.92 }
                ?: corridorScales.firstOrNull { spanV / it <= safeTwoBandH }
                ?: limit
        } else {
            val fit = if (conventions.scaleMaxDen != null) {
                STANDARD_SCALES.firstOrNull { it in effectiveSingleDen..limit } ?: limit
            } else {
                STANDARD_SCALES.firstOrNull { it >= effectiveSingleDen } ?: effectiveSingleDen
            }
            requestedScaleDen?.coerceAtLeast(effectiveSingleDen) ?: fit
        }

        fun project(p: PointXY): PointXY {
            val dx = p.x - cx
            val dy = p.y - cy
            return PointXY(dx * cos(effectiveAxisRad) + dy * sin(effectiveAxisRad),
                -dx * sin(effectiveAxisRad) + dy * cos(effectiveAxisRad))
        }

        if (!useAlignedAxis) {
            // 紙面有効領域内で、表題欄を避けて実フットプリント（図形＋全注記）が収まる最大の標準縮尺（最小分母）を選ぶ
            val candidates = (listOf(scaleDen) + singleSheetScales(scaleDen)).distinct()
            for (den in candidates.asSequence() + coarserScales(candidates.last(), geomDen)) {
                val placed = placeLabels(den)
                val footprints = (modelPointsMm.map(::listOf) + placed.geometryOutlinesMm + placed.labelOutlinesMm)
                    .map { outline -> bounds(outline.map(::project)) }
                val startU = footprints.minOf { it.minU } - 2 * den
                val endU = footprints.maxOf { it.maxU } + 2 * den
                val minV = footprints.minOf { it.minV } - 2 * den
                val maxV = footprints.maxOf { it.maxV } + 2 * den
                val needW = (endU - startU) / den
                val needH = (maxV - minV) / den
                if (needW > usableW || needH > usableH) continue

                val midV = (minV + maxV) / 2.0
                val center = uvToModel((startU + endU) / 2, midV)
                val band = when {
                    // 1. 全有効領域中央で右下表題欄と干渉しない場合
                    usableLeft + usableW / 2 + needW / 2 <= lowerTitle.left ||
                        usableBottom + usableH / 2 - needH / 2 >= lowerTitle.top ->
                        ViewportBand(usableLeft + usableW / 2, usableBottom + usableH / 2,
                            needW, needH, center.x, center.y, needH * den, twistDeg)
                    // 2. 右下表題欄の上側領域に収まる場合
                    needH <= safeAboveTitleH ->
                        ViewportBand(usableLeft + usableW / 2, safeAboveTitleBottom + safeAboveTitleH / 2,
                            usableW, safeAboveTitleH, center.x, center.y, safeAboveTitleH * den, twistDeg)
                    // 3. 左側領域（表題欄の左まで）に寄せて収まる場合
                    needW <= lowerTitle.left - usableLeft -> {
                        val leftAreaW = lowerTitle.left - usableLeft
                        ViewportBand(usableLeft + leftAreaW / 2, usableBottom + usableH / 2,
                            needW, needH, center.x, center.y, needH * den, twistDeg)
                    }
                    else -> continue
                }
                return PaperLayoutPlan(den, listOf(SheetPlan("Layout1", 1, 1, listOf(band))))
            }
            throw DxfLayoutException("DXF annotations exceed the single-sheet drawing area up to 1/${candidates.last()}")
        }

        val content = placeLabels(scaleDen)
        val outlines = (modelPointsMm.map(::listOf) + content.geometryOutlinesMm + content.labelOutlinesMm)
            .map { outline -> outline.map(::project) }
        val footprints = outlines.map(::bounds)
        val startU = footprints.minOf { it.minU } - 2 * scaleDen
        val endU = footprints.maxOf { it.maxU } + 2 * scaleDen
        val stations = content.stationsMm.map { project(it).x }.sorted()
        val midV = (footprints.minOf { it.minV } + footprints.maxOf { it.maxV }) / 2.0
        val needBandH = (footprints.maxOf { it.maxV } - footprints.minOf { it.minV }) / scaleDen + 4.0
        val modelWidth = usableW * scaleDen
        val overlap = min(modelWidth * 0.03, 2500.0)
        val fitsAboveTitle = needBandH <= safeAboveTitleH
        val fitsSingle = endU - startU <= modelWidth && fitsAboveTitle

        fun band(leftU: Double, width: Double, centerV: Double, bottom: Double, height: Double, left: Double): ViewportBand {
            val center = uvToModel(leftU + width * scaleDen / 2, centerV)
            return ViewportBand(left + width / 2, bottom + height / 2, width, height,
                center.x, center.y, height * scaleDen, twistDeg)
        }

        if (fitsSingle) {
            val single = band((startU + endU - modelWidth) / 2, usableW, midV,
                safeAboveTitleBottom, safeAboveTitleH, usableLeft)
            return PaperLayoutPlan(scaleDen, listOf(SheetPlan("Layout1", 1, 1, listOf(single))))
        }

        val twoAbove = needBandH <= safeTwoBandH
        val twoFull = needBandH <= fullTwoBandH
        val perSheet = if (twoAbove || twoFull) 2 else 1
        val height = when {
            twoAbove -> max(needBandH, min(48.0, safeTwoBandH))
            twoFull -> max(needBandH, min(48.0, fullTwoBandH))
            fitsAboveTitle -> safeAboveTitleH
            else -> usableH
        }
        val sheets = mutableListOf<SheetPlan>()

        fun addSheet(bands: List<ViewportBand>) {
            if (sheets.size >= conventions.maxSheets) throw DxfLayoutException("DXF auto-layout exceeds ${conventions.maxSheets} sheets at 1/$scaleDen")
            val number = sheets.size + 1
            sheets += SheetPlan("Layout$number", number, 0, bands)
        }

        fun seamAfter(cursor: Double, limit: Double): Double {
            if (limit >= endU) return endU
            return stations.lastOrNull {
                it <= limit && it >= limit - 15.0 * scaleDen && it > cursor + overlap
            } ?: limit
        }

        // A winding route can span more than a page even within one longitudinal slice.
        // Tile those slices across the transverse direction at the same scale.
        if (needBandH > usableH) {
            var left = startU
            while (left < endU - 1e-3) {
                val right = seamAfter(left, min(left + modelWidth, endU))
                val slice = outlines.mapNotNull { outline ->
                    val clipped = clip(clip(outline, left, keepAbove = true) { it.x }, right, keepAbove = false) { it.x }
                    if (clipped.isEmpty()) null else bounds(clipped)
                }
                val depth = safeAboveTitleH * scaleDen
                if (slice.isNotEmpty()) {
                    var low = slice.minOf { it.minV } - 2 * scaleDen
                    val high = slice.maxOf { it.maxV } + 2 * scaleDen
                    while (true) {
                        val center = min(low + depth / 2, max(low, high - depth / 2))
                        addSheet(listOf(band(left, (right - left) / scaleDen, center,
                            safeAboveTitleBottom, safeAboveTitleH, usableLeft)))
                        if (center + depth / 2 >= high - 1e-3) break
                        low = center + depth / 2 - overlap
                    }
                }
                if (right >= endU - 1e-3) break
                left = right - overlap
            }
            return PaperLayoutPlan(scaleDen, sheets.map { it.copy(totalSheets = sheets.size) })
        }

        var cursor = startU
        while (cursor < endU - 1e-3) {
            if (sheets.size >= conventions.maxSheets) throw DxfLayoutException("DXF auto-layout exceeds ${conventions.maxSheets} sheets at 1/$scaleDen")
            val bands = mutableListOf<ViewportBand>()
            for (index in 0 until perSheet) {
                if (cursor >= endU - 1e-3) break
                val safeBottom = when {
                    twoAbove -> (usableTop + safeAboveTitleBottom - (height * 2 + bandGapMm)) / 2 +
                        (1 - index) * (height + bandGapMm)
                    perSheet == 2 -> if (index == 0) usableTop - height else usableBottom
                    fitsAboveTitle -> safeAboveTitleBottom
                    else -> usableBottom
                }
                val naturalEnd = min(cursor + modelWidth, endU)
                fun endAt(bottom: Double): Double {
                    var limit = naturalEnd
                    for (obstacle in obstacles) {
                        if (bottom >= obstacle.top || bottom + height <= obstacle.bottom) continue
                        val leftU = cursor + (obstacle.left - usableLeft) * scaleDen
                        val rightU = cursor + (obstacle.right - usableLeft) * scaleDen
                        val lowV = midV + (obstacle.bottom - bottom - height / 2) * scaleDen
                        val highV = midV + (obstacle.top - bottom - height / 2) * scaleDen
                        for (i in outlines.indices) {
                            val box = footprints[i]
                            if (box.minV >= highV || box.maxV <= lowV || box.maxU <= leftU || box.minU >= rightU) continue
                            val lowClip = clip(outlines[i], lowV, keepAbove = true) { it.y }
                            val intersection = clip(lowClip, highV, keepAbove = false) { it.y }
                            val firstU = intersection.minOfOrNull { it.x } ?: continue
                            val lastU = intersection.maxOf { it.x }
                            if (lastU > leftU && firstU < rightU) {
                                limit = min(limit, max(leftU, firstU) - scaleDen * 0.01)
                            }
                        }
                    }
                    return limit
                }
                // Try the upper part of the page for a tall two-band layout.
                // When the title would block the start, move the viewport below it.
                val preferredBottom = if (upperTitle != null && perSheet == 2 && !twoAbove && index == 0)
                    paperTop - height else safeBottom
                val preferredEnd = endAt(preferredBottom)
                val bottom = if (preferredEnd > cursor + overlap) preferredBottom else safeBottom
                val end = seamAfter(cursor, if (bottom == preferredBottom) preferredEnd else endAt(safeBottom))
                check(end > cursor) { "DXF band is blocked by a title at 1/$scaleDen" }
                bands += band(cursor, (end - cursor) / scaleDen, midV, bottom, height, usableLeft)
                if (end >= endU - 1e-3) {
                    cursor = endU
                } else {
                    check(end - cursor > overlap) { "DXF band cannot advance at 1/$scaleDen" }
                    cursor = end - overlap
                }
            }
            addSheet(bands)
        }
        return PaperLayoutPlan(scaleDen, sheets.map { it.copy(totalSheets = sheets.size) })
    }

    private fun bounds(points: List<PointXY>) = BoundsUV(
        points.minOf { it.x }, points.maxOf { it.x }, points.minOf { it.y }, points.maxOf { it.y },
    )

    private inline fun clip(
        points: List<PointXY>,
        edge: Double,
        keepAbove: Boolean,
        coordinate: (PointXY) -> Double,
    ): List<PointXY> = buildList {
        if (points.isEmpty()) return@buildList
        var previous = points.last()
        var oldDistance = coordinate(previous) - edge
        for (point in points) {
            val distance = coordinate(point) - edge
            val inside = if (keepAbove) distance >= 0 else distance <= 0
            val wasInside = if (keepAbove) oldDistance >= 0 else oldDistance <= 0
            if (inside != wasInside) {
                val t = oldDistance / (oldDistance - distance)
                add(PointXY(previous.x + t * (point.x - previous.x), previous.y + t * (point.y - previous.y)))
            }
            if (inside) add(point)
            previous = point
            oldDistance = distance
        }
    }

    private data class BoundsUV(val minU: Double, val maxU: Double, val minV: Double, val maxV: Double)
}
