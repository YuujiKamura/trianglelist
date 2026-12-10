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

    private val STANDARD_SCALES = listOf(50.0, 100.0, 150.0, 200.0, 250.0, 300.0, 400.0, 500.0, 600.0, 1000.0, 2000.0)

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
    ): PaperLayoutPlan {
        val usableLeft = outerMarginMm + 5.0
        val usableRight = paper.width.toDouble() - outerMarginMm - 5.0
        val usableBottom = outerMarginMm + 5.0
        // 上部タイトル (面積展開図 + 路線名・面積) の下端を空ける
        val usableTop = paper.height.toDouble() - outerMarginMm - 42.0
        val usableW = max(20.0, usableRight - usableLeft)
        val usableH = max(20.0, usableTop - usableBottom)
        val usableCenterX = (usableLeft + usableRight) / 2.0
        val usableCenterY = (usableBottom + usableTop) / 2.0

        if (modelPointsMm.isEmpty()) {
            val den = requestedScaleDen ?: 100.0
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
        val rawSpanU = max(1000.0, pcaBounds.maxU - pcaBounds.minU)
        val rawSpanV = max(1000.0, pcaBounds.maxV - pcaBounds.minV)
        val aspect = rawSpanU / rawSpanV

        // 細長路線でない（アスペクト比 < 2.2）なら回転なしの通常 1 枚レイアウト
        val useAlignedAxis = aspect >= 2.2
        val effectiveAxisRad = if (useAlignedAxis && abs(axisDeg) >= 3.0) axisRad else 0.0
        val effectiveAxisDeg = effectiveAxisRad * 180.0 / PI
        val twistDeg = if (abs(effectiveAxisDeg) < 1e-6) 0.0 else -effectiveAxisDeg

        val b = projectBounds(effectiveAxisRad)
        // 寸法値・番号サークル用の余白 (各方向 12%、最低 2000mm)
        val padU = max(2000.0, (b.maxU - b.minU) * 0.06)
        val padV = max(2000.0, (b.maxV - b.minV) * 0.18)
        val minU = b.minU - padU
        val maxU = b.maxU + padU
        val minV = b.minV - padV
        val maxV = b.maxV + padV
        val spanU = max(1000.0, maxU - minU)
        val spanV = max(1000.0, maxV - minV)
        val midV = (minV + maxV) / 2.0

        fun uvToModel(u: Double, v: Double): PointXY {
            val ca = cos(effectiveAxisRad)
            val sa = sin(effectiveAxisRad)
            return PointXY(
                cx + u * ca - v * sa,
                cy + u * sa + v * ca,
            )
        }

        // 2. 縮尺の選定
        val bandGapMm = 8.0
        val twoBandH = (usableH - bandGapMm) / 2.0

        val scaleDen = requestedScaleDen ?: run {
            if (!useAlignedAxis) {
                // 1枚1枠に収まる最小の標準縮尺
                STANDARD_SCALES.firstOrNull { den ->
                    spanU / den <= usableW && spanV / den <= usableH
                } ?: max(spanU / usableW, spanV / usableH)
            } else {
                // 細長路線: まず 1枚1枠で 1/300 以内に収まるならそのまま、
                // そうでなければ 1シート2段で 1/200〜1/300 に収まる見やすい縮尺を優先
                val singleFit = STANDARD_SCALES.firstOrNull { den ->
                    den <= 300.0 && spanU / den <= usableW && spanV / den <= usableH
                }
                if (singleFit != null) {
                    singleFit
                } else {
                    // 2段/シートで収まる標準縮尺を優先 (まず1シート2段、次に複数シートでも見やすい1/200〜1/500)
                    val preferredCorridorScales = listOf(200.0, 250.0, 300.0, 400.0, 500.0, 600.0, 1000.0)
                    preferredCorridorScales.firstOrNull { den ->
                        spanV / den <= twoBandH && spanU / den <= usableW * 2.0 * 0.92
                    } ?: preferredCorridorScales.firstOrNull { den ->
                        spanV / den <= twoBandH && spanU / den <= usableW * 6.0 * 0.92
                    } ?: preferredCorridorScales.firstOrNull { den ->
                        spanV / den <= usableH && spanU / den <= usableW * 6.0 * 0.92
                    } ?: STANDARD_SCALES.firstOrNull { den ->
                        spanU / den <= usableW && spanV / den <= usableH
                    } ?: max(spanU / usableW, spanV / usableH)
                }
            }
        }

        // 3. 1枚1枠に収まるならそのまま1帯で返す
        if (spanU / scaleDen <= usableW && spanV / scaleDen <= usableH) {
            val midU = (minU + maxU) / 2.0
            val centerModel = uvToModel(midU, midV)
            val band = ViewportBand(
                paperCenterX = usableCenterX,
                paperCenterY = usableCenterY,
                paperWidth = usableW,
                paperHeight = usableH,
                viewCenterX = centerModel.x,
                viewCenterY = centerModel.y,
                viewHeight = usableH * scaleDen,
                twistAngleDeg = twistDeg,
            )
            return PaperLayoutPlan(scaleDen, listOf(SheetPlan("Layout1", 1, 1, listOf(band))))
        }

        // 4. 帯分割 (1シート2段が可能なら2段、幅広なら1段ずつ複数シート)
        val bandsPerSheet = if (spanV / scaleDen <= twoBandH) 2 else 1
        val bandPaperH = if (bandsPerSheet == 2) twoBandH else usableH
        val bandModelW = usableW * scaleDen
        val overlapModel = min(bandModelW * 0.08, 3000.0)
        val stepU = max(1000.0, bandModelW - overlapModel)
        val totalBands = max(1, ceil((spanU - overlapModel) / stepU).toInt())
        val totalSheets = max(1, ceil(totalBands.toDouble() / bandsPerSheet).toInt())

        // 全帯を均等配分して最後の帯がスカスカにならないようにする
        val actualStepU = if (totalBands > 1) (spanU - bandModelW).coerceAtLeast(0.0) / (totalBands - 1) else 0.0

        val sheets = mutableListOf<SheetPlan>()
        for (sIdx in 0 until totalSheets) {
            val bands = mutableListOf<ViewportBand>()
            val firstBand = sIdx * bandsPerSheet
            val lastBand = min(totalBands, firstBand + bandsPerSheet)
            val sheetBandCount = lastBand - firstBand
            for (localIdx in 0 until sheetBandCount) {
                val bIdx = firstBand + localIdx
                val uStart = minU + bIdx * actualStepU
                val uCenter = if (totalBands == 1) (minU + maxU) / 2.0 else uStart + bandModelW / 2.0
                val centerModel = uvToModel(uCenter, midV)
                val paperCy = if (bandsPerSheet == 2) {
                    // localIdx=0 が上段、localIdx=1 が下段
                    if (localIdx == 0) usableTop - bandPaperH / 2.0
                    else usableBottom + bandPaperH / 2.0
                } else {
                    usableCenterY
                }
                bands.add(
                    ViewportBand(
                        paperCenterX = usableCenterX,
                        paperCenterY = paperCy,
                        paperWidth = usableW,
                        paperHeight = bandPaperH,
                        viewCenterX = centerModel.x,
                        viewCenterY = centerModel.y,
                        viewHeight = bandPaperH * scaleDen,
                        twistAngleDeg = twistDeg,
                    )
                )
            }
            sheets.add(
                SheetPlan(
                    layoutName = "Layout${sIdx + 1}",
                    sheetNumber = sIdx + 1,
                    totalSheets = totalSheets,
                    bands = bands,
                )
            )
        }

        return PaperLayoutPlan(scaleDen, sheets)
    }

    private data class BoundsUV(val minU: Double, val maxU: Double, val minV: Double, val maxV: Double)
}
