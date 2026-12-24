package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.viewmodel.TitleParamStr
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SFC は DXF・PDF と同じ割り付け済みの紙面 ([PaperSheet]) から書く
 * (2026-12-24 ユーザー「SFCもDXFと中間形式を通して同品質になるように」)。
 */
class SfcSheetWriterTest {

    private val dir = File("src/desktopTest/resources/route-cases")
    private val single = "1,3.0,4.0,5.0,-1,-1\n2,5.0,4.0,4.0,1,1\n"
    private val withDeduction = single + "Deduction,1,枡,0.5,0.5,0,Box,0,1.0,-1.0,1.5,-1.5,0\n"
    private val trapezoid = "1,3.0,4.0,3.0,-1,-1\nRectangle,1,3,4,2,-1,0\n"

    private fun layout(csv: String, reverse: Boolean = false, textMm: Float = 2.5f): PaperLayout {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = CsvCodec.buildMixed(doc, list, 1f)
        val writer = DxfFileWriter(list).apply {
            traps_ = (1..mixed.size()).map { mixed.get(it) }.filterIsInstance<Rectangle>()
            dedlist_ = CsvCodec.buildDeductions(doc)
            viewscale_ = 1f
            zumeninfo = ZumenInfo()
            titleTri_ = TitleParamStr()
            titleDed_ = TitleParamStr()
            setNames("舗装工事", "市道1号線", "施工会社", "1/1")
            isReverse_ = reverse
            dimensionTextPaperMm = textMm
        }
        return PaperLayout.compute("k", writer)
    }

    private fun sfc(sheet: PaperSheet) = SfcSheetWriter("市道1号線", "図面.sfc", "2026-12-24T10:00:00").write(listOf(sheet))

    // ---- 紙面 mm に直した中身どうしの比較 ----

    private fun r(x: Double) = (x * 20).roundToLong() / 20.0 // 0.05 mm

    private data class Ink(val kind: String, val text: String, val numbers: List<Double>)

    private class Feature(val name: String, val args: List<String>)

    private fun features(sfc: String): List<Feature> =
        Regex("""(?m)^#\d+ = (\w+)\((.*)\)\r?$""").findAll(sfc).map { m ->
            val args = Regex("""\\'(.*?)\\'|'([^']*)'""").findAll(m.groupValues[2])
                .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
            Feature(m.groupValues[1], args)
        }.toList()

    private fun paperInkOfSfc(sfc: String): List<Pair<Ink, String>> {
        val all = features(sfc)
        val scales = all.filter { it.name == "sfig_locate_feature" }.associate { f ->
            assertEquals("0", f.args[0])
            assertEquals(f.args[5], f.args[6])
            f.args[1] to f.args.drop(2).take(4).map { it.toDouble() }
        }
        val out = mutableListOf<Pair<Ink, String>>()
        var pending = mutableListOf<(List<Double>) -> Ink>()
        for (f in all) when (f.name) {
            "line_feature" -> f.args.drop(4).map { it.toDouble() }.let { v ->
                pending += { s -> line(v.map { it * s[3] }) }
            }
            "circle_feature" -> f.args.drop(4).map { it.toDouble() }.let { v ->
                pending += { s -> Ink("circle", "", v.map { r(it * s[3]) }) }
            }
            "text_string_feature" -> {
                val a = f.args
                pending += { s ->
                    Ink("text", a[3], listOf(r(a[4].toDouble() * s[3]), r(a[5].toDouble() * s[3]), r(a[6].toDouble() * s[3]),
                        r(a[9].toDouble()), a[11].toDouble()))
                }
            }
            "sfig_org_feature" -> {
                val s = scales.getValue(f.args[0])
                assertEquals(0.0, s[2])
                pending.forEach { out += moved(it(s), s[0], s[1]) to f.args[0] }
                pending = mutableListOf()
            }
        }
        assertTrue(pending.isEmpty(), "部分図に入っていない図形がある")
        return out
    }

