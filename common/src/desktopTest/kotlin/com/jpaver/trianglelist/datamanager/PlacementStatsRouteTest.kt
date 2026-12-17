package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.label.LabelArrange
import com.jpaver.trianglelist.label.PlacementStats
import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 代表の路線 (route-cases の case1〜5) に書き出しと同じ配置をかけ、配置の集計 (PlacementStats) を表にする。
 * DXF は書かない。縮尺は割り付け SIMPLE と同じ routeScale、配置は DxfFileWriter の prepareLabels と同じ
 * LabelArrange.run (割り付け後の継ぎ目・用紙の向きでの置き直しは含まない)。
 *
 * EXPECTED は 2026-12-13 (feat/placement-stats) の値。配置を直して変わったら build/placement-stats.txt で
 * 前後を比べ、意図どおりなら書き換える。
 */
class PlacementStatsRouteTest {
    private val ms932 = Charset.forName("MS932")
    private val dir = File("src/desktopTest/resources/route-cases")

    private val EXPECTED = mapOf(
        "case1" to "1/150	50	14	6	6	19	2	15	10	23	-0.201	24	7	0	7.698	4.769	4	8	5	7	-0.581",
        "case2" to "1/250	288	5	21	33	225	4	38	104	142	-0.006	139	16	0	11.374	3.848	6	18	58	57	-0.34",
        "case3" to "1/250	113	4	20	14	54	1	20	30	62	-0.018	52	7	0	5.942	3.544	0	4	16	32	0.094",
        "case4" to "1/250	221	13	27	37	129	11	49	89	72	-0.85	106	30	0	9.108	3.358	5	13	49	39	-0.85",
        "case5" to "1/250	700	117	56	151	293	29	248	237	186	-0.679	343	113	3	5.695	3.113	45	115	98	85	-0.696",
    )

    class Result(val den: Double, val stats: PlacementStats, val arrangeSeconds: Double, val statsSeconds: Double)

    /** 1 件の CSV を配置して集計する。 */
    fun stats(csv: String): Result {
        val doc = CsvCodec.parse(csv)
        val trilist = CsvCodec.build(doc)
        val writer = DxfFileWriter(trilist.clone())
        writer.setNames("", "", "", "1")
        writer.setStartNumber(1)
        val (den, textscale) = requireNotNull(writer.simpleRouteScale()) { "路線ではない" }
        // DxfFileWriter.saveRecorded と同じ図形の並び (番号付けした三角形 + 台形の子 + 台形)
        val triangles = writer.trilist_.clone().numbered(1).trilist + writer.trapTris_.map { it.clone() }
        val labels = EditList<CycleShape>()
        (triangles + writer.traps_).forEach { labels.add(it) }
        val t0 = System.nanoTime()
        LabelArrange.run(labels, textscale, enabled = true)
        triangles.forEach { it.applyDimTextSize(textscale) }
        val t1 = System.nanoTime()
        val stats = PlacementStats.of(labels, textscale)
        return Result(den, stats, (t1 - t0) / 1e9, (System.nanoTime() - t1) / 1e9)
    }

    @Test
    fun 代表の路線の配置の集計は記録どおり() {
        org.junit.Assume.assumeTrue("Local route fixtures are not distributed", dir.isDirectory)
        val start = System.nanoTime()
        val results = (1..5).associate { i -> "case$i" to stats(File(dir, "case$i.csv").readText(ms932)) }
        val actual = results.mapValues { (_, r) -> "1/${r.den.toInt()}\t${r.stats.row()}" }
        val seconds = (System.nanoTime() - start) / 1e9
        val text = buildString {
            append("# ケース\t縮尺\t${PlacementStats.HEADER}\n")
            actual.forEach { (name, row) -> append("$name\t$row\n") }
            results.forEach { (name, r) -> append("# $name 配置 ${"%.1f".format(r.arrangeSeconds)} 秒、集計 ${"%.2f".format(r.statsSeconds)} 秒\n") }
            append("# ${"%.1f".format(seconds)} 秒\n")
        }
        File("build").mkdirs()
        File("build/placement-stats.txt").writeText(text, Charsets.UTF_8)
        println(text)
        assertEquals(EXPECTED, actual, "build/placement-stats.txt を見て、変化が意図どおりなら EXPECTED を書き換える")
    }
}

