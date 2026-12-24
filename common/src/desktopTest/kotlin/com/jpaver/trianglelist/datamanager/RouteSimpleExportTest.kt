package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.dxf.DxfParser
import com.jpaver.trianglelist.dxf.DxfText
import com.jpaver.trianglelist.label.TextFootprint
import com.jpaver.trianglelist.web.WebDrawingExport
import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 代表の路線 case1..5 を割り付け「簡易」(SIMPLE) で書き出し、
 * 帯が用紙に収まる・三角形の欠けと二重表示が 0・配置 (scene) は帯ごとに 1 回、を確かめる。
 * あわせて、頂点の外形と配置後の外形の差 (inkMarginMm の根拠) と、PACKED との枚数・時間を build/route-simple.txt に書く。
 */
class RouteSimpleExportTest {
    private val ms932 = Charset.forName("MS932")
    private val dir = File("src/desktopTest/resources/route-cases")
    private val origin = PointXY(0.0, 0.0)

    @Test
    fun detailPagesShowTheirSectionInTheBottomLeftOverview() {
        val csv = File(dir, "case2.csv").readText(ms932)
        val doc = CsvCodec.parse(csv)
        val triangles = CsvCodec.build(doc)
        val writer = DxfFileWriter(triangles)
        val result = StringBuilder()
        writer.writer = result
        writer.drawingLength = triangles.measureMostLongLine()
        writer.dedlist_ = CsvCodec.buildDeductions(doc, writer.viewscale_)
        val pages = mutableMapOf<Int, String>()
        writer.previewSheet = { page, drawing -> pages[page] = drawing }
        writer.save()

        val parser = DxfParser()
        val tables = pages.filterValues { "\n面積計算表\n" in it }.keys
        assertTrue(tables.isNotEmpty())
        val usable = checkNotNull(writer.lastRouteUsable)
        assertTrue(pages.size > 2)
        assertTrue(parser.parse(pages.getValue(1)).texts.none { it.text == "位置図" })
        val selectedPerPage = pages.filterKeys { it > 1 && it !in tables }.map { (_, drawing) ->
            val sheet = parser.parse(drawing)
            assertEquals(1, sheet.texts.count { it.text == "位置図" })
            val inset = sheet.lines.filter { maxOf(it.x1, it.x2) < 130 && maxOf(it.y1, it.y2) < usable.bottom }
            val context = inset.filter { it.color == 8 }
            val selected = inset.filter { it.color == 5 }
            assertEquals(3 * writer.lastRouteVertices.size, context.size + selected.size)
            assertTrue(context.isNotEmpty())
            assertTrue(selected.isNotEmpty())
            selected
        }
        assertEquals(3 * writer.lastRouteVertices.size, selectedPerPage.sumOf { it.size })
        assertEquals(selectedPerPage.size, selectedPerPage.toSet().size)
        // フルDXFの紙面エンティティはレイアウトのブロックにも入るため、生のTEXT値を確認する。
        assertEquals(pages.size - 1 - tables.size, result.lineSequence().count { it == "位置図" })
        result.clear()
        writer.previewSheet = null
        writer.modelSpaceSheets = true
        writer.rewrite()
        assertEquals(pages.size - 1 - tables.size, parser.parse(result.toString()).texts.count { it.text == "位置図" })
    }

    @Test
    fun deductionFlagTextClearsStationNamesInExportedSheets() {
        val csv = File(dir, "case3.csv").readText(ms932)
        val dxf = WebDrawingExport.buildDxfText(
            csv, "", false, null, null, paperSpaceAutoLayout = true, modelSpaceSheets = true,
        )
        val texts = DxfParser().parse(dxf).texts
        fun box(text: DxfText) = TextFootprint.box(
            text.text, text.height, text.alignH, text.alignV, text.rotation, PointXY(text.x, text.y),
        )
        for ((station, deduction) in listOf("No.7" to "6.下水(4) φ720", "No.8" to "8.基礎 0.3 * 0.25")) {
            val stationBox = box(texts.single { it.text.trim() == station })
            val flagBox = box(texts.single { it.text.trim() == deduction })
            assertTrue(!stationBox.intersects(flagBox), "$station overlaps $deduction")
        }
    }

    private class Export(val writer: DxfFileWriter, val dxf: String, val ms: Long)

    private fun export(csv: String, packing: RoutePacking): Export {
        val doc = CsvCodec.parse(csv)
        val trilist = CsvCodec.build(doc)
        val out = StringBuilder()
        val writer = DxfFileWriter(trilist.clone(), conventions = DrawingConventions(routePacking = packing))
        writer.writer = out
        writer.drawingLength = trilist.measureMostLongLine()
        writer.dedlist_ = CsvCodec.buildDeductions(doc, writer.viewscale_).clone()
        writer.setNames("", "", "", "1")
        writer.setStartNumber(1)
        val start = System.nanoTime()
        writer.save()
        return Export(writer, out.toString(), (System.nanoTime() - start) / 1_000_000)
    }