    /** 部分図を置いた分だけ動かす (線は 2 点、円と文字は先頭の 1 点が座標)。 */
    private fun moved(ink: Ink, dx: Double, dy: Double) = ink.copy(numbers = ink.numbers.mapIndexed { i, v ->
        if (i < (if (ink.kind == "line") 4 else 2)) r(v + if (i % 2 == 0) dx else dy) else v
    })

    private fun line(v: List<Double>): Ink {
        val a = listOf(r(v[0]), r(v[1])); val b = listOf(r(v[2]), r(v[3]))
        val first = if (a[0] < b[0] || a[0] == b[0] && a[1] <= b[1]) a + b else b + a
        return Ink("line", "", first)
    }

    private fun paperInkOfDxf(dxf: String): List<Ink> {
        val body = dxf.substringAfter("ENTITIES\n").substringBefore("0\nENDSEC")
        val lines = body.lines()
        val out = mutableListOf<Ink>()
        var kind = ""
        val g = mutableMapOf<Int, String>()
        fun d(c: Int) = g.getValue(c).toDouble()
        fun flush() {
            when (kind) {
                "LINE" -> out += line(listOf(d(10), d(20), d(11), d(21)))
                "CIRCLE" -> out += Ink("circle", "", listOf(r(d(10)), r(d(20)), r(d(40))))
                "TEXT" -> if (g.getValue(1).isNotBlank()) {
                    val v = when (g.getValue(73).trim().toInt()) { 2 -> 3; 3 -> 6; else -> 0 }
                    out += Ink("text", g.getValue(1), listOf(r(d(11)), r(d(21)), r(d(40)), r(d(50)), 1.0 + d(72) + v))
                }
            }
            g.clear()
        }
        for (i in 0 until lines.size - 1 step 2) {
            val code = lines[i].trim().toInt()
            if (code == 0) { flush(); kind = lines[i + 1].trim() } else g[code] = lines[i + 1]
        }
        flush()
        return out
    }

    private fun assertSameInk(name: String, dxf: List<Ink>, sfc: List<Ink>) {
        fun order(l: List<Ink>) = l.sortedWith(compareBy({ it.kind }, { it.text }, { it.numbers.map { n -> n.roundToLong() }.toString() }, { it.numbers.toString() }))
        assertEquals(dxf.groupingBy { it.kind }.eachCount(), sfc.groupingBy { it.kind }.eachCount(), name)
        val free = order(sfc).toMutableList()
        for (ink in dxf) {
            val at = free.indexOfFirst { o ->
                o.kind == ink.kind && o.text == ink.text && o.numbers.zip(ink.numbers).all { (a, b) -> abs(a - b) < 0.11 || abs(abs(a - b) - 360) < 0.11 }
            }
            assertTrue(at >= 0, "$name: SFC に無い: $ink")
            free.removeAt(at)
        }
    }

    private fun cases() = (1..5).associate { "case$it" to dir.resolve("case$it.csv").readText(java.nio.charset.Charset.forName("windows-31j")) } +
        mapOf("single" to single, "deduction" to withDeduction, "trapezoid" to trapezoid)

    @Test
    fun everySheetHasTheSameInkAsTheDxfPage() {
        cases().entries.toList().parallelStream().forEach { (name, csv) ->
            for (reverse in listOf(false, true)) {
                if (reverse && name !in setOf("case1", "single")) continue
                val layout = layout(csv, reverse)
                assertEquals(layout.sheets.keys.toList(), layout.paperSheets.map { it.number }, name)
                for (sheet in layout.paperSheets) {
                    val ink = paperInkOfSfc(sfc(sheet)).filter { it.second != SfcSheetWriter.CALCULATION_PART }.map { it.first }
                    assertSameInk("$name-${sheet.number}", paperInkOfDxf(layout.sheets.getValue(sheet.number)), ink)
                }
            }
        }
    }

