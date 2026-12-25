package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.XlsxWriter
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 受け持ち「数字」の網羅検証:
 * - 14 件の図面 (stable-drawings 5 件、台形入り、控除入り 円/四角/図形の外、2 図、段差の左/中/右、写真回答)
 * - 独立した別式で全図形・控除・小計・合計を再計算し、XLSX / モデル / DXF タイトル / DXF 面積表を照合
 * - XLSX の列幅が「合計(1)+(2)+(3)」「合計(1)+(2)+(3)+(4)」を切らないこと
 * - AI 文章の抜け・矛盾 (閉じない、親が無い、番号が重なる、単位が違う、行が欠ける) が非 0 で止まること
 */
class DrawingSetNumericAuditTest {
    @get:Rule val folder = TemporaryFolder()

    private fun roundHalfUp2(v: Double): Double =
        BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).toDouble()

    private fun independentTriangleArea(a: Double, b: Double, c: Double): Double {
        val ra = roundHalfUp2(a)
        val rb = roundHalfUp2(b)
        val rc = roundHalfUp2(c)
        val s = 0.5 * (ra + rb + rc)
        return roundHalfUp2(sqrt(s * (s - ra) * (s - rb) * (s - rc)))
    }

    private fun independentTrapezoidArea(wA: Double, wB: Double, h: Double): Double =
        roundHalfUp2((roundHalfUp2(wA) + roundHalfUp2(wB)) * roundHalfUp2(h) / 2.0)

    private fun independentDeductionArea(type: String, x: Double, y: Double): Double {
        val rx = roundHalfUp2(x)
        val ry = roundHalfUp2(y)
        val raw = if (type == "Circle") -(rx * 0.5) * (rx * 0.5) * 3.14 else -rx * ry
        return roundHalfUp2(raw)
    }

    private data class AuditCase(
        val name: String,
        val content: String,
        val extension: String,
        val expectedFigures: Int = 1,
        val allowedModelVsWorkbookDiff: Double = 0.0,
    )

    private fun routeCase(name: String): String =
        File("../common/src/desktopTest/resources/route-cases/$name.csv").readText(charset("windows-31j"))

    private fun mixedCase(name: String): String =
        File("../common/src/desktopTest/resources/mixed-cases/$name.csv").readText(charset("windows-31j"))

    private fun allFourteenCases(): List<AuditCase> = listOf(
        // 1-5: stable-drawings 5 件
        AuditCase("stable-case1", routeCase("case1"), "csv"),
        AuditCase("stable-case2", routeCase("case2"), "csv"),
        AuditCase("stable-case3", routeCase("case3"), "csv"),
        AuditCase("stable-case4", routeCase("case4"), "csv"),
        // case5 は三角形 #155 (10.03, 1.60, 10.00) のみ Float32=7.9850004→7.99 vs Double=7.9849935→7.98 で 0.01 差
        AuditCase("stable-case5", routeCase("case5"), "csv", allowedModelVsWorkbookDiff = 0.01),
        // 6: 台形入り (一覧三角形 0・台形 9・台形先三角形 2)
        AuditCase("trapezoid-road", mixedCase("sketch-road"), "csv"),
        // 7: 全4セクション (一覧三角 + 台形 + 台形先三角 + 控除 円/四角/図形の外) → 合計(1)+(2)+(3)+(4)
        AuditCase(
            "mixed-all-4-sections-with-deductions",
            """
            koujiname, 舗装工事
            rosenname, 混在全種路線
            gyousyaname, 施工会社
            zumennum, 1/1
            1,6.0,5.0,4.0,-1,-1
            2,5.0,4.0,4.5,1,1
            Rectangle,3,8.0,4.0,3.2,1,2,1,0,0
            4,3.2,3.5,3.8,3,2
            Deduction,1,集水桝,0.5,0.6,1,Box,0,1.0,-1.0,1.5,-1.5,0
            Deduction,2,人孔,0.9,0.0,3,Circle,0,2.0,-2.0,2.5,-2.5,0
            Deduction,3,図外桝,0.4,0.5,0,Box,0,-20.0,-20.0,-19.0,-19.0,0
            """.trimIndent(),
            "csv",
        ),
        // 8: 控除入り (円・四角・図形の外、三角形のみ)
        AuditCase(
            "deductions-circle-box-outside",
            """
            koujiname, 舗装工事
            rosenname, 控除確認路線
            gyousyaname, 施工会社
            zumennum, 1/1
            1,8.0,9.0,10.0,-1,-1
            2,9.0,7.0,8.0,1,1
            Deduction,1,円孔,0.6,0.0,1,Circle,0,2.0,-2.0,3.0,-3.0,0
            Deduction,2,角桝,0.5,0.8,2,Box,0,4.0,-1.0,5.0,-2.0,0
            Deduction,3,枠外円,0.8,0.0,99,Circle,0,-15.0,-15.0,-14.0,-14.0,0
            """.trimIndent(),
            "csv",
        ),
        // 9: AI 文章・図が 2 つ (異なる路線名、三角と台形混在)
        AuditCase(
            "sketch-two-figures-distinct",
            """
            図,1,北路線
            三角,1,3.00,4.00,5.00,-,-,-
            四角,2,4.00,6.00,3.00,1,B,-,縦
            図,2,南路線
            幅,No.0,4.00,4.00
            幅,No.0+10,4.00,3.50
            三角,1,3.50,4.00,4.00,幅,-,-
            """.trimIndent(),
            "txt",
            expectedFigures = 2,
        ),
        // 10: AI 文章・図が 2 つ (同じ路線名 → 番号付き路線名)
        AuditCase(
            "sketch-two-figures-same-name",
            """
            図,1,中央橋
            四角,1,3.00,10.00,3.00,-,-,-,縦
            図,2,中央橋
            四角,1,2.50,8.00,2.50,-,-,-,縦
            三角,2,2.50,3.00,3.50,1,D,-
            """.trimIndent(),
            "txt",
            expectedFigures = 2,
        ),
        // 11: 段差の寄せ (左)
        AuditCase(
            "sketch-step-left",
            """
            図,1,段差左
            幅,No.0,3.20,3.20
            幅,No.0+10,3.20,3.65
            三角,1,3.65,6.40,3.00,幅,-,左
            四角,2,3.00,4.00,2.60,1,C,-,縦
            """.trimIndent(),
            "txt",
        ),
        // 12: 段差の寄せ (中)
        AuditCase(
            "sketch-step-center",
            """
            図,1,段差中
            幅,No.0,3.20,3.20
            幅,No.0+10,3.20,3.65
            三角,1,3.65,6.40,3.00,幅,-,中
            四角,2,2.00,4.00,2.00,1,B,中,縦
            """.trimIndent(),
            "txt",
        ),
        // 13: 段差の寄せ (右)
        AuditCase(
            "sketch-step-right",
            """
            図,1,段差右
            幅,No.0,3.20,3.20
            幅,No.0+10,3.20,3.65
            三角,1,3.65,6.40,3.00,幅,-,右
            四角,2,2.50,5.00,2.50,1,B,右,縦
            """.trimIndent(),
            "txt",
        ),
        // 14: 実写真の AI 回答 (段差左・右・不明注記付き)
        AuditCase(
            "sketch-photo1",
            """
            ```
            図,1,市道1号線
            幅,No.0,7.90,7.90
            幅,No.0+2.4,3.50,3.25
            幅,No.0+10,3.25,3.25
            幅,No.1,3.25,3.25
            幅,No.1+10,3.25,3.25
            幅,No.2,3.25,3.25
            幅,No.2+10,3.25,3.25
            幅,No.3,3.30,3.30
            幅,No.3+9.1,3.20,3.65
            三角,1,3.65,6.40,3.00,幅,-,左
            三角,2,6.40,6.63,8.0,1,B,-
            四角,3,8.80,3.4,8.80,2,C,右
            不明,No.0+2.4の手前側の幅は図では「350」と小数点が抜けていたため「3.50」として補完
            ```
            """.trimIndent(),
            "txt",
        ),
    )

    @Test
    fun auditAll14DrawingsNumbersParityAndColumnWidths() {
        val cases = allFourteenCases()
        assertTrue("12件以上", cases.size >= 12)
        val dumpDir = (System.getProperty("setNumDumpDir") ?: System.getenv("SET_NUM_DUMP_DIR"))
            ?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val manifestLines = mutableListOf<String>()

        for (c in cases) {
            val outDir = folder.newFolder(c.name)
            val input = File(outDir, "${c.name}.${c.extension}")
            input.writeText(c.content, Charsets.UTF_8)

            val result = DrawingSet.run(input, outDir, baseName = c.name, dpi = 36.0)
            assertFalse("${c.name} errors: ${result.issues}", result.hasErrors)

            val xlsxFiles = result.outputs.filter { it.extension == "xlsx" }.sortedBy { it.name }
            val dxfFiles = result.outputs.filter { it.extension == "dxf" }.sortedBy { it.name }
            assertEquals("${c.name} xlsx count", c.expectedFigures, xlsxFiles.size)
            assertEquals("${c.name} dxf count", c.expectedFigures, dxfFiles.size)

            var sumIndependent = 0.0
            var sumWorkbook = 0.0
            var sumDxfTitle = 0.0
            var sumDxfTable = 0.0

            for (i in xlsxFiles.indices) {
                val xlsx = xlsxFiles[i]
                val dxf = dxfFiles[i]
                val (wbTotal, independentTotal) = verifyWorkbookRowsAndWidths(c.name, xlsx)
                sumWorkbook += wbTotal
                sumIndependent += independentTotal
                if (dumpDir != null) {
                    val dest = File(dumpDir, xlsx.name)
                    xlsx.copyTo(dest, overwrite = true)
                    manifestLines += "${dest.name}\t$wbTotal\t$independentTotal"
                }

                // DXF 上部タイトルと面積計算表の合計を抽出して照合
                val dxfText = dxf.readText(charset("windows-31j"))
                val titleMatch = Regex("面積: A=(-?[0-9]+\\.[0-9]{2})").find(dxfText)
                assertNotNull("${c.name} DXF title area missing in ${dxf.name}", titleMatch)
                val dxfTitleArea = titleMatch!!.groupValues[1].toDouble()
                sumDxfTitle += dxfTitleArea

                val dxfTableArea = extractDxfAreaTableTotal(dxfText)
                assertNotNull("${c.name} DXF area table total missing in ${dxf.name}", dxfTableArea)
                sumDxfTable += dxfTableArea!!

                assertEquals(
                    "${c.name} [${dxf.name}] DXF title vs DXF area table",
                    dxfTitleArea,
                    dxfTableArea,
                    0.001,
                )
                assertEquals(
                    "${c.name} [${xlsx.name}] independent vs XLSX",
                    independentTotal,
                    wbTotal,
                    0.001,
                )
            }

            assertEquals("${c.name} sum workbook vs summary", roundHalfUp2(sumWorkbook), result.workbookAreaM2, 0.001)
            assertEquals("${c.name} sum independent vs workbook", roundHalfUp2(sumIndependent), result.workbookAreaM2, 0.001)
            assertEquals("${c.name} model vs DXF title", result.totalAreaM2, roundHalfUp2(sumDxfTitle), 0.001)
            assertEquals("${c.name} model vs DXF table", result.totalAreaM2, roundHalfUp2(sumDxfTable), 0.001)
            assertEquals(
                "${c.name} model vs workbook (allowed=${c.allowedModelVsWorkbookDiff})",
                c.allowedModelVsWorkbookDiff,
                abs(result.totalAreaM2 - result.workbookAreaM2),
                0.001,
            )
            // stable-drawings 5件の基準値照合
            val stableGolden = mapOf(
                "stable-case1" to (86.95 to 86.95),
                "stable-case2" to (2126.93 to 2126.93),
                "stable-case3" to (704.00 to 704.00),
                "stable-case4" to (1189.78 to 1189.78),
                "stable-case5" to (2017.42 to 2017.41),
            )[c.name]
            if (stableGolden != null) {
                assertEquals("${c.name} golden model", stableGolden.first, result.totalAreaM2, 0.001)
                assertEquals("${c.name} golden workbook", stableGolden.second, result.workbookAreaM2, 0.001)
            }
        }
        if (dumpDir != null) {
            File(dumpDir, "manifest.tsv").writeText(manifestLines.joinToString("\n"), Charsets.UTF_8)
        }
    }

    /**
     * XLSX の全行を独立した別式で検算 (各図形の辺・面積、控除、小計、合計) し、列幅も確認する。
     */
    private fun verifyWorkbookRowsAndWidths(caseName: String, xlsx: File): Pair<Double, Double> {
        XSSFWorkbook(xlsx.inputStream()).use { wb ->
            wb.creationHelper.createFormulaEvaluator().evaluateAll()
            val sheet = wb.getSheetAt(0)

            // 列1 の幅が、列1 の全文字列 (特に 合計(1)+(2)+(3) 等) を切らないこと
            val col1Chars = sheet.getColumnWidth(1) / 256.0
            for (r in 0..sheet.lastRowNum) {
                val cell = sheet.getRow(r)?.getCell(1) ?: continue
                if (cell.cellType == CellType.STRING) {
                    val text = cell.stringCellValue
                    val visualWidth = text.sumOf { if (it.code <= 0x7F) 1 else 2 }
                    assertTrue(
                        "$caseName (${xlsx.name}) col1 width=$col1Chars too narrow for '$text' (visual=$visualWidth)",
                        col1Chars >= visualWidth + 2,
                    )
                }
            }

            var mode = "" // "TRI", "TRAP", "DED"
            var sectionSum = 0.0
            val subtotals = mutableListOf<Double>()
            var lastTotal = Double.NaN

            for (r in 0..sheet.lastRowNum) {
                val row = sheet.getRow(r) ?: continue
                val c1 = row.getCell(1) ?: continue
                val head = if (c1.cellType == CellType.STRING) c1.stringCellValue else null

                when {
                    head == "番号" -> {
                        val c2 = row.getCell(2)?.stringCellValue.orEmpty()
                        mode = if (c2 == "下底") "TRAP" else "TRI"
                        sectionSum = 0.0
                    }
                    head == "名称" -> {
                        mode = "DED"
                        sectionSum = 0.0
                    }
                    head != null && head.startsWith("小計") -> {
                        val actualSub = row.getCell(5).numericCellValue
                        assertEquals("$caseName row ${r + 1} $head", roundHalfUp2(sectionSum), roundHalfUp2(actualSub), 0.001)
                        subtotals += roundHalfUp2(sectionSum)
                        lastTotal = roundHalfUp2(actualSub)
                        mode = ""
                    }
                    head != null && head.startsWith("合計") -> {
                        val actualGrand = row.getCell(5).numericCellValue
                        val expectedGrand = roundHalfUp2(subtotals.sum())
                        assertEquals("$caseName row ${r + 1} $head", expectedGrand, roundHalfUp2(actualGrand), 0.001)
                        lastTotal = roundHalfUp2(actualGrand)
                        mode = ""
                    }
                    mode == "TRI" && c1.cellType == CellType.NUMERIC -> {
                        val a = row.getCell(2).numericCellValue
                        val b = row.getCell(3).numericCellValue
                        val c = row.getCell(4).numericCellValue
                        val actual = row.getCell(5).numericCellValue
                        val expected = independentTriangleArea(a, b, c)
                        assertEquals("$caseName TRI row ${r + 1} ($a,$b,$c)", expected, roundHalfUp2(actual), 0.001)
                        sectionSum += expected
                    }
                    mode == "TRAP" && c1.cellType == CellType.NUMERIC -> {
                        val wA = row.getCell(2).numericCellValue
                        val wB = row.getCell(3).numericCellValue
                        val h = row.getCell(4).numericCellValue
                        val actual = row.getCell(5).numericCellValue
                        val expected = independentTrapezoidArea(wA, wB, h)
                        assertEquals("$caseName TRAP row ${r + 1} ($wA,$wB,$h)", expected, roundHalfUp2(actual), 0.001)
                        sectionSum += expected
                    }
                    mode == "DED" && head != null && head != "面積控除" -> {
                        val x = row.getCell(2).numericCellValue
                        val y = row.getCell(3).numericCellValue
                        val shapeLabel = row.getCell(4).stringCellValue
                        val type = if (shapeLabel == "円") "Circle" else "Box"
                        val actual = row.getCell(5).numericCellValue
                        val expected = independentDeductionArea(type, x, y)
                        assertEquals("$caseName DED row ${r + 1} ($head $type $x,$y)", expected, roundHalfUp2(actual), 0.001)
                        sectionSum += expected
                    }
                }
            }
            assertTrue("$caseName total must be finite", lastTotal.isFinite())
            val independentGrand = roundHalfUp2(subtotals.sum())
            return lastTotal to independentGrand
        }
    }

    /** DXF 内の面積計算表の「合計」の直後に出る数値テキストを取り出す。 */
    private fun extractDxfAreaTableTotal(dxfText: String): Double? {
        val lines = dxfText.lines()
        val textValues = mutableListOf<String>()
        var i = 0
        while (i < lines.size - 1) {
            if (lines[i].trim() == "0" && lines[i + 1].trim() == "TEXT") {
                var j = i + 2
                while (j < lines.size - 1 && lines[j].trim() != "0") {
                    if (lines[j].trim() == "1") {
                        textValues += lines[j + 1].trim()
                    }
                    j += 2
                }
                i = j
            } else {
                i++
            }
        }
        val idx = textValues.indexOfLast { it == "合計" }
        if (idx < 0 || idx + 1 >= textValues.size) return null
        return textValues[idx + 1].toDoubleOrNull()
    }

    @Test
    fun sketchContradictionsAndGapsFailWithNonZeroExitCode() {
        val badCases = listOf(
            "unclosed-triangle" to "三角,1,1,2,9,-,-,-",
            "degenerate-triangle" to "三角,1,3,4,7,-,-,-",
            "missing-parent" to "三角,1,3,4,5,9,B,-",
            "missing-width-parent" to "三角,1,3,4,5,幅,-,-",
            "duplicate-number" to "三角,1,3,4,5,-,-,-\n三角,1,4,5,6,1,B,-",
            "unit-suffix-mm" to "三角,1,3000mm,4000mm,5000mm,-,-,-",
            "unit-mm-scale-width" to "幅,No.0,3250,3250\n幅,No.1,3250,3250",
            "unit-cm-scale-triangle" to "三角,1,300,400,500,-,-,-",
            "missing-shape-number" to "三角,1,3,4,5,-,-,-\n三角,3,4,3,5,1,B,-",
            "missing-figure-number" to "図,1,A\n三角,1,3,4,5,-,-,-\n図,3,C\n三角,1,6,8,10,-,-,-",
            "single-width-row-dropped" to "幅,No.0,3.25,3.25\n三角,1,3,4,5,-,-,-",
            "row-outside-fence" to "三角,2,4,3,5,1,B,-\n```\n三角,1,3,4,5,-,-,-\n```",
        )
        for ((name, text) in badCases) {
            val outDir = folder.newFolder("bad-$name")
            val input = File(outDir, "$name.txt")
            input.writeText(text, Charsets.UTF_8)
            val summary = DrawingSet.run(input, outDir, dpi = 36.0)
            assertTrue("$name should fail with ERROR, got: ${summary.issues}", summary.hasErrors)
            assertTrue("$name should not write outputs on error", summary.outputs.isEmpty())
        }

        // CLI 終了コードが非 0 であることを代表ケースで検証
        for ((name, text) in listOf(
            "cli-gap" to "三角,1,3,4,5,-,-,-\n三角,3,4,3,5,1,B,-",
            "cli-unit" to "幅,No.0,3250,3250\n幅,No.1,3250,3250",
        )) {
            val outDir = folder.newFolder(name)
            val input = File(outDir, "$name.txt")
            input.writeText(text, Charsets.UTF_8)
            val process = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/java").path,
                "-cp", System.getProperty("java.class.path"),
                "com.jpaver.trianglelist.drawingset.DrawingSetMainKt",
                input.path, outDir.path, "--dpi=36",
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            assertEquals("$name exit code:\n$output", 1, process.waitFor())
            assertTrue("$name output:\n$output", "[ERROR]" in output)
        }
    }

    @Test
    fun column1WidthAccommodatesLongGrandTotalLabel() {
        val csv = """
            1,6.0,5.0,4.0,-1,-1
            Rectangle,2,8.0,4.0,3.2,1,2,1,0,0
            3,3.2,3.5,3.8,2,2
            Deduction,1,集水桝,0.5,0.6,1,Box,0,1.0,-1.0,1.5,-1.5,0
        """.trimIndent()
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        val deds = CsvCodec.buildDeductions(doc)
        val out = java.io.ByteArrayOutputStream()
        XlsxWriter().write(out, list, deds, "路線", mixed)
        XSSFWorkbook(out.toByteArray().inputStream()).use { wb ->
            val sheet = wb.getSheetAt(0)
            val labels = (0..sheet.lastRowNum).mapNotNull { r ->
                sheet.getRow(r)?.getCell(1)?.takeIf { it.cellType == CellType.STRING }?.stringCellValue
            }
            assertTrue("合計(1)+(2)+(3)+(4)" in labels)
            val widthChars = sheet.getColumnWidth(1) / 256
            assertTrue("width=$widthChars should be >= 23 for 合計(1)+(2)+(3)+(4)", widthChars >= 23)
        }
    }
}
