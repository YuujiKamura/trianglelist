package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.viewmodel.formattedString
import java.io.File
import java.nio.charset.Charset
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 延長と幅員の区間を台形で持つ図面の紙面 (2026-12-24 ユーザー「台形の表示・保存・出力から始めてくれ」)。
 * 写真から作った図は一覧の三角形が無く、台形と、その先の三角形だけになる。
 */
class MixedPaperTest {
    private val cp932 = Charset.forName("windows-31j")
    private val road = File("src/desktopTest/resources/mixed-cases/sketch-road.csv").readText(cp932)
    private val route = File("src/desktopTest/resources/route-cases/case1.csv").readText(cp932)
    private val cases = mapOf(
        // 一覧は空
        "road" to road,
        "road-deduction" to road + "Deduction,1,桝,0.5,0.5,1,Box,0,0.0,1.0,2.0,2.0,0\n",
        // 三角形の先に台形と、その先の三角形
        "attached" to "1,3.0,4.0,5.0,-1,-1,No.0\n2,5.0,4.0,4.0,1,2\nRectangle,3,6,4,3,1,1,0,0,0,No.0+3\n4,3.0,3.0,3.0,3,2\n",
        // 三角形は 2 つだけで、図のほとんどが台形
        "short-list" to "1,8.0,8.5,3.0,-1,-1\n2,8.5,8.2,3.0,1,1\n" +
            (0 until 12).joinToString("") { "Rectangle,${it + 3},10,3,3,${if (it == 0) 2 else it + 2},${if (it == 0) 1 else 2},0,${if (it == 0) 0 else 1},${if (it == 0) 1 else 0},No.$it\n" },
        // 1/200 では 1 枚に収まらない長さの、台形だけの道
        "long-road" to "Rectangle,1,20,5,5,-1,0,1,0,0,No.0\n" +
            (2..20).joinToString("") { "Rectangle,$it,20,5,5,${it - 1},2,1,1,0,No.${it - 1}\n" },
        // 幅が変わり、途中に三角形・段差・曲がり・枝・控除がある長い道
        "long-mixed" to longMixed,
        // 一覧の三角形から始まる長い道
        "long-from-triangle" to "1,5.0,6.0,6.0,-1,-1,No.0\n" +
            (0 until 15).joinToString("") { "Rectangle,${it + 2},20,5,5,${it + 1},${if (it == 0) 1 else 2},1,${if (it == 0) 0 else 1},0,No.${it + 1}\n" },
        // 1 区間だけで用紙を越えるので、切らずに 1 枚へ縮める
        "one-long-segment" to "Rectangle,1,400,5,5,-1,0,1,0,0,No.0\n",
        // 帯に切り分ける路線に台形が 1 つ付く
        "route" to route + "Rectangle,900,2,2,2,1,2,0,0,1,枝\n",
    )

    private val longMixed get() = "Rectangle,1,20,5,5,-1,0,1,0,0,No.0\n" +
        "Rectangle,2,20,5,4.5,1,2,1,1,0,No.1\n" +
        "Rectangle,3,20,4,4,2,2,1,1,1,No.2\n" + // 段差
        "4,4.0,4.2,1.5,3,2\n" + // 曲がり
        "Rectangle,5,20,4.2,4.2,4,1,1,4,0,No.3\n" +
        (6..14).joinToString("") { "Rectangle,$it,20,4.2,4.2,${it - 1},2,1,1,0,No.${it - 2}\n" } +
        "Rectangle,15,6,3,3,8,1,1,1,1,枝\n" +
        "Deduction,1,桝,0.5,0.5,1,Box,0,0.0,1.0,2.0,2.0,0\n"

    private fun mixedOf(csv: String) = CsvCodec.parse(csv).let { doc -> CsvCodec.build(doc).let { it to MixedShapes.of(doc, it) } }