    /** 区間は縮尺ごとの部分図に実寸 mm で入れる。CAD で測ると現場の長さになる。 */
    @Test
    fun bandsKeepRealLengthsInTheirOwnScale() {
        val layout = layout(single)
        val all = features(sfc(layout.paperSheets.single()))
        val den = layout.scaleDen!!
        val part = all.single { it.name == "sfig_locate_feature" && it.args[1].startsWith("1/${den.toInt()}") }
        assertEquals(1 / den, part.args[5].toDouble(), 1e-12)
        val lengths = all.filter { it.name == "line_feature" }.map { f ->
            val v = f.args.drop(4).map { it.toDouble() }
            kotlin.math.hypot(v[2] - v[0], v[3] - v[1])
        }
        for (side in listOf(3000.0, 4000.0, 5000.0)) assertTrue(lengths.any { abs(it - side) < 0.01 }, "辺 $side mm が無い")
    }

    private fun caseText(case: Int) = dir.resolve("case$case.csv").readText(java.nio.charset.Charset.forName("windows-31j"))

    /** 複数枚の図面は 1 ファイルの用紙 1 枚に、図面枠を左から順に並べ、その上に切り分けない全体図を置く。 */
    @Test
    fun severalSheetsStandSideBySideUnderTheWholeRoute() {
        (1..5).toList().parallelStream().forEach { case ->
            val layout = layout(caseText(case))
            val count = layout.paperSheets.size
            assertTrue(count > 1)
            val all = features(layout.sfc("図面.sfc", "2026-12-24T10:00:00"))
            val names = all.filter { it.name == "sfig_org_feature" }.map { it.args[0] }
            assertEquals(names.distinct(), names, "部分図の名前が重なる")
            val ink = paperInkOfSfc(layout.sfc("図面.sfc", "2026-12-24T10:00:00"))

            val framed = ink.filter { it.second != SfcSheetWriter.CALCULATION_PART && it.second != SfcSheetWriter.MODEL_PART }.map { it.first }
            val pages = layout.paperSheets.flatMapIndexed { i, sheet ->
                paperInkOfDxf(layout.sheets.getValue(sheet.number)).map { moved(it, i * 440.0, 0.0) }
            }
            assertSameInk("case$case", pages, framed)

            // 全体図: 三角形の数だけ塗りがあり、辺は切り分けずにつながったまま。どの図面枠にもかからない
            val model = ink.filter { it.second == SfcSheetWriter.MODEL_PART }.map { it.first }
            val triangles = CsvCodec.build(CsvCodec.parse(caseText(case))).size()
            assertEquals(triangles, layout.paperModel!!.prims.count { it is DrawPrim.Hatch })
            assertEquals(2 * triangles, all.count { it.name == "fill_area_style_colour_feature" })
            assertTrue(model.any { it.text.startsWith("全体図　S=1:") })
            // 縮尺は最も多くの三角形が載っている区間のもの (細かい縮尺で置くと用紙が何 m にもなる)
            val counts = layout.plan!!.sheets.flatMap { it.bands }.zip(layout.paperSheets.flatMap { s -> s.parts.filter { it.kind == PaperPart.Kind.BAND } })
                .groupBy({ (b, _) -> (b.viewHeight / b.paperHeight).roundToLong() }, { (_, p) -> p.prims.count { it is DrawPrim.Hatch } })
                .mapValues { it.value.sum() }
            assertEquals(counts.values.max(), counts.getValue((1000 / layout.paperModel!!.mmPerUnit).roundToLong()))
            fun ys(i: Ink) = if (i.kind == "line") listOf(i.numbers[1], i.numbers[3]) else listOf(i.numbers[1])
            fun xs(i: Ink) = if (i.kind == "line") listOf(i.numbers[0], i.numbers[2]) else listOf(i.numbers[0])
            assertTrue(model.flatMap(::ys).min() > 297, "全体図が図面枠にかかっている")

            val table = ink.filter { it.second == SfcSheetWriter.CALCULATION_PART }.map { it.first }
            assertTrue(table.flatMap(::xs).min() > (framed + model).flatMap(::xs).max(), "計算表がほかの図にかかっている")

            // 計算表も含めて全部が用紙の中
            val sheet = all.single { it.name == "drawing_sheet_feature" }.args
            assertEquals("9", sheet[1])
            val everything = ink.map { it.first }
            assertTrue(everything.flatMap(::xs).let { it.min() >= 0 && it.max() <= sheet[3].toDouble() }, "用紙の左右にはみ出す")
            assertTrue(everything.flatMap(::ys).let { it.min() >= 0 && it.max() <= sheet[4].toDouble() }, "用紙の上下にはみ出す")
        }
    }

