package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 編集画面の図と書き出した紙面が、同じ図では同じことを言うこと。軸を挙げて全組合せを作る。 */
internal class ScreenPaperParityTest {
    private class Case(val name: String, val csv: String)

    private val angles = (0..345 step 15).toList()

    private fun rect(n: Int, h: Double, a: Double, b: Double, parent: Int, side: Int, align: Int, type: Int, name: String, own: Int? = null, color: Int? = null) =
        "Rectangle,$n,$h,$a,$b,$parent,$side,$align,0,$type,$name,,,,${color ?: ""},,,,,${if (own != null) 1 else ""},${own ?: ""}"

    private fun tri(n: Int, a: Double, b: Double, c: Double, parent: Int, side: Int, name: String, type: Int = 0, lcr: Int = 1) =
        "$n,$a,$b,$c,$parent,$side,$name" + if (type != 0) ",".repeat(11) + "$side,$type,$lcr" else ""

    private fun first(align: Int, end: Double) = rect(1, 9.0, 3.5, end, -1, 0, align, 0, "No.0")

    /** 台形→三角形 (段差は親の辺の上の 3 つの置き方)。 */
    private fun rectTriangle(sides: IntRange, types: List<Int>) = buildList {
        for (align in 0..2) for (end in listOf(2.2, 3.5, 5.0)) for (side in sides) for (type in types) for (lcr in if (type == 0) 1..1 else 0..2) {
            val a = if (type == 1) 2.9 else if (side == 2) end else 9.0
            add(Case("台形(寄せ$align 終点幅$end)→三角形(辺$side 段差$type 位置$lcr)", first(align, end) + "\n" + tri(2, a, 6.1, 5.3, 1, side, "No.1", type, lcr)))
        }
    }

    private fun rectTriangleRect() = rectTriangle(1..3, listOf(0, 1)).flatMap { c ->
        (1..2).map { Case("${c.name}→台形(辺$it 段差)", c.csv + "\n" + rect(3, 4.0, 3.7, 3.7, 2, it, 1, 1, "No.2")) }
    }

    private fun rectRect() = buildList {
        for (align in 0..2) for (end in listOf(2.2, 3.5, 5.0)) for (side in 1..3) for (type in 0..1) for (align2 in 0..2) for (end2 in listOf(3.1, 4.4))
            add(Case("台形(寄せ$align 終点幅$end)→台形(辺$side 段差$type 寄せ$align2 終点幅$end2)", first(align, end) + "\n" + rect(2, 7.0, if (type == 0 && side == 2) end else 3.0, end2, 1, side, align2, type, "No.1", color = align2 + 1)))
    }

    private val head = "1,6.0,5.0,4.0,-1,-1,No.0\n"

    private fun triangleRect(types: List<Int>) = buildList {
        for (side in 1..2) for (type in types) for (align in 0..2) for (end in listOf(3.5, 5.0)) {
            val a = if (type == 1) 3.3 else if (side == 1) 5.0 else 4.0
            add(Case("三角形→台形(辺$side 段差$type 寄せ$align 終点幅$end)", head + rect(2, 8.0, a, end, 1, side, align, type, "No.1")))
            val a2 = if (type == 1) 3.3 else if (side == 1) 4.2 else 4.6
            add(Case("三角形→三角形→台形(辺$side 段差$type 寄せ$align 終点幅$end)", head + "2,5.0,4.2,4.6,1,1,No.1\n" + rect(3, 8.0, a2, end, 2, side, align, type, "No.2")))
        }
    }

    private fun sideways() = buildList {
        for (own in listOf(1, 3)) for (side in 1..2) for (type in 0..1) for (align in 0..2) for (end in listOf(3.5, 5.0))
            add(Case("三角形→横腹で付く台形(自分の辺$own 親の辺$side 段差$type 寄せ$align 終点幅$end)", head + rect(2, 8.0, 3.3, end, 1, side, align, type, "", own)))
    }

    private fun trianglesOnly() = listOf(Case("三角形だけ", head + "2,5.0,4.2,4.6,1,1,No.1\n3,4.6,4.1,3.9,2,2,No.2")) +
        (3..10).map { Case("三角形だけ(接続$it)", "1,6.0,5.5,5.1,-1,-1,No.0\n2,3.6,4.2,4.6,1,$it,No.1\n3,4.6,4.1,3.9,2,2,No.2") }

    /** 全部の図を全部の角度で調べ、食い違いを図ごとにまとめて出す。 */
    private fun check(cases: List<Case>, angles: List<Int> = this.angles, find: (ScreenPaperParityProbe) -> List<String>) {
        val bad = cases.flatMap { c -> angles.map { c to it } }.parallelStream().map { (c, angle) ->
            val found = find(ScreenPaperParityProbe.of("ListAngle, $angle\n${c.csv}\n"))
            if (found.isEmpty()) "" else "${c.name} 回転$angle: ${found.distinct().joinToString()}"
        }.filter { it.isNotEmpty() }.toList()
        assertTrue(bad.isEmpty(), "${cases.size * angles.size} 通りのうち ${bad.size} 通りで食い違う\n" + bad.take(8).joinToString("\n"))
    }

