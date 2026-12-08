package com.jpaver.trianglelist.label

import com.jpaver.trianglelist.dxf.DxfParseResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * DXF 出力における「枠線・罫線へのテキスト突き抜け」種別。
 *
 * 既存の DxfOverlapAnalyzer / OverlapReport.collisionKindByText は、斜め辺や寸法値の
 * パディング接触ノイズを避けるため EDGE を一括除外している。本監査は軸平行な枠線・罫線
 * (図面枠・表題欄・面積計算表) を水平テキストのインク矩形が「両側に跨いで貫通している」
 * ケースのみを抽出し、サイレントな枠突き抜け (BOX_BORDER_OVERFLOW) を自動検出する。
 */
enum class BoundaryViolationKind {
    /** 水平テキストが垂直な枠線・縦罫線を左右に跨いで突き抜けている。 */
    VERTICAL_BORDER_CROSSING,

    /** 水平テキストが水平な枠線・横罫線を上下に跨いで突き抜けている。 */
    HORIZONTAL_BORDER_CROSSING,
}

/** 枠線・罫線突き抜けの検出結果 1 件。 */
data class BoundaryViolation(
    val kind: BoundaryViolationKind,
    val textId: String,
    val text: String,
    val lineId: String,
    /** 枠線がテキスト矩形の端からどれだけ内側に入り込んでいるか (model mm)。 */
    val penetrationMm: Double,
)

/** DXF 1 図面分の境界監査レポート。 */
data class BoundaryAuditReport(
    val checkedTexts: Int,
    val violations: List<BoundaryViolation>,
)

/**
 * DXF パース結果から「軸平行な枠線・罫線への水平テキスト突き抜け」を検出する純関数監査器。
 *
 * テキストの判定矩形は DxfOverlapAnalyzer.textWorld() と完全共用し、空文字 TEXT や
 * 番号サークルは同じ基準で除外する。
 */
object DxfBoundaryAuditor {

    private const val AXIS_EPS = 1e-3
    private const val ANGLE_TOLERANCE_DEG = 1.0

    fun audit(
        parseResult: DxfParseResult,
        textWidthFactor: Float = 1.0f,
        metrics: LabelMetrics = LabelMetrics.Approximate,
        marginMm: Double = LabelBox.EPS,
    ): BoundaryAuditReport {
        val world = DxfOverlapAnalyzer.textWorld(parseResult, textWidthFactor, metrics)

        val verticalLines = mutableListOf<Triple<String, Double, Pair<Double, Double>>>()
        val horizontalLines = mutableListOf<Triple<String, Double, Pair<Double, Double>>>()
        parseResult.lines.forEachIndexed { index, line ->
            val dx = abs(line.x2 - line.x1)
            val dy = abs(line.y2 - line.y1)
            when {
                dx <= AXIS_EPS && dy > AXIS_EPS -> {
                    val x = (line.x1 + line.x2) / 2.0
                    verticalLines += Triple("line:$index", x, min(line.y1, line.y2) to max(line.y1, line.y2))
                }
                dy <= AXIS_EPS && dx > AXIS_EPS -> {
                    val y = (line.y1 + line.y2) / 2.0
                    horizontalLines += Triple("line:$index", y, min(line.x1, line.x2) to max(line.x1, line.x2))
                }
            }
        }

        val violations = mutableListOf<BoundaryViolation>()
        var checkedTexts = 0

        for ((id, box) in world.active) {
            val textIndex = parseTextIndex(id) ?: continue
            val dxfText = parseResult.texts.getOrNull(textIndex) ?: continue
            if (!isHorizontal(dxfText.rotation)) continue
            checkedTexts++

            val minX = box.center.x - box.widthMm / 2.0
            val maxX = box.center.x + box.widthMm / 2.0
            val minY = box.center.y - box.heightMm / 2.0
            val maxY = box.center.y + box.heightMm / 2.0

            for ((lineId, lineX, yRange) in verticalLines) {
                if (lineX > minX + marginMm && lineX < maxX - marginMm &&
                    yRange.first < maxY - LabelBox.EPS && yRange.second > minY + LabelBox.EPS
                ) {
                    val pen = min(lineX - minX, maxX - lineX)
                    violations += BoundaryViolation(
                        kind = BoundaryViolationKind.VERTICAL_BORDER_CROSSING,
                        textId = id,
                        text = dxfText.text,
                        lineId = lineId,
                        penetrationMm = pen,
                    )
                }
            }

            for ((lineId, lineY, xRange) in horizontalLines) {
                if (lineY > minY + marginMm && lineY < maxY - marginMm &&
                    xRange.first < maxX - LabelBox.EPS && xRange.second > minX + LabelBox.EPS
                ) {
                    val pen = min(lineY - minY, maxY - lineY)
                    violations += BoundaryViolation(
                        kind = BoundaryViolationKind.HORIZONTAL_BORDER_CROSSING,
                        textId = id,
                        text = dxfText.text,
                        lineId = lineId,
                        penetrationMm = pen,
                    )
                }
            }
        }

        return BoundaryAuditReport(
            checkedTexts = checkedTexts,
            violations = violations,
        )
    }

    private fun isHorizontal(rotationDeg: Double): Boolean {
        val norm = ((rotationDeg % 360.0) + 360.0) % 360.0
        val nearZero = norm <= ANGLE_TOLERANCE_DEG || norm >= 360.0 - ANGLE_TOLERANCE_DEG
        val near180 = abs(norm - 180.0) <= ANGLE_TOLERANCE_DEG
        return nearZero || near180
    }

    private fun parseTextIndex(textId: String): Int? {
        if (!textId.startsWith("text:")) return null
        val rest = textId.substring(5)
        val colon = rest.indexOf(':')
        val numStr = if (colon >= 0) rest.substring(0, colon) else rest
        return numStr.toIntOrNull()
    }
}
