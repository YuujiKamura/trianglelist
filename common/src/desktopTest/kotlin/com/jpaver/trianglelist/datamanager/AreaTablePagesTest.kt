package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.viewmodel.formattedString
import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 面積計算表は図面の最後のページになり、どの形式でも同じ。要らなければ外せる
 * (2026-12-24 ユーザー「いいぞ。不要な場合にチェックで外せるようにしたらいい。面積表の図面ページは」)。
 */
class AreaTablePagesTest {
    private val dir = File("src/desktopTest/resources/route-cases")
    private val single = "1,3.0,4.0,5.0,-1,-1\n2,5.0,4.0,4.0,1,1\n"
    private val cases = (1..5).associate { "case$it" to dir.resolve("case$it.csv").readText(Charset.forName("windows-31j")) } + mapOf(
        "single" to single,
        "deduction" to single + "Deduction,1,枡,0.5,0.5,1,Box,0,1.0,-1.0,1.5,-1.5,30\n",
        "trapezoid" to "1,3.0,4.0,3.0,-1,-1\nRectangle,1,3,4,2,-1,0\n",
    )

    private fun writer(csv: String, table: Boolean, reverse: Boolean = false, start: Int = 1): DxfFileWriter {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = CsvCodec.buildMixed(doc, list, 1f)
        return DxfFileWriter(list).apply {
            traps_ = (1..mixed.size()).map { mixed.get(it) }.filterIsInstance<Rectangle>()
            dedlist_ = CsvCodec.buildDeductions(doc)
            setNames("工事", "路線", "業者", "1")
            setStartNumber(start)
            isReverse_ = reverse
            areaTablePages = table
        }
    }

    private fun layout(csv: String, table: Boolean, reverse: Boolean = false, start: Int = 1) =
        PaperLayout.compute("k", writer(csv, table, reverse, start))

    private fun texts(sheet: PaperSheet) = sheet.parts.flatMap { it.prims }.filterIsInstance<DrawPrim.Text>()
    private fun isTable(sheet: PaperSheet) = texts(sheet).any { it.text == "面積計算表" }

    /** 図面 × 逆順 × 開始番号 × 表の有無。 */
    @Test
    fun tablePagesFollowTheDrawingAndCanBeLeftOut() {
        val runs = cases.keys.flatMap { c -> listOf(false, true).flatMap { r -> listOf(1, 50).map { Triple(c, r, it) } } }
            .filter { (c, r, s) -> c in setOf("case1", "deduction", "trapezoid") || (!r && s == 1) }
        runs.parallelStream().forEach { (case, reverse, start) ->
            val name = "$case $reverse $start"
            val csv = cases.getValue(case)
            val with = layout(csv, true, reverse, start)
            val without = layout(csv, false, reverse, start)
            val tables = with.paperSheets.filter(::isTable)
            assertTrue(tables.isNotEmpty(), name)
            assertTrue(without.paperSheets.none(::isTable), name)
            assertFalse("面積計算表" in without.dxf || "小計" in without.dxf, "$name 外したのに表が残る")
            assertEquals(without.paperSheets.size + tables.size, with.paperSheets.size, name)
            assertEquals(tables, with.paperSheets.takeLast(tables.size), "$name 表が最後でない")
            assertEquals(with.paperSheets.size, with.sheets.size)
            assertEquals(with.paperSheets.size, with.plan!!.sheets.size)
            assertTrue(with.paperSheets.all { it.total == with.paperSheets.size }, name)
            with.paperSheets.forEachIndexed { i, sheet ->
                assertTrue(texts(sheet).any { it.text == "${i + 1}/${with.paperSheets.size}" }, "$name ${i + 1} 枚目の図面番号")
            }
            // 図の割り付けは表の有無で変わらない
            assertEquals(without.plan!!.sheets.map { it.bands }, with.plan!!.sheets.dropLast(tables.size).map { it.bands }, name)

            // 番号は書いた順に全部出る
            val list = CsvCodec.build(CsvCodec.parse(csv))
            // 逆順は開始番号を使わない。台形があれば台形も入れた全部を逆に振るので、一覧の三角形は台形の数の次から
            val first = if (reverse) 1 + (if (case == "trapezoid") 1 else 0) else start
            val numbers = (first until first + list.size()).map { "$it" }
            val cells = tables.flatMap { t -> t.parts.filter { it.kind == PaperPart.Kind.SIGN }.flatMap { it.prims }.filterIsInstance<DrawPrim.Text>() }.map { it.text }
            val rowNumbers = cells.filter { it.toIntOrNull() != null }
            assertEquals(numbers, rowNumbers.take(numbers.size), name)
            assertTrue(cells.any { it == "小計(1)" }, name)
            // 逆順でも、行は図でその番号が付いた三角形の辺と面積
            val shown = if (reverse) list.trilist.reversed() else list.trilist
            val at = cells.indexOf(numbers.first())
            for ((i, t) in shown.take(3).withIndex()) {
                assertEquals(listOf(numbers[i]) + listOf(t.lengthA_, t.lengthB_, t.lengthC_, t.getArea()).map { it.formattedString(2).trim() },
                    cells.subList(at + i * 5, at + i * 5 + 5), "$name $i 行目")
            }
            if (case == "deduction") assertEquals(listOf("小計(2)", "0.25", "合計", "13.56"), cells.takeLast(4), name)
            assertEquals(1, cells.count { it == "合計" }, name)
            assertTrue(texts(tables.last()).any { it.text == "合計" }, name)
            assertTrue(list.trilist.all { it.getArea().formattedString(2).trim() in cells }, "$name $cells")

            // 表のページは DXF・プレビュー・SFC のどれにも同じ文字がある
            val sfc = with.sfc("a.sfc", "2026-12-24T10:00:00")
            for (t in tables) {
                val preview = with.sheets.getValue(t.number)
                for (text in texts(t).map { it.text }.filter { it.isNotBlank() }.distinct()) {
                    assertTrue("\n$text\n" in preview.replace("\r\n", "\n"), "$name プレビューに $text")
                    assertTrue("\n$text\n" in with.dxf.replace("\r\n", "\n"), "$name DXF に $text")
                    assertTrue("'$text" in sfc, "$name SFC に $text")
                }
            }
        }
    }