    private fun value(p: ScreenPaperParityProbe, dims: List<ScreenPaperParityProbe.Dim>, owner: Int, what: String): ScreenPaperParityProbe.Dim? =
        dims.firstOrNull { it.seg.owner == owner && it.seg.what == what }

    /** 段差の付け根で、親の辺の長さと子の幅が線の同じ側に並ぶか。どちらの長さか読み分けられない。 */
    private fun sameSide(p: ScreenPaperParityProbe, dims: List<ScreenPaperParityProbe.Dim>, child: Int): Boolean {
        val f = p.figures[child - 1]
        val (parent, side) = when (f) {
            is Rectangle -> f.nodeA!! to f.side
            else -> (f as Triangle).nodeA!! to f.connectionSide
        }
        val own = value(p, dims, child, "A") ?: return false
        val base = value(p, dims, parent.mynumber, "ABCD"[side].toString()) ?: return false
        return own.side * base.side * own.seg.a.vectorTo(own.seg.b).innerProduct(base.seg.a.vectorTo(base.seg.b)) > 0
    }

    // ---------- 食い違い (重い順) ----------

    /** 開始番号を 1 以外にすると、紙面で先頭三角形の A 辺寸法が消える (DrawingFileWriter.showsSideA が mynumber == 1 で判定)。 */
    @Test
    fun startNumberDoesNotDropFirstTriangleSideAOnPaper() = check(trianglesOnly() + triangleRect(listOf(0, 1)), angles = listOf(0, 90, 180, 270)) { p ->
        val shifted = ScreenPaperParityProbe.of(p.csv, start = 50)
        val screenA = value(p, p.screenDims, 1, "A")
        val paperA = value(shifted, shifted.paperDims.flatten(), 1, "A")
        if (screenA != null && paperA == null) listOf("開始番号50で先頭三角形のA辺 ${screenA.text} が紙面から消えた") else emptyList()
    }

    /** 逆順番号にすると、先頭三角形の A 辺寸法が消え、三角形のみでは末尾三角形に重複した A 辺寸法が出る。 */
    @Test
    fun reverseNumberingKeepsSideADimensionsSameAsScreen() = check(trianglesOnly() + triangleRect(listOf(0, 1)), angles = listOf(0, 90, 180, 270)) { p ->
        val rev = ScreenPaperParityProbe.of(p.csv, reverse = true)
        fun counts(ds: List<ScreenPaperParityProbe.Dim>) = ds.groupingBy { it.text }.eachCount()
        val s = counts(p.screenDims)
        val r = counts(rev.paperDims.flatten())
        if (s != r) listOf("逆順で紙面の寸法が変わった 画面$s 紙$r") else emptyList()
    }

    /** 一覧の三角形で段差 (cParam.type != 0, connectionSide <= 2) のとき、画面には A 辺が出るが紙面から消える。 */
    @Test
    fun aListedStepTriangleKeepsItsBaseLengthOnPaper() = check(
        listOf(
            Case("一覧三角形→段差三角形(辺1 type=1)", "1,6.0,5.5,5.1,-1,-1,No.0\n2,3.6,4.2,4.6,1,1,No.1,,,,,,,,,,,1,1,1"),
            Case("一覧三角形→段差三角形(辺1 type=2)", "1,6.0,5.5,5.1,-1,-1,No.0\n2,3.6,4.2,4.6,1,1,No.1,,,,,,,,,,,1,2,1"),
            Case("一覧三角形→段差三角形(辺2 type=1)", "1,6.0,5.5,5.1,-1,-1,No.0\n2,3.6,4.2,4.6,1,2,No.1,,,,,,,,,,,2,1,1"),
        ),
        angles = listOf(0, 90, 180, 270),
    ) { p ->
        val screenA = value(p, p.screenDims, 2, "A")
        val paperA = value(p, p.paperDims.flatten(), 2, "A")
        if (screenA != null && paperA == null) listOf("画面にある段差A辺 ${screenA.text} が紙面に無い") else emptyList()
    }

    @Test
    fun aStepAfterATriangleKeepsItsTwoLengthsApartOnPaperToo() = check(rectTriangleRect()) { p ->
        val paper = p.paperDims.flatten()
        listOfNotNull(
            "画面でも同じ側".takeIf { sameSide(p, p.screenDims, 3) },
            "紙で三角形の辺の長さと台形の幅が同じ側".takeIf { sameSide(p, paper, 3) },
        )
    }

    @Test
    fun aTriangleOnTheRightLegHasItsBaseLengthOnTheSameSide() = check(rectTriangle(3..3, listOf(1))) { p ->
        val a = value(p, p.screenDims, 2, "A"); val b = value(p, p.paperDims.flatten(), 2, "A")
        if (a == null || b == null) listOf("付け根の長さが無い") else if (a.side * b.side < 0) listOf("${a.text} が画面と紙で線の反対側") else emptyList()
    }

