package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.SketchText
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DrawingSetCombinedFiguresTest {

    @Test
    fun exportsCombinedMultiFigureCsvToSingleDrawingSet() {
        val answer = """
            ```
            図,1,箇所A
            幅,No.0,4.0,4.0
            幅,No.0+10,4.2,4.2
            三角,1,4.2,3.5,3.8,幅,-,-
            図,2,箇所B
            三角,1,6.0,5.0,4.5,-,-,-
            三角,2,5.0,4.5,4.0,1,B,-
            図,3,箇所C
            四角,1,4.0,8.0,4.0,-,-,-,-
            三角,2,4.0,3.2,3.6,1,D,-
            ```
        """.trimIndent()

        val figures = SketchText.parseFigures(answer, projectName = "舗装補修工事", routeName = "サンプル路線", contractor = "サンプル建設")
        assertEquals(3, figures.size)

        // 若番 (三角=1,2) が左、箇所A (台形=3,5) が中、箇所C (台形=4,6) が右。図2(三角)は180°反転して測点正立、図3(台形)は90°横向き
        val combined = SketchText.combineFigures(
            figures = figures,
            projectName = "舗装補修工事",
            routeName = "サンプル路線",
            contractor = "サンプル建設",
            direction = com.jpaver.trianglelist.datamanager.CombineDirection.LEFT_TO_RIGHT,
            rotations = mapOf(2 to 180, 3 to 90),
        )
        assertTrue(combined.canReplace, "issues: ${combined.issues}")

        val outDir = File("build/reports/combined-preview").apply { mkdirs() }
        val csvFile = File(outDir, "combined_3figures.csv").apply { writeText(combined.csvText, Charsets.UTF_8) }

        val summary = DrawingSet.run(csvFile, outDir, baseName = "combined_3figures", dpi = 150.0)
        assertFalse(summary.hasErrors, "DrawingSet errors: ${summary.issues}")
        assertEquals(4, summary.triangleCount)
        assertEquals(2, summary.rectangleCount)
        assertTrue(abs(summary.totalAreaM2 - summary.workbookAreaM2) <= 0.01, "model=${summary.totalAreaM2}, xlsx=${summary.workbookAreaM2}")
        assertTrue(summary.outputs.any { it.extension == "dxf" })
        assertTrue(summary.outputs.any { it.extension == "sfc" })
        assertTrue(summary.outputs.any { it.extension == "xlsx" })
        assertTrue(summary.outputs.any { it.extension == "pdf" })
        assertTrue(summary.outputs.any { it.extension == "png" })

        val dxfText = summary.outputs.first { it.extension == "dxf" }.readText(java.nio.charset.Charset.forName("MS932"))
        assertTrue(dxfText.contains("箇所B  A=19.56"), "DXF must contain 箇所B subtotal 19.56")
        assertTrue(dxfText.contains("箇所A  A=47.25"), "DXF must contain 箇所A subtotal 47.25")
        assertTrue(dxfText.contains("箇所C  A=37.47"), "DXF must contain 箇所C subtotal 37.47")
    }
}
