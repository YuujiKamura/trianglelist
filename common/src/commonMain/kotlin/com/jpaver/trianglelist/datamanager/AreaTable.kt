package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.floor

/**
 * 面積計算表を図面のページにする: 描ける範囲から 1 段の行数を決め、段がいっぱいなら次の段、
 * ページがいっぱいなら次のページへ送る。単位は紙面の mm。
 */
internal object AreaTable {
    const val TEXT_MM = 2.5
    const val ROW_MM = 5.0
    const val CELL_MM = 15.0
    private const val CELLS = 5
    private const val COLUMN_MM = CELL_MM * CELLS
    private const val MIN_GAP_MM = 8.0

    /** ページの上に書く「面積計算表」の行の高さ。 */
    private const val CAPTION_MM = 14.0

    /** 表題欄との間。 */
    private const val TITLE_GAP_MM = 5.0

    enum class Kind { HEADER, ROW, FOOTER }

    /** 三角形・台形・控除など、見出しと小計が付くひとまとまり。[total] は最後のまとまりにだけ付く合計。 */
    class Section(val header: List<String>, val rows: List<List<String>>, val subtotal: List<String>, val color: Int, val total: List<String>? = null)

    class Line(val cells: List<String>, val kind: Kind, val color: Int)

    class Column(val lines: List<Line>)

    /** 段の左端と、入る行数。 */
    class Slot(val left: Double, val capacity: Int)

    class Grid(val top: Double, val centerX: Double, val captionY: Double, val columns: List<Slot>)

    /** [area] に並ぶ段。[titleBlock] にかかる段は、その上までの行数にする。 */
    fun grid(area: PaperLayoutPlanner.PaperRect, titleBlock: PaperLayoutPlanner.PaperRect): Grid {
        val width = area.right - area.left
        val count = floor((width - MIN_GAP_MM) / (COLUMN_MM + MIN_GAP_MM)).toInt().coerceAtLeast(1)
        val gap = (width - COLUMN_MM * count) / (count + 1)
        val top = area.top - CAPTION_MM
        return Grid(top, (area.left + area.right) / 2, area.top - 6, (0 until count).map { i ->
            val left = area.left + gap + i * (COLUMN_MM + gap)
            val bottom = if (left + COLUMN_MM > titleBlock.left - TITLE_GAP_MM) maxOf(area.bottom, titleBlock.top + TITLE_GAP_MM) else area.bottom
            Slot(left, floor((top - bottom) / ROW_MM + 1e-6).toInt())
        })
    }

    /**
     * [capacities] は左の段からの行数。見出しは段の先頭と区切りの先頭に付け、見出しだけが段の下に残ったり、
     * 小計・合計だけが次の段へ行ったりしないように、直後・直前の行と一緒に送る。
     */
    fun paginate(sections: List<Section>, capacities: List<Int>): List<List<Column>> {
        val columns = mutableListOf<Column>()
        var lines = mutableListOf<Line>()
        fun room() = capacities[columns.size % capacities.size] - lines.size
        fun next() {
            columns += Column(lines)
            lines = mutableListOf()
        }
        for (section in sections) {
            val header = Line(section.header, Kind.HEADER, section.color)
            val footers = listOfNotNull(Line(section.subtotal, Kind.FOOTER, section.color), section.total?.let { Line(it, Kind.FOOTER, LINE_COLOR) })
            section.rows.forEachIndexed { i, row ->
                val last = i == section.rows.lastIndex
                val group = if (last) 1 + footers.size else 1
                require(capacities.min() >= group + 1) { "面積計算表の段が低すぎる: $capacities" }
                if (lines.isNotEmpty() && room() < group + (if (i == 0) 1 else 0)) next()
                if (i == 0 || lines.isEmpty()) lines += header
                lines += Line(row, Kind.ROW, section.color)
                if (last) lines += footers
            }
        }
        if (lines.isNotEmpty()) next()
        return columns.chunked(capacities.size)
    }

    fun prims(page: List<Column>, grid: Grid): List<DrawPrim> = buildList {
        add(DrawPrim.Text("面積計算表", PointXY(grid.centerX, grid.captionY), LINE_COLOR, 5f, 1, 2))
        page.forEachIndexed { i, column ->
            val left = grid.columns[i].left
            val bottom = grid.top - column.lines.size * ROW_MM
            for (n in 0..column.lines.size) {
                val y = grid.top - n * ROW_MM
                add(DrawPrim.Line(PointXY(left, y), PointXY(left + COLUMN_MM, y), LINE_COLOR))
            }
            for (n in 0..CELLS) {
                val x = left + n * CELL_MM
                add(DrawPrim.Line(PointXY(x, grid.top), PointXY(x, bottom), LINE_COLOR))
            }
            column.lines.forEachIndexed { n, line ->
                line.cells.forEachIndexed { c, text ->
                    if (text.isNotBlank()) add(DrawPrim.Text(text.trim(),
                        PointXY(left + (c + 0.5) * CELL_MM, grid.top - (n + 0.5) * ROW_MM), line.color, fit(text.trim()), 1, 2))
                }
            }
        }
    }

    /** 升に収まる文字の大きさ。小数 1 桁に切り捨てる。 */
    private fun fit(text: String): Float {
        val widest = CELL_MM - 1
        val width = sjisByteLength(text) * 0.5 * TEXT_MM
        return if (width <= widest) TEXT_MM.toFloat() else (floor(TEXT_MM * widest / width * 10) / 10).toFloat()
    }

    private const val LINE_COLOR = 7
}