    /** 表の文字は表のページのレイアウトだけにあり、モデル空間や図のページには無い。 */
    @Test
    fun theTableIsOnlyOnItsOwnLayout() {
        for (case in listOf("case1", "deduction")) {
            val layout = layout(cases.getValue(case), true)
            val entities = layout.dxf.replace("\r\n", "\n").substringAfter("\nENTITIES\n").substringBefore("\nENDSEC")
            val owners = entities.split(Regex("(?m)^0\n(?=[A-Z])")).filter { it.startsWith("TEXT\n") }
                .filter { "\n合計\n" in it || "\n小計(1)\n" in it }
            val blocks = layout.dxf.replace("\r\n", "\n")
            assertEquals(2, Regex("(?m)^(合計|小計\\(1\\))$").findAll(blocks).count(), case)
            assertTrue(owners.all { "\n67\n1\n" in it }, "$case 表がモデル空間にある")
        }
    }

    /** 図面名と開始番号だけの変更は、表のページごと書き直しても作り直しと同じになる。 */
    @Test
    fun retitlingRewritesTheTableToo() {
        for ((case, csv) in cases.filterKeys { it in setOf("case2", "deduction", "trapezoid") }) {
            val next = layout(csv, true).let { it.withTitles(it.titles.copy(startNumber = 50)) }
            val fresh = layout(csv, true, start = 50)
            assertEquals(fresh.dxf, next.dxf, case)
            assertEquals(fresh.sheets, next.sheets, case)
            assertEquals(0, next.lastWork.labelArrangeRuns)
        }
    }

    /** モデル空間に並べる形でも、表のページが図面枠付きで並ぶ。 */
    @Test
    fun modelSpaceSheetsAlsoHaveTheTablePages() {
        for (table in listOf(true, false)) {
            val out = StringBuilder()
            writer(cases.getValue("case1"), table).apply { modelSpaceSheets = true; writer = out }.save()
            val text = out.toString().replace("\r\n", "\n")
            assertEquals(if (table) 1 else 0, Regex("(?m)^合計$").findAll(text).count())
            assertEquals(table, "\n面積計算表\n" in text)
        }
    }
}
