package com.jpaver.trianglelist.datamanager

import java.io.File
import java.nio.charset.Charset
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 開始番号と逆順は番号丸の数字だけを変え、寸法と線は変えない。
 * 前は「番号が 1」で最初の三角形を見分けていたので、番号を変えると付け根 (A 辺) の寸法が消えたり、別の三角形に 2 度出た。
 */
class StartNumberDimensionTest {
    private val sjis = Charset.forName("MS932")
    private fun resource(path: String) = File("src/desktopTest/resources/$path").readText(sjis)

    /** 接続の種類 1〜10 (1・2 は親の辺をそのまま使う)。 */
    private val connections = (1..10).associate { code ->
        "connection-$code" to "1,6.0,7.0,8.0,-1,-1\n2,${mapOf(1 to "7.0", 2 to "8.0")[code] ?: "5.5"},4.1,4.3,1,$code\n"
    }
    private val figures = connections + mapOf(
        "one" to "1,3.0,4.0,5.0,-1,-1\n",
        "chain" to "1,3.0,4.0,5.0,-1,-1\n2,5.0,4.2,4.4,1,2\n3,4.4,4.6,4.8,2,2\n",
        "two-roots" to "1,3.0,4.0,5.0,-1,-1\n2,5.5,4.2,4.4,-1,-1\n3,4.4,4.6,4.8,2,2\n",
        // 段差の種類が接続の番号でなく列 17-19 にある行
        "step-in-columns" to "1,6.0,7.0,8.0,-1,-1\n2,5.5,4.1,4.3,1,1,,,,,,,,,,,,1,1,0\n",
        "trapezoid" to "1,3.0,4.0,5.0,-1,-1\nRectangle,2,6,4,3,1,1,0,0,0\n",
        // 三角形の A 辺に台形が付く
        "trapezoid-on-a" to "1,3.0,4.0,5.0,-1,-1\nRectangle,2,6,3,2.5,1,0,0,0,0\n",
        "trapezoid-first" to "Rectangle,1,6,4,3.5,-1,0,1,0,0\n2,3.5,3.1,3.2,1,2\n3,3.2,2.1,2.2,2,2\n",
        "step-on-trapezoid" to "Rectangle,1,6,4,3.5,-1,0,1,0,0\n2,2.7,3.1,3.2,1,2,,,,,,,,,,,,2,1,1\n",
        "sketch-road" to resource("mixed-cases/sketch-road.csv"),
        "route-1" to resource("route-cases/case1.csv"),
        "route-2" to resource("route-cases/case2.csv"),
    )

    private fun layout(csv: String, start: Int = 1, reverse: Boolean = false): PaperLayout {
        val doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        return PaperLayout.compute("k", DxfFileWriter(list).apply {
            traps_ = mixed.rectangles
            trapTris_ = mixed.triangles
            dedlist_ = CsvCodec.buildDeductions(doc)
            viewscale_ = 1f
            dimensionTextPaperMm = 2.5f
            setNames("工事", "路線", "業者", "1/1")
            setStartNumber(start)
            isReverse_ = reverse
        })
    }

    /** 図の線・文字。番号丸の数字は # にする。 */
    private fun ink(layout: PaperLayout) = layout.paperSheets.map { sheet ->
        sheet.parts.filter { it.kind == PaperPart.Kind.BAND }.flatMap { it.prims }.map {
            when (it) {
                is DrawPrim.Text -> it.copy(text = if (it.text.trim().toIntOrNull() != null) "#" else it.text, triangle = 0)
                is DrawPrim.Circle -> it.copy(triangle = 0)
                else -> it
            }
        }
    }

    /** DXF のモデル空間に書いた寸法 (長さと位置)。 */
    private fun modelDimensions(layout: PaperLayout) = layout.dxf.replace("\r\n", "\n").substringAfter("\nENTITIES\n")
        .substringBefore("\n0\nENDSEC").split("\n0\nTEXT\n").drop(1).filter { "\n67\n1\n" !in it }.mapNotNull { entity ->
            val fields = entity.lines().chunked(2).filter { it.size == 2 }.associate { it[0].trim() to it[1].trim() }
            fields["1"]?.takeIf { '.' in it && it.toDoubleOrNull() != null }?.let { "$it @${fields["10"]},${fields["20"]}" }
        }.sorted()

    private fun lengths(layout: PaperLayout) = ink(layout).flatten().filterIsInstance<DrawPrim.Text>()
        .mapNotNull { it.text.trim().takeIf { t -> '.' in t }?.toDoubleOrNull() }.sorted()

    @Test
    fun numberingChangesOnlyTheNumbers() {
        val bad = mutableListOf<String>()
        for ((name, csv) in figures) {
            val base = layout(csv)
            val hasDeductions = "Deduction," in csv
            for (reverse in listOf(false, true)) for (start in listOf(1, 2, 3, 50, 999)) {
                val other = layout(csv, start, reverse)
                val label = "$name 開始$start 逆順$reverse"
                // 控除がある図の逆順は控除番号 (1.〜n.) の桁数が変わり旗の下線長と帯の余白が動く仕様のため、寸法値の一致を見る
                if (!(reverse && hasDeductions) && ink(base) != ink(other))
                    bad += "$label 紙面 ${lengths(base)} → ${lengths(other)}".take(300)
                if (lengths(base) != lengths(other))
                    bad += "$label 紙面寸法 ${lengths(base)} → ${lengths(other)}".take(300)
                if (modelDimensions(base) != modelDimensions(other)) bad += "$label DXF モデル"
            }
        }
        assertTrue(bad.isEmpty(), "${bad.size} 件\n" + bad.joinToString("\n"))
    }

    /** 付け根の寸法は、親の無い図形と、親の辺と長さの違う図形だけが書く。 */
    @Test
    fun theBaseIsWrittenByRootsAndSteps() {
        val expected = connections.mapValues { (name, _) ->
            listOf(6.0, 7.0, 8.0, 4.1, 4.3) + if (name.substringAfter('-').toInt() > 2) listOf(5.5) else emptyList()
        } + mapOf(
            "one" to listOf(3.0, 4.0, 5.0),
            "chain" to listOf(3.0, 4.0, 5.0, 4.2, 4.4, 4.6, 4.8),
            "two-roots" to listOf(3.0, 4.0, 5.0, 5.5, 4.2, 4.4, 4.6, 4.8),
            "step-in-columns" to listOf(6.0, 7.0, 8.0, 5.5, 4.1, 4.3),
            "step-on-trapezoid" to listOf(4.0, 6.0, 3.5, 2.7, 3.1, 3.2),
            "trapezoid-first" to listOf(4.0, 6.0, 3.5, 3.1, 3.2, 2.1, 2.2),
        )
        val bad = expected.mapNotNull { (name, want) ->
            val got = lengths(layout(figures.getValue(name)))
            "$name 期待 ${want.sorted()} 実際 $got".takeIf { got.size != want.size || got.zip(want.sorted()).any { (a, b) -> abs(a - b) > 1e-6 } }
        }
        assertEquals(emptyList(), bad)
    }
}
