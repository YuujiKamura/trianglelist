package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.Cp932Text
import com.jpaver.trianglelist.web.WebDrawingExport
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DrawingSetTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun csvMatchesSharedDrawingWriters() {
        val input = folder.newFile("sample.csv")
        val csv = "1,6,5,4,-1,-1\nRectangle,2,5,10,7,1,1\n"
        input.writeText(csv)
        val result = DrawingSet.run(input, folder.root, dpi = 36.0)
        assertFalse(result.hasErrors)
        org.apache.pdfbox.pdmodel.PDDocument.load(result.outputs.single { it.extension == "pdf" }).use { pdf ->
            assertTrue(org.apache.pdfbox.text.PDFTextStripper().getText(pdf).any { it in '一'..'龥' })
            for (page in pdf.pages) {
                assertTrue(page.resources.xObjectNames.none())
                assertTrue(page.resources.fontNames.all { page.resources.getFont(it).isEmbedded })
            }
        }
        val encoding = charset("windows-31j")
        fun bytes(ext: String) = result.outputs.single { it.extension == ext }.readBytes()
        assertArrayEquals(Cp932Text.forDrawing(WebDrawingExport.buildDxfText(csv)).toByteArray(encoding), bytes("dxf"))
        val sfc = bytes("sfc")
        val created = Regex("""\d{4}-\d{2}-\d{2}T[0-9:.]+""").find(String(sfc, encoding))!!.value
        assertArrayEquals(WebDrawingExport.buildSfcText(csv, "sample.sfc", created).toByteArray(encoding), sfc)
    }

    @Test fun sketchIncludesAttachedShapes() {
        val input = folder.newFile("answer.txt")
        input.writeText("""
            図,1,-
            三角,1,5.20,4.10,3.60,-,-,-
            三角,2,4.10,2.80,3.90,1,B,-
            四角,3,3.60,4.50,2.70,1,C,-,縦
            三角,4,2.70,2.10,3.05,3,D,-
        """.trimIndent())
        val result = DrawingSet.run(input, folder.root, dpi = 36.0)
        assertFalse(result.hasErrors)
        assertEquals(1, result.rectangleCount)
        assertEquals(result.totalAreaM2, result.workbookAreaM2, 0.010001)
    }

    @Test fun impossibleTriangleExitsWithError() {
        val input = folder.newFile("invalid.csv")
        input.writeText("1,1,2,9,-1,-1\n")
        val process = ProcessBuilder(
            java.io.File(System.getProperty("java.home"), "bin/java").path,
            "-cp", System.getProperty("java.class.path"),
            "com.jpaver.trianglelist.drawingset.DrawingSetMainKt", input.path, folder.root.path
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(output, 1, process.waitFor())
        assertTrue(output, "[ERROR]" in output)
    }

    @Test fun areaDiscrepancyOver001IsError() {
        assertNull(DrawingSet.areaMismatchIssue(10.00, 10.00))
        assertNull(DrawingSet.areaMismatchIssue(10.00, 10.01))
        val err = DrawingSet.areaMismatchIssue(10.00, 10.02)
        assertNotNull(err)
        assertEquals("ERROR", err!!.severity)
        assertEquals("ERROR", DrawingSet.areaMismatchIssue(10.00, Double.NaN)!!.severity)
    }

    @Test fun xlsxColumn1FitsLongGrandTotalLabel() {
        val input = folder.newFile("four-sections.csv")
        input.writeText(
            """
            1,6.0,5.0,4.0,-1,-1
            Rectangle,2,8.0,4.0,3.2,1,2,1,0,0
            3,3.2,3.5,3.8,2,2
            Deduction,1,集水桝,0.5,0.6,1,Box,0,1.0,-1.0,1.5,-1.5,0
            """.trimIndent()
        )
        val result = DrawingSet.run(input, folder.root, dpi = 36.0)
        assertFalse(result.issues.toString(), result.hasErrors)
        val xlsx = result.outputs.single { it.extension == "xlsx" }
        org.apache.poi.xssf.usermodel.XSSFWorkbook(xlsx.inputStream()).use { wb ->
            val sheet = wb.getSheetAt(0)
            val labels = (0..sheet.lastRowNum).mapNotNull { r ->
                sheet.getRow(r)?.getCell(1)?.takeIf { it.cellType == org.apache.poi.ss.usermodel.CellType.STRING }?.stringCellValue
            }
            assertTrue("合計(1)+(2)+(3)+(4)" in labels)
            assertTrue("col1 width too narrow: ${sheet.getColumnWidth(1) / 256}", sheet.getColumnWidth(1) / 256 >= 23)
        }
    }

    @Test fun independentFigures() {
        val input = folder.newFile("two.txt")
        input.writeText("図,1,A\n三角,1,3,4,5,-,-,-\n図,2,B\n三角,1,6,8,10,-,-,-")
        val result = DrawingSet.run(input, folder.root, dpi = 36.0)
        assertFalse(result.issues.toString(), result.hasErrors)
        assertEquals(30.0, result.totalAreaM2, 0.001)
        assertEquals(30.0, result.workbookAreaM2, 0.001)
        assertEquals(2, result.outputs.count { it.extension == "xlsx" })
        assertEquals(2, result.outputs.count { it.extension == "dxf" })
        assertEquals(2, result.outputs.count { it.extension == "sfc" })
        assertEquals(2, result.outputs.count { it.extension == "pdf" })
        assertTrue(result.outputs.any { it.name == "two-1.xlsx" })
        assertTrue(result.outputs.any { it.name == "two-2.xlsx" })
        assertEquals(listOf(6.0, 24.0), result.figureSummaries.map { it.totalAreaM2 })
    }

    @Test fun missingNumber() {
        val input = folder.newFile("gap.txt")
        input.writeText("三角,1,3,4,5,-,-,-\n三角,3,4,3,5,1,B,-")
        assertTrue(DrawingSet.run(input, folder.root, dpi = 36.0).hasErrors)
    }

    @Test fun sketchContradictionsAndGapsExitNonZero() {
        val badCases = listOf(
            "unclosed" to "三角,1,1,2,9,-,-,-",
            "degenerate" to "三角,1,3,4,7,-,-,-",
            "missing-parent" to "三角,1,3,4,5,9,B,-",
            "missing-width-parent" to "三角,1,3,4,5,幅,-,-",
            "duplicate-number" to "三角,1,3,4,5,-,-,-\n三角,1,4,5,6,1,B,-",
            "unit-suffix" to "三角,1,3000mm,4000mm,5000mm,-,-,-",
            "unit-mm-width" to "幅,No.0,3250,3250\n幅,No.1,3250,3250",
            "unit-cm-triangle" to "三角,1,300,400,500,-,-,-",
            "missing-figure-num" to "図,1,A\n三角,1,3,4,5,-,-,-\n図,3,C\n三角,1,6,8,10,-,-,-",
            "single-width-dropped" to "幅,No.0,3.25,3.25\n三角,1,3,4,5,-,-,-",
            "outside-fence" to "三角,2,4,3,5,1,B,-\n```\n三角,1,3,4,5,-,-,-\n```",
        )
        for ((name, text) in badCases) {
            val outDir = folder.newFolder("bad-$name")
            val input = java.io.File(outDir, "$name.txt")
            input.writeText(text, Charsets.UTF_8)
            val summary = DrawingSet.run(input, outDir, dpi = 36.0)
            assertTrue("$name should fail: ${summary.issues}", summary.hasErrors)
            assertTrue("$name should write no outputs", summary.outputs.isEmpty())
        }

        // CLI が非 0 で終了することを確認
        val outDir = folder.newFolder("cli-gap")
        val input = java.io.File(outDir, "gap.txt")
        input.writeText("三角,1,3,4,5,-,-,-\n三角,3,4,3,5,1,B,-", Charsets.UTF_8)
        val process = ProcessBuilder(
            java.io.File(System.getProperty("java.home"), "bin/java").path,
            "-cp", System.getProperty("java.class.path"),
            "com.jpaver.trianglelist.drawingset.DrawingSetMainKt", input.path, outDir.path, "--dpi=36"
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(output, 1, process.waitFor())
        assertTrue(output, "[ERROR]" in output)
    }

    @Test fun vectorPdfChecksJapaneseFontAndReportsWhenMissing() {
        VectorPdf.findJapaneseFont().use { src ->
            assertTrue("フォントファイルが存在する", src.file.isFile)
            assertNotEquals("Restricted License は除外される", 0x0002, src.fsType and 0x000F)
            assertEquals("No Subsetting は除外される", 0, src.fsType and 0x0100)
        }
        val ex = assertThrows(IllegalStateException::class.java) {
            VectorPdf.findJapaneseFont(listOf("nonexistent-font-12345.ttf"))
        }
        assertTrue("不足時の案内メッセージが出る", ex.message.orEmpty().contains("日本語フォント"))
    }
}
