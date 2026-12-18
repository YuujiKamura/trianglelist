package com.jpaver.trianglelist.datamanager

import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 図面名 (工事名・路線名・施工者名・図面番号) を変えても紙面の配置と割り付けは作り直さず、書き出しだけをやり直す
 * (2026-12-18 ユーザー「表題部の変更は切り離して、全体を再構成しなくて済むようにすれば早くなる」)。
 * 時間の 98% は寸法・番号丸の配置 (case2 で配置 1001 ms、書き込み 14 ms) で、図面名は配置に関係しない。
 */
class PaperLayoutTitlesTest {
    private val dir = File("src/desktopTest/resources/route-cases")

    private val blank = PaperTitles("", "", "", "1")
    private val named = PaperTitles("市道改良工事", "市道一号線", "試験建設", "2/5")

    /** 長い名前は表題欄で縮めて収める (上部タイトルの路線名の行も縮む)。 */
    private val long = PaperTitles("工事".repeat(40), "路線名".repeat(40), "業者".repeat(40), "1")

    private fun writerOf(name: String, titles: PaperTitles): DxfFileWriter {
        val doc = CsvCodec.parse(File(dir, name).readText(Charset.forName("MS932")))
        val trilist = CsvCodec.build(doc)
        return DxfFileWriter(trilist.clone()).apply {
            drawingLength = trilist.measureMostLongLine()
            dedlist_ = CsvCodec.buildDeductions(doc, viewscale_).clone()
            setNames(titles.project, titles.route, titles.contractor, titles.number)
            setStartNumber(1)
        }
    }

    private fun layoutOf(name: String, titles: PaperTitles) = PaperLayout.compute("k", writerOf(name, titles))

    /** 上部タイトルの路線名の長さで用紙の空きが変わると、図面名を変えただけで割り付けが変わってしまう。 */
    @Test
    fun titles_doNotChangeTheLayout() {
        for (case in listOf("case1.csv", "case2.csv")) {
            val a = writerOf(case, blank)
            val b = writerOf(case, long)
            val la = PaperLayout.compute("a", a)
            val lb = PaperLayout.compute("b", b)
            assertEquals(a.lastRouteUsable, b.lastRouteUsable, "$case 用紙の空き")
            assertEquals(la.plan.toString(), lb.plan.toString(), "$case 割り付け")
            assertEquals(la.placements, lb.placements, "$case 配置")
        }
    }

    /** 図面名だけ変えた書き出しは、最初からその名前で書き出したものと 1 バイトも違わない。配置は回さない。 */
    @Test
    fun retitling_matchesAFreshExportWithoutPlacingAgain() {
        for (case in listOf("case1.csv", "case2.csv")) {
            for ((from, to) in listOf(blank to named, named to long, long to blank)) {
                val base = layoutOf(case, from)
                val retitled = base.withTitles(to)
                val fresh = layoutOf(case, to)
                assertEquals(fresh.dxf, retitled.dxf, "$case ${from.route} → ${to.route} の DXF")
                assertEquals(fresh.sheets, retitled.sheets, "$case ${from.route} → ${to.route} のページ")
                assertEquals(fresh.placements, retitled.placements)
                assertEquals(to, retitled.titles)
                assertEquals(0, retitled.lastWork.labelArrangeRuns, "$case 図面名を変えただけで配置を回した")
            }
        }
    }

    /** 名前を行き来しても同じ書き出しに戻る (書き出しをやり直しても、持っている配置と割り付けが変わらない)。 */
    @Test
    fun retitlingBack_restoresTheOriginal() {
        val base = layoutOf("case2.csv", named)
        val back = base.withTitles(long).withTitles(blank).withTitles(named)
        assertEquals(base.dxf, back.dxf)
        assertEquals(base.sheets, back.sheets)
    }

    /** 保持: 図面名だけが違えば作り直さず、書き出しだけをやり直した紙面を返す。 */
    @Test
    fun store_rewritesTitlesWithoutComputingAgain() {
        val store = PaperLayoutStore()
        var computed = 0
        fun get(titles: PaperTitles) = store.get("k", titles) { computed++; layoutOf("case1.csv", titles) }
        val first = get(blank)
        val renamed = get(named)
        assertEquals(1, computed, "図面名を変えただけで紙面を作り直した")
        assertTrue("市道改良工事" in renamed.dxf && "市道改良工事" !in first.dxf)
        assertTrue(get(named) === renamed, "同じ図面名で書き出しをやり直した")
        assertEquals(1, store.computed)
    }
}