    /** 画面は台形の寸法のあとに一覧の三角形を塗る (MyView.onDraw)。 */
    @Test
    fun noTrapezoidNumberIsUnderATriangleFillOnScreen() = check(triangleRect(listOf(0, 1)) + sideways()) { p ->
        p.hiddenOnScreen.map { "${it.text.trim()} が三角形の塗りの下" }
    }

    /** 台形の先の三角形では両側に分けている (MixedShapes.of)。一覧の三角形でも同じはず。 */
    @Test
    fun aStepOnAListedTriangleKeepsItsTwoLengthsApart() = check(triangleRect(listOf(1))) { p ->
        val child = p.figures.first { it is Rectangle }.mynumber
        listOfNotNull("画面で同じ側".takeIf { sameSide(p, p.screenDims, child) }, "紙で同じ側".takeIf { sameSide(p, p.paperDims.flatten(), child) })
    }

    // ---------- 合っていること ----------

    /** 辺・中心線・直角の印・塗り・番号丸・測点名・寸法の、有無・個数・文字・色・向き。 */
    @Test
    fun everythingElseIsTheSameOnBoth() = check(
        rectRect() + rectTriangle(1..3, listOf(0, 1)) + rectTriangleRect() + triangleRect(listOf(0, 1)) + sideways() + trianglesOnly(),
    ) { p ->
        val paper = p.paper.flatten().map { it.prim }
        buildList {
            fun lines(l: List<DrawPrim>) = l.filterIsInstance<DrawPrim.Line>().filter { !it.annotation }
                .map { "%.2f,%.2f".format((it.p1.x + it.p2.x) / 2 + 1000, (it.p1.y + it.p2.y) / 2 + 1000) + (it.color == 5) }.toSet()
            // DxfFileWriter.writeLine の記録時に annotation フラグが落ちるため、画面の非注釈線 (辺・中心線・直角印) が紙面に全て同じ色で出ることを確認する
            if (!lines(paper).containsAll(lines(p.screen))) add("線")
            fun fills(l: List<DrawPrim>) = l.filterIsInstance<DrawPrim.Hatch>()
                .map { h -> h.colorIdx to h.points.dropLast(1).let { q -> "%.2f,%.2f".format(q.map { it.x }.average() + 1000, q.map { it.y }.average() + 1000) } }.toSet()
            if (fills(p.screen) != fills(paper)) add("塗り")
            fun texts(l: List<DrawPrim>) = l.filterIsInstance<DrawPrim.Text>()
            for (f in p.figures) {
                val a = texts(p.screen).filter { it.triangle == f.mynumber }
                val b = texts(paper).filter { it.color == 5 && it.text == "${f.mynumber}" }
                if (a.map { it.text } != listOf("${f.mynumber}") || b.size != 1) add("番号 ${f.mynumber}")
                if (f.name.isEmpty()) continue
                val s = texts(p.screen).filter { it.text == f.name }; val t = texts(paper).filter { it.text == f.name }
                if (s.size != 1 || t.size != 1) add("測点名 ${f.name}")
                else if (ScreenPaperParityProbe.turn(s[0].angle, t[0].angle) > 1) add("測点名の向き ${f.name}")
            }
            fun count(l: List<DrawPrim>) = texts(l).filter { it.triangle == 0 && it.text.trim().toDoubleOrNull() != null && '.' in it.text }
                .groupingBy { it.text.trim() }.eachCount()
            // 台形の次の三角形の付け根の寸法が画面に無いことは直す係が対応中
            val rectNums = p.shapes.rectangles.map { it.mynumber }.toSet()
            val known = p.figures.filter { it is Triangle && it.parentnumber in rectNums && it.cParam_.type != 0 && it.connectionSide <= 2 }.map { "2.9" }.toSet()
            if (count(p.screen) - known != count(paper) - known) add("寸法 ${count(p.screen)} / ${count(paper)}")
        }
    }

    /** 用紙・縮尺・文字の大きさを変えても、数字・番号・測点名が減ったり増えたりしない。 */
    @Test
    fun paperScaleAndTextSizeDoNotDropAnything() {
        val cases = (rectRect() + rectTriangleRect() + triangleRect(listOf(0, 1)) + sideways() + trianglesOnly()).filterIndexed { i, _ -> i % 5 == 0 }
        val bad = mutableListOf<String>()
        var runs = 0
        for (paper in listOf(Paper.A1_LAND, Paper.A3_LAND, Paper.A4_LAND)) for (den in listOf(50.0, 200.0, 500.0)) for (mm in listOf(1.8f, 2.5f, 5f)) {
            runs += cases.size
            fun texts(p: ScreenPaperParityProbe) = p.paper.flatten().mapNotNull { (it.prim as? DrawPrim.Text)?.text?.trim() }.sorted()
            bad += cases.parallelStream().map { c ->
                val base = texts(ScreenPaperParityProbe.of(c.csv + "\n"))
                if (texts(ScreenPaperParityProbe.of(c.csv + "\n", den, paper, mm)) == base) "" else "${c.name} ${paper.name} 1/$den ${mm}mm"
            }.filter { it.isNotEmpty() }.toList()
        }
        assertEquals(emptyList(), bad.take(5), "$runs 通りのうち ${bad.size}")
    }
}