    /** 1 枚で済む図面は、その紙面がそのまま全体図なので足さない。 */
    @Test
    fun aSingleSheetStaysAPlainA3Drawing() {
        for (csv in listOf(single, withDeduction, trapezoid)) {
            val layout = layout(csv)
            assertEquals(null, layout.paperModel)
            val text = layout.sfc("図面.sfc", "2026-12-24T10:00:00")
            assertEquals(sfc(layout.paperSheets.single()), text)
            assertEquals(listOf("3", "1", "420", "297"), features(text).single { it.name == "drawing_sheet_feature" }.args.drop(1))
        }
    }

    @Test
    fun mixedScalesBecomeSeparateParts() {
        val sheets = (1..5).flatMap { layout(dir.resolve("case$it.csv").readText(java.nio.charset.Charset.forName("windows-31j"))).paperSheets }
        val mixed = sheets.filter { s -> s.parts.filter { it.kind == PaperPart.Kind.BAND }.map { it.mmPerUnit }.distinct().size > 1 }
        for (sheet in sheets) {
            val all = features(sfc(sheet))
            val names = all.filter { it.name == "sfig_org_feature" }.map { it.args[0] }
            assertEquals(names.distinct(), names)
            assertEquals(names, all.filter { it.name == "sfig_locate_feature" }.map { it.args[1] })
            assertEquals(sheet.parts.count { it.kind == PaperPart.Kind.BAND }, names.count { it.startsWith("1/") })
        }
        assertTrue(mixed.isNotEmpty(), "縮尺の混ざる紙面が代表の路線に無い")
    }

    /** 塗りは複合曲線を先頭にまとめ、通し番号で参照する (CADWe'll・BV の実ファイルと同じ形)。 */
    @Test
    fun hatchesAreFilledFromNumberedBoundaries() {
        for (sheet in layout(dir.resolve("case1.csv").readText(java.nio.charset.Charset.forName("windows-31j"))).paperSheets) {
            val all = features(sfc(sheet))
            val curves = all.count { it.name == "composite_curve_org_feature" }
            val fills = all.filter { it.name == "fill_area_style_colour_feature" }
            assertEquals(sheet.parts.sumOf { p -> p.prims.count { it is DrawPrim.Hatch } }, fills.size)
            assertEquals((1..curves).toList(), fills.map { it.args[2].toInt() })
            assertEquals(sheet.parts.any { it.kind == PaperPart.Kind.BAND }, fills.isNotEmpty())
            if (fills.isEmpty()) continue // 1 枚目が割付図だけの紙面
            for (f in all.filter { it.name == "polyline_feature" }) {
                assertEquals("4", f.args[4]) // 三角形 + 始点へ戻る 1 点
                assertTrue(polylineCloses(f))
            }
            val firstInk = all.indexOfFirst { it.name in setOf("line_feature", "circle_feature", "text_string_feature", "fill_area_style_colour_feature") }
            assertTrue(all.indexOfLast { it.name == "composite_curve_org_feature" } < firstInk)
            val colours = all.filter { it.name.endsWith("_colour_feature") && !it.name.startsWith("fill") }
            val own = all.filter { it.name == "user_defined_colour_feature" }
            for (f in fills) assertTrue(f.args[1].toInt() - 17 in own.indices, "塗りの色 ${f.args[1]} の宣言が無い (宣言 ${colours.size})")
            assertFalse(all.any { it.name == "face_fill_feature" }, "SXF に無い要素")
        }
    }