    private fun writer(csv: String, reverse: Boolean = false, start: Int = 1): DxfFileWriter {
        val (list, mixed) = mixedOf(csv)
        return DxfFileWriter(list).apply {
            traps_ = mixed.rectangles
            trapTris_ = mixed.triangles
            dedlist_ = CsvCodec.buildDeductions(CsvCodec.parse(csv))
            viewscale_ = 1f
            dimensionTextPaperMm = 2.5f
            setNames("舗装工事", "市道1号線", "施工会社", "1/1")
            setStartNumber(start)
            isReverse_ = reverse
        }
    }

    private fun texts(prims: List<DrawPrim>) = prims.filterIsInstance<DrawPrim.Text>()
    private fun band(sheet: PaperSheet) = sheet.parts.filter { it.kind == PaperPart.Kind.BAND }.flatMap { it.prims }
    private fun table(layout: PaperLayout) = layout.paperSheets.last().parts.filter { it.kind == PaperPart.Kind.SIGN }.flatMap { texts(it.prims) }.map { it.text }

    /** 図の形 × 逆順 × 開始番号。紙面・プレビュー・DXF・SFC が揃い、番号・測点名・面積が全部載る。 */
    @Test
    fun everyFigureIsOnThePaperInEveryFormat() {
        val runs = cases.keys.flatMap { c -> listOf(false, true).flatMap { r -> listOf(1, 50).map { Triple(c, r, it) } } }
        runs.parallelStream().forEach { (case, reverse, start) ->
            val name = "$case $reverse $start"
            val csv = cases.getValue(case)
            val (list, mixed) = mixedOf(csv)
            val layout = PaperLayout.compute("k", writer(csv, reverse, start))
            File("build/mixed-paper").apply { mkdirs() }.takeIf { !reverse && start == 1 }?.let {
                it.resolve("$case.dxf").writeText(layout.dxf, cp932)
                it.resolve("$case.sfc").writeText(layout.sfc("$case.sfc", "2026-12-24T10:00:00"), cp932)
                layout.sheets.forEach { (n, text) -> it.resolve("$case-$n.dxf").writeText(text, cp932) }
            }
            assertEquals(layout.paperSheets.size, layout.sheets.size, name)
            val ink = layout.paperSheets.flatMap(::band)
            val total = list.size() + mixed.size
            val numbers = (1..total).map { if (reverse) it else start + it - 1 }
            val circles = texts(ink).mapNotNull { it.text.toIntOrNull() }
            assertEquals(numbers, circles.sorted(), "$name 番号丸")
            for (shape in mixed.all.filter { it.name.isNotEmpty() }) {
                assertEquals(1, texts(ink).count { it.text == shape.name }, "$name 測点名 ${shape.name}")
            }
            // 図は枠の中
            for (sheet in layout.paperSheets) for (part in sheet.parts.filter { it.kind == PaperPart.Kind.BAND }) for (p in part.prims) {
                val points = when (p) {
                    is DrawPrim.Line -> listOf(p.p1, p.p2)
                    is DrawPrim.Text -> listOf(p.pos)
                    is DrawPrim.Circle -> listOf(p.center)
                    else -> emptyList()
                }
                for (q in points) assertTrue(q.x * part.mmPerUnit in 10.0..410.0 && q.y * part.mmPerUnit in 10.0..287.0,
                    "$name 枠の外 $p")
            }
            // 面積表: 行の面積を足して控除を引くと合計になる
            val cells = table(layout)
            assertTrue(numbers.all { "$it" in cells }, "$name 表の番号")
            val expected = list.getArea() + mixed.area() - writer(csv).dedlist_.getArea()
            assertEquals(expected.formattedString(2).trim(), cells.last(), name)
            val sfc = layout.sfc("a.sfc", "2026-12-24T10:00:00")
            for (text in texts(ink).map { it.text }.distinct()) {
                assertTrue("\n$text\n" in layout.dxf.replace("\r\n", "\n"), "$name DXF に $text")
                assertTrue("'$text" in sfc, "$name SFC に $text")
            }
        }
    }

