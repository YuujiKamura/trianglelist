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

        // 既存 6 行表題欄の占有領域: x=[paperW*0.75 .. paperW-margin], y=[margin .. margin+60]
        val titleLeft = paper.width.toDouble() * 0.75
        val titleTop = outerMarginMm + 60.0
        val safeAboveTitleBottom = min(usableTop - 20.0, titleTop + 5.0)
        val safeAboveTitleH = max(20.0, usableTop - safeAboveTitleBottom)
        val leftOfTitleW = max(20.0, (titleLeft - 5.0) - usableLeft)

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
        // 表題欄の上 (y >= titleTop+5) に2段収まる帯高 (A3 なら (160-8)/2 = 76mm)
        val safeTwoBandH = max(20.0, (safeAboveTitleH - bandGapMm) / 2.0)
        val fullTwoBandH = max(20.0, (usableH - bandGapMm) / 2.0)

        val scaleDen = requestedScaleDen ?: run {
            if (!useAlignedAxis) {
                // 1枚1枠に収まる最小の標準縮尺
                STANDARD_SCALES.firstOrNull { den ->
                    spanU / den <= usableW && spanV / den <= usableH
                } ?: max(spanU / usableW, spanV / usableH)
            } else {
                // 細長路線:
                //   (a) 1枚1枠で 1/300 以内に収まるならそのまま
                //   (b) そうでなければ可読縮尺 (1/200〜1/500) を維持し、1シート2段または複数シートへ分割
                //   (c) どうしても幅方向が収まらない場合のみ 1/600 以上へフォールバック
                val singleFit = STANDARD_SCALES.firstOrNull { den ->
                    den <= 300.0 && spanU / den <= usableW && spanV / den <= safeAboveTitleH
                } ?: STANDARD_SCALES.firstOrNull { den ->
                    den <= 300.0 && spanU / den <= usableW && spanV / den <= usableH
                }
                if (singleFit != null) {
                    singleFit
                } else {
                    val readableCorridorScales = listOf(200.0, 250.0, 300.0, 400.0, 500.0)
                    // まず表題欄の上で1シート2段に収まる最小縮尺
                    readableCorridorScales.firstOrNull { den ->
                        spanV / den <= safeTwoBandH && spanU / den <= usableW * 2.0 * 0.96
                    } ?: readableCorridorScales.firstOrNull { den ->
                        // 次に複数シート2段 (可読縮尺 1/200〜1/500 を死守)
                        spanV / den <= safeTwoBandH
                    } ?: readableCorridorScales.firstOrNull { den ->
                        // 幅が広い曲がり路線は 1段/シートで可読縮尺 1/200〜1/500 を死守
                        spanV / den <= usableH
                    } ?: STANDARD_SCALES.firstOrNull { den ->
                        spanV / den <= usableH
                    } ?: max(spanU / usableW, spanV / usableH)
                }
            }
        }

        // 3. 1枚1枠に収まるならそのまま1帯で返す (表題欄の上に収まるなら上寄せして被りを防ぐ)
        if (spanU / scaleDen <= usableW && spanV / scaleDen <= usableH) {
            val midU = (minU + maxU) / 2.0
            val centerModel = uvToModel(midU, midV)
            val fitsAboveTitle = (spanV / scaleDen) <= safeAboveTitleH
            val bandH = if (fitsAboveTitle) safeAboveTitleH else usableH
            val bandCy = if (fitsAboveTitle) (safeAboveTitleBottom + usableTop) / 2.0 else usableCenterY
            val band = ViewportBand(
                paperCenterX = usableCenterX,
                paperCenterY = bandCy,
                paperWidth = usableW,
                paperHeight = bandH,
                viewCenterX = centerModel.x,
                viewCenterY = centerModel.y,
                viewHeight = bandH * scaleDen,
                twistAngleDeg = twistDeg,
            )
            return PaperLayoutPlan(scaleDen, listOf(SheetPlan("Layout1", 1, 1, listOf(band))))
        }

        // 4. 帯分割:
        //   - 実高ベースで詰めて配置し、表題欄の上 (y >= safeAboveTitleBottom) に2段収まるならそこに詰める
        //   - 下段が表題欄に掛かる場合のみ、下段の幅を titleLeft-5 に絞って表題欄との重複を回避
        //   - 重複幅は最小 (最大 2.5m) に抑え、最終帯は実長に合わせて右端を切る (余計なダブりを出さない)
        val needBandH = spanV / scaleDen
        val fitsTwoAboveTitle = needBandH <= safeTwoBandH
        val fitsTwoFull = needBandH <= fullTwoBandH
        val bandsPerSheet = if (fitsTwoAboveTitle || fitsTwoFull) 2 else 1

        val bandPaperH = when {
            bandsPerSheet == 2 && fitsTwoAboveTitle -> needBandH.coerceIn(48.0, safeTwoBandH)
            bandsPerSheet == 2 -> needBandH.coerceIn(48.0, fullTwoBandH)
            needBandH <= safeAboveTitleH -> safeAboveTitleH
            else -> usableH
        }

        val overlapModel = min(usableW * scaleDen * 0.03, 2500.0)
        // 各シートの各帯を順に切り出す (表題欄に掛かる帯だけ幅を leftOfTitleW に制限)
        val sheets = mutableListOf<SheetPlan>()
        var cursorU = minU
        var sheetIdx = 0
        val maxSheetsGuard = 20

        while (cursorU < maxU - 1e-3 && sheetIdx < maxSheetsGuard) {
            val bands = mutableListOf<ViewportBand>()
            for (localIdx in 0 until bandsPerSheet) {
                if (cursorU >= maxU - 1e-3) break
                val paperCy = when {
                    bandsPerSheet == 2 && fitsTwoAboveTitle -> {
                        // 表題欄の上 [safeAboveTitleBottom .. usableTop] の中で2段をバランス良く配置
                        val blockH = bandPaperH * 2.0 + bandGapMm
                        val blockTop = (usableTop + safeAboveTitleBottom + blockH) / 2.0
                        if (localIdx == 0) blockTop - bandPaperH / 2.0
                        else blockTop - bandPaperH - bandGapMm - bandPaperH / 2.0
                    }
                    bandsPerSheet == 2 -> {
                        if (localIdx == 0) usableTop - bandPaperH / 2.0
                        else usableBottom + bandPaperH / 2.0
                    }
                    bandPaperH <= safeAboveTitleH -> (safeAboveTitleBottom + usableTop) / 2.0
                    else -> usableCenterY
                }
                val bandBottom = paperCy - bandPaperH / 2.0
                val overlapsTitleY = bandBottom < titleTop + 2.0
                val maxBandPaperW = if (overlapsTitleY) leftOfTitleW else usableW
                val maxBandModelW = maxBandPaperW * scaleDen

                val remainingU = maxU - cursorU
                val actualModelW = min(maxBandModelW, remainingU)
                val actualPaperW = max(30.0, actualModelW / scaleDen)
                val paperCx = usableLeft + actualPaperW / 2.0
                val uCenter = cursorU + actualModelW / 2.0
                val centerModel = uvToModel(uCenter, midV)

                bands.add(
                    ViewportBand(
                        paperCenterX = paperCx,
                        paperCenterY = paperCy,
                        paperWidth = actualPaperW,
                        paperHeight = bandPaperH,
                        viewCenterX = centerModel.x,
                        viewCenterY = centerModel.y,
                        viewHeight = bandPaperH * scaleDen,
                        twistAngleDeg = twistDeg,
                    )
                )

                val nextCursor = cursorU + actualModelW
                if (nextCursor >= maxU - 1e-3) {
                    cursorU = maxU
                } else {
                    cursorU = (nextCursor - overlapModel).coerceAtLeast(cursorU + 1000.0)
                }
            }
            if (bands.isNotEmpty()) {
                sheetIdx++
                sheets.add(
                    SheetPlan(
                        layoutName = "Layout$sheetIdx",
                        sheetNumber = sheetIdx,
                        totalSheets = 0, // 後で確定枚数を埋める
                        bands = bands,
                    )
                )
            }
        }

        val totalSheets = sheets.size
        val finalizedSheets = sheets.map { it.copy(totalSheets = totalSheets) }
        return PaperLayoutPlan(scaleDen, finalizedSheets)
    }

    private data class BoundsUV(val minU: Double, val maxU: Double, val minV: Double, val maxV: Double)
}