    private fun polylineCloses(f: Feature): Boolean =
        f.args.takeLast(2).all { list -> list.trim('(', ')').split(',').let { it.size == 4 && it.first() == it.last() } }

    @Test
    fun usesDeliveryLayersAndDeclaresWhatItUses() {
        val text = sfc(layout(withDeduction).paperSheets.single())
        val all = features(text)
        val layers = all.filter { it.name == "layer_feature" }.map { it.args[0] }
        assertEquals(listOf("C-TTL", "C-TTL-FRAM", "C-BGD", "C-STR"), layers)
        val drawn = setOf("line_feature", "circle_feature", "text_string_feature", "fill_area_style_colour_feature", "polyline_feature")
        assertTrue(all.filter { it.name in drawn }.all { it.args[0].toInt() in 1..layers.size })
        // 線幅は宣言の順番でなく SXF の固定番号で指す
        val fixed = listOf(0.13, 0.18, 0.25, 0.35, 0.5, 0.7, 1.0, 1.4, 2.0)
        val widths = all.filter { it.name == "width_feature" }.map { it.args[0].toDouble() }
        fun width(name: String) = all.filter { it.name == name }.map { fixed[it.args[3].toInt() - 1] }.toSet()
        assertEquals(setOf(0.25), width("line_feature"))
        assertEquals(setOf(0.13), width("circle_feature"))
        assertTrue(widths.containsAll(listOf(0.13, 0.25)))
        val names = listOf("black", "red", "green", "blue", "yellow", "magenta", "cyan", "white")
        val declared = all.filter { it.name == "pre_defined_colour_feature" }.map { names.indexOf(it.args[0]) + 1 }.toSet()
        assertTrue(all.filter { it.name in drawn }.map { it.args[1].toInt() }.filter { it <= 16 }.toSet().minus(declared).isEmpty())
        val sheet = all.single { it.name == "drawing_sheet_feature" }
        assertEquals(listOf("市道1号線", "3", "1", "420", "297"), sheet.args)
        assertTrue(text.startsWith("ISO-10303-21;\r\nHEADER;\r\n") && text.endsWith("ENDSEC;\r\nEND-ISO-10303-21;\r\n"))
        assertTrue("""FILE_NAME('\X2\56F39762\X0\.sfc',""" in text)
        assertTrue("'2026-12-24T10:00:00'," in text)
        assertFalse("SXF*/\r\nSXF" in text)
    }

    /** 面積計算表は最後の紙面の枠の右外にだけ置く (以前の SFC と DXF のモデル空間と同じ場所)。 */
    @Test
    fun calculationTableSitsBesideTheLastSheetOnly() {
        val sheets = layout(dir.resolve("case1.csv").readText(java.nio.charset.Charset.forName("windows-31j"))).paperSheets
        assertTrue(sheets.size > 1)
        for (sheet in sheets) {
            val calc = paperInkOfSfc(sfc(sheet)).filter { it.second == SfcSheetWriter.CALCULATION_PART }.map { it.first }
            if (sheet.number < sheets.last().number) assertTrue(calc.isEmpty())
            else {
                assertTrue(calc.isNotEmpty())
                assertTrue(calc.all { it.numbers[0] > 420 }, "計算表が紙面にかかっている")
            }
        }
    }

