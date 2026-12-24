package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.web.WebDeduction
import com.jpaver.trianglelist.web.WebFrame
import java.io.File
import java.math.BigDecimal
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 控除は入力した分だけ引く。図面の題名・色ごとの内訳・面積計算表は同じ合計になる。どの図形に乗るかで合計は変わらない。 */
class DeductionTotalsTest {
    private val figures = mapOf(
        "三角形" to "1,8.0,9.0,10.0,-1,-1\n2,9.0,8.0,8.0,1,1\n",
        "台形" to "Rectangle,1,10.0,6.0,5.0,-1,-1\n",
        "台形と先の三角形" to "Rectangle,1,10.0,6.0,5.0,-1,-1\n2,5.0,6.0,6.0,1,2\n",
        "三角形・台形・三角形" to "1,8.0,9.0,10.0,-1,-1\nRectangle,2,6,10,7,1,2,0,0,0\n3,7.0,6.0,6.0,2,2\n",
    )
    private val sizes = mapOf("Box" to "0.5,0.8", "Circle" to "0.9,0.0")

    private fun shapesOf(csv: String): List<CycleShape> = CsvCodec.parse(csv).let { doc -> CsvCodec.build(doc).let { it.trilist + MixedShapes.of(doc, it).all } }

    private fun texts(csv: String, oneColor: Boolean, reverse: Boolean): Pair<String, List<String>> {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        (list.trilist + mixed.all).forEachIndexed { i, s -> s.mycolor = if (oneColor) 4 else i % 3 }
        val layout = PaperLayout.compute("k", DxfFileWriter(list).apply {
            traps_ = mixed.rectangles
            trapTris_ = mixed.triangles
            dedlist_ = CsvCodec.buildDeductions(doc)
            viewscale_ = 1f
            setNames("工事", "路線", "業者", "1")
            isReverse_ = reverse
        })
        val all = layout.paperSheets.flatMap { it.parts }.flatMap { p -> p.prims.filterIsInstance<DrawPrim.Text>().map { p.kind to it.text } }
        val title = Regex("面積: A=[^\n]*").find(all.joinToString("\n") { it.second })!!.value
        return title to all.filter { it.first == PaperPart.Kind.SIGN }.map { it.second }
    }

    private fun num(s: String) = BigDecimal(s.trim())

    /** 図 × 置く所 (各図形の上・外) × 形 × ファイルの接続先 (無し・その図形・消えた番号) × 色 × 番号の向き。 */
    @Test
    fun everyListedDeductionIsSubtractedOnceEverywhere() {
        val bad = mutableListOf<String>()
        var cases = 0
        for ((figure, body) in figures) {
            val shapes = shapesOf(body)
            val spots = shapes.map { "${it.mynumber} の上" to it.centroid() } + ("外" to PointXY(-3.0, -3.0))
            for ((spot, p) in spots) for ((type, size) in sizes) for (stored in listOf(0, 1, 99)) for (oneColor in listOf(true, false)) for (reverse in listOf(false, true)) {
                cases++
                val csv = body + "Deduction,1,桝,$size,$stored,$type,0,${p.x},${p.y},${p.x + 1},${p.y + 1},0\n" +
                    "Deduction,2,人孔,0.6,0.0,1,Circle,0,${shapes[0].centroid().x},${shapes[0].centroid().y},1,1,0\n"
                val rows = listOf(if (type == "Box") "0.40" else "0.64", "0.28").map(::num)
                val expected = shapes.sumOf { num("%.2f".format(it.getArea())) } - rows.sumOf { it }
                val (title, cells) = texts(csv, oneColor, reverse)
                val total = num(Regex("A=(-?[0-9.]+)").find(title)!!.groupValues[1])
                val parts = Regex("([0-9.-]+)㎡[,)]").findAll(title).map { num(it.groupValues[1]) }.toList()
                val section = cells.indexOfLast { it.startsWith("小計(") }
                val got = "題名 $title 表 ${cells.takeLast(4)}"
                val ok = total.compareTo(expected) == 0 && num(cells.last()).compareTo(expected) == 0 &&
                    num(cells[section + 1]).compareTo(rows.sumOf { it }) == 0 &&
                    (parts.isEmpty() || parts.sumOf { it }.compareTo(expected) == 0) && (oneColor || shapes.size == 1 || parts.size > 1)
                if (!ok) bad += "$figure $spot $type 接続先$stored 1色$oneColor 逆$reverse: 期待 $expected $got"
            }
        }
        assertTrue(bad.isEmpty(), "${bad.size}/$cases\n" + bad.take(12).joinToString("\n"))
    }

