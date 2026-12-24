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
 * EXPECTED は 2026-12-18 の値 (反転の費用を自動の上下基準からの差にし、往復で配置が変わらないようにした後。
 * 番号丸の重なり 4→0、寸法の重なり 13→12、case1 の 1 件は隙間 -0.0 の接触)。配置を直して変わったら build/placement-stats.txt で
 * 前後を比べ、意図どおりなら書き換える。
 */
class PlacementStatsRouteTest {
    private val ms932 = Charset.forName("MS932")
    private val dir = File("src/desktopTest/resources/route-cases")

    private val EXPECTED = mapOf(
        "case1" to "1/50	50	1	3	2	14	1	4	3	42	-0.0	24	1	0	1.546	1.546	0	1	1	22	0.09",
        "case2" to "1/150	288	0	16	5	78	1	14	18	255	-0.0	139	3	0	14.052	9.702	0	0	6	133	0.236",
        "case3" to "1/150	113	3	16	2	46	1	15	3	94	-0.0	52	2	0	10.47	9.827	0	2	2	48	0.088",
        "case4" to "1/100	221	0	14	10	69	1	13	9	198	-0.148	106	14	0	24.044	10.98	0	0	1	105	0.246",
        "case5" to "1/150	700	12	27	30	213	8	41	88	563	-0.0	343	25	0	9.14	4.581	0	13	68	262	0.017",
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