    /** 写真の図: 寸法は幅 1 つずつと、区間ごとの延長 1 本だけ。三角形の斜辺 (対角線) は出ない。 */
    @Test
    fun aRoadOfWidthsShowsOnlyTheMeasuredNumbers() {
        val layout = PaperLayout.compute("k", writer(road))
        assertEquals(2, layout.paperSheets.size, "図 1 枚と面積表")
        val dims = texts(band(layout.paperSheets.first())).mapNotNull { t -> t.text.trim().takeIf { '.' in it }?.toDoubleOrNull() }
        val expected = listOf(7.90, 2.40, 3.50, 3.25, 7.60) + // 起点の幅と延長、段差の両側
            List(5) { 3.25 } + 3.30 + 3.20 + List(5) { 10.0 } + 9.10 + listOf(3.65, 6.40, 3.0, 6.63, 8.0, 8.80, 3.40, 8.80)
        assertEquals(expected.sorted(), dims.sorted())
        assertEquals("284.07", table(layout).last(), "1 つずつ小数 2 桁に丸めた面積の合計 (丸めない合計は 284.06)")
    }

    /** 長い道は 1 枚に縮めず、三角形の路線と同じ縮尺で複数の用紙に切る。継ぎ目の幅は両方の用紙で読める。 */
    /** 幅の数字の頭は、測点名と同じく道の進む向き。画面と同じで、紙の中でも混ざらない。 */
    @Test
    fun widthsHeadTheSameWayAsTheStationNames() {
        for (name in listOf("road", "road-deduction", "long-road", "long-mixed")) for (reverse in listOf(false, true)) {
            // 横腹でつながる四角 (交差する道) は進む向きが決まらないので除く
            val widths = mixedOf(cases.getValue(name)).second.rectangles.filterNot { it.widthCForward() == null }.flatMap { listOf(it.widthA, it.widthB) }
            PaperLayout.compute("k", writer(cases.getValue(name), reverse)).paperSheets.forEachIndexed { i, sheet ->
                val all = texts(band(sheet))
                val stations = all.filter { it.text.startsWith("No.") }
                for (t in all.filter { t -> t.text.trim().toDoubleOrNull()?.let { v -> "." in t.text && widths.any { kotlin.math.abs(it - v) < 0.006 } } == true }) {
                    val opposite = stations.any { s -> kotlin.math.cos((s.angle - t.angle) * kotlin.math.PI / 180) < -0.95 }
                    assertTrue(!opposite, "$name-${i + 1} 逆順=$reverse: ${t.text.trim()} が測点名と逆向き (${t.angle})")
                }
            }
        }
    }

    @Test
    fun aLongRoadIsCutIntoSheetsAtAReadableScale() {
        for (case in listOf("long-road", "long-mixed", "long-from-triangle")) {
            val w = writer(cases.getValue(case))
            val layout = PaperLayout.compute("k", w)
            val plan = w.lastLayoutPlan!!
            val bands = plan.sheets.flatMap { it.bands }
            assertTrue(bands.size > 1, case)
            for (b in bands) assertTrue(b.viewHeight / b.paperHeight <= 250.5, "$case 1/${b.viewHeight / b.paperHeight}")
            // 全体の割付図と、前後の用紙への案内がある
            val signs = layout.paperSheets.flatMap { it.parts }.filter { it.kind == PaperPart.Kind.SIGN }.flatMap { texts(it.prims) }.map { it.text }
            assertTrue("割付図" in signs, "$case $signs")
            assertTrue(signs.any { it.startsWith("図形 1") }, "$case $signs")
            // 並び順どおりに全部の図形が 1 回ずつ
            assertEquals((0 until w.trilist_.size() + w.traps_.size + w.trapTris_.size).toList(), w.lastRoutePlacements.flatMap { it.toList() }, case)
        }
        // 枝 (15 番) は付いている 8 番と同じ用紙に載り、終点は本線の端 (14 番) に付く
        val mixed = PaperLayout.compute("k", writer(cases.getValue("long-mixed"))).paperSheets
        fun numbers(sheet: PaperSheet) = texts(band(sheet)).mapNotNull { it.text.toIntOrNull() }
        assertTrue(numbers(mixed.single { 8 in numbers(it) }).contains(15))
        val end = mixed.single { sheet -> sheet.parts.any { p -> p.kind == PaperPart.Kind.SIGN && texts(p.prims).any { it.text == "終点" } } }
        assertTrue(14 in numbers(end))
        // 5 m 幅の道: 区間 20 個の終わりの幅 + 起点の幅 + 継ぎ目ごとにもう 1 つ
        val w = writer(cases.getValue("long-road"))
        val widths = PaperLayout.compute("k", w).paperSheets.flatMap(::band).let(::texts).count { it.text.trim() == "5.0" }
        assertEquals(21 + w.lastRoutePlacements.size - 1, widths)
    }

