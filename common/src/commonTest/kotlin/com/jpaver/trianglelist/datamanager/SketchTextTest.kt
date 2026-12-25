package com.jpaver.trianglelist.datamanager

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SketchTextTest {

    private val run1 = """
        ```
        幅,No.0,7.90,7.90
        幅,No.0+2.4,3.50,3.25
        幅,No.0+10,3.25,3.25
        幅,No.1,3.25,3.25
        幅,No.1+10,3.25,3.25
        幅,No.2,3.25,3.25
        幅,No.2+10,3.25,3.25
        幅,No.3,3.30,3.30
        幅,No.3+9.1,3.20,3.65
        三角,1,3.65,6.40,3.00,幅,-,左
        三角,2,6.40,6.63,8.0,1,B,-
        四角,3,8.80,3.4,8.80,2,C,右
        不明,No.0+2.4の手前側の幅は図では「350」と小数点が抜けていたため「3.50」として補完
        不明,三角2の辺C「6.63」はクリップの影にかかっておりやや不鮮明（6.63と判読）
        ```
    """.trimIndent()

    @Test
    fun parsePhoto1Produces9TrapezoidsAnd2TrianglesAnd28406AreaWithZeroErrors() {
        val result = SketchText.parseToCsv(run1, routeName = "市道1号線")
        assertFalse(result.hasErrors, "Expected 0 errors but got: ${result.errors}")
        assertEquals(2, result.triangleCount)
        assertEquals(9, result.rectangleCount)
        assertTrue(abs(result.totalArea - 284.06) < 0.02, "Expected 284.06 but got ${result.totalArea}")
        assertEquals(2, result.warnings.size)

        val doc = CsvCodec.parse(result.csvText)
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        assertEquals(0, list.size())
        assertEquals(9 to 2, mixed.rectangles.size to mixed.triangles.size)
        assertTrue(abs(mixed.area().toDouble() - 284.06) < 0.02)
        assertEquals(
            listOf("No.0", "No.0+2.4", "No.0+10", "No.1", "No.1+10", "No.2", "No.2+10", "No.3", ""),
            mixed.rectangles.map { it.name },
        )
        assertEquals(listOf("No.3+9.1", ""), mixed.triangles.map { it.name })
    }

    @Test
    fun photo1HasTheSameCornersAsTheTrianglePairs() {
        // 台形にする前の書き方: 区間と四角を三角形 2 枚で書き、測点名の無い一覧にする
        val stations = listOf(
            listOf(2.4, 7.90, 3.50), listOf(7.6, 3.25, 3.25), listOf(10.0, 3.25, 3.25), listOf(10.0, 3.25, 3.25),
            listOf(10.0, 3.25, 3.25), listOf(10.0, 3.25, 3.25), listOf(10.0, 3.25, 3.30), listOf(9.1, 3.30, 3.20),
        )
        val rows = mutableListOf<String>()
        var last = 0.0
        fun pair(depth: Double, a: Double, b: Double, parent: Int, conn: Int) {
            val leg = hypot(depth, (a - b) / 2)
            val diagonal = hypot(depth, (a + b) / 2)
            rows += "${rows.size + 1},$a,$leg,$diagonal,$parent,$conn"
            rows += "${rows.size + 1},$diagonal,$b,$leg,${rows.size},2"
        }
        for ((depth, a, b) in stations) {
            pair(depth, a, b, if (rows.isEmpty()) -1 else rows.size, if (rows.isEmpty()) -1 else if (last == a) 1 else 7)
            last = b
        }
        rows += "17,3.65,6.40,3.00,16,4"
        rows += "18,6.40,6.63,8.0,17,1"
        pair(3.4, 8.80, 8.80, 18, 5)
        val before = CsvCodec.build(CsvCodec.parse(rows.joinToString("\n")))
        assertEquals(20, before.size())
        // 独立の台形は上へ、独立の三角形は下へ伸びる約束なので、図面全体が 180 度回っている
        val expected = before.trilist.flatMap { listOf(it.point[0], it.pointAB, it.pointBC) }.map { com.example.trilib.PointXY(-it.x, -it.y) }
        val actual = shapes(SketchText.parseToCsv(run1).csvText).flatten()
        for (e in expected) assertTrue(actual.any { it.lengthTo(e) < 0.02 }, "$e が無い: $actual")
        for (a in actual) assertTrue(expected.any { it.lengthTo(a) < 0.02 }, "余計な $a: $expected")
    }

    @Test
    fun alignmentOnAnEdgeOfTheSameLengthChangesNothing() {
        val withLeft = SketchText.parseToCsv(run1.replace("8.0,1,B,-", "8.0,1,B,左"))
        assertFalse(withLeft.hasErrors, "Errors: ${withLeft.errors}")
        fun points(csv: String) = shapes(csv).flatten()
        val a = points(SketchText.parseToCsv(run1).csvText)
        val b = points(withLeft.csvText)
        assertEquals(a.size, b.size)
        a.zip(b).forEach { (p, q) -> assertTrue(hypot((p.x - q.x).toDouble(), (p.y - q.y).toDouble()) < 0.001) }
    }

    @Test
    fun tellsAnAnswerFromUnrelatedText() {
        assertTrue(SketchText.looksLikeAnswer(run1))
        assertTrue(SketchText.looksLikeAnswer("読み取りました\n幅，Ｎｏ．０，７．９０，７．９０"))
        assertFalse(SketchText.looksLikeAnswer(SketchText.PROMPT_JA), "指示文そのもの")
        assertFalse(SketchText.looksLikeAnswer("明日の集合は 8:00, 三角コーンを 3 つ"))
    }

    @Test
    fun parsesProseAroundCodeBlockFullwidthCharsAndBlankLines() {
        val messy = """
            以下が読み取り結果です。

            ```csv
            幅，Ｎｏ．０，７．９０，７．９０

            幅、Ｎｏ．０＋１０、３．２５、３．２５
            三角，１，３．２５，４．００，５．００，幅，－，－
            ```

            ご確認ください。
        """.trimIndent()
        val result = SketchText.parseToCsv(messy)
        assertFalse(result.hasErrors, "Errors: ${result.errors}")
        assertEquals(1 to 1, result.triangleCount to result.rectangleCount)
    }

    @Test
    fun keepsUnparseableLinesInIssuesInsteadOfDropping() {
        val bad = """
            幅,No.0,3.25,3.25
            幅,No.0+10,3.25,3.25
            変な行,1,2,3
        """.trimIndent()
        val result = SketchText.parseToCsv(bad)
        assertTrue(result.hasErrors)
        assertTrue(result.errors.any { it.rawLine.contains("変な行") })
    }

    @Test
    fun detectsTriangleInequalityViolation() {
        val bad = """
            三角,1,3.0,4.0,10.0,-,-,-
        """.trimIndent()
        val result = SketchText.parseToCsv(bad)
        assertTrue(result.hasErrors)
        assertTrue(result.errors.any { it.message.contains("三角形") })
    }

    @Test
    fun detectsMissingParentAndEdgeLengthMismatchWithoutAlignment() {
        val badParent = """
            三角,1,3.0,4.0,5.0,9,-,-
        """.trimIndent()
        val res1 = SketchText.parseToCsv(badParent)
        assertTrue(res1.hasErrors)
        assertTrue(res1.errors.any { it.message.contains("親") })

        val badEdge = """
            三角,1,3.0,4.0,5.0,-,-,-
            三角,2,9.9,3.0,8.0,1,B,-
        """.trimIndent()
        val res2 = SketchText.parseToCsv(badEdge)
        assertTrue(res2.hasErrors)
        assertTrue(res2.errors.any { it.message.contains("長さ") })
    }

    @Test
    fun detectsNonIncreasingStations() {
        val bad = """
            幅,No.1,3.25,3.25
            幅,No.0+10,3.25,3.25
        """.trimIndent()
        val res = SketchText.parseToCsv(bad)
        assertTrue(res.hasErrors)
        assertTrue(res.errors.any { it.message.contains("測点") })
    }

    @Test
    fun usesConnCodeForWidthStepAndAlignments() {
        val text = """
            幅,No.0,4.00,4.00
            幅,No.0+10,4.00,3.50
            幅,No.1,3.50,3.50
            三角,1,3.50,4.00,4.00,幅,-,-
            三角,2,3.00,3.00,3.00,1,B,左
            四角,3,3.50,2.00,3.50,1,C,右,縦
        """.trimIndent()
        val res = SketchText.parseToCsv(text)
        assertFalse(res.hasErrors, "Errors: ${res.errors}")
        val rows = CsvCodec.parse(res.csvText).figureRows.map { it.chunks }
        assertEquals("Rectangle,2,10.0,3.5,3.5,1,2,1,1,1,No.0+10", rows[1].joinToString(","), "幅の段差は中央の寄せ")
        // 四角3 は 三角1 の C に右そろえ。上底は中央のまま
        assertEquals("Rectangle,5,2.0,3.5,3.5,3,2,1,0,1,,,,,,,,,,2", rows[4].joinToString(","))
    }

    /** 三角の先の四角: 向きが書いてあればそのとおり、無ければ幅より短い時だけ横向きの道とみる。絵の形は変わらない。 */
    @Test
    fun theRoadDirectionDecidesWhichLengthIsTheWidth() {
        fun rect(box: String, way: String) = SketchText.parseToCsv("三角,1,6,5,4,-,-,-\n四角,2,$box,1,B,中$way").let { res ->
            assertFalse(res.hasErrors, "${res.errors}")
            val doc = CsvCodec.parse(res.csvText)
            MixedShapes.of(doc, CsvCodec.build(doc)).rectangles.single()
        }
        for ((case, sizes) in mapOf(
            ("8.8,3.4,8.8" to "") to listOf(3.4, 8.8), ("8.8,3.4,8.8" to ",-") to listOf(3.4, 8.8),
            ("8.8,3.4,8.8" to ",横") to listOf(3.4, 8.8), ("8.8,3.4,8.8" to ",縦") to listOf(8.8, 3.4),
            ("3.4,8.8,3.4" to ",-") to listOf(3.4, 8.8), ("3.4,8.8,3.4" to ",横") to listOf(8.8, 3.4),
            ("8.8,3.4,8.0" to ",横") to listOf(8.8, 3.4), // 両端の幅が違えば入れ替えない
        )) {
            val r = rect(case.first, case.second)
            assertEquals(sizes[0], r.widthA, 1e-3, "$case"); assertEquals(sizes[1], r.height, 1e-3, "$case")
            val plain = rect(case.first, ",縦").vertices()
            for (p in r.vertices()) assertTrue(plain.any { it.lengthTo(p) < 1e-3 }, "$case $p")
        }
    }

    @Test
    fun promptConstantOmitsPhoto1FilenameAndDefinesLeftRight() {
        assertFalse(SketchText.PROMPT_JA.contains("photo1.jpg"))
        assertTrue(SketchText.PROMPT_JA.contains("外側を見て"))
    }

    // ---- 向き。面積は裏返っても変わらないので、形そのものを作図と比べる ----

    private data class P(val x: Double, val y: Double) {
        operator fun plus(o: P) = P(x + o.x, y + o.y)
        operator fun minus(o: P) = P(x - o.x, y - o.y)
        operator fun times(k: Double) = P(x * k, y * k)
        fun length() = hypot(x, y)
    }

    /** 外側を見て左端 l・右端 r の辺から外へ描いた図形。頂点は 左端・右端 と、外側の点 (三角 1 つ、四角 左・右)。 */
    private fun drawn(l: P, r: P, shape: List<Double>, quad: Boolean): List<P> {
        val a = (r - l).length()
        val along = (r - l) * (1 / a)
        val out = P(-along.y, along.x) // 左端から右端へ向かって左側が外
        fun at(x: Double, y: Double) = l + along * x + out * y
        if (quad) {
            val (depth, opposite) = shape
            return listOf(l, r, at((a - opposite) / 2, depth), at((a + opposite) / 2, depth))
        }
        val (left, right) = shape // 辺B は左端、辺C は右端から出る (A→B→C が時計回り)
        val x = (a * a + left * left - right * right) / (2 * a)
        return listOf(l, r, at(x, kotlin.math.sqrt(left * left - x * x)))
    }

    /** 行の順の、図形ごとの頂点。先の 2 つが辺A の両端。 */
    private fun shapes(csv: String): List<List<com.example.trilib.PointXY>> =
        CsvCodec.buildAll(CsvCodec.parse(csv)).let { all -> (1..all.size()).map { all.get(it).vertices() } }

    private fun assertDrawnAs(text: String, expected: List<P>, first: Int) {
        val res = SketchText.parseToCsv(text)
        assertFalse(res.hasErrors, "$text: ${res.errors}")
        // 1 つ目の辺A の両端 (向きは外側 = 残りの頂点から決める) を (0,0)-(a,0) に置き直す
        fun p(q: com.example.trilib.PointXY) = P(q.x.toDouble(), q.y.toDouble())
        val drawing = shapes(res.csvText).map { s -> s.map(::p) }
        val base = drawing[0].take(2)
        val apex = drawing[0][2]
        fun cross(o: P, a: P, b: P) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val (l, r) = if (cross(base[0], base[1], apex) > 0) base else base.reversed()
        val along = (r - l) * (1 / (r - l).length())
        val actual = drawing.drop(first).flatten().map { it - l }
            .map { P(it.x * along.x + it.y * along.y, it.y * along.x - it.x * along.y) }
        for (e in expected) assertTrue(actual.any { (it - e).length() < 0.02 }, "$text\n頂点 $e が無い: $actual")
        for (q in actual) assertTrue(expected.any { (it - q).length() < 0.02 }, "$text\n余計な頂点 $q: $expected")
    }

    @Test
    fun everyEdgeAndAlignmentIsDrawnOnTheSideTheSketchShows() {
        val l = P(0.0, 0.0)
        val r = P(5.0, 0.0)
        val parents = listOf(
            Triple("三角,1,5,3,4.5,-,-,-", 1, drawn(l, r, listOf(3.0, 4.5), false)),
            Triple("四角,1,5,3.4,4,-,-,-", 1, drawn(l, r, listOf(3.4, 4.0), true)),
        )
        var cases = 0
        for ((parentText, count, v) in parents) {
            val quad = parentText.startsWith("四角")
            // 辺の 左端 to 右端 (外側を見て)
            val edges = if (quad) mapOf("B" to (l to v[2]), "C" to (v[3] to r), "D" to (v[2] to v[3]))
            else mapOf("B" to (l to v[2]), "C" to (v[2] to r))
            for ((edge, ends) in edges) for (align in listOf("-", "左", "中", "右")) for (childQuad in listOf(false, true)) {
                val (from, to) = ends
                val full = (to - from).length()
                val a = if (align == "-") full else 2.5
                val dir = (to - from) * (1 / full)
                val start = when (align) {
                    "左", "-" -> from
                    "右" -> to - dir * a
                    else -> from + dir * ((full - a) / 2)
                }
                val shape = if (childQuad) listOf(1.2, 2.0) else listOf(2.0, 3.0)
                val child = "${if (childQuad) "四角" else "三角"},2,$a,${shape[0]},${shape[1]},1,$edge,$align"
                assertDrawnAs("$parentText\n$child", drawn(start, start + dir * a, shape, childQuad), count)
                cases++
            }
        }
        assertEquals(2 * 4 * 2 + 3 * 4 * 2, cases)
    }

    @Test
    fun grandchildrenKeepTheirPlaceWhateverTheParentIs() {
        // 孫は、三角形の一覧の中でも、台形から先でも同じ所に付く
        for (first in listOf("三角,1,5,3,4.5,-,-,-", "四角,1,5,3.4,4,-,-,-", "幅,No.0,4,4\n幅,No.0+10,4,5\n三角,1,5,3,4.5,幅,-,-")) {
            for (childQuad in listOf(false, true)) for (childAlign in listOf("左", "右")) {
                for (edge in if (childQuad) listOf("B", "C", "D") else listOf("B", "C")) {
                    for (align in listOf("左", "中", "右")) for (quad in listOf(false, true)) {
                        val child = if (childQuad) "四角,2,2.5,3,2.2,1,B,$childAlign" else "三角,2,2.5,3,3.2,1,B,$childAlign"
                        val text = "$first\n$child\n${if (quad) "四角" else "三角"},3,1.5,1.2,1.4,2,$edge,$align"
                        val res = SketchText.parseToCsv(text)
                        assertFalse(res.hasErrors, "$text: ${res.errors}")
                        fun p(q: com.example.trilib.PointXY) = P(q.x.toDouble(), q.y.toDouble())
                        val all = shapes(res.csvText).map { s -> s.map(::p) }
                        // 子の辺A の左端・右端 (外側を見て) と形から、付くはずの辺を作図する
                        val rows = CsvCodec.parse(res.csvText).figureRows
                        val firstCount = if (first.startsWith("幅")) 2 else 1
                        val pieces = if (childQuad && rows[firstCount].chunks[0] != "Rectangle") 2 else 1
                        val c = all[firstCount]
                        fun cross(o: P, a: P, b: P) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
                        val (l, r) = if (cross(c[0], c[1], c[2]) > 0) c[0] to c[1] else c[1] to c[0]
                        val v = drawn(l, r, if (childQuad) listOf(3.0, 2.2) else listOf(3.0, 3.2), childQuad)
                        val (from, to) = when (edge) {
                            "B" -> l to v[2]
                            "C" -> v.last() to r
                            else -> v[2] to v[3]
                        }
                        val dir = (to - from) * (1 / (to - from).length())
                        val start = from + dir * (((to - from).length() - 1.5) * mapOf("左" to 0.0, "中" to 0.5, "右" to 1.0).getValue(align))
                        val expected = drawn(start, start + dir * 1.5, listOf(1.2, 1.4), quad)
                        val actual = all.drop(firstCount + pieces).flatten()
                        for (e in expected) assertTrue(actual.any { (it - e).length() < 0.02 }, "$text\n頂点 $e が無い: $actual")
                    }
                }
            }
        }
    }

    @Test
    fun photo1IsNotMirrored() {
        // 写真: 三角1 は 3.00 が右。三角2 は 6.63 が左。四角3 は 3.00 側の角でそろい、6.63 側へ 0.80 出る
        val base = drawn(P(0.0, 0.0), P(3.65, 0.0), listOf(6.40, 3.00), false)
        val second = drawn(base[0], base[2], listOf(6.63, 8.0), false)
        val dir = (base[2] - second[2]) * (1 / 8.0)
        val third = drawn(base[2] - dir * 8.80, base[2], listOf(3.4, 8.80), true)
        val lines = run1.lines().filter { it.startsWith("三角") || it.startsWith("四角") }.joinToString("\n")
        assertDrawnAs(lines.replace("幅,-,左", "-,-,-"), (base + second + third).distinct(), 0)
    }

    @Test
    fun widthStepBeforeAShapeFollowsTheSketchAndIsNeverCentredSilently() {
        // 写真の +9.1 は 3.20 と 3.65 の左端がそろう。左へは出ず、右へ 0.45 広がる
        for ((align, left, warned) in listOf(
            Triple("左", 0.0, false), Triple("中", 0.225, false), Triple("右", 0.45, false), Triple("-", 0.225, true),
        )) {
            val res = SketchText.parseToCsv(
                "幅,No.0,3.20,3.20\n幅,No.0+10,3.20,3.65\n三角,1,3.65,6.40,3.00,幅,-,$align",
            )
            assertFalse(res.hasErrors, "$align: ${res.errors}")
            assertEquals(warned, res.issues.any { "寄せ" in it.message && "3.65" in it.message }, "$align: ${res.issues}")
            fun p(q: com.example.trilib.PointXY) = P(q.x.toDouble(), q.y.toDouble())
            val (section, shape) = shapes(res.csvText).map { s -> s.map(::p) }
            // 幅員の先の辺 (上底) の左端 = 外側を見て、三角1 の辺B が出る側
            val road = section.drop(2)
            val a = shape.take(2)
            val apex = shape[2]
            val leftEnd = a.first { kotlin.math.abs((it - apex).length() - 6.40) < 0.01 }
            val rightEnd = a.first { it != leftEnd }
            assertEquals(left, road.minOf { (it - leftEnd).length() }, 0.01, "$align の左端")
            assertEquals(0.45 - left, road.minOf { (it - rightEnd).length() }, 0.01, "$align の右端")
        }
    }

    /**
     * AI (とそのモデル) ごとの書き方の癖。中身が同じなら、同じ図になること。
     * 空欄は 2026-12-24 に実機の Gemini が混雑で別のモデルに替わった時に出た形。
     */
    @Test
    fun theSameAnswerInAnotherStyleGivesTheSameDrawing() {
        val lines = listOf(
            "幅,No.0,7.90,7.90", "幅,No.0+2.4,3.50,3.25", "幅,No.3,3.30,3.30", "幅,No.3+9.1,3.20,3.65",
            "三角,1,3.65,6.40,3.00,幅,-,左", "三角,2,6.40,6.63,8.0,1,B,-", "四角,3,8.80,3.4,8.80,2,C,右,横",
            "三角,4,8.80,5,6,3,D,-",
        )
        val want = SketchText.parseToCsv(lines.joinToString("\n"))
        assertTrue(want.canReplace, "${want.issues}")
        val dashes = mapOf<String, (String) -> String>(
            "-" to { it },
            "空欄" to { l -> l.split(",").joinToString(",") { if (it == "-") "" else it } },
            "なし" to { l -> l.split(",").joinToString(",") { if (it == "-") "なし" else it } },
            "–" to { l -> l.split(",").joinToString(",") { if (it == "-") "–" else it } },
            "—" to { l -> l.split(",").joinToString(",") { if (it == "-") "—" else it } },
            "‐" to { l -> l.split(",").joinToString(",") { if (it == "-") "‐" else it } },
            "末尾を省く" to { l -> l.removeSuffix(",-") },
        )
        val rows = mapOf<String, (String) -> String>(
            "そのまま" to { it },
            "カンマの後に空白" to { it.replace(",", ", ") },
            "箇条書き" to { "- $it" },
            "黒丸" to { "・$it" },
            "番号付き" to { "1. $it" },
            "バッククォート" to { "`$it`" },
            "行末のカンマ" to { "$it," },
            "全角カンマ" to { it.replace(",", "，") },
        )
        val blocks = mapOf<String, (String) -> String>(
            "囲みなし" to { it },
            "囲み" to { "```\n$it\n```" },
            "csv の囲み" to { "```csv\n$it\n```" },
            "前後に文" to { "読み取りました。\n```\n$it\n```\n以上です。" },
            "閉じ忘れ" to { "```\n$it" },
        )
        for ((d, dash) in dashes) for ((r, row) in rows) for ((b, block) in blocks) {
            val got = SketchText.parseToCsv(block(lines.joinToString("\n") { row(dash(it)) }))
            assertEquals(emptyList(), got.errors, "$d / $r / $b")
            assertEquals(want.csvText, got.csvText, "$d / $r / $b")
        }
    }

    /** 空欄を勝手に良い方へ取らない。図が変わる所は止めるか、知らせる。 */
    @Test
    fun aBlankThatWouldChangeTheDrawingIsReported() {
        val width = "幅,No.0,3,3\n幅,No.1,3,3\n"
        val noParent = SketchText.parseToCsv(width + "三角,1,3,4,5,,,")
        assertTrue(noParent.errors.any { "親" in it.message }, "${noParent.issues}")
        val noEdge = SketchText.parseToCsv("三角,1,6,5,4,-,-,-\n三角,2,5,4,3,1,,")
        assertTrue(noEdge.errors.any { "親の辺" in it.message }, "${noEdge.issues}")
        val differentLength = SketchText.parseToCsv("三角,1,6,5,4,-,-,-\n三角,2,3,4,4,1,B,")
        assertTrue(differentLength.errors.any { "長さが合いません" in it.message }, "${differentLength.issues}")
        val alone = SketchText.parseToCsv("三角,1,6,5,4,,,")
        assertTrue(alone.canReplace, "最初の図形は親が無くてよい: ${alone.issues}")
    }

    /** 黙って違う図にしない: 欄が多い行 (桁区切りのカンマなど) と番号の重複は止める。 */
    @Test
    fun rowsThatCannotBeTakenAsWrittenStopTheImport() {
        val width = "幅,No.0,3,3\n幅,No.1,3,3\n"
        for ((text, word) in listOf(
            "幅,No.0,1,234.5,1,234.5\n幅,No.0+10,1,234.5,1,234.5" to "欄が多すぎます",
            width + "三角,1,3,1,234.5,1,235.5,幅,-,-" to "欄が多すぎます",
            width + "四角,1,3,1,234.5,3,幅,-,-,縦" to "欄が多すぎます",
            width + "三角,1,3,4,5,幅,-,-\n三角,1,4,5,6,1,B,-" to "番号が重なっています",
            width + "三角,1,3,4,5,幅,-,-\n四角,1,4,5,4,1,B,-" to "番号が重なっています",
        )) {
            val res = SketchText.parseToCsv(text)
            assertTrue(res.errors.any { word in it.message }, "$text → ${res.issues}")
            assertFalse(res.canReplace)
        }
    }

    /**
     * 辺の数字がカンマで割れた行 (1,234.5 や 3,25) は、末尾の欄を省いてあっても必ず止まる。
     * 数字が 1 つ増えると親の欄に数字、親の辺の欄に本当の親が来るので、欄の数が合っていても読めない。
     * 割れた残りと同じ番号の図形 (200, 25) があっても同じ。
     */
    @Test
    fun aSideSplitByACommaNeverBecomesAnotherShape() {
        val before = "幅,No.0,3,3\n幅,No.1,3,3\n三角,1,3,4,5,-,-,-\n四角,200,3,4,3,-,-,-\n三角,25,3,4,5,-,-,-\n"
        assertTrue(SketchText.parseToCsv(before).canReplace)
        // 書くつもりの数字 to カンマで割れた書き方
        val groups = listOf(
            listOf("1200" to "1,200", "1234.5" to "1,234.5", "200" to null),
            listOf("3.25" to "3,25", "4.5" to "4,5", "3" to null),
        )
        val parents = listOf("-,-", ",", "幅,-", "幅,", "1,B", "1,C", "200,B", "200,C", "200,D", "25,B", "25,C")
        // 割れていなければ、どの親でも読める行である
        for (parent in parents) for (row in listOf("三角,2,1200,1234.5,200", "四角,2,3.25,4.5,3")) {
            assertEquals(emptyList(), SketchText.parseToCsv("${if (parent == ",") "" else before}$row,$parent,左").errors, "$row,$parent")
        }
        val aligns = listOf("", ",", ",-", ",左", ",中", ",右") // "" は欄ごと省略
        var cases = 0
        val silent = mutableListOf<String>()
        for (sides in groups) for (a in sides) for (b in sides) for (c in sides) for (split in 1..7) {
            val abc = listOf(a, b, c)
            if (abc.withIndex().any { (i, s) -> split shr i and 1 == 1 && s.second == null }) continue
            val written = abc.withIndex().joinToString(",") { (i, s) -> if (split shr i and 1 == 1) s.second!! else s.first }
            for (parent in parents) for (align in aligns) for (kind in listOf("三角", "四角")) {
                for (way in if (kind == "四角" && align != "") listOf("", ",-", ",縦", ",横") else listOf("")) {
                    // 前に図形がある時と、最初の図形の時 (親の空欄が許される)
                    for (context in if (parent == "-,-" || parent == ",") listOf(before, "") else listOf(before)) {
                        val row = "$kind,2,$written,$parent$align$way"
                        if (!SketchText.parseToCsv(context + row).hasErrors) silent += row
                        cases++
                    }
                }
            }
        }
        assertEquals(emptyList(), silent.take(10), "$cases 件中 ${silent.size} 件")
        assertEquals(68796, cases)
    }

    /** 「3,100」は幅 3 m・奥行 100 m でもある。数字の並びが桁区切りに似ているだけの、欄のそろった行は止めない。 */
    @Test
    fun aLongShapeWrittenInWholeMetresIsReadAsWritten() {
        for (tail in listOf("", ",", ",-", ",縦")) {
            val res = SketchText.parseToCsv("三角,1,3,4,5,-,-\n四角,2,3,100,3,1,B,左$tail")
            assertEquals(emptyList(), res.issues, tail)
            assertEquals(306.0, res.totalArea, 0.01, tail)
        }
        val tri = SketchText.parseToCsv("三角,1,3,100,100,-,-")
        assertEquals(emptyList(), tri.issues)
        assertEquals(149.98, tri.totalArea, 0.01)
    }

    /** 幅の行が図形より後に来ても、コードブロックが分かれていても、落とさず同じ図になる。 */
    @Test
    fun theOrderAndTheNumberOfBlocksDoNotLoseRows() {
        val widths = "幅,No.0,3,3\n幅,No.1,3,3"
        val shapes = "三角,1,3,4,5,幅,-,-\n四角,2,4,6,4,1,B,-,縦"
        val want = SketchText.parseToCsv("$widths\n$shapes")
        assertTrue(want.canReplace, "${want.issues}")
        for (text in listOf(
            "$shapes\n$widths",
            "```\n$widths\n```\n補足です\n```\n$shapes\n```",
            "```\n$widths\n```\n```\n$shapes",
        )) {
            val got = SketchText.parseToCsv(text)
            assertEquals(want.csvText, got.csvText, text)
            assertEquals(emptyList(), got.issues, text)
        }
        // 同じ答えを 2 回書いてきたら、重ねずに止める
        assertFalse(SketchText.parseToCsv("```\n$widths\n```\n```\n$widths\n```").canReplace)
        // 使わなかった行があれば知らせる
        val outside = SketchText.parseToCsv("$shapes\n```\n$widths\n```")
        assertTrue(outside.warnings.any { "囲みの外" in it.message }, "${outside.issues}")
        val single = SketchText.parseToCsv("幅,No.0,3,3\n三角,1,3,4,5,-,-,-")
        assertTrue(single.warnings.any { "幅が 1 行" in it.message }, "${single.issues}")
    }

    /** 読めなかった理由だけの答えも、AI の答えとして見せる。指示文を貼っただけの時は違う。 */
    @Test
    fun anAnswerOfOnlyUnknownsShowsTheReasons() {
        assertTrue(SketchText.looksLikeAnswer("不明,手書きがかすれて読めません"))
        assertFalse(SketchText.looksLikeAnswer("不明,"))
        assertFalse(SketchText.looksLikeAnswer(SketchText.PROMPT_JA))
        val res = SketchText.parseToCsv("不明,手書きがかすれて読めません")
        assertFalse(res.canReplace)
        assertEquals("手書きがかすれて読めません", res.warnings.single().message)
    }

    /** 囲みの印と同じ行に答えが書いてあっても、印だけを外して読む。閉じた後の文は読まない。 */
    @Test
    fun rowsOnTheSameLineAsAFenceAreRead() {
        val widths = "幅,No.0,3,3\n幅,No.1,3,3"
        val shapes = "三角,1,3,4,5,幅,-,-\n四角,2,4,6,4,1,B,-,縦"
        val note = "不明,2 の辺が薄い"
        val opens = listOf("```\n", "```", "``` ", "```csv\n", "```csv ", "```csv", "```ＣＳＶ　", "```- ", "```csv 1. ")
        val closes = listOf("\n```", "```", " ```", "\n```\n以上です。", "```\n以上です。", "\n```以上です。")
        val splits = mapOf(
            "1 つ" to listOf("$widths\n$shapes\n$note"),
            "図形が先" to listOf("$shapes\n$widths\n$note"),
            "2 つ" to listOf(widths, "$shapes\n$note"),
            "不明が先頭" to listOf("$note\n$widths", shapes),
            "1 行ずつ" to "$widths\n$shapes\n$note".lines(),
        )
        val want = SketchText.parseToCsv("$widths\n$shapes\n$note")
        assertTrue(want.canReplace, "${want.issues}")
        val failed = mutableListOf<String>()
        fun check(name: String, text: String) {
            val got = SketchText.parseToCsv(text)
            if (got.csvText != want.csvText || got.issues.map { it.message } != want.issues.map { it.message }) failed += name
        }
        for ((n, blocks) in splits) for (open in opens) for (close in closes) for (between in listOf("\n", "\n次です\n")) {
            check("$n [$open] [$close] [$between]".replace("\n", "/"), blocks.joinToString(between) { open + it + close })
        }
        for (open in opens) for ((n, blocks) in splits) {
            check("閉じ忘れ $n [$open]".replace("\n", "/"), blocks.dropLast(1).joinToString("") { "$open$it\n```\n" } + open + blocks.last())
        }
        check("行頭にだけ印", "$widths\n$shapes\n$note".lines().joinToString("\n") { "```$it" })
        assertEquals(emptyList(), failed, "${failed.size} 件")
    }

    /** 印と同じ行の答えが読めない時は、元の文の行番号で止める。 */
    @Test
    fun aBadRowOnAFenceLineIsReportedWithItsLineNumber() {
        for ((text, line) in listOf(
            "結果です\n```幅,No.0,読めない,3\n幅,No.1,3,3\n```" to 2,
            "結果です\n```csv 三角,1,3,x,5,-,-,-```" to 2,
            "```\n三角,1,3,4,5,-,-,-\n三角,2,4,x,5,1,B,-```\n以上です。" to 3,
        )) {
            assertEquals(listOf(line), SketchText.parseToCsv(text).errors.map { it.lineNumber }, text)
        }
        assertTrue(SketchText.looksLikeAnswer("```csv 三角,1,3,4,5,-,-,-```"))
        // 指示文ごと貼っても、文の途中の ``` は印とみなさない
        val answer = "三角,1,3,4,5,-,-,-"
        val withPrompt = SketchText.parseToCsv("${SketchText.PROMPT_JA}\n```$answer```")
        assertEquals(SketchText.parseToCsv(answer).csvText, withPrompt.csvText, "${withPrompt.issues}")
    }

    // ---- 1 枚の紙に、つながっていない図が 2 つ以上 ----

    /** 図の種類の全組 × 書き方。どう書いても、それぞれを 1 つずつ書いた時と同じ図になる。 */
    @Test
    fun separateFiguresAreReadAsIfEachWereAlone() {
        val kinds = mapOf(
            "幅" to "幅,No.0,3,3\n幅,No.1,3,3",
            "幅と先の図形" to "幅,No.0,3,3\n幅,No.1,3,3\n三角,1,3,4,5,幅,-,-\n四角,2,4,6,4,1,B,-,縦",
            "三角" to "三角,1,6,5,4,-,-,-\n三角,2,5,4,3,1,B,-",
            "四角" to "四角,1,3,10,3,-,-,-,縦\n三角,2,3,4,5,1,D,-",
        )
        val styles = mapOf<String, (List<String>) -> String>(
            "図の行" to { it.withIndex().joinToString("\n") { (i, f) -> "図,${i + 1},路線$i\n$f" } },
            "囲みの中" to { "```\n" + it.withIndex().joinToString("\n") { (i, f) -> "図,${i + 1},路線$i\n$f" } + "\n```" },
            "図ごとの囲み" to { it.withIndex().joinToString("\n次の図\n") { (i, f) -> "```\n図,${i + 1},路線$i\n$f\n```" } },
            "印と同じ行" to { it.withIndex().joinToString("\n") { (i, f) -> "```図,${i + 1},路線$i\n$f```" } },
            "箇条書き・全角" to { it.withIndex().joinToString("\n") { (i, f) -> "- 図，${i + 1}，路線$i\n$f" } },
        )
        for ((s, style) in styles) for ((an, a) in kinds) for ((bn, b) in kinds) for ((cn, c) in kinds) {
            val got = SketchText.parseFigures(style(listOf(a, b, c)))
            assertEquals(listOf("路線0", "路線1", "路線2"), got.map { it.name }, "$s $an $bn $cn")
            assertEquals(listOf(1, 2, 3), got.map { it.no })
            for ((i, f) in listOf(a, b, c).withIndex()) {
                assertEquals(emptyList(), got[i].result.issues, "$s $an $bn $cn")
                assertEquals(SketchText.parseToCsv(f, routeName = "路線$i").csvText, got[i].result.csvText, "$s $an $bn $cn")
            }
        }
    }

    /** 区切りの行が無くても、親の無い図形が 2 つ目に出たら別の図。重ねて描かない。 */
    @Test
    fun aSecondShapeWithoutAParentIsAnotherFigure() {
        fun areas(text: String) = SketchText.parseFigures(text).map { it.result.totalArea.let { a -> kotlin.math.round(a * 100) / 100 } to it.result.canReplace }
        val t1 = "三角,1,6,5,4,-,-,-"
        assertEquals(listOf(15.92 to true, 6.0 to true), areas("$t1\n三角,2,5,4,3,1,B,-\n三角,3,3,4,5,-,-,-"))
        // 番号が図ごとに 1 からでも、子は近い方の親につながる
        assertEquals(listOf(9.92 to true, 12.0 to true), areas("$t1\n三角,1,3,4,5,-,-,-\n三角,2,5,4,3,1,C,-"))
        // 前の図の続きが後から来ても、その図に入る
        assertEquals(listOf(15.92 to true, 6.0 to true), areas("$t1\n三角,3,3,4,5,-,-,-\n三角,2,5,4,3,1,B,-"))
        assertEquals(listOf(60.0 to true, 40.0 to true), areas("幅,No.0,3,3\n幅,No.1,3,3\n四角,1,5,8,5,-,-,-,縦"))
        assertEquals(listOf(60.0 to true, 40.0 to true), areas("四角,1,5,8,5,-,-,-,縦\n幅,No.0,3,3\n幅,No.1,3,3"))
        // 幅 1 行だけでは図にならない
        assertEquals(listOf(9.92 to true), areas("幅,No.0,3,3\n$t1"))
        assertEquals(1, SketchText.parseFigures("").size)
    }

    /** 1 つの図の誤りや不明は、ほかの図を止めない。 */
    @Test
    fun aProblemStopsOnlyItsOwnFigure() {
        val got = SketchText.parseFigures("図,1,-\n三角,1,3,4,5,-,-,-\n図,2\n三角,1,3,x,5,-,-,-\n不明,辺が薄い\n図,3,\n三角,1,3,4,5,-,-,-")
        assertEquals(listOf(true, false, true), got.map { it.result.canReplace })
        assertEquals(listOf(0, 2, 0), got.map { it.result.issues.size })
        assertEquals(listOf("", "", ""), got.map { it.name })
        // 親は同じ図の中だけ
        assertFalse(SketchText.parseFigures("図,1\n三角,1,3,4,5,-,-,-\n図,2\n三角,2,4,5,3,1,B,-")[1].result.canReplace)
    }

    /** 2026-12-25 に実機の Gemini が、離れた四角が 4 つある展開図を読んだ答え (不明の文は短くした)。 */
    @Test
    fun fourSeparateRectanglesReadByGemini() {
        val got = SketchText.parseFigures("""
            ```
            図,1,①
            四角,1,1.00,43.00,1.00,,,,縦
            図,2,②
            四角,1,3.70,2.00,3.70,,,,縦
            図,3,③
            四角,1,2.40,1.00,2.40,,,,縦
            図,4,④
            四角,1,2.40,1.00,2.40,,,,縦
            不明,測点の記載がないため4つの図に分けました。
            不明,向かい側に寸法表記がなく、長方形と解釈しました。
            ```
        """.trimIndent(), routeName = "今の路線")
        assertEquals(listOf("43.0", "7.4", "2.4", "2.4"), got.map { "${kotlin.math.round(it.result.totalArea * 100) / 100}" })
        assertEquals(listOf("①", "②", "③", "④"), got.map { it.name })
        assertEquals(listOf("今の路線1", "今の路線2", "今の路線3", "今の路線4"), got.map { it.routeName })
        for (f in got) {
            assertTrue(f.result.canReplace)
            assertEquals(2, f.result.warnings.size, "最後の不明はどの図にも出す")
            assertTrue("rosenname, ${f.routeName}\n" in f.result.csvText)
        }
    }

    /**
     * 親の無い四角を「横」で書いた答え (同じ写真の 2 回目の答えがこの形)。幅と延長を入れ替えても、
     * 先に付いた図形ごと、絵の形は「縦」のまま読んだ時と同じ。
     */
    @Test
    fun aSidewaysRectangleWithoutAParentIsTurnedWithItsChildren() {
        fun sides(csv: String) = CsvCodec.buildAll(CsvCodec.parse(csv)).get(1).let { it as com.jpaver.trianglelist.editmodel.Rectangle }
        // 向きに依らない比べ方: 全部の頂点どうしの距離
        fun shape(csv: String) = shapes(csv).flatten().let { p ->
            p.flatMap { a -> p.map { b -> kotlin.math.round(hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()) * 100) / 100 } }.sorted()
        }
        val children = mapOf("B" to "三角,2,1,1.2,0.8,1,B,-", "C" to "三角,3,1,0.9,1.3,1,C,-", "D" to "三角,4,30,20,25,1,D,左")
        for (mask in 0..7) {
            val used = children.entries.filterIndexed { i, _ -> mask shr i and 1 == 1 }
            fun read(way: String) = SketchText.parseToCsv((listOf("四角,1,43,1,43,-,-,-,$way") + used.map { it.value }).joinToString("\n"))
            val name = used.joinToString { it.key }
            val got = read("横")
            assertEquals(emptyList(), got.issues, name)
            assertEquals(read("縦").totalArea, got.totalArea, 0.01, name)
            assertEquals(shape(read("縦").csvText), shape(got.csvText), name)
            // 両脇に図形がある時だけは、起点にできる端が無いので書いてあるまま
            val both = used.map { it.key }.containsAll(listOf("B", "C"))
            assertEquals(if (both) 43.0 to 1.0 else 1.0 to 43.0, sides(got.csvText).let { it.widthA to it.height }, name)
        }
    }

    /** 同じ路線名の図が並んだら番号で区別する。1 つだけの時や、AI が番号を付けてきた時はそのまま。 */
    @Test
    fun figuresWithTheSameNameAreNumbered() {
        fun routes(vararg names: String, current: String = "今") = SketchText.parseFigures(
            names.withIndex().joinToString("\n") { (i, n) -> "図,${i + 1},$n\n三角,1,3,4,5,-,-,-" }, routeName = current).map { it.routeName }
        for ((names, want) in listOf(
            listOf("中央橋", "中央橋", "中央橋") to listOf("中央橋1", "中央橋2", "中央橋3"),
            listOf("中央橋1", "中央橋2") to listOf("中央橋1", "中央橋2"),
            listOf("中央橋 ①", "中央橋 ②") to listOf("中央橋 ①", "中央橋 ②"),
            listOf("本線", "支線", "本線") to listOf("本線1", "支線", "本線2"),
            listOf("市道5", "市道5") to listOf("市道5-1", "市道5-2"),
            listOf("①", "③", "No.12") to listOf("今1", "今3", "今12"),
            listOf("②", "②") to listOf("今1", "今2"),
            listOf("-", "③") to listOf("今1", "今2"),
            listOf("-", "本線") to listOf("", "本線"),
            listOf("本線") to listOf("本線"),
            listOf("①") to listOf(""),
            listOf("中央1", "中央", "中央") to listOf("中央1", "中央2", "中央3"),
            listOf("中央", "中央", "中央1") to listOf("中央2", "中央3", "中央1"),
        )) assertEquals(want, routes(*names.toTypedArray()), "$names")
        assertEquals(listOf("", ""), routes("-", "-", current = ""))
        assertEquals(listOf("路線5-1", "路線5-2"), routes("-", "-", current = "路線5"))
    }

    /** 2026-12-25 に実機の Gemini が、幅の違う 2 つの四角が片側でそろう展開図を読んだ答え。名前の行は後から足した。 */
    @Test
    fun aStepAlignedOnOneSideReadByGemini() {
        val got = SketchText.parseFigures("""
            図,1,中央橋
            四角,1,1.00,9.00,1.00,,,,縦
            四角,2,3.20,5.50,3.20,1,D,左,縦
        """.trimIndent(), routeName = "今の路線").single()
        assertEquals("中央橋", got.routeName, "図が 1 つなら番号は付けない")
        assertEquals(emptyList(), got.result.issues)
        assertEquals(26.6, got.result.totalArea, 0.001)
        // 左の端は 14.5m の一直線、右は 2.2m の段
        val points = shapes(got.result.csvText).flatten()
        val distances = points.flatMap { a -> points.map { b -> hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()) } }
        for (want in listOf(14.5, 2.2, hypot(14.5, 3.2))) assertTrue(distances.any { kotlin.math.abs(it - want) < 0.01 }, "$want")
        assertEquals(hypot(14.5, 3.2), distances.max(), 0.01)
    }

    /** 名前と不明の文は書いてあるまま。数字の欄だけ、全角や長音の「ー」を数字用に直す。 */
    @Test
    fun namesKeepTheirLetters() {
        for (name in listOf("センター通り", "Ａ路線", "中央　通り", "ローズ, バイパス", "一-二号線")) {
            assertEquals(name, SketchText.parseFigures("図,1,$name\n三角,1,3,4,5,-,-,-").single().routeName)
            assertEquals(name, SketchText.parseFigures("```図，１，$name\n三角,1,3,4,5,ー,ー,ー```").single().routeName)
        }
        for (none in listOf("-", "ー", "なし", "", "，")) assertEquals("", SketchText.parseFigures("図,1,$none\n三角,1,3,4,5,-,-,-").single().routeName)
        assertEquals("センターのBが読めない、要確認", SketchText.parseToCsv("三角,1,3,4,5,-,-,-\n不明,センターのBが読めない、要確認").warnings.single().message)
    }

    @Test
    fun notANumberIsAnError() {
        for (bad in listOf("NaN", "Infinity")) for (line in listOf("三角,1,3,4,$bad,-,-,-", "四角,1,3,$bad,3,-,-,-,縦", "四角,1,$bad,3,$bad,-,-,-,横"))
            assertTrue(!SketchText.parseToCsv(line).canReplace, line)
        assertTrue(!SketchText.parseToCsv("幅,No.0,3,3\n幅,No.1,NaN,3").canReplace)
    }

    @Test
    fun aNumberIsNotARouteName() {
        for (n in listOf("①", "2", "（3）", "No.4", "図5", "⑳", "")) assertEquals("", SketchText.routeNameOf(n), n)
        for (n in listOf("本線", "1号線", "中央橋 ①", "A", "北側（2）")) assertEquals(n, SketchText.routeNameOf(n))
    }

    /** 離れた図を続けて書かれると、間も道になって面積が増える。黙って通さない。 */
    @Test
    fun aWideGapBetweenStationsIsReported() {
        for ((next, warned) in listOf("No.2" to false, "No.2+19" to false, "No.3" to true, "No.5" to true)) {
            val res = SketchText.parseToCsv("幅,No.0,3,3\n幅,No.1,3,3\n幅,$next,5,5")
            assertEquals(warned, res.warnings.any { "つないでいます" in it.message }, next)
            assertTrue(res.canReplace)
        }
    }

    @Test
    fun thePromptExplainsHowToSeparateFigures() {
        assertTrue("`図,<番号>," in SketchText.PROMPT_JA)
        assertFalse(SketchText.looksLikeAnswer(SketchText.PROMPT_JA))
    }
}