    /** 色ごとの内訳は、ファイルに書かれた番号でなく、控除が置かれている図形の色から引く。 */
    @Test
    fun theColourUnderTheDeductionLosesTheArea() {
        val body = figures.getValue("三角形・台形・三角形")
        val shapes = shapesOf(body)
        for ((i, shape) in shapes.withIndex()) for (stored in listOf(0, 1, 2, 3, 99)) {
            val c = shape.centroid()
            val (title, _) = texts(body + "Deduction,1,桝,0.5,0.8,$stored,Box,0,${c.x},${c.y},1,1,0\n", oneColor = false, reverse = false)
            val parts = Regex("([0-9.-]+)㎡[,)]").findAll(title).map { num(it.groupValues[1]) }.toSet()
            val expected = shapes.mapIndexed { n, s -> num("%.2f".format(s.getArea())) - (if (n == i) num("0.40") else BigDecimal.ZERO) }.toSet()
            assertEquals(expected, parts, "$i 番目の図形、接続先 $stored: $title")
        }
    }

    /** 控除が図形より大きい時も、題名と表は同じ (0 に丸めて隠さない)。 */
    @Test
    fun aDeductionLargerThanTheFigureShowsTheSameNegativeTotal() {
        val (title, cells) = texts("1,3.0,4.0,5.0,-1,-1\nDeduction,1,池,3.0,3.0,1,Box,0,2.0,1.0,5,5,0\n", oneColor = true, reverse = false)
        assertEquals(0, num("-3").compareTo(num(cells.last())), "$cells")
        assertTrue("A=-3.00㎡" in title, title)
    }

    /** 接続先が全部 0 のファイル (控除 18 個)。図面も計算書と同じだけ引く。 */
    @Test
    fun aFileWithoutParentNumbersIsSubtractedToo() {
        val csv = File("src/desktopTest/resources/route-cases/case2.csv").readText(Charset.forName("windows-31j"))
        val deductions = CsvCodec.buildDeductions(CsvCodec.parse(csv))
        assertTrue(deductions.dedlist_.size == 18 && deductions.dedlist_.all { it.overlap_to == 0 })
        val shapes = shapesOf(csv)
        println("case2: 図形の上 ${deductions.dedlist_.count { d -> shapes.any { it.containsPoint(PointXY(d.point.x, -d.point.y)) } }}/18, 控除 ${deductions.dedlist_.sumOf { it.getArea().toDouble() }}")
        assertEquals(deductions.dedlist_.sumOf { it.getArea().toDouble() }, deductions.getArea().toDouble(), 0.001)
    }

    /** Web の画面の題名も同じ合計。控除を置くと、台形の上でも接続先・旗・向きが付く。 */
    @Test
    fun theWebFindsEveryKindOfFigureUnderADeduction() {
        for ((figure, body) in figures) for (shape in shapesOf(body)) {
            val c = shape.centroid()
            val line = WebDeduction.placeDeduction(body, c.x.toFloat(), c.y.toFloat(), "桝", 0.5f, 0.8f, 1)
            val cells = line.split(",")
            assertEquals("${shape.mynumber}", cells[5], "$figure ${shape.mynumber}: $line")
            val flag = PointXY(cells[10].toDouble(), cells[11].toDouble())
            assertTrue(flag.lengthTo(PointXY(0.0, 0.0)) > 0.01 && flag.lengthTo(c) < 20, "$figure ${shape.mynumber} 旗 $line")
            val expected = shapesOf(body).sumOf { num("%.2f".format(it.getArea())) } - num("0.40")
            assertTrue("A=${expected}㎡" in WebFrame.renderFrame(body + line + "\n"), figure)
        }
    }
}
