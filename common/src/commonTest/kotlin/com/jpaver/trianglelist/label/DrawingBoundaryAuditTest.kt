package com.jpaver.trianglelist.label

import com.jpaver.trianglelist.dxf.DxfParser
import com.jpaver.trianglelist.web.WebDrawingExport
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 実際の DXF 書き出し出力 (WebDrawingExport.buildDxfText) に対して
 * DxfBoundaryAuditor を通し、図面枠・表題欄・計算表の枠線突き抜けを回帰検証する。
 */
class DrawingBoundaryAuditTest {

    @Test
    fun `標準ヘッダの図面DXFでは表題欄・枠線へのテキスト突き抜けが 0 件である`() {
        val csv = """
            市道○○号線 舗装打換工事
            市道○○号線
            ○○建設株式会社
            1/1
            1,10,2,10,-1,-1
            2,10,1,10,1,2
            ListAngle, 180
        """.trimIndent() + "\n"

        val dxf = WebDrawingExport.buildDxfText(csv)
        val parsed = DxfParser().parse(dxf)
        val report = DxfBoundaryAuditor.audit(parsed)

        assertTrue(report.checkedTexts > 0, "検査対象テキストが 0 件はおかしい")
        assertTrue(
            report.violations.isEmpty(),
            "標準ヘッダで枠線突き抜けが発生した (${report.violations.size} 件):\n" +
                report.violations.joinToString("\n") { "  $it" },
        )
    }

    @Test
    fun `実務の長い工事名・路線名・業者名でも表題欄の枠線を突き抜けない`() {
        val csv = """
            一般県道熊本空港線（戸島西工区）道路舗装災害復旧工事（単価契約・２工区）
            一般県道熊本空港線（戸島西工区・東区小峯二丁目地内）
            有限会社三雄建設 熊本市東区吉原町営業所土木部
            12/24
            1,10,2,10,-1,-1
            2,10,1,10,1,2
            ListAngle, 180
        """.trimIndent() + "\n"

        val dxf = WebDrawingExport.buildDxfText(csv)
        val parsed = DxfParser().parse(dxf)
        val report = DxfBoundaryAuditor.audit(parsed)

        assertTrue(
            report.violations.isEmpty(),
            "長い表題欄テキストで枠線突き抜けが発生した (${report.violations.size} 件):\n" +
                report.violations.joinToString("\n") { "  $it" },
        )
    }

    @Test
    fun `縮小下限を超える超長文の工事名・路線名・業者名でも表題欄の枠線を突き抜けない`() {
        val csv = """
            令和八年度一般県道熊本空港線（戸島西工区・小峯二丁目地内）道路舗装災害復旧工事（単価契約・第２工区）
            一般県道熊本空港線（熊本市東区戸島西一丁目から小峯二丁目地内・上り車線側歩道部含む）
            有限会社三雄建設・熊本市東区吉原町営業所・道路舗装災害復旧工事施工管理共同企業体
            12/24
            1,10,2,10,-1,-1
            2,10,1,10,1,2
            ListAngle, 180
        """.trimIndent() + "\n"

        val dxf = WebDrawingExport.buildDxfText(csv)
        val parsed = DxfParser().parse(dxf)
        val report = DxfBoundaryAuditor.audit(parsed)

        assertTrue(
            report.violations.isEmpty(),
            "超長文の表題欄テキストで枠線突き抜けが発生した (${report.violations.size} 件):\n" +
                report.violations.joinToString("\n") { "  $it" },
        )
    }
}
