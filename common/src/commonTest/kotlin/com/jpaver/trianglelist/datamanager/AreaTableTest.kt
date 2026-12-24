package com.jpaver.trianglelist.datamanager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 面積計算表を紙面の描ける範囲に合わせて段とページへ送る
 * (2026-12-24 ユーザー「計算表の高さの管理と描画可能エリアの範囲を突き合わせて、複数枚にレイアウト配置する必要がある」)。
 */
class AreaTableTest {
    private fun section(name: String, rows: Int, footers: Int = 1, color: Int = 7) = AreaTable.Section(
        header = listOf(name, "a", "b", "c", "area"),
        rows = (1..rows).map { listOf("$name$it", "1", "2", "3", "4") },
        subtotal = listOf("$name-sub", "", "", "", "9"),
        color = color,
        total = listOf("$name-total", "", "", "", "9").takeIf { footers == 2 },
    )

    private fun kinds(column: AreaTable.Column) = column.lines.map { it.kind }

    /** 行数 × 区分の数 × 段の行数 × 締めの行数の全組み合わせで、送り方の決まりを確かめる。 */
    @Test
    fun everyRowAppearsOnceInOrderAndNothingOverflows() {
        for (capacities in listOf(listOf(6), listOf(10, 7), listOf(9, 9, 5), listOf(43, 43, 43, 31)))
            for (first in listOf(1, 2, 3, 4, 5, 8, 9, 10, 31, 43, 44, 170, 343))
                for (second in listOf(0, 1, 2, 7, 28))
                    for (footers in 1..2) {
                        val sections = listOfNotNull(section("T", first), if (second > 0) section("D", second, footers, 1) else null)
                        val pages = AreaTable.paginate(sections, capacities)
                        val name = "$capacities $first $second $footers"
                        val columns = pages.flatten()
                        assertTrue(pages.dropLast(1).all { it.size == capacities.size }, "$name 途中のページに空きの段")
                        for (page in pages) page.forEachIndexed { i, c -> assertTrue(c.lines.size <= capacities[i], "$name 段からはみ出す") }
                        val lines = columns.flatMap { it.lines }
                        assertEquals(sections.flatMap { s -> s.rows.map { it[0] } }, lines.filter { it.kind == AreaTable.Kind.ROW }.map { it.cells[0] }, name)
                        assertEquals(sections.flatMap { s -> listOfNotNull(s.subtotal, s.total).map { it[0] } }, lines.filter { it.kind == AreaTable.Kind.FOOTER }.map { it.cells[0] }, name)
                        for (column in columns) {
                            assertEquals(AreaTable.Kind.HEADER, column.lines.first().kind, "$name 段の先頭に見出しが無い")
                            kinds(column).zipWithNext { a, b ->
                                if (a == AreaTable.Kind.HEADER) assertEquals(AreaTable.Kind.ROW, b, "$name 見出しの下に行が無い")
                            }
                            assertTrue(column.lines.last().kind != AreaTable.Kind.HEADER, "$name 段の最後が見出し")
                        }
                    }
    }

    @Test
    fun aTableThatFitsStaysInOneColumn() {
        val pages = AreaTable.paginate(listOf(section("T", 7, 2)), listOf(10, 7))
        assertEquals(1, pages.size)
        assertEquals(1, pages.single().size)
        assertEquals(10, pages.single().single().lines.size)
        assertEquals(emptyList(), AreaTable.paginate(emptyList(), listOf(10)))
    }

    /** 段の行数は描ける高さから決まる。表題欄にかかる段は、その上までしか使わない。 */
    @Test
    fun columnsStayInsideTheDrawableAreaAndAboveTheTitleBlock() {
        for (paper in listOf(Paper.A3_LAND, Paper.A2_LAND, Paper.A1_LAND)) for (margin in listOf(7.5, 10.0, 15.0, 20.0)) {
            val title = PaperLayoutPlanner.PaperRect(paper.width * 0.75, paper.width - margin, margin, margin + 60)
            val area = PaperLayoutPlanner.PaperRect(margin, paper.width - margin, margin, paper.height - margin - 35)
            val grid = AreaTable.grid(area, title)
            assertTrue(grid.columns.size >= 4)
            val rows = (1..grid.columns.sumOf { it.capacity }).map { listOf("$it", "10.55", "10.55", "10.55", "100.25") }
            val pages = AreaTable.paginate(listOf(AreaTable.Section(listOf("番号", "A(m)", "B(m)", "C(m)", "面積(m2)"), rows, listOf("小計(1)", "", "", "", "1.0"), 7)), grid.columns.map { it.capacity })
            assertEquals(2, pages.size)
            for (page in pages) for (line in AreaTable.prims(page, grid).filterIsInstance<DrawPrim.Line>()) for (p in listOf(line.p1, line.p2)) {
                assertTrue(p.x >= area.left && p.x <= area.right && p.y >= area.bottom && p.y <= area.top, "$paper $margin $p が描ける範囲の外")
                assertTrue(p.x < title.left || p.y > title.top, "$paper $margin $p が表題欄にかかる")
            }
        }
    }

    /** 長い名前は升の幅に縮める。 */
    @Test
    fun longNamesShrinkToTheirCell() {
        val grid = AreaTable.grid(PaperLayoutPlanner.PaperRect(15.0, 405.0, 15.0, 240.0), PaperLayoutPlanner.PaperRect(315.0, 405.0, 15.0, 75.0))
        val name = "とても長い名前の消火栓(12)"
        val pages = AreaTable.paginate(listOf(AreaTable.Section(List(5) { "h" }, listOf(listOf(name, "1", "2", "3", "4")), List(5) { "f" }, 1, listOf("合計", "", "", "", "1"))), grid.columns.map { it.capacity })
        val texts = AreaTable.prims(pages.single(), grid).filterIsInstance<DrawPrim.Text>()
        val long = texts.single { it.text == name }
        assertTrue(long.size * sjisByteLength(name) * 0.5 <= AreaTable.CELL_MM)
        assertEquals(1, long.color)
        assertEquals(7, texts.single { it.text == "合計" }.color, "合計は控除の赤にしない")
        assertEquals(AreaTable.TEXT_MM.toFloat(), texts.single { it.text == "2" }.size)
    }
}