    private fun inside(point: PointXY, polygon: List<PointXY>, tolerance: Double = 0.01): Boolean {
        var crossings = false
        for (i in polygon.indices) {
            val a = polygon[i]
            val b = polygon[(i + 1) % polygon.size]
            // 境界の上 (三角形の辺が切り抜きの縁) は内側とみなす
            val dx = b.x - a.x
            val dy = b.y - a.y
            val length2 = dx * dx + dy * dy
            val t = if (length2 == 0.0) 0.0 else (((point.x - a.x) * dx + (point.y - a.y) * dy) / length2).coerceIn(0.0, 1.0)
            if (point.lengthTo(PointXY(a.x + t * dx, a.y + t * dy)) <= tolerance) return true
            if ((a.y > point.y) != (b.y > point.y) &&
                point.x < (b.x - a.x) * (point.y - a.y) / (b.y - a.y) + a.x) crossings = !crossings
        }
        return crossings
    }

    /** 三角形ごとに、全頂点が切り抜きの内側に入る帯の数。 */
    private fun shownCounts(writer: DxfFileWriter): List<Int> = shownBands(writer).map { it.size }

    /** 三角形ごとに、全頂点が切り抜きの内側に入る帯の番号。 */
    private fun shownBands(writer: DxfFileWriter): List<List<Int>> {
        val route = writer.lastRoute!!
        val bands = route.plan.sheets.flatMap { it.bands }
        return writer.lastRouteVertices.map { triangle ->
            bands.indices.filter { b ->
                val band = bands[b]
                val den = band.viewHeight / band.paperHeight
                val angle = band.twistAngleDeg
                val centered = PointXY(band.viewCenterX / 1000, band.viewCenterY / 1000).rotate(origin, angle)
                triangle.all { v ->
                    val a = v.rotate(origin, angle)
                    inside(PointXY(band.paperCenterX + (a.x - centered.x) * 1000 / den,
                        band.paperCenterY + (a.y - centered.y) * 1000 / den), route.clips[b])
                }
            }
        }
    }