    @Test
    fun textKeepsItsCornerAngleAndSafeCharacters() {
        fun text(h: Int, v: Int, angle: Double, s: String = "あ1") =
            DrawPrim.Text(s, PointXY(1.0, 2.0), 7, 0.1f, h, v, angle)
        val expected = mapOf(0 to 0, 1 to 0, 2 to 3, 3 to 6)
        for (h in 0..2) for ((v, row) in expected) for (angle in listOf(0.0, 30.0, -30.0, 359.0, 360.0)) {
            val sheet = PaperSheet(1, 1, Paper.A3_LAND, listOf(PaperPart(PaperPart.Kind.BAND, 5.0, listOf(text(h, v, angle)))))
            val a = features(sfc(sheet)).single { it.name == "text_string_feature" }.args
            assertEquals("${1 + h + row}", a[11])
            assertEquals((angle + 360) % 360, a[9].toDouble(), 1e-9)
            assertEquals(100.0, a[6].toDouble(), 1e-3)
            assertEquals(150.0, a[7].toDouble(), 1e-3)
        }
        val odd = PaperSheet(1, 1, Paper.A3_LAND, listOf(PaperPart(PaperPart.Kind.BAND, 5.0,
            listOf(text(0, 0, 0.0, "5' \\ x"), text(0, 0, 0.0, " ")))))
        assertEquals(listOf("5’ ￥ x"), features(sfc(odd)).filter { it.name == "text_string_feature" }.map { it.args[3] })
    }

    /** 閲覧アプリの読み込みでも、縮尺の違う部分図が紙面の位置関係のまま重なる。塗りと色も戻る。 */
    @Test
    fun parserPutsPartsBackOnThePaper() {
        for (case in 1..5) for (sheet in layout(dir.resolve("case$case.csv").readText(java.nio.charset.Charset.forName("windows-31j"))).paperSheets) {
            // 書く順は区間が先
            val drawn = sheet.copy(parts = sheet.parts.filter { it.kind != PaperPart.Kind.CALCULATION }.sortedByDescending { it.isRealSize })
            val parsed = com.jpaver.trianglelist.dxf.SfcParser().parse(sfc(drawn))
            val k = minOf(1.0, drawn.parts.filter { it.kind == PaperPart.Kind.BAND }.minOfOrNull { it.mmPerUnit / 1000 } ?: 1.0)
            val expected = drawn.parts.flatMap { p -> p.prims.filterIsInstance<DrawPrim.Line>().map { listOf(it.p1.x, it.p1.y, it.p2.x, it.p2.y).map { v -> v * p.mmPerUnit } } }
            assertEquals(expected.size, parsed.lines.size)
            for ((e, l) in expected.zip(parsed.lines)) {
                listOf(l.x1, l.y1, l.x2, l.y2).zip(e).forEach { (a, b) -> assertEquals(b, a * k, 0.01) }
            }
            val hatches = drawn.parts.flatMap { p -> p.prims.filterIsInstance<DrawPrim.Hatch>() }
            assertEquals(hatches.map { it.color }, parsed.hatches.map { it.trueColor })
            assertTrue(parsed.hatches.all { it.vertices.size == 3 })
            assertTrue(parsed.texts.any { "市道1号線" in it.text })
        }
    }

    /** 紙面の回転は PDF と同じ向き。DXF の紙面に回して置いた図形をそのまま持つ。 */
    @Test
    fun rotatedBandsStayAlignedWithPaper() {
        val layout = layout(dir.resolve("case5.csv").readText(java.nio.charset.Charset.forName("windows-31j")))
        val angles = layout.plan!!.sheets.flatMap { it.bands }.map { it.twistAngleDeg }
        assertTrue(angles.any { abs(sin(Math.toRadians(it))) > 0.05 && abs(cos(Math.toRadians(it))) > 0.05 })
        assertTrue(layout.paperSheets.flatMap { it.parts }.filter { it.kind == PaperPart.Kind.BAND }.size == angles.size)
    }

    @Test
    fun retitlingRewritesTheSheetsWithoutPlacingAgain() {
        val layout = layout(single)
        val next = layout.withTitles(layout.titles.copy(route = "市道2号線", startNumber = 5))
        val text = sfc(next.paperSheets.single())
        assertTrue("市道2号線" in text)
        assertEquals(0, next.lastWork.sceneBuilds)
        assertSameInk("retitled", paperInkOfDxf(next.sheets.getValue(1)), paperInkOfSfc(text)
            .filter { it.second != SfcSheetWriter.CALCULATION_PART }.map { it.first })
    }
}
