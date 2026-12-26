package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.CycleShape
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SketchCombineFiguresTest {

    private data class Box(val minX: Double, val maxX: Double, val minY: Double, val maxY: Double) {
        fun overlaps(other: Box): Boolean =
            minX < other.maxX - 1e-3 && maxX > other.minX + 1e-3 &&
                minY < other.maxY - 1e-3 && maxY > other.minY + 1e-3
    }

    private fun boxOf(shapes: List<CycleShape>): Box {
        val pts = shapes.flatMap { it.vertices() }
        assertTrue(pts.isNotEmpty(), "shapes must have vertices")
        return Box(
            minX = pts.minOf { it.x.toDouble() },
            maxX = pts.maxOf { it.x.toDouble() },
            minY = pts.minOf { it.y.toDouble() },
            maxY = pts.maxOf { it.y.toDouble() },
        )
    }

    private fun allShapes(csv: String): List<CycleShape> {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = CsvCodec.buildMixed(doc, list, 1f)
        return (1..mixed.size()).map { mixed.get(it) }
    }

    @Test
    fun combinesTwoTriangleFiguresWithoutOverlapAndRoundTrips() {
        val answer = """
            ```
            図,1,北側箇所
            三角,1,6.0,5.0,4.0,-,-,-
            三角,2,5.0,4.5,4.2,1,B,-
            図,2,南側箇所
            三角,1,7.0,6.0,5.0,-,-,-
            三角,2,5.0,5.5,4.8,1,C,-
            ```
        """.trimIndent()

        val figures = SketchText.parseFigures(answer, projectName = "テスト工事", routeName = "市道1号線")
        assertEquals(2, figures.size)

        val combined = SketchText.combineFigures(figures, projectName = "テスト工事", routeName = "市道1号線")
        assertTrue(combined.canReplace, "combined should be replaceable: ${combined.issues}")
        assertEquals(4, combined.triangleCount)
        assertEquals(0, combined.rectangleCount)

        val expectedArea = figures.sumOf { it.result.totalArea }
        assertEquals(expectedArea, combined.totalArea, 0.01)

        val shapes = allShapes(combined.csvText)
        assertEquals(4, shapes.size)
        val box1 = boxOf(shapes.subList(0, 2))
        val box2 = boxOf(shapes.subList(2, 4))
        assertFalse(box1.overlaps(box2), "group1=$box1 and group2=$box2 must not overlap")
        assertTrue(box2.minX > box1.maxX + 1.5, "group2 should be placed to the right with margin: $box1 vs $box2")

        // CSV 往復 (bake -> serialize -> parse -> build) でも 2 群目の位置が保持される
        val doc = CsvCodec.parse(combined.csvText)
        val list = CsvCodec.build(doc)
        val bakedCsv = CsvCodec.serialize(CsvCodec.bake(list, doc))
        val reloaded = allShapes(bakedCsv)
        assertEquals(4, reloaded.size)
        val reloadedBox2 = boxOf(reloaded.subList(2, 4))
        assertEquals(box2.minX, reloadedBox2.minX, 0.02)
        assertEquals(box2.minY, reloadedBox2.minY, 0.02)
    }

    @Test
    fun combinesMixedTrapezoidAndTriangleFiguresAndPreservesRotation() {
        val answer = """
            ```
            図,1,区間A
            幅,No.0,4.0,4.0
            幅,No.0+10,4.2,4.2
            三角,1,4.2,3.5,3.8,幅,-,-
            図,2,区間B
            三角,1,5.0,4.0,3.5,-,-,-
            図,3,区間C
            四角,1,4.0,8.0,4.0,-,-,-,-
            三角,2,4.0,3.0,3.5,1,D,-
            ```
        """.trimIndent()

        val figures = SketchText.parseFigures(answer, routeName = "複合路線")
        assertEquals(3, figures.size)

        val combined = SketchText.combineFigures(figures, routeName = "複合路線")
        assertTrue(combined.canReplace, "combined should be replaceable: ${combined.issues}")
        assertEquals(3, combined.triangleCount)
        assertEquals(2, combined.rectangleCount)

        val expectedArea = figures.sumOf { it.result.totalArea }
        assertEquals(expectedArea, combined.totalArea, 0.01)

        val doc = CsvCodec.parse(combined.csvText)
        val list = CsvCodec.build(doc)
        val mixed = CsvCodec.buildMixed(doc, list, 1f)
        val shapes = (1..mixed.size()).map { mixed.get(it) }
        assertEquals(5, shapes.size)

        val g1 = boxOf(shapes.subList(0, 2))
        val g2 = boxOf(shapes.subList(2, 3))
        val g3 = boxOf(shapes.subList(3, 5))
        assertFalse(g1.overlaps(g2), "g1=$g1 overlaps g2=$g2")
        assertFalse(g2.overlaps(g3), "g2=$g2 overlaps g3=$g3")
        assertFalse(g1.overlaps(g3), "g1=$g1 overlaps g3=$g3")

        val actualArea = shapes.sumOf { it.getArea().toDouble() }
        assertEquals(expectedArea, actualArea, 0.05)

        // bakeMixed 往復で独立台形の位置が保持される
        val bakedDoc = CsvCodec.bakeMixed(mixed, doc, list.angle, list.scale)
        val reloaded = allShapes(CsvCodec.serialize(bakedDoc))
        val g3Reloaded = boxOf(reloaded.subList(3, 5))
        assertEquals(g3.minX, g3Reloaded.minX, 0.05)
        assertEquals(g3.minY, g3Reloaded.minY, 0.05)

        // 全体回転 (ListAngle=90) でも 3 群が一緒に回転し重ならない
        val rotDoc = doc.copy(listAngle = 90f)
        val rotList = CsvCodec.build(rotDoc)
        val rotMixed = CsvCodec.buildMixed(rotDoc, rotList, 1f)
        val rotShapes = (1..rotMixed.size()).map { rotMixed.get(it) }
        val rg1 = boxOf(rotShapes.subList(0, 2))
        val rg2 = boxOf(rotShapes.subList(2, 3))
        val rg3 = boxOf(rotShapes.subList(3, 5))
        assertFalse(rg1.overlaps(rg2), "rotated g1=$rg1 overlaps g2=$rg2")
        assertFalse(rg2.overlaps(rg3), "rotated g2=$rg2 overlaps g3=$rg3")
        assertFalse(rg1.overlaps(rg3), "rotated g1=$rg1 overlaps g3=$rg3")
    }

    @Test
    fun wrapsManyFiguresIntoMultipleRowsWithoutOverlap() {
        val answer = buildString {
            appendLine("```")
            for (i in 1..5) {
                appendLine("図,$i,箇所$i")
                appendLine("三角,1,6.0,5.0,4.5,-,-,-")
            }
            appendLine("```")
        }
        val figures = SketchText.parseFigures(answer, routeName = "多箇所路線")
        assertEquals(5, figures.size)

        val combined = SketchText.combineFigures(figures, routeName = "多箇所路線")
        assertTrue(combined.canReplace)
        assertEquals(5, combined.triangleCount)

        val shapes = allShapes(combined.csvText)
        assertEquals(5, shapes.size)
        val boxes = shapes.map { boxOf(listOf(it)) }
        for (i in boxes.indices) {
            for (j in i + 1 until boxes.size) {
                assertFalse(boxes[i].overlaps(boxes[j]), "box[$i]=${boxes[i]} overlaps box[$j]=${boxes[j]}")
            }
        }
        // 複数段に折り返されていること (全図が同一 Y 帯に並ばない)
        val distinctYs = boxes.map { kotlin.math.round(it.maxY * 10.0) / 10.0 }.distinct()
        assertTrue(distinctYs.size >= 2, "expected multiple rows, got Y bands: $distinctYs")
        assertTrue(abs(combined.totalArea - shapes.sumOf { it.getArea().toDouble() }) < 0.05)
    }
}
