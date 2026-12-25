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
}
