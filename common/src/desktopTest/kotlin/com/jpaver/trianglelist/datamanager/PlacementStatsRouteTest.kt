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
        "case1" to "1/150	50	18	3	4	24	2	13	13	22	-0.372	24	3	0	10.427	7.394	8	10	2	4	-0.581",
        "case2" to "1/250	288	11	8	22	259	12	57	90	129	-0.138	139	13	0	11.374	4.293	10	16	59	54	-0.397",
        "case3" to "1/250	113	6	6	5	56	6	24	23	60	-0.018	52	6	0	5.942	3.866	2	3	15	32	-0.411",
        "case4" to "1/250	221	20	5	20	140	23	52	75	71	-0.85	106	26	0	9.108	3.483	10	14	44	38	-0.85",
        "case5" to "1/250	700	142	18	86	361	47	278	193	182	-0.556	343	117	1	8.249	3.042	50	104	110	79	-0.696",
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