    @Test
    fun aSegmentLongerThanTheSheetStaysOnOneSheet() {
        val w = writer(cases.getValue("one-long-segment"))
        PaperLayout.compute("k", w)
        assertEquals(1, w.lastLayoutPlan!!.sheets.sumOf { it.bands.size })
    }

    /** 台形は接続先の辺に付いたまま。一覧の三角形だけが中心寄せで動いて離れることがない。 */
    @Test
    fun rectanglesStayOnTheTrianglesTheyAreAttachedTo() {
        for (case in listOf("attached", "short-list", "route")) {
            val csv = cases.getValue(case)
            val w = writer(csv)
            PaperLayout.compute("k", w)
            for (rect in w.traps_.filter { it.nodeA != null && it.nodeA !is Rectangle }) {
                val parent = w.trilist_.trilist.indexOf(rect.nodeA!!)
                val drawn = w.lastArrangedTriangles[parent].vertices()
                val edge = rect.nodeA!!.getLine(rect.side)
                for (p in listOf(edge.left, edge.right)) assertTrue(drawn.any { hypot(it.x - p.x, it.y - p.y) < 0.001 }, "$case $p $drawn")
            }
        }
    }

    @Test
    fun theKeyFollowsTheMixedShapesAndIgnoresTheirAbsence() {
        fun key(csv: String): String {
            val (list, mixed) = mixedOf(csv)
            return PaperLayout.keyOf(list, CsvCodec.buildDeductions(CsvCodec.parse(csv)), "p", mixed)
        }
        val base = key(road)
        assertEquals(base, key(road))
        for ((from, to) in listOf(
            "2,7.6,3.25,3.25" to "2,7.5,3.25,3.25", "1,2.4,7.90,3.50" to "1,2.4,7.80,3.50", "7.90,3.50" to "7.90,3.40",
            "-1,0,1,0,0,No.0" to "-1,0,0,0,0,No.0", "1,2,1,1,1,No" to "1,2,2,1,1,No", "0,No.1+10" to "0,No.1+11",
            "9,3.65,6.40,3.00" to "9,3.65,6.40,3.10", "10,6.40,6.63" to "10,6.40,6.60",
        )) {
            assertTrue(from in road, from)
            assertNotEquals(base, key(road.replaceFirst(from, to)), "$from -> $to")
        }
        val (list, mixed) = mixedOf("1,3,4,5,-1,-1\n")
        val none = CsvCodec.buildDeductions(CsvCodec.parse(""))
        assertTrue(mixed.isEmpty)
        assertEquals(PaperLayout.keyOf(list, none, "p"), PaperLayout.keyOf(list, none, "p", mixed))
    }

    @Test
    fun theKeyIsTheSameAfterTheDrawingWasWritten() {
        val csv = cases.getValue("attached")
        val (list, mixed) = mixedOf(csv)
        val none = CsvCodec.buildDeductions(CsvCodec.parse(""))
        val before = PaperLayout.keyOf(list, none, "p", mixed)
        PaperLayout.compute("k", DxfFileWriter(list).apply { traps_ = mixed.rectangles; trapTris_ = mixed.triangles; dimensionTextPaperMm = 2.5f })
        assertEquals(before, PaperLayout.keyOf(list, none, "p", mixed))
        assertTrue(abs(mixed.rectangles.single().mynumber - 3) == 0, "番号を元に戻す")
    }
}
