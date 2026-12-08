package com.jpaver.trianglelist.label

import com.jpaver.trianglelist.dxf.DxfCircle
import com.jpaver.trianglelist.dxf.DxfLine
import com.jpaver.trianglelist.dxf.DxfParseResult
import com.jpaver.trianglelist.dxf.DxfText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DxfBoundaryAuditorTest {

    @Test
    fun `枠内に収まる水平テキストでは境界違反が 0 件になる`() {
        val parseResult = DxfParseResult(
            lines = listOf(
                // セル枠: x∈[0, 20], y∈[0, 5]
                DxfLine(x1 = 0.0, y1 = 0.0, x2 = 20.0, y2 = 0.0),
                DxfLine(x1 = 0.0, y1 = 5.0, x2 = 20.0, y2 = 5.0),
                DxfLine(x1 = 0.0, y1 = 0.0, x2 = 0.0, y2 = 5.0),
                DxfLine(x1 = 20.0, y1 = 0.0, x2 = 20.0, y2 = 5.0),
            ),
            texts = listOf(
                DxfText(x = 1.0, y = 2.5, text = "工事名テスト", height = 1.5, alignH = 0, alignV = 2),
            ),
        )

        val report = DxfBoundaryAuditor.audit(parseResult)

        assertEquals(1, report.checkedTexts)
        assertTrue(report.violations.isEmpty(), "枠内に収まっているのに違反が出た: ${report.violations}")
    }

    @Test
    fun `水平テキストが垂直枠線を突き抜けると VERTICAL_BORDER_CROSSING が検出される`() {
        val parseResult = DxfParseResult(
            lines = listOf(
                // 右枠線 x=10, y∈[0, 5]
                DxfLine(x1 = 10.0, y1 = 0.0, x2 = 10.0, y2 = 5.0),
            ),
            texts = listOf(
                // x=1 から長い文字列 → 右端が x=10 を突き抜ける
                DxfText(x = 1.0, y = 2.5, text = "一般県道熊本空港線舗装補修工事", height = 2.0, alignH = 0, alignV = 2),
            ),
        )

        val report = DxfBoundaryAuditor.audit(parseResult)

        assertEquals(1, report.violations.size, "垂直枠線突き抜け 1 件のはず: ${report.violations}")
        val v = report.violations.single()
        assertEquals(BoundaryViolationKind.VERTICAL_BORDER_CROSSING, v.kind)
        assertEquals("line:0", v.lineId)
        assertEquals("一般県道熊本空港線舗装補修工事", v.text)
        assertTrue(v.penetrationMm > 0.0, "貫通量が正であるべき: $v")
    }

    @Test
    fun `水平テキストが水平罫線を上下に跨ぐと HORIZONTAL_BORDER_CROSSING が検出される`() {
        val parseResult = DxfParseResult(
            lines = listOf(
                // セル下の水平罫線 y=2.0, x∈[0, 30]
                DxfLine(x1 = 0.0, y1 = 2.0, x2 = 30.0, y2 = 2.0),
            ),
            texts = listOf(
                // y=2.0 を中央にして高さ 2.0 → 罫線を上下に跨いで貫通
                DxfText(x = 2.0, y = 2.0, text = "改行2行目", height = 2.0, alignH = 0, alignV = 2),
            ),
        )

        val report = DxfBoundaryAuditor.audit(parseResult)

        assertEquals(1, report.violations.size, "水平罫線突き抜け 1 件のはず: ${report.violations}")
        val v = report.violations.single()
        assertEquals(BoundaryViolationKind.HORIZONTAL_BORDER_CROSSING, v.kind)
        assertEquals("line:0", v.lineId)
        assertTrue(v.penetrationMm > 0.0, "貫通量が正であるべき: $v")
    }

    @Test
    fun `辺の上側や下側に寄り添うだけのテキストは境界違反にしない`() {
        val parseResult = DxfParseResult(
            lines = listOf(
                // 水平な辺 y=0.0
                DxfLine(x1 = -10.0, y1 = 0.0, x2 = 10.0, y2 = 0.0),
            ),
            texts = listOf(
                // alignV=1 (下揃え) で辺の上に乗っている / alignV=3 (上揃え) で辺の下にぶら下がっている
                DxfText(x = 0.0, y = 0.0, text = "10.00", height = 1.0, alignH = 1, alignV = 1),
                DxfText(x = 0.0, y = 0.0, text = "12.50", height = 1.0, alignH = 1, alignV = 3),
            ),
        )

        val report = DxfBoundaryAuditor.audit(parseResult)

        assertTrue(report.violations.isEmpty(), "辺に寄り添うだけの配置を誤報してはいけない: ${report.violations}")
    }

    @Test
    fun `回転した寸法テキストや斜め線分は枠線突き抜け監査の対象外とする`() {
        val parseResult = DxfParseResult(
            lines = listOf(
                // 斜め線
                DxfLine(x1 = 0.0, y1 = 0.0, x2 = 10.0, y2 = 10.0),
                // 垂直線
                DxfLine(x1 = 5.0, y1 = -5.0, x2 = 5.0, y2 = 15.0),
            ),
            texts = listOf(
                // 45度回転した寸法値
                DxfText(x = 5.0, y = 5.0, text = "14.14", height = 1.5, rotation = 45.0, alignH = 1, alignV = 2),
                // 斜め線と交差する水平テキスト（斜め線は枠線ではない）
                DxfText(x = 0.0, y = 1.0, text = "斜め", height = 1.5, rotation = 0.0, alignH = 0, alignV = 2),
            ),
        )

        val report = DxfBoundaryAuditor.audit(parseResult)

        assertTrue(report.violations.isEmpty(), "斜め線・回転テキストを枠線突き抜けとして誤報した: ${report.violations}")
    }

    @Test
    fun `空文字テキストと番号サークルは検査対象外になる`() {
        val parseResult = DxfParseResult(
            lines = listOf(
                DxfLine(x1 = 5.0, y1 = -5.0, x2 = 5.0, y2 = 15.0),
            ),
            circles = listOf(
                DxfCircle(centerX = 5.0, centerY = 5.0, radius = 2.0),
            ),
            texts = listOf(
                DxfText(x = 5.0, y = 5.0, text = "", height = 1.0),
                DxfText(x = 5.0, y = 5.0, text = "1", height = 1.0, alignH = 1, alignV = 2),
            ),
        )

        val report = DxfBoundaryAuditor.audit(parseResult)

        assertEquals(0, report.checkedTexts)
        assertTrue(report.violations.isEmpty())
    }
}
