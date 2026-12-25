package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.PaperPart
import com.jpaver.trianglelist.web.WebDrawingExport
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.graphics.image.PDImage
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.geom.Point2D
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sqrt

/**
 * 紙面 (ベクトル PDF と PNG) の総合検証:
 * - stable-drawings 5 件 + 台形 + 控除 (円/四角/図形外) + 図 2 つ + 段差寄せ (左/中/右) + 極端な細長・極小・多図形 = 14 件
 * - PDF のベクトル線長 × 縮尺 = 実寸 (CSV の辺長) を PDF ストリームから直接検証
 * - 日本語フォント埋め込み・ラスター画像なし・文字化け ('?') なし・ページ枠外はみ出しなし
 * - 図面ページと計算表ページ・XLSX の番号・寸法・面積の一致を独立計算式で検証
 */
class DrawingSetPaperTest {

    @get:Rule val folder = TemporaryFolder()

    data class PaperCase(
        val name: String,
        val csv: String,
        val expectedEdgesM: List<Double>,
        val expectedAreaM2: Double?,
        val expectedNumbers: List<Int>,
        val expectMultiPage: Boolean = false,
    )

    private fun routeCaseCsv(fileName: String): String {
        val candidates = listOf(
            File("common/src/desktopTest/resources/route-cases/$fileName"),
            File("../common/src/desktopTest/resources/route-cases/$fileName"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("route-cases/$fileName が見つかりません: ${candidates.map { it.absolutePath }}")
        val bytes = file.readBytes()
        return runCatching {
            val s = String(bytes, Charsets.UTF_8)
            require('\uFFFD' !in s)
            s
        }.getOrElse { String(bytes, charset("windows-31j")) }
    }

    /** テスト用の独立計算 (アプリ本体と別式): CSV から辺長・番号・面積を自前で求める。 */
    private data class IndependentSpec(
        val edgesM: List<Double>,
        val numbers: List<Int>,
        val areaM2: Double,
    )

    private fun computeIndependentSpec(csv: String): IndependentSpec {
        val edges = mutableListOf<Double>()
        val numbers = mutableListOf<Int>()
        var area = 0.0
        for (rawLine in csv.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val cols = line.split(",").map { it.trim() }
            val key = cols[0]
            when {
                key == "Rectangle" -> {
                    val num = cols.getOrNull(1)?.toIntOrNull() ?: continue
                    val h = cols.getOrNull(2)?.toDoubleOrNull() ?: continue
                    val wa = cols.getOrNull(3)?.toDoubleOrNull() ?: continue
                    val wb = cols.getOrNull(4)?.toDoubleOrNull() ?: continue
                    numbers += num
                    edges += listOf(h, wa, wb)
                    area += round(((wa + wb) * h / 2.0) * 100.0) / 100.0
                }
                key == "Deduction" -> {
                    val lx = cols.getOrNull(3)?.toDoubleOrNull() ?: continue
                    val ly = cols.getOrNull(4)?.toDoubleOrNull() ?: 0.0
                    val kind = cols.getOrNull(6) ?: ""
                    val dArea = if (kind == "Circle") PI * (lx / 2.0) * (lx / 2.0) else lx * ly
                    area -= round(dArea * 100.0) / 100.0
                }
                key.toIntOrNull() != null -> {
                    val num = key.toInt()
                    val a = cols.getOrNull(1)?.toDoubleOrNull() ?: continue
                    val b = cols.getOrNull(2)?.toDoubleOrNull() ?: continue
                    val c = cols.getOrNull(3)?.toDoubleOrNull() ?: continue
                    if (a > 0 && b > 0 && c > 0) {
                        numbers += num
                        edges += listOf(a, b, c)
                        val s = (a + b + c) / 2.0
                        val sq = s * (s - a) * (s - b) * (s - c)
                        if (sq > 0) area += round(sqrt(sq) * 100.0) / 100.0
                    }
                }
            }
        }
        return IndependentSpec(edges, numbers, round(area * 100.0) / 100.0)
    }

    private fun buildCase(name: String, csv: String, expectMultiPage: Boolean = false): PaperCase {
        val spec = computeIndependentSpec(csv)
        return PaperCase(
            name = name,
            csv = csv,
            expectedEdgesM = spec.edgesM,
            expectedAreaM2 = spec.areaM2,
            expectedNumbers = spec.numbers,
            expectMultiPage = expectMultiPage,
        )
    }

    private fun allCases(): List<PaperCase> {
        val cases = mutableListOf<PaperCase>()

        // 1-5: stable-drawings 5 件
        for (i in 1..5) {
            cases += buildCase("case$i", routeCaseCsv("case$i.csv"), expectMultiPage = i in listOf(1, 2, 5))
        }

        // 6: 台形入り (三角形 + 台形 + 台形子三角形)
        cases += buildCase(
            "trapezoid_mixed",
            """
            koujiname, サンプル工事
            rosenname, 台形混在路線
            gyousyaname, サンプル株式会社
            zumennum, 1
            1,6.00,5.00,4.00,-1,-1
            Rectangle,2,5.00,5.00,7.00,1,1,1,0,0,No.1
            3,7.00,4.50,4.20,2,2
            """.trimIndent()
        )

        // 7: 控除入り (円=図形内・四角=図形内・四角=図形の外)
        cases += buildCase(
            "deduction_circle_box_outside",
            """
            koujiname, サンプル工事
            rosenname, 控除三種路線
            gyousyaname, サンプル株式会社
            zumennum, 1
            1,10.00,9.00,8.00,-1,-1
            2,9.00,8.50,7.50,1,1
            Deduction,1,仕切弁,0.60,0.0,1,Circle,0.0,3.5,-3.0,1.5,-1.0,0.0
            Deduction,2,集水桝,1.00,0.80,2,Box,0.0,8.0,-5.5,11.0,-4.5,0.0
            Deduction,3,図外桝,0.80,0.60,1,Box,0.0,14.0,3.0,15.5,4.0,0.0
            """.trimIndent()
        )

        // 8: 図が 2 つ (独立図形 2 群: 2 群目はフロート配置で離す)
        cases += buildCase(
            "two_figures",
            """
            koujiname, サンプル工事
            rosenname, 二図形路線
            gyousyaname, サンプル株式会社
            zumennum, 1
            1,6.00,5.00,4.00,-1,-1
            2,5.00,4.50,4.20,1,1
            3,7.00,6.00,5.00,2,9, ,14.0,-2.0,false,4,0,0,0,3,3,3,1,2,2,false,false,0.0,11.0,0.0,0.0
            4,6.00,5.50,4.80,3,2
            """.trimIndent()
        )

        // 9: 段差の寄せ (左: conn=4 / lcr=0)
        cases += buildCase(
            "step_align_left",
            """
            koujiname, サンプル工事
            rosenname, 段差左寄せ
            gyousyaname, サンプル株式会社
            zumennum, 1
            1,8.00,7.00,6.00,-1,-1
            2,3.50,3.20,2.80,1,4
            3,3.20,3.00,2.50,2,1
            """.trimIndent()
        )

        // 10: 段差の寄せ (中: conn=7 / lcr=1)
        cases += buildCase(
            "step_align_center",
            """
            koujiname, サンプル工事
            rosenname, 段差中央寄せ
            gyousyaname, サンプル株式会社
            zumennum, 1
            1,8.00,7.00,6.00,-1,-1
            2,3.50,3.20,2.80,1,7
            3,3.20,3.00,2.50,2,1
            """.trimIndent()
        )

        // 11: 段差の寄せ (右: conn=3 / lcr=2)
        cases += buildCase(
            "step_align_right",
            """
            koujiname, サンプル工事
            rosenname, 段差右寄せ
            gyousyaname, サンプル株式会社
            zumennum, 1
            1,8.00,7.00,6.00,-1,-1
            2,3.50,3.20,2.80,1,3
            3,3.20,3.00,2.50,2,1
            """.trimIndent()
        )

        // 12: 極端に細長い図 (幅 1.8m × 長さ約 70m の帯状連続)
        cases += buildCase(
            "very_elongated",
            buildString {
                appendLine("koujiname, サンプル工事")
                appendLine("rosenname, 極細長路線")
                appendLine("gyousyaname, サンプル株式会社")
                appendLine("zumennum, 1")
                appendLine("1,1.80,6.00,6.26,-1,-1")
                for (n in 2..20) {
                    val conn = if (n % 2 == 0) 2 else 1
                    val b = if (n % 2 == 0) "1.80" else "6.00"
                    val c = if (n % 2 == 0) "6.00" else "6.26"
                    appendLine("$n,6.26,$b,$c,${n - 1},$conn")
                }
            }.trimEnd()
        )

        // 13: とても小さい図 (0.35m 〜 0.50m 級)
        cases += buildCase(
            "very_small",
            """
            koujiname, サンプル工事
            rosenname, 極小図形
            gyousyaname, サンプル株式会社
            zumennum, 1
            1,0.40,0.35,0.45,-1,-1
            2,0.35,0.30,0.42,1,1
            3,0.42,0.38,0.44,2,2
            """.trimIndent()
        )

        // 14: 図形が多い時に紙が増える所 + 台形・控除混合 (32 図形 + 控除 2)
        cases += buildCase(
            "many_figures_multipage",
            buildString {
                appendLine("koujiname, サンプル工事")
                appendLine("rosenname, 多図形複数枚路線")
                appendLine("gyousyaname, サンプル株式会社")
                appendLine("zumennum, 1")
                appendLine("1,5.00,6.00,7.81,-1,-1")
                for (n in 2..32) {
                    if (n == 16) {
                        appendLine("Rectangle,16,5.00,7.81,6.50,15,2,1,0,0,No.16")
                    } else if (n == 17) {
                        appendLine("17,6.50,6.00,7.50,16,2")
                    } else {
                        val conn = if (n % 2 == 0) 2 else 1
                        val a = if (n == 18) "7.50" else "7.81"
                        val b = if (n % 2 == 0) "5.00" else "6.00"
                        val c = if (n % 2 == 0) "6.00" else "7.81"
                        appendLine("$n,$a,$b,$c,${n - 1},$conn")
                    }
                }
                appendLine("Deduction,1,仕切弁,0.50,0.0,1,Circle,0.0,2.0,2.0,3.0,3.0,0.0")
                appendLine("Deduction,2,集水桝,0.80,0.60,1,Box,0.0,4.0,3.0,5.0,4.0,0.0")
            }.trimEnd(),
            expectMultiPage = true,
        )

        return cases
    }

    /** PDF ページから実際のベクトル線分 (pt 単位) を抽出するエンジン。 */
    private class LineExtractor(page: PDPage) : PDFGraphicsStreamEngine(page) {
        data class Seg(val x1: Double, val y1: Double, val x2: Double, val y2: Double) {
            val lengthPt: Double get() = hypot(x2 - x1, y2 - y1)
        }

        val segments = mutableListOf<Seg>()
        private var currentX = 0.0
        private var currentY = 0.0
        private var startX = 0.0
        private var startY = 0.0
        private val pending = mutableListOf<Seg>()

        override fun appendRectangle(p0: Point2D, p1: Point2D, p2: Point2D, p3: Point2D) {
            pending += Seg(p0.x, p0.y, p1.x, p1.y)
            pending += Seg(p1.x, p1.y, p2.x, p2.y)
            pending += Seg(p2.x, p2.y, p3.x, p3.y)
            pending += Seg(p3.x, p3.y, p0.x, p0.y)
        }

        override fun drawImage(pdImage: PDImage) {}
        override fun clip(windingRule: Int) {}
        override fun moveTo(x: Float, y: Float) {
            currentX = x.toDouble()
            currentY = y.toDouble()
            startX = currentX
            startY = currentY
        }

        override fun lineTo(x: Float, y: Float) {
            pending += Seg(currentX, currentY, x.toDouble(), y.toDouble())
            currentX = x.toDouble()
            currentY = y.toDouble()
        }

        override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            currentX = x3.toDouble()
            currentY = y3.toDouble()
        }

        override fun getCurrentPoint(): Point2D = Point2D.Double(currentX, currentY)
        override fun closePath() {
            if (hypot(currentX - startX, currentY - startY) > 1e-6) {
                pending += Seg(currentX, currentY, startX, startY)
            }
            currentX = startX
            currentY = startY
        }

        override fun endPath() {
            pending.clear()
        }

        override fun strokePath() {
            segments += pending
            pending.clear()
        }

        override fun fillPath(windingRule: Int) {
            pending.clear()
        }

        override fun fillAndStrokePath(windingRule: Int) {
            segments += pending
            pending.clear()
        }

        override fun shadingFill(shadingName: COSName) {}
    }

    @Test
    fun verifyAll14CasesPaperScaleAndConsistency() {
        val cases = allCases()
        assertTrue("12件以上であること (現在 ${cases.size})", cases.size >= 12)

        val dumpDirProp = (System.getProperty("dumpPdfPagesDir") ?: System.getenv("DUMP_PDF_PAGES_DIR"))
            ?.takeIf { it.isNotBlank() }
        val dumpRoot = dumpDirProp?.let { File(it).also { d -> d.mkdirs() } }
        val ptPerMm = 72.0 / 25.4
        val scaleRegex = Regex("""(?:S\s*=\s*)?1\s*[:/]\s*(\d+)""")

        val failures = mutableListOf<String>()

        for (c in cases) {
            val caseDir = folder.newFolder(c.name)
            val inputFile = File(caseDir, "${c.name}.csv").apply { writeText(c.csv, Charsets.UTF_8) }
            val outDir = File(caseDir, "out")
            val summary = DrawingSet.run(inputFile, outDir, baseName = c.name, dpi = 72.0)

            if (summary.hasErrors) {
                failures += "${c.name}: DrawingSet エラー: ${summary.issues}"
                continue
            }

            val pdfFile = summary.outputs.singleOrNull { it.extension == "pdf" }
            if (pdfFile == null || !pdfFile.isFile) {
                failures += "${c.name}: PDF が出力されていない"
                continue
            }

            // 独立計算と面積一致確認 (図形毎の丸め vs 合計丸めの差を許容)
            if (c.expectedAreaM2 != null) {
                val areaTol = maxOf(0.02, c.expectedNumbers.size * 0.006)
                if (abs(summary.totalAreaM2 - c.expectedAreaM2) > areaTol) {
                    failures += "${c.name}: 独立面積 ${c.expectedAreaM2} != 図面面積 ${summary.totalAreaM2}"
                }
                if (abs(summary.totalAreaM2 - summary.workbookAreaM2) > 0.015) {
                    failures += "${c.name}: 図面面積 ${summary.totalAreaM2} != 計算書面積 ${summary.workbookAreaM2}"
                }
            }

            val layout = WebDrawingExport.paperLayout(c.csv)
            if (c.expectMultiPage && layout.paperSheets.size < 2) {
                failures += "${c.name}: 複数枚を期待したが ${layout.paperSheets.size} 枚だった"
            }

            PDDocument.load(pdfFile).use { doc ->
                assertEquals("${c.name}: PDF ページ数と PaperSheet 数が一致", layout.paperSheets.size, doc.numberOfPages)

                val allPdfLengthsByScale = mutableListOf<Double>() // PDF 内の線分を実寸(m)換算したもの
                val allPageTexts = mutableListOf<String>()
                val renderer = if (dumpRoot != null) PDFRenderer(doc) else null

                for (pageIdx in 0 until doc.numberOfPages) {
                    val page = doc.getPage(pageIdx)
                    val sheet = layout.paperSheets[pageIdx]

                    // 1. ラスター XObject が無いこと・フォントが全て埋め込まれていること
                    if (page.resources.xObjectNames.any()) {
                        failures += "${c.name} p${pageIdx + 1}: ラスター XObject が残っている"
                    }
                    if (!page.resources.fontNames.all { page.resources.getFont(it).isEmbedded }) {
                        failures += "${c.name} p${pageIdx + 1}: 未埋め込みフォントがある"
                    }

                    // 2. 用紙サイズ (MediaBox) が PaperSheet の mm と一致すること
                    val box = page.mediaBox
                    val actualWMm = box.width / ptPerMm
                    val actualHMm = box.height / ptPerMm
                    if (abs(actualWMm - sheet.paper.width) > 0.2 || abs(actualHMm - sheet.paper.height) > 0.2) {
                        failures += "${c.name} p${pageIdx + 1}: 用紙サイズ不一致 (${actualWMm}x${actualHMm} != ${sheet.paper.width}x${sheet.paper.height})"
                    }

                    // 3. ページテキスト抽出 (文字化け・日本語確認・縮尺読み取り)
                    val stripper = PDFTextStripper().apply {
                        startPage = pageIdx + 1
                        endPage = pageIdx + 1
                    }
                    val pageText = stripper.getText(doc)
                    allPageTexts += pageText
                    if ('?' in pageText || '\uFFFD' in pageText) {
                        failures += "${c.name} p${pageIdx + 1}: 文字化け ('?' または U+FFFD) を検出"
                    }

                    // ページ上の縮尺分母 (テキスト表示 + BAND の mmPerUnit から確認)
                    val textScales = scaleRegex.findAll(pageText).mapNotNull { it.groupValues[1].toDoubleOrNull() }.toSet()
                    val bandScales = sheet.parts
                        .filter { it.kind == PaperPart.Kind.BAND && it.mmPerUnit > 0.0 }
                        .map { round(1000.0 / it.mmPerUnit) }
                        .toSet()

                    for (bs in bandScales) {
                        if (bs !in textScales) {
                            failures += "${c.name} p${pageIdx + 1}: BAND 縮尺 1:${bs.toInt()} が紙面テキストに表示されていない (表示=$textScales)"
                        }
                    }

                    // 4. PDF ベクトル線分抽出 & 枠外はみ出し確認
                    val extractor = LineExtractor(page)
                    extractor.processPage(page)
                    val tolPt = 1.5
                    val outOfBounds = extractor.segments.count { s ->
                        s.x1 < -tolPt || s.x1 > box.width + tolPt ||
                            s.y1 < -tolPt || s.y1 > box.height + tolPt ||
                            s.x2 < -tolPt || s.x2 > box.width + tolPt ||
                            s.y2 < -tolPt || s.y2 > box.height + tolPt
                    }
                    if (outOfBounds > 0) {
                        failures += "${c.name} p${pageIdx + 1}: 用紙外へはみ出した線分が $outOfBounds 本ある"
                    }

                    // 縮尺を掛けて実寸 (m) 候補を集める
                    val scalesForPage = (textScales + bandScales).ifEmpty { setOf(100.0) }
                    for (seg in extractor.segments) {
                        val lenMm = seg.lengthPt / ptPerMm
                        for (den in scalesForPage) {
                            allPdfLengthsByScale += lenMm * den / 1000.0
                        }
                    }

                    // 目視確認用 PNG ダンプ (指定時のみ)
                    if (renderer != null && dumpRoot != null) {
                        val img = renderer.renderImageWithDPI(pageIdx, 150f)
                        val caseDumpDir = File(dumpRoot, c.name).also { it.mkdirs() }
                        ImageIO.write(img, "PNG", File(caseDumpDir, "${c.name}-pdf-p${pageIdx + 1}.png"))
                    }
                }

                // 5. 全テキストに日本語が含まれること
                val fullText = allPageTexts.joinToString("\n")
                if (!fullText.any { it in '一'..'龥' }) {
                    failures += "${c.name}: PDF テキストから日本語が抽出できない"
                }

                // 6. 縮尺実寸チェック: CSV の各辺長が PDF 線分長 × 縮尺 と一致すること
                val distinctEdges = c.expectedEdgesM.distinct().filter { it >= 0.1 }
                val missingEdges = mutableListOf<Double>()
                for (edgeM in distinctEdges) {
                    val tol = maxOf(0.015, edgeM * 0.005)
                    val found = allPdfLengthsByScale.any { abs(it - edgeM) <= tol }
                    if (!found) missingEdges += edgeM
                }
                if (missingEdges.isNotEmpty()) {
                    failures += "${c.name}: PDF 線長×縮尺で実寸一致しない辺がある: ${missingEdges.take(5)}"
                }

                // 7. 面積合計と図形番号が PDF のテキストに現れること
                val areaStr = "%.2f".format(summary.totalAreaM2)
                val wbAreaStr = "%.2f".format(summary.workbookAreaM2)
                if (areaStr !in fullText && wbAreaStr !in fullText) {
                    failures += "${c.name}: 合計面積 ($areaStr / $wbAreaStr) が PDF テキストに見つからない"
                }
                val sequentialNums = (1..c.expectedNumbers.size).toList()
                val missingNums = sequentialNums.filter { num -> !Regex("""(?<!\d)$num(?!\d)""").containsMatchIn(fullText) }
                if (missingNums.isNotEmpty()) {
                    failures += "${c.name}: 図形番号が PDF テキストに見つからない: ${missingNums.take(5)}"
                }
            }
        }

        if (failures.isNotEmpty()) {
            fail("紙面検証で ${failures.size} 件の失敗:\n" + failures.joinToString("\n"))
        }
    }
}
