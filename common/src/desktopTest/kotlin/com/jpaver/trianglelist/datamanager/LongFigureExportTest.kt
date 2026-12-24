package com.jpaver.trianglelist.datamanager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 読みやすさの縮尺の上限では 1 つで用紙を越える図形も、入る所まで縮尺を下げて描く。ほかの区間の縮尺は変えない。 */
class LongFigureExportTest {
    private val base = DrawingConventions.STANDARD

    private fun writer(csv: String, maxDen: Double? = null, textMm: Float = 2.5f): DxfFileWriter {
        val doc = CsvCodec.parse(csv)
        return DxfFileWriter(CsvCodec.build(doc), conventions = base.copy(scaleMaxDen = maxDen, routeScaleLimit = maxDen ?: base.routeScaleLimit)).apply {
            dedlist_ = CsvCodec.buildDeductions(doc)
            viewscale_ = 1f
            dimensionTextPaperMm = textMm
        }
    }

    /** 区間ごとの (三角形の範囲, 縮尺の分母)。どの区間も用紙の空きに収まり、番号と寸法が紙面に全部あることも確かめる。 */
    private fun bands(name: String, csv: String, maxDen: Double? = null): List<Pair<IntRange, Int>> {
        val w = writer(csv, maxDen)
        val layout = PaperLayout.compute("", w)
        val placed = layout.plan!!.sheets.flatMap { it.bands }
        val usable = w.lastRouteUsable!!
        for (b in placed) assertTrue(
            b.paperCenterX - b.paperWidth / 2 >= usable.left - 1e-6 && b.paperCenterX + b.paperWidth / 2 <= usable.right + 1e-6 &&
                b.paperCenterY - b.paperHeight / 2 >= usable.bottom - 1e-6 && b.paperCenterY + b.paperHeight / 2 <= usable.top + 1e-6,
            "$name: 用紙からはみ出す $b")
        val texts = layout.paperSheets.flatMap { it.parts }.filter { it.kind == PaperPart.Kind.BAND }.flatMap { it.prims }
            .filterIsInstance<DrawPrim.Text>().map { it.text.trim() }
        val rows = csv.trim().lines().map { it.split(",") }
        for (row in rows) {
            assertEquals(1, texts.count { it == row[0] }, "$name: 番号 ${row[0]}")
            for (side in listOf(row[2], row[3])) assertTrue(texts.any { it.toDoubleOrNull() == side.toDouble() }, "$name: 寸法 $side が無い $texts")
        }
        val scales = placed.map { Math.round(it.viewHeight / it.paperHeight).toInt() }
        if (scales.size == 1) assertEquals(scales.single().toDouble(), layout.scaleDen, "$name: 図面の縮尺")
        return w.lastRoutePlacements.zip(scales)
    }

    /** 長さ × 幅 × 縮尺の上限。用紙の横は約 380 mm なので、入る中でいちばん大きい標準の縮尺になる。 */
    @Test
    fun aThinTriangleIsDrawnAtTheLargestScaleThatFits() {
        val expected = mapOf(60 to 200, 70 to 200, 90 to 250, 150 to 500)
        val bad = expected.flatMap { (length, den) -> listOf("0.5", "1.0", "1.5").flatMap { width -> listOf(null, 500.0, 2000.0).mapNotNull { max ->
            val got = bands("thin$length-$width", "1,$length.0,$length.0,$width,-1,-1\n", max).single().second
            "$length×$width 上限$max: 1/$got (期待 1/$den)".takeIf { got != den }
        } } }
        assertTrue(bad.isEmpty(), bad.joinToString("\n"))
    }

    /** 細長い三角形が道の先頭・途中・末尾のどこにあっても、ほかの区間は読める縮尺のまま。 */
    @Test
    fun onlyTheBandOfTheLongFigureIsDrawnSmaller() {
        val road = "1,5.0,5.0,6.0,-1,-1\n2,5.0,5.5,6.0,1,1\n3,6.0,5.5,1.0,2,2\n"
        val thin = "60.0,60.0"
        val cases = mapOf(
            "last" to road + "4,1.0,$thin,3,2\n",
            "middle" to road + "4,1.0,$thin,3,2\n5,60.0,60.5,1.0,4,1\n6,1.0,5.0,5.5,5,2\n7,5.0,5.0,6.0,6,1\n",
            "first" to "1,60.0,60.0,1.0,-1,-1\n2,1.0,5.0,5.5,1,2\n3,5.0,5.0,6.0,2,1\n4,5.0,5.5,6.0,3,1\n",
        )
        for ((name, csv) in cases) {
            val bands = bands(name, csv)
            assertEquals(csv.trim().lines().indices.toList(), bands.flatMap { it.first.toList() }, name)
            val long = csv.trim().lines().indices.filter { "60." in csv.lines()[it] }
            for ((range, den) in bands) assertTrue(if (range.any { it in long }) den == 200 else den <= 150, "$name: $bands")
        }
    }

    /** 1/2000 を超える大きさは、切りのよい縮尺で 1 枚に描く。 */
    @Test
    fun aVeryLargeTriangleIsDrawnAtARoundScale() {
        val scales = listOf(500, 600, 700, 1000).associateWith { l -> PaperLayout.compute("", writer("1,$l,$l,$l,-1,-1\n")).scaleDen }
        assertEquals(mapOf<Int, Double?>(500 to 2000.0, 600 to 2500.0, 700 to 3000.0, 1000 to 4000.0), scales)
    }

    /** 縮尺を下げても文字だけで用紙を越えるなら、探し続けずに理由を返す。 */
    @Test
    fun textLargerThanTheSheetIsStillReported() {
        for (csv in listOf("1,60.0,60.0,1.0,-1,-1\n", "1,600,600,600,-1,-1\n")) {
            assertFailsWith<DxfLayoutException>(csv) { PaperLayout.compute("", writer(csv, textMm = 300f)) }
        }
    }
}
