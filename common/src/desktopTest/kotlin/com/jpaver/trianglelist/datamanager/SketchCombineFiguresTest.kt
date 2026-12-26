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

        // 若番順 (TriangleList 先行) で並ぶため: [0]=図2(三角1), [1..2]=図1(台形+三角), [3..4]=図3(台形+三角)
        val g1 = boxOf(shapes.subList(0, 1))
        val g2 = boxOf(shapes.subList(1, 3))
        val g3 = boxOf(shapes.subList(3, 5))
        assertFalse(g1.overlaps(g2), "g1=$g1 overlaps g2=$g2")
        assertFalse(g2.overlaps(g3), "g2=$g2 overlaps g3=$g3")
        assertFalse(g1.overlaps(g3), "g1=$g1 overlaps g3=$g3")
        assertTrue(g1.maxX < g2.minX && g2.maxX < g3.minX, "young number should be on the left: g1=$g1, g2=$g2, g3=$g3")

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
        val rg1 = boxOf(rotShapes.subList(0, 1))
        val rg2 = boxOf(rotShapes.subList(1, 3))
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

        // 名前・路線名ともに空の時は "図1", "図2" へフォールバックする
        val unnamed = SketchText.combineFigures(
            SketchText.parseFigures("```\n図,1,-\n三角,1,6,5,4,-,-,-\n図,2,-\n三角,1,5,4,3,-,-,-\n```"),
        )
        val unnamedDoc = CsvCodec.parse(unnamed.csvText)
        assertEquals(mapOf(1 to "図1", 2 to "図2"), unnamedDoc.groupTitles)
    }

    @Test
    fun supportsAllFourDirectionsAndPerFigureRotation() {
        val answer = """
            ```
            図,1,帯A
            四角,1,4.0,10.0,4.0,-,-,-,-
            図,2,三角B
            三角,1,6.0,5.0,4.5,-,-,-
            ```
        """.trimIndent()
        val figures = SketchText.parseFigures(answer, routeName = "方向テスト")
        assertEquals(2, figures.size)

        // 既定 (LEFT_TO_RIGHT): 若番 (三角形=1番) が左、台形 (=2番) が右に並ぶ
        val lr = SketchText.combineFigures(figures, direction = CombineDirection.LEFT_TO_RIGHT)
        val lrShapes = allShapes(lr.csvText)
        val triBoxLr = boxOf(listOf(lrShapes[0]))
        val rectBoxLr = boxOf(listOf(lrShapes[1]))
        assertTrue(triBoxLr.maxX < rectBoxLr.minX, "LEFT_TO_RIGHT: young number(tri) must be left of rect")

        // RIGHT_TO_LEFT: 若番 (三角形) が右、台形が左に並ぶ
        val rl = SketchText.combineFigures(figures, direction = CombineDirection.RIGHT_TO_LEFT)
        val rlShapes = allShapes(rl.csvText)
        val triBoxRl = boxOf(listOf(rlShapes[0]))
        val rectBoxRl = boxOf(listOf(rlShapes[1]))
        assertTrue(rectBoxRl.maxX < triBoxRl.minX, "RIGHT_TO_LEFT: young number(tri) must be right of rect")

        // TOP_TO_BOTTOM: 若番が上、次が下
        val tb = SketchText.combineFigures(figures, direction = CombineDirection.TOP_TO_BOTTOM)
        val tbShapes = allShapes(tb.csvText)
        assertTrue(boxOf(listOf(tbShapes[1])).maxY < boxOf(listOf(tbShapes[0])).minY, "TOP_TO_BOTTOM: second must be below first")

        // BOTTOM_TO_TOP: 若番が下、次が上
        val bt = SketchText.combineFigures(figures, direction = CombineDirection.BOTTOM_TO_TOP)
        val btShapes = allShapes(bt.csvText)
        assertTrue(boxOf(listOf(btShapes[0])).maxY < boxOf(listOf(btShapes[1])).minY, "BOTTOM_TO_TOP: second must be above first")

        // 切り身ごとの個別回転 (図1の縦長台形を 90° 横倒し、図2の三角形を 180° 反転)
        val rotated = SketchText.combineFigures(
            figures = figures,
            direction = CombineDirection.LEFT_TO_RIGHT,
            rotations = mapOf(1 to 90, 2 to 180),
        )
        val doc = CsvCodec.parse(rotated.csvText)
        val list = CsvCodec.build(doc)
        val mixed = CsvCodec.buildMixed(doc, list, 1f)
        val rotShapes = (1..mixed.size()).map { mixed.get(it) }
        val rotTriBox = boxOf(listOf(rotShapes[0]))
        val rotRectBox = boxOf(listOf(rotShapes[1]))
        assertFalse(rotTriBox.overlaps(rotRectBox), "rotated shapes must not overlap")
        // 縦長 (幅4 x 高10) の台形が 90° 回転して横長 (幅10 x 高4) になっていること
        val rectWidth = rotRectBox.maxX - rotRectBox.minX
        val rectHeight = rotRectBox.maxY - rotRectBox.minY
        assertTrue(rectWidth > rectHeight + 4.0, "rotated trapezoid should be landscape: w=$rectWidth, h=$rectHeight")

        // bakeMixed 往復後も回転と位置が保持される
        val baked = CsvCodec.serialize(CsvCodec.bakeMixed(mixed, doc, list.angle, list.scale))
        val reloaded = allShapes(baked)
        val reloadedRect = boxOf(listOf(reloaded[1]))
        assertEquals(rotRectBox.minX, reloadedRect.minX, 0.05)
        assertEquals(rotRectBox.maxX - rotRectBox.minX, reloadedRect.maxX - reloadedRect.minX, 0.05)
    }
}
