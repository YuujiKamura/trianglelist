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
            "-cp", (javaClass.classLoader as java.net.URLClassLoader).urLs.joinToString(java.io.File.pathSeparator) {
                java.io.File(it.toURI()).path
            },
            "com.jpaver.trianglelist.drawingset.DrawingSetMainKt", input.path, folder.root.path
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(output, 1, process.waitFor())
        assertTrue(output, "[ERROR]" in output)
    }
}
