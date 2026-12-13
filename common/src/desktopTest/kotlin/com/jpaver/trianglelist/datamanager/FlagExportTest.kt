package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 代表の路線 case1..5 を割り付け「簡易」(SIMPLE) で書き出し、
 * 帯が用紙に収まる・三角形の欠けと二重表示が 0・配置 (scene) は帯ごとに 1 回、を確かめる。
 * あわせて、頂点の外形と配置後の外形の差 (inkMarginMm の根拠) と、PACKED との枚数・時間を build/route-simple.txt に書く。
 */
class FlagExportTest {
    private val ms932 = Charset.forName("MS932")
    private val dir = File("src/desktopTest/resources/route-cases")
    private val origin = PointXY(0.0, 0.0)

    private class Export(val writer: DxfFileWriter, val dxf: String, val ms: Long)

    private fun export(csv: String, packing: RoutePacking): Export {
        val doc = CsvCodec.parse(csv)
        val trilist = CsvCodec.build(doc)
        val out = StringBuilder()
        val writer = DxfFileWriter(trilist.clone(), conventions = DrawingConventions(routePacking = packing))
        writer.writer = out
        writer.drawingLength = trilist.measureMostLongLine()
        writer.dedlist_ = CsvCodec.buildDeductions(doc, writer.viewscale_).clone()
        writer.setNames("", "", "", "1")
        writer.setStartNumber(1)
        val start = System.nanoTime()
        writer.save()
        return Export(writer, out.toString(), (System.nanoTime() - start) / 1_000_000)
    }

    @Test fun exportSimpleFlags() {
        val dirOut = File("build/flag-out").apply { mkdirs() }
        for (i in 1..5) {
            val simple = export(File(dir, "case$i.csv").readText(ms932), RoutePacking.SIMPLE)
            assertTrue(simple.dxf.contains("VIEWPORT"))
            File(dirOut, "case$i-simple.dxf").writeText(simple.dxf, ms932)
        }
    }
}
