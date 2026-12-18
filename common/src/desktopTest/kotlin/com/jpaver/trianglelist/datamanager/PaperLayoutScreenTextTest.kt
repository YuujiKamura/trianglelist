package com.jpaver.trianglelist.datamanager

import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 関門のあと編集画面の文字サイズを紙面に合わせる時の値 (PaperLayout.screenTextSize)。
 * 路線は区間ごとに縮尺が違い (case2 は 1/250・1/150・1/50 が混じる)、紙面の文字 mm を保つため
 * モデル上の文字の大きさも区間ごとに違う。画面は 1 つの大きさしか持てないので、
 * 最も多くの三角形が載っている区間の縮尺での大きさにする。
 */
class PaperLayoutScreenTextTest {
    private val dir = File("src/desktopTest/resources/route-cases")

    private fun layoutOf(name: String): Pair<PaperLayout, DxfFileWriter> {
        val doc = CsvCodec.parse(File(dir, name).readText(Charset.forName("MS932")))
        val trilist = CsvCodec.build(doc)
        val writer = DxfFileWriter(trilist.clone())
        writer.drawingLength = trilist.measureMostLongLine()
        writer.dedlist_ = CsvCodec.buildDeductions(doc, writer.viewscale_).clone()
        writer.setNames("", "", "", "1")
        writer.setStartNumber(1)
        return PaperLayout.compute("k", writer) to writer
    }

    /** 区間ごとの縮尺の分母と三角形の数を、出来上がった紙面 (ビューポート) と区間の割り付けから数える。 */
    private fun densByCount(layout: PaperLayout, writer: DxfFileWriter): Map<Long, Int> {
        val bands = layout.plan!!.sheets.flatMap { it.bands }
        val ranges = writer.lastRoutePlacements
        assertEquals(ranges.size, bands.size, "区間と帯の数が合わない")
        val counts = mutableMapOf<Long, Int>()
        bands.zip(ranges).forEach { (b, r) ->
            val den = Math.round(b.viewHeight / b.paperHeight)
            counts[den] = (counts[den] ?: 0) + (r.last - r.first + 1)
        }
        return counts
    }

    @Test
    fun mixedScaleRoute_usesTheScaleHoldingTheMostTriangles() {
        val (layout, writer) = layoutOf("case2.csv")
        val counts = densByCount(layout, writer)
        val mostDen = counts.maxByOrNull { it.value }!!.key.toDouble()
        val paperMm = layout.textSize * 1000.0 / layout.scaleDen!!
        assertEquals(paperMm * mostDen / 1000.0, layout.screenTextSize.toDouble(), 1e-4,
            "縮尺ごとの三角形の数 $counts")
    }

    @Test
    fun singleScaleDrawing_usesThePaperTextSize() {
        val (layout, writer) = layoutOf("case1.csv")
        val counts = densByCount(layout, writer)
        if (counts.size == 1) assertEquals(
            layout.textSize * counts.keys.single() / layout.scaleDen!!, layout.screenTextSize.toDouble(), 1e-4,
        )
    }
}
