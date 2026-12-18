package com.jpaver.trianglelist.datamanager

import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 開始番号は番号丸に書く数字だけを変え、配置と割り付けは変えない
 * (2026-12-18 ユーザー「開始番号の変更も差分で速くできないか」)。
 *
 * 前は番号を振り直した一覧で割り付けていた。親の番号は振り直さないので、開始番号が 1 以外だと
 * 親子 (継ぎ目) を別の三角形と取り違え、割り付けが変わったり「用紙に収まらない」で書き出せなかった
 * (case1 の開始 5、case2 の開始 50・101)。
 */
class PaperLayoutNumberTest {
    private val dir = File("src/desktopTest/resources/route-cases")
    private val cases = listOf("case1.csv", "case2.csv")
    private val starts = listOf(2, 5, 50, 101, 1001)

    private fun writerOf(name: String, start: Int, reverse: Boolean = false): DxfFileWriter {
        val doc = CsvCodec.parse(File(dir, name).readText(Charset.forName("MS932")))
        val trilist = CsvCodec.build(doc)
        return DxfFileWriter(trilist.clone()).apply {
            drawingLength = trilist.measureMostLongLine()
            dedlist_ = CsvCodec.buildDeductions(doc, viewscale_).clone()
            setNames("工事", "路線", "業者", "1")
            setStartNumber(start)
            isReverse_ = reverse
        }
    }

    @Test
    fun startNumber_doesNotChangeThePlacementOrLayout() {
        for (case in cases) {
            val base = PaperLayout.compute("a", writerOf(case, 1))
            for (start in starts) {
                val other = PaperLayout.compute("b", writerOf(case, start))
                assertEquals(base.plan.toString(), other.plan.toString(), "$case 開始 $start の割り付け")
                assertEquals(base.placements, other.placements, "$case 開始 $start の配置")
            }
        }
    }

    /** 番号丸には開始番号からの数字を書く。 */
    @Test
    fun numbersAreWrittenFromTheStartNumber() {
        val count = CsvCodec.build(CsvCodec.parse(File(dir, "case1.csv").readText(Charset.forName("MS932")))).size()
        val dxf = PaperLayout.compute("a", writerOf("case1.csv", 101)).dxf.replace("\r\n", "\n")
        for (n in listOf(101, 100 + count)) assertTrue("\n1\n$n\n" in dxf, "番号 $n が無い")
        assertTrue("\n1\n${101 + count}\n" !in dxf, "番号が個数を超えた")
    }

    @Test
    fun renumbering_matchesAFreshExportWithoutPlacingAgain() {
        for (case in cases) for (reverse in listOf(false, true)) {
            val base = PaperLayout.compute("k", writerOf(case, 1, reverse))
            val to = base.titles.copy(startNumber = 50)
            val renumbered = base.withTitles(to)
            val fresh = PaperLayout.compute("k", writerOf(case, 50, reverse))
            assertEquals(fresh.dxf, renumbered.dxf, "$case reverse=$reverse 開始 50 の DXF")
            assertEquals(fresh.sheets, renumbered.sheets, "$case reverse=$reverse 開始 50 のページ")
            assertEquals(to, renumbered.titles)
            assertEquals(0, renumbered.lastWork.labelArrangeRuns, "$case 番号だけの変更で配置を回した")
            assertEquals(base.dxf, renumbered.withTitles(base.titles).dxf, "$case 開始 1 に戻す")
        }
    }
}