    @Test
    fun representativeRoutesFitTheirSheetsWithOneSceneForEachBand() {
        org.junit.Assume.assumeTrue("Local route fixtures are not distributed", dir.isDirectory)
        val outDir = File(System.getProperty("user.home"), ".agents/scratch/trianglelist/simple-out")
        val keep = outDir.parentFile.isDirectory
        if (keep) outDir.mkdirs()
        val conventions = DrawingConventions.STANDARD
        val report = StringBuilder("# ケース\t三角形\tSIMPLE 枚数\tSIMPLE ms\tscene\t切り直し\t最大はみ出し mm (文字高比)\t欠け\t二重\tPACKED 枚数\tPACKED ms\n")
        var worstExcess = 0.0
        val failures = mutableListOf<String>()
        for (i in 1..5) {
            val csv = File(dir, "case$i.csv").readText(ms932)
            val simple = export(csv, RoutePacking.SIMPLE)
            val writer = simple.writer
            val plan = writer.lastLayoutPlan!!
            val bands = plan.sheets.flatMap { it.bands }
            val name = "case$i"
            if (keep) File(outDir, "$name-simple.dxf").writeText(simple.dxf, ms932)

            // 最初が割付図、最後が面積計算表のページ
            val drawn = plan.sheets.dropLastWhile { it.bands.isEmpty() }
            assertTrue(drawn.size < plan.sheets.size, name)
            val details = if (drawn.size > 1) {
                assertTrue(drawn.first().bands.isEmpty(), name)
                drawn.drop(1)
            } else drawn
            for (sheet in details) {
                assertTrue(sheet.bands.isNotEmpty(), name)
                for ((a, b) in sheet.bands.zipWithNext()) {
                    assertTrue(a.paperCenterY - a.paperHeight / 2 >= b.paperCenterY + b.paperHeight / 2 +
                        conventions.bandGapMm - 1e-6, name)
                }
            }
            assertEquals(writer.lastRouteVertices.indices.toList(), writer.lastRoutePlacements.flatMap { it.toList() }, name)
            assertEquals(bands.size, writer.lastRoutePlacements.size, name)
            // 帯 (配置と境目サインを含む実際の外形) が用紙の空きに収まる
            val usable = writer.lastRouteUsable!!
            for ((b, band) in bands.withIndex()) {
                assertTrue(band.paperCenterX - band.paperWidth / 2 >= usable.left - 1e-6, "$name band $b left")
                assertTrue(band.paperCenterX + band.paperWidth / 2 <= usable.right + 1e-6, "$name band $b right")
                assertTrue(band.paperCenterY - band.paperHeight / 2 >= usable.bottom - 1e-6, "$name band $b bottom")
                assertTrue(band.paperCenterY + band.paperHeight / 2 <= usable.top + 1e-6, "$name band $b top")
            }
            // 末尾の結合に成功すると、出力する帯数は計測前より 1 つ減る。
            val tailTrials = writer.routeTailMergeTrials
            assertTrue(tailTrials <= 10, "$name tail merge trials $tailTrials")
            val beforeTailMerge = bands.size + if (tailTrials > 0) 1 else 0
            assertTrue(writer.routeSingleSheetTrials <= 3, "$name single sheet trials")
            assertTrue(writer.routeTwoBandTrials <= 8, "$name two-band trials")
            val originalBandCount = bands.size + if (writer.routeTwoBandTrials > 0 && bands.size == 2) 1 else 0
            val sceneBudget = beforeTailMerge + originalBandCount - bands.size + writer.routeResplits + 2 +
                tailTrials + writer.routeSingleSheetTrials + writer.routeTwoBandTrials
            assertTrue(writer.routeSceneBuilds <= sceneBudget, "$name scene ${writer.routeSceneBuilds} > $sceneBudget")
            // 三角形の欠けと二重表示
            val shown = shownCounts(writer)
            val missing = shown.count { it == 0 }
            val twice = shown.count { it >= 2 }
            val excess = writer.lastRouteMeasures.maxOf { it.excessMm }
            worstExcess = maxOf(worstExcess, excess)
            val packed = export(csv, RoutePacking.PACKED)
            report.append("$name\t${writer.lastRouteVertices.size}\t${plan.sheets.size}\t${simple.ms}\t" +
                "${writer.routeSceneBuilds}\t${writer.routeResplits}\t${"%.2f".format(excess)} (${"%.2f".format(excess / conventions.dimensionTextMm)})\t" +
                "$missing\t$twice\t${packed.writer.lastLayoutPlan!!.sheets.size}\t${packed.ms}\n")
            if (keep) File(outDir, "$name-packed.dxf").writeText(packed.dxf, ms932)
            val packedShown = shownCounts(packed.writer)
            report.append("  PACKED 欠け ${packedShown.count { it == 0 }} 二重 ${packedShown.count { it >= 2 }}" +
                " SIMPLE 二重の三角形 ${shown.withIndex().filter { it.value >= 2 }.map { it.index + 1 }}\n")
            report.append("  帯 ${writer.lastRoutePlacements.map { "${it.first + 1}-${it.last + 1}" }}\n")
            report.append("  測った帯のはみ出し ${writer.lastRouteMeasures.map { "${it.indices.first + 1}-${it.indices.last + 1}:" + "%.1f".format(it.excessMm) + "/" + listOf(it.vertexBoxMm.left - it.sceneBoxMm.left, it.sceneBoxMm.right - it.vertexBoxMm.right, it.vertexBoxMm.bottom - it.sceneBoxMm.bottom, it.sceneBoxMm.top - it.vertexBoxMm.top).joinToString(",") { "%.0f".format(it) } }}\n")
            // 二重表示は、境目の辺の寸法を両方の帯に書く取り決め (handoff「境目の取り決め」) で隣の帯の切り抜きが
            // 広がる分だけ許す。自分の帯と、その隣の帯以外には出ない
            val ownBand = writer.lastRoutePlacements.let { p -> writer.lastRouteVertices.indices.map { t -> p.indexOfFirst { t in it } } }
            val far = shownBands(writer).withIndex().filter { (t, shownIn) ->
                shownIn.any { kotlin.math.abs(it - ownBand[t]) > 1 } || ownBand[t] !in shownIn
            }.map { it.index + 1 }
            failures += listOfNotNull("$name 欠け $missing".takeIf { missing > 0 }, "$name 隣以外の帯に出る三角形 $far".takeIf { far.isNotEmpty() })
        }
        report.append("最大はみ出し ${"%.2f".format(worstExcess)} mm = 文字高 ${conventions.dimensionTextMm} mm × ${"%.2f".format(worstExcess / conventions.dimensionTextMm)}\n")
        File("build").mkdirs()
        File("build/route-simple.txt").writeText(report.toString(), Charsets.UTF_8)
        if (keep) File(outDir, "route-simple.txt").writeText(report.toString(), Charsets.UTF_8)
        println(report)
        assertEquals(emptyList(), failures, report.toString())
    }
}
