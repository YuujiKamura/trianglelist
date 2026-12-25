package com.jpaver.trianglelist.drawing

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.under
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.Charset
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 読む・計算する・書くが、今の CsvCodec と同じ図になり、読んで書いて読んでも同じ図面になる。 */
class DrawingSolveTest {
    /** 今のアプリと同じ手順で組んだ物。shapes は画面の番号の順。 */
    private class Direct(val shapes: List<CycleShape>, val deductions: DeductionList) {
        val figureArea = shapes.sumOf { it.getArea().toDouble() }
    }

    private fun direct(doc: CsvCodec.CsvDoc): Direct {
        val list = CsvCodec.build(doc)
        return Direct((list.trilist + MixedShapes.of(doc, list).all).sortedBy { it.mynumber }, CsvCodec.buildDeductions(doc))
    }

    private fun Drawing.solvedShapes() = solve(this).shapes.values.sortedBy { it.mynumber }

    private fun far(a: PointXY, b: PointXY) = !(abs(a.x - b.x) <= 0.001 && abs(a.y - b.y) <= 0.001)

    /** 動かしていない番号丸は、回した一覧では二重に回った位置にある (画面と図面は置き直してから使う) ので比べない。 */
    private fun difference(a: List<CycleShape>, b: List<CycleShape>, labels: Boolean = true): String? {
        if (a.size != b.size) return "図形の数 ${a.size} → ${b.size}"
        for ((s, t) in a.zip(b)) {
            val name = "${s.mynumber} 番 (${s::class.simpleName})"
            if (s::class != t::class || s.mynumber != t.mynumber) return "$name → ${t.mynumber} 番 ${t::class.simpleName}"
            if (s.vertices().zip(t.vertices()).any { (p, q) -> far(p, q) }) return "$name の角 ${s.vertices()} → ${t.vertices()}"
            if (abs(s.getArea() - t.getArea()) > 0.001) return "$name の面積 ${s.getArea()} → ${t.getArea()}"
            if (s.name != t.name || s.mycolor != t.mycolor) return "$name の名前か色"
            if (s.node.a?.mynumber != t.node.a?.mynumber) return "$name の親 ${s.node.a?.mynumber} → ${t.node.a?.mynumber}"
            if (s is Triangle && t is Triangle) {
                if (labels && (s.dim.horizontal != t.dim.horizontal || s.dim.vertical != t.dim.vertical || s.dim.flag.map { it.isMovedByUser } != t.dim.flag.map { it.isMovedByUser } ||
                    s.dim.flagS.isMovedByUser != t.dim.flagS.isMovedByUser || s.showsSideA != t.showsSideA)) return "$name の寸法の置き方 ${s.dim.horizontal} ${s.dim.vertical} → ${t.dim.horizontal} ${t.dim.vertical}"
                if (s.pointNumber.flag.isMovedByUser != t.pointNumber.flag.isMovedByUser || s.pointNumber.flag.isMovedByUser && far(s.pointnumber, t.pointnumber)) return "$name の番号丸 ${s.pointnumber} → ${t.pointnumber}"
            }
            if (s is Rectangle && t is Rectangle && (s.dimHorizontal != t.dimHorizontal || s.alignment != t.alignment || s.ownSide != t.ownSide || s.cParam_.lcr != t.cParam_.lcr && s.nodeA != null)) return "$name の寄せ"
        }
        return null
    }

    private fun turned(a: Double, b: Double) = abs(((a - b) % 360 + 540) % 360 - 180) > 0.001

    private fun difference(a: DeductionList, b: DeductionList): String? {
        if (a.size() != b.size()) return "控除の数 ${a.size()} → ${b.size()}"
        for (i in 1..a.size()) {
            val s = a.get(i)
            val t = b.get(i)
            if (far(s.point, t.point) || (abs(s.pointFlag.x - t.pointFlag.x) > 0.002 || abs(s.pointFlag.y - t.pointFlag.y) > 0.002)) return "控除 $i ${s.point} ${s.pointFlag} → ${t.point} ${t.pointFlag}"
            if (turned(s.shapeAngle, t.shapeAngle)) return "控除 $i の向き ${s.shapeAngle} → ${t.shapeAngle}"
            if (s.name != t.name || s.type != t.type || s.lengthX != t.lengthX || s.lengthY != t.lengthY || s.infoStr != t.infoStr) return "控除 $i $s → $t"
        }
        return null
    }

    /** 3 つの約束を全部確かめて、破れた物を返す。[numbers] = false は、番号が変わることが分かっている読み方。 */
    private fun problems(text: String, numbers: Boolean = true): List<String> = buildList {
        val doc = CsvCodec.parse(text)
        val was = direct(doc)
        val drawing = DrawingFile.read(doc)
        val solved = solve(drawing)
        // 一覧に入らなかった独立の三角形は、一覧に入って寸法の自動の置き方が付く
        val labels = Regex(",(99|88),1").find(text) == null
        if (numbers) difference(was.shapes, drawing.solvedShapes(), labels)?.let { add("計算: $it") }
        difference(was.deductions, solved.deductions)?.let { add("計算: $it") }

        val written = CsvCodec.parse(CsvCodec.serialize(DrawingFile.write(drawing)))
        val again = DrawingFile.read(written)
        if (again != drawing) add("読み直し: " + firstDifference(drawing, again))
        // 書き戻す長さも変わらない (0 の A だけは親の辺で埋める)
        fun lengths(d: CsvCodec.CsvDoc) = CsvCodec.figures(d).filter { it.drawn }.map { f -> (if (f.isRectangle) 2..4 else 1..3).map { f.row.chunks[it].toFloat() } }.sortedBy { "${it.drop(1)} ${it.first()}" }
        for ((a, b) in lengths(doc).zip(lengths(written))) if (a.zip(b).withIndex().any { (i, v) -> abs(v.first - v.second) > 1e-4f && !(i == 0 && v.first == 0f) }) add("長さ $a → $b")
        val now = direct(written)
        if (numbers) difference(was.shapes, now.shapes, labels)?.let { add("今の版で開く: $it") }
        difference(drawing.solvedShapes(), now.shapes)?.let { add("書いた物と計算: $it") }
        difference(was.deductions, now.deductions)?.let { add("今の版で開く: $it") }
        if (CsvCodec.serialize(DrawingFile.write(again)) != CsvCodec.serialize(DrawingFile.write(drawing))) add("2 度目に書くと違う")
        val seen = HashSet<ItemId>()
        for (f in drawing.figures) {
            if (f.joint != null && f.joint!!.parent !in seen) add("${f.id} の親が後ろ")
            seen += f.id
        }
    }

    private fun firstDifference(a: Drawing, b: Drawing): String =
        a.figures.zip(b.figures).firstOrNull { it.first != it.second }?.let { "${it.first} → ${it.second}" }
            ?: a.deductions.zip(b.deductions).firstOrNull { it.first != it.second }?.let { "${it.first} → ${it.second}" }
            ?: "${a.copy(figures = emptyList(), deductions = emptyList())} → ${b.copy(figures = emptyList(), deductions = emptyList())}"

    private fun files(): List<File> = listOf("src/desktopTest/resources/route-cases", "src/desktopTest/resources/mixed-cases", "../app/src/test/resources", "../samples")
        .flatMap { dir -> File(dir).listFiles()!!.filter { it.extension == "csv" }.sorted() }

    /** 実際の図面は Shift_JIS、見本の一部は UTF-8。 */
    private fun read(file: File): String = file.readBytes().let { bytes ->
        runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() }.getOrElse { String(bytes, Charset.forName("windows-31j")) }
    }

    @Test
    fun realDrawingsStayTheSame() {
        val bad = files().flatMap { f -> problems(read(f)).map { "${f.name}: $it" } }
        for (f in files()) DrawingFile.read(CsvCodec.parse(read(f))).figures.let { all ->
            println("${f.name} ${all.groupingBy { it.joint?.fit }.eachCount()} 使われない長さ ${all.mapNotNull { x -> (x.form as? Form.Shared)?.let { x.unread.filterKeys { k -> k in 1..3 }.values.firstOrNull() } }}")
        }
        assertTrue(files().size >= 15, "${files().size}")
        assertTrue(bad.isEmpty(), bad.joinToString("\n"))
    }

    /** 計算書 (XlsxWriter) の式を、表計算と同じ十進の四捨五入で解いたもの。 */
    private fun workbook(shapes: List<CycleShape>, deductions: DeductionList): Pair<BigDecimal, BigDecimal> {
        fun cell(v: Double) = Math.round(v * 100) * 0.01
        fun rounded(v: Double) = BigDecimal(v).round(java.math.MathContext(15)).setScale(2, RoundingMode.HALF_UP)
        val figures = shapes.sumOf { s ->
            if (s is Triangle) {
                val (a, b, c) = s.length.map { cell(it.toDouble()) }
                val h = 0.5 * (a + b + c)
                rounded(Math.sqrt(h * (h - a) * (h - b) * (h - c)))
            } else (s as Rectangle).let { rounded((cell(it.widthA) + cell(it.widthB)) * cell(it.height) / 2) }
        }
        val holes = deductions.dedlist_.sumOf {
            val x = cell(it.lengthX.toDouble())
            rounded(if (it.typenum == 0) x * cell(it.lengthY.toDouble()) else (x * 0.5) * (x * 0.5) * 3.14)
        }
        return figures to holes
    }

    @Test
    fun areasMatchTheWorkbookAndTheTitle() {
        val bad = mutableListOf<String>()
        for (f in files()) {
            val doc = CsvCodec.parse(read(f))
            val was = direct(doc)
            val solved = solve(DrawingFile.read(doc))
            val (figures, holes) = workbook(was.shapes, was.deductions)
            if (abs(figures.toDouble() - solved.figureArea) > 1e-6 || abs(holes.toDouble() - solved.deductionArea) > 1e-6) bad += "${f.name} 計算書 $figures $holes → ${solved.figureArea} ${solved.deductionArea}"
            // 題名: MainActivity.setTitles と同じ足し方
            val list = CsvCodec.build(doc)
            val title = Math.round((list.getArea() + MixedShapes.of(doc, list).area() - was.deductions.getArea()) * 100f) / 100.0
            if (abs(title - solved.area) > 0.006) println("題名との差 ${f.name}: 題名 $title 計算書 ${solved.area}")
        }
        assertTrue(bad.isEmpty(), bad.joinToString("\n"))
    }

    /** 公開済みの 7.98 で開いた時の面積。case2 は 7.98 の題名が控除を引き忘れていたので計算書の方。 */
    @Test
    fun releasedAreasStayTheSame() {
        val released = File("../app/src/test/resources/stable-drawings").takeIf { it.isDirectory }
            ?: File(System.getProperty("user.home"), "tl-wt-cartridge/app/src/test/resources/stable-drawings").takeIf { it.isDirectory }
        if (released == null) return println("stable-drawings が無いので飛ばした")
        for (n in 1..5) {
            val rows = File(released, "case$n.tsv").readLines().map { it.split("\t") }
            val solved = solve(DrawingFile.read(CsvCodec.parse(read(File("src/desktopTest/resources/route-cases/case$n.csv")))))
            println("case$n 7.98 題名 ${rows[0][1]} 計算書 ${rows[0][2]} 今 ${solved.area}")
            assertEquals(rows[0][2].toDouble(), solved.area, 0.011, "case$n")
            val o = solved.triangles.getBy(1).point[0]
            for ((name, x, y) in rows.drop(1)) {
                val at = if (name.startsWith("控除")) solved.deductions.get(name.drop(2).toInt()).point.let { PointXY(it.x, -it.y) }
                else name.drop(3).split("-").let { (t, i) -> solved.triangles.getBy(t.toInt()).vertices()[i.toInt()] }
                assertTrue(abs(at.x - o.x - x.toDouble()) < 0.02 && abs(at.y - o.y - y.toDouble()) < 0.02, "case$n $name $x $y → ${at.x - o.x} ${at.y - o.y}")
            }
        }
    }

    // ---------- 総当たり ----------

    private val listAngles = listOf(null, 0f, 37.5f, -436.37372f)
    private val parents = mapOf(
        "三角形" to "1,6.0,5.0,4.0,-1,-1",
        "台形" to "Rectangle,1,5.0,6.0,4.0,-1,0,1,0,0",
        "三角形の先の三角形" to "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,3.0,1,1",
        "台形の先の三角形" to "Rectangle,1,5.0,6.0,4.0,-1,0,1,0,0\n2,4.0,5.0,3.0,1,2",
        "台形の先の台形" to "Rectangle,1,5.0,6.0,4.0,-1,0,1,0,0\nRectangle,2,3.0,4.0,5.0,1,2,2,1,0",
    )
    private fun tail(angle: Float?) = (angle?.let { "ListAngle, $it\n" } ?: "") + "ListScale, 1.0\nTextSize, 25.0\nメモ,そのまま\n"

    private fun check(cases: Sequence<Pair<String, String>>, numbers: Boolean = true) {
        val bad = mutableListOf<String>()
        var count = 0
        for ((name, csv) in cases) {
            count++
            val found = runCatching { problems(csv, numbers) }.getOrElse { listOf("例外 $it ${it.stackTrace.take(3)}") }
            if (found.isNotEmpty()) bad += "$name: ${found.joinToString(" / ")}"
        }
        println("$count 通り")
        assertTrue(bad.isEmpty(), "${bad.size}/$count\n" + bad.take(12).joinToString("\n"))
    }

    /** 親 × 辺 × つなぎ方 × 寄せ × 列の形 (短い・完全) × 図面の向き × 個別の向き × 先につながる図形。 */
    @Test
    fun everyWayToAttachATriangle() = check(sequence {
        for ((name, rows) in parents) {
            val n = rows.lines().size
            val onRectangle = rows.lines().last().startsWith("Rectangle")
            val edge = solveEdges(rows)
            for (side in 1..(if (onRectangle) 3 else 2)) for (fit in 0..2) for (place in 0..2) for (full in listOf(false, true)) for (angle in listAngles) for (extra in listOf(null, 0f, 25f)) for (child in listOf(false, true)) {
                if (!full && (extra != null || (onRectangle && fit != 0) || (fit == 0 && place != 2) || (fit == 2 && place != 2))) continue
                val a = if (fit == 0) edge(side) else 2.5f
                val code = if (onRectangle) side else if (fit == 0) side else if (fit == 2) side + 8 else mapOf(2 to 3, 0 to 4, 1 to 7).getValue(place).let { if (side == 1) it else if (it == 7) 8 else it + 2 }
                val local = extra?.let { (angle ?: 0f) - 180 + it }
                val row = if (!full) "${n + 1},$a,$a,$a,$n,$code" else
                    "${n + 1},$a,$a,$a,$n,$code,No.1,1.5,-2.5,${place == 1},2,0,1,2,3,1,3,$side,$fit,$place,true,false,0,0,0,${local ?: ""},1,true,予備"
                val more = if (child) "\n${n + 2},$a,2.0,$a,${n + 1},1" else ""
                yield("$name 辺$side つなぎ$fit 寄せ$place 完全$full 向き$angle 個別$extra 先$child" to "$rows\n$row$more\n" + tail(angle))
            }
        }
    })

    private fun solveEdges(rows: String): (Int) -> Float {
        val shape = direct(CsvCodec.parse(rows)).shapes.let { all -> all.first { s -> all.none { it.node.a === s } } }
        return { side -> if (shape is Triangle) shape.length[side] else shape.getLine(side).length.toFloat() }
    }

    /** 親 × 辺 × つなぎ方 × 上底の寄せ × 親の辺への寄せ × 自分の辺 × 向き × 先の三角形。 */
    @Test
    fun everyWayToAttachATrapezoid() = check(sequence {
        for ((name, rows) in parents) {
            val n = rows.lines().size
            for (side in 1..(if (rows.lines().last().startsWith("Rectangle")) 3 else 2)) for (fit in 0..2) for (align in 0..2) for (place in listOf(null, 0, 1, 2)) for (own in listOf(0, 1, 3)) for (angle in listAngles) for (child in listOf(false, true)) {
                val row = "Rectangle,${n + 1},3.0,2.0,2.4,$n,$side,$align,0,$fit,No.2,,,,3,,,,,${place ?: ""},${if (own == 0) "" else own},,,,,,2,false"
                val more = if (child) "\n${n + 2},2.4,2.0,2.0,${n + 1},2" else ""
                yield("$name 辺$side つなぎ$fit 上底$align 寄せ$place 自分$own 向き$angle 先$child" to "$rows\n$row$more\n" + tail(angle))
            }
        }
    })

    /** 離した三角形を個別に回した図面。先の図形は付いていき、離した先は自分の向きを持つ。 */
    @Test
    fun turnedPiecesKeepTheirOwnAngle() = check(sequence {
        for (angle in listAngles) for (first in listOf(null, 0f, 30f)) for (second in listOf(null, 0f, -200f)) for (third in listOf(1, 9)) for (last in listOf(null, 12f)) {
            fun local(v: Float?) = v?.let { "${(angle ?: 0f) - 180 + it}" } ?: ""
            fun row(n: Int, lengths: String, parent: Int, code: Int, turn: Float?) = "$n,$lengths,$parent,$code,,0,0,false,4,0,0,0,1,1,1,,,,false,false,0,0,0,${local(turn)}"
            yield("向き$angle $first $second $third $last" to listOf(
                row(1, "6.0,5.0,4.0", -1, -1, first), row(2, "5.0,4.0,3.0", 1, 9, second), row(3, "4.0,3.0,3.0", 2, third, last), row(4, "3.0,3.0,3.0", 3, 2, null),
                "Rectangle,5,2.0,3.0,3.0,3,1,1,0,0,",
            ).joinToString("\n") + "\n" + tail(angle))
        }
    })

    /** 使えない行 (長さが読めない・0・閉じない・親が使えない・知らない接続) が、どこにあっても番号と位置と中身が残る。 */
    @Test
    fun unusableRowsStayWhereTheyAre() = check(sequence {
        val broken = mapOf(
            "読めない" to { n: Int, p: Int -> "$n,x,5.0,4.0,$p,1,名前,,メモ" }, "0" to { n, p -> "$n,3.0,0,4.0,$p,2" }, "閉じない" to { n, p -> "$n,1.0,1.0,9.0,$p,1" },
            "知らない接続" to { n, p -> "$n,5.0,5.0,4.0,$p,77" }, "台形" to { n, p -> "Rectangle,$n,0,5.0,4.0,$p,1,1" }, "親が無い" to { n, _ -> "$n,1.0,1.0,9.0,88,1" },
        )
        for ((kind, make) in broken) for (at in 1..4) for (rect in listOf(false, true)) for (childOfBroken in listOf(false, true)) for (angle in listAngles) {
            val good = mutableListOf("6.0,5.0,4.0", "5.0,4.0,3.0", "4.0,3.0,3.0")
            val rows = mutableListOf<String>()
            var last = -1
            for (n in 1..4) {
                if (n == at) { rows += make(n, if (last < 0) -1 else last); continue }
                rows += "$n,${good.removeAt(0)},$last,1"
                last = n
            }
            if (childOfBroken) rows += "5,5.0,5.0,5.0,$at,1"
            if (rect) rows += "Rectangle,${rows.size + 1},2.0,3.0,3.0,$last,1,1"
            yield("$kind $at 番目 台形$rect 先$childOfBroken 向き$angle" to rows.joinToString("\n") + "\n" + tail(angle))
        }
    })

    @Test
    fun anUnusableRowKeepsItsWords() {
        val drawing = DrawingFile.read(CsvCodec.parse("1,6.0,5.0,4.0,-1,-1\n2,x,,4.0,1,1,名前,,メモ\n3,5.0,4.0,3.0,1,1\n"))
        assertNull(drawing.shapeOf(drawing.figures[1].id))
        assertEquals(listOf("2,x,,4.0,1,1,名前,,メモ"), DrawingFile.write(drawing).figureRows.map { it.chunks.joinToString(",") }.filter { "メモ" in it })
        assertEquals(2, solve(drawing).numberOf(drawing.figures[2].id))
        assertNull(solve(drawing).numberOf(drawing.figures[1].id))
    }

    /** 親の見つからない行・その先・後ろの親を指す台形・A が 0・4〜7 列だけの行。 */
    @Test
    fun oldFilesReadTheSame() = check(sequence {
        val files = mapOf(
            "親が無い" to "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,3.0,99,1\n3,5.0,4.0,3.0,1,1",
            "親が無い、その先" to "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,3.0,99,1\n2,5.0,4.0,3.0,1,1",
            "親が無い、寄せて続く" to "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,3.0,99,1\n3,2.0,2.0,2.0,2,4",
            "親が無い、離して続く" to "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,3.0,99,1\n3,2.0,2.0,2.0,3,9\n4,2.0,2.0,2.0,3,3",
            "後ろの親" to "Rectangle,1,3.0,5.0,4.0,2,1,1,0,0\n2,6.0,5.0,4.0,-1,-1\n3,5.0,4.0,3.0,2,1\n4,4.0,3.0,3.0,1,2",
            "後ろの親、台形 2 つ" to "Rectangle,1,3.0,5.0,4.0,2,1,1,0,0\nRectangle,2,3.0,4.0,4.0,1,2,1,1,0\n3,6.0,5.0,4.0,-1,-1\n4,5.0,4.0,3.0,3,1",
            "A が 0" to "1,6.0,5.0,4.0,-1,-1\n2,0,4.0,3.0,1,1\n3,0.0,3.0,3.0,2,2\n4,0,3.0,3.0,2,1",
            "台形の辺で A が 0" to "Rectangle,1,5.0,6.0,4.0,-1,0,1,0,0\n2,0,5.0,3.0,1,2\n3,5.0,5.0,3.0,2,1",
            "4 列" to "1,6.0,5.0,4.0\n2,5.0,4.0,3.0\n3,5.0,4.0,3.0", "5 列" to "1,6.0,5.0,4.0,-1\n2,5.0,4.0,3.0,1",
            "6 列" to "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,3.0,1,1", "7 列" to "1,6.0,5.0,4.0,0,0,No.0\n2,5.0,4.0,3.0,1,1,No.1",
            "途中から始まる番号" to "24,6.0,5.0,4.0,-1,-1\n25,5.0,4.0,3.0,1,1", "独立の台形だけ" to "Rectangle,1,5.0,6.0,4.0,7,0,1",
            "独立が 2 つ" to "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,3.0,-1,0", "何も無い" to "",
        )
        for ((name, rows) in files) for (angle in listAngles) yield("$name 向き$angle" to "$rows\n" + tail(angle))
    })

    /** 台形のある文書で親の無い三角形は、番号だけ一覧の側に変わる。場所と形は変わらない。 */
    @Test
    fun strayTrianglesBesideTrapezoidsKeepTheirPlace() {
        for (angle in listAngles) {
            val csv = "1,6.0,5.0,4.0,-1,-1\nRectangle,2,3.0,5.0,4.0,1,1,1,0,0\n3,5.0,4.0,3.0,99,1\n4,2.0,2.0,2.0,3,4\n" + tail(angle)
            assertEquals(emptyList(), problems(csv, numbers = false), "$angle")
            fun corners(shapes: List<CycleShape>) = shapes.map { s -> s.vertices().joinToString { "%.3f %.3f".format(it.x + 1e-7, it.y + 1e-7) } }.sorted()
            assertEquals(corners(direct(CsvCodec.parse(csv)).shapes), corners(DrawingFile.read(CsvCodec.parse(csv)).solvedShapes()))
        }
    }

    // ---------- 控除 ----------

    /** 図 × 置く所 (中心・縁の上・角・重なり・外) × 形 × 向き × 旗 × 図面の向き。付く先が読み書きで変わらない。 */
    @Test
    fun deductionsKeepTheirSeat() = check(sequence {
        val overlapping = "1,6.0,5.0,4.0,-1,-1\n2,6.0,5.0,4.5,-1,-1\nRectangle,3,2.0,3.0,3.0,-1,0,1"
        for ((name, rows) in parents + ("重なる図形" to overlapping)) for (angle in listAngles) {
            val shapes = direct(CsvCodec.parse(rows + "\n" + tail(angle))).shapes
            val spots = shapes.flatMap { s ->
                val v = s.vertices()
                listOf(s.centroid()) + v + v.indices.map { v[it].calcMidPoint(v[(it + 1) % v.size]) }
            } + PointXY(200.0, -90.0)
            for (p in spots) for (hole in listOf("0.9,0.0,1,Circle", "0.5,0.8,99,Box", "0.5,0.8,0,Box")) for (turn in listOf("0.0", "537.94476", "-90")) for (flag in listOf("0.0,0.0", "${p.x + 1},${p.y - 2}"))
                yield("$name 向き$angle $p $hole $turn $flag" to "$rows\n" + tail(angle) + "Deduction,1,桝,$hole,0.0,${p.x},${p.y},$flag,$turn\nDeduction,2,桝,$hole,0.0,${p.x.toFloat()},${p.y.toFloat()},$flag,$turn,,予備\n")
        }
    })

    /** 付く先は、接続先の番号の図形の中ならそれ、無ければその場所の最初の図形、どこにも無ければ番号の図形。 */
    @Test
    fun aDeductionSitsOnTheFigureUnderIt() {
        var count = 0
        val drawn = files().map { it.name to read(it) } + parents.flatMap { (name, rows) ->
            val shapes = direct(CsvCodec.parse(rows)).shapes
            (shapes.map { it.centroid() } + PointXY(50.0, 50.0)).flatMap { p -> (0..shapes.size + 1).map { n ->
                name to "$rows\nDeduction,1,桝,0.5,0.8,$n,Box,0,${p.x},${p.y},1,1,0\n"
            } }
        } + (0..4).map { "重なる図形" to "1,6.0,5.0,4.0,-1,-1\n2,6.0,5.0,4.0,-1,-1\n3,6.0,5.0,4.0,-1,-1\nDeduction,1,桝,0.5,0.8,$it,Box,0,-3.0,-1.0,1,1,0\n" }
        for ((name, text) in drawn) {
            val doc = CsvCodec.parse(text)
            val list = CsvCodec.build(doc)
            val order = list.trilist + MixedShapes.of(doc, list).all
            val solved = solve(DrawingFile.read(doc))
            for ((d, ded) in solved.drawing.deductions.zip(CsvCodec.buildDeductions(doc).dedlist_)) {
                val p = PointXY(ded.point.x, -ded.point.y)
                val written = order.firstOrNull { it.mynumber == ded.overlap_to }
                val expected = written?.takeIf { it.containsPoint(p) } ?: order.under(p) ?: written
                assertEquals(expected?.mynumber, d.seat.on?.let(solved::numberOf), "$name ${d.name} ${ded.overlap_to}")
                assertEquals(expected?.mynumber ?: 0, solved.deductions.get(d.id.value - solved.drawing.figures.size).overlap_to)
                count++
            }
        }
        println("控除 $count 通り")
    }

    /** 図形が縮んではみ出しても、図形が動いて別の図形の上に来ても、開き直して付く先が変わらない。 */
    @Test
    fun aDeductionLeftOutsideStaysAttached() {
        val rows = "1,6.0,5.0,4.0,-1,-1\n2,5.0,6.0,6.0,1,1\n"
        val c = direct(CsvCodec.parse(rows)).shapes[0].centroid()
        val before = DrawingFile.read(CsvCodec.parse(rows + "Deduction,1,桝,0.5,0.8,1,Box,0,${c.x},${c.y},9,9,20\n"))
        val small = before.copy(figures = listOf(before.figures[0].copy(form = Form.Alone(Shape.Triangle(1f, 1f, 1f)))))
        val left = small.copy(deductions = small.deductions.map { reseat(solve(small), it) })
        assertEquals(before.deductions, left.deductions)
        assertEquals(left.deductions[0].seat, DrawingFile.read(CsvCodec.parse(CsvCodec.serialize(DrawingFile.write(left)))).deductions[0].seat)

        // 1 番の控除を、2 番の真ん中へ来るようにずらす
        val solved = solve(before)
        val onSecond = solved.shapes.getValue(ItemId(2)).centroid().let { solved.frameOf(ItemId(1)).toLocal(Point(it.x, it.y)) }
        val stale = before.copy(deductions = before.deductions.map { it.copy(seat = it.seat.copy(at = onSecond)) })
        val moved = stale.copy(deductions = stale.deductions.map { reseat(solved, it) })
        assertEquals(ItemId(2), moved.deductions[0].seat.on)
        assertNull(difference(solve(stale).deductions, solve(moved).deductions))
        // 自動だった旗も、付く先が変わる時は元の場所に残る
        val automatic = stale.copy(deductions = stale.deductions.map { it.copy(seat = it.seat.copy(flag = null)) })
        val kept = automatic.copy(deductions = automatic.deductions.map { reseat(solved, it) })
        assertNotNull(kept.deductions[0].seat.flag)
        assertNull(difference(solve(automatic).deductions, solve(kept).deductions))
        assertEquals(kept, DrawingFile.read(CsvCodec.parse(CsvCodec.serialize(DrawingFile.write(kept)))))
        assertEquals(moved, DrawingFile.read(CsvCodec.parse(CsvCodec.serialize(DrawingFile.write(moved)))))
    }

    /** 図面を回すと、控除も旗も向きも一緒に回る。付いていない控除も原点のまわりに回る。 */
    @Test
    fun everythingTurnsWithTheDrawing() {
        for ((name, rows) in parents) for (extra in listOf(0f, 90f, -200f)) {
            val c = direct(CsvCodec.parse("$rows\n")).shapes.last().centroid()
            val csv = "$rows\nDeduction,1,桝,0.5,0.8,0,Box,0,${c.x},${c.y},${c.x + 1},${c.y},30\nDeduction,2,桝,0.5,0.8,0,Box,0,200,100,210,100,30\n"
            val before = DrawingFile.read(CsvCodec.parse(csv))
            val a = solve(before)
            val b = solve(before.copy(angle = before.angle + extra))
            fun turn(p: PointXY) = p.rotate(PointXY(0f, 0f), extra.toDouble())
            for ((id, s) in a.shapes) for ((p, q) in s.vertices().zip(b.shapes.getValue(id).vertices())) assertTrue(!far(turn(p), q), "$name $extra $id")
            for (i in 1..2) {
                val s = a.deductions.get(i)
                val t = b.deductions.get(i)
                // 控除は下向きの座標なので逆に回る
                assertTrue(!far(s.point.rotate(PointXY(0f, 0f), -extra.toDouble()), t.point) && !far(s.pointFlag.rotate(PointXY(0f, 0f), -extra.toDouble()), t.pointFlag), "$name $extra 控除$i")
                assertTrue(!turned(s.shapeAngle - extra, t.shapeAngle), "$name $extra 控除$i ${s.shapeAngle} → ${t.shapeAngle}")
            }
            assertEquals(a.area, b.area)
        }
    }

    /** アプリが置いた旗は自動と分かり、先に図形を足すと空いている側へ移る。動かした旗はそのまま。 */
    @Test
    fun aFlagNobodyMovedIsAutomatic() {
        val rows = "1,6.0,5.0,4.0,-1,-1\n"
        val c = direct(CsvCodec.parse(rows)).shapes[0].centroid()
        val placed = com.jpaver.trianglelist.web.WebDeduction.placeDeduction(rows, c.x.toFloat(), c.y.toFloat(), "桝", 0.5f, 0.8f, 1)
        val seat = DrawingFile.read(CsvCodec.parse(rows + placed)).deductions.single().seat
        assertNotNull(seat.on)
        assertNull(seat.flag)
        val cells = placed.split(",").toMutableList().also { it[10] = "9.0" }
        assertNotNull(DrawingFile.read(CsvCodec.parse(rows + cells.joinToString(","))).deductions.single().seat.flag)
    }

    @Test
    fun unreadableDeductionRowsAndOtherLinesAreKept() {
        val csv = "メモ,先頭\nkoujiname, 市道1号\nrosenname, 中央橋\ngyousyaname, 業者\nzumennum, 1/2\n1,6.0,5.0,4.0\nListAngle, 5.0\nListScale, 2.0\n残す行, 1 ,2\nTextSize, 25.0\nTextSizeMm, 3.5\nDeduction,1,桝,x,0,0,Box\n"
        val drawing = DrawingFile.read(CsvCodec.parse(csv))
        assertEquals(Title("市道1号", "中央橋", "業者", "1/2"), drawing.title)
        assertEquals(TextSize(25f, 3.5f, 2f), drawing.text)
        val text = CsvCodec.serialize(DrawingFile.write(drawing))
        for (line in listOf("メモ,先頭", "残す行, 1 ,2", "Deduction,1,桝,x,0,0,Box", "TextSizeMm, 3.5")) assertTrue(line in text.lines(), "$line\n$text")
        assertEquals(drawing, DrawingFile.read(CsvCodec.parse(text)))
    }

    @Test
    fun frameGoesBothWays() {
        val random = Random(1)
        repeat(1000) {
            val frame = Frame(Point(random.nextDouble(-200.0, 200.0), random.nextDouble(-200.0, 200.0)), random.nextDouble(-720.0, 720.0))
            val p = Point(random.nextDouble(-200.0, 200.0), random.nextDouble(-200.0, 200.0))
            val q = frame.toLocal(frame.toDrawing(p))
            assertTrue(abs(p.x - q.x) < 1e-9 && abs(p.y - q.y) < 1e-9)
        }
        val up = Frame(Point(1.0, 2.0), 90.0).toDrawing(Point(3.0, 0.0))
        assertTrue(abs(up.x - 1) < 1e-9 && abs(up.y - 5) < 1e-9)
    }

    /** ファイルから来たのでない図面 (印が飛び飛び、向き・番号丸・寸法・控除を直した物) も、書いて読めば印のほかは同じ。 */
    @Test
    fun drawingsMadeByHandSurviveTheFile() {
        val random = Random(3)
        fun length() = random.nextInt(200, 600) / 100f
        fun short(v: Double) = Math.round(v * 1e6) / 1e6
        fun three() = Triple(random.nextInt(5), random.nextInt(5), random.nextInt(5))
        val bad = mutableListOf<String>()
        repeat(1500) { n ->
            var drawing = Drawing(title = Title("舗装工事", "市道1号", "", "$n"), angle = random.nextInt(-3600, 3600) / 10f, text = TextSize(25f, 3.5f, 1f))
            repeat(random.nextInt(1, 9)) { i ->
                val now = solve(drawing)
                val parent = drawing.figures.randomOrNull(random)?.takeIf { random.nextInt(5) > 0 }
                val joint = parent?.let { Joint(it.id, random.nextInt(1, if (it.isTrapezoid) 4 else 3), Joint.Fit.entries.random(random), random.nextInt(3)) }
                val edge = joint?.takeIf { it.fit == Joint.Fit.Shared }?.let { now.shapes.getValue(it.parent).getLine(it.side).length.toFloat() }
                val trapezoid = random.nextInt(3) == 0
                val a = edge ?: length()
                val shape = if (trapezoid) Shape.Trapezoid(a, length(), length(), random.nextInt(3), if (joint == null) 0 else listOf(0, 1, 3).random(random))
                else Shape.Triangle(a, a, a * 0.9f)
                // 斜めの分より短い親の辺には、横腹では載らない
                val form = formOf(shape, joint).let { if (edge != null && shape.on(edge) == null) formOf(shape, joint!!.copy(fit = Joint.Fit.Stepped)) else it }
                var root: Figure? = parent
                while (root != null && !root.isTrapezoid && root.joint != null) { val up = root.joint!!.parent; root = drawing.figures.first { it.id == up } }
                val listed = !trapezoid && root?.isTrapezoid != true
                val free = listed && (joint == null || joint.fit == Joint.Fit.Apart)
                val station = if (random.nextBoolean()) random.nextInt(4) else null
                drawing = drawing.copy(nextId = i * 3 + 10, figures = (drawing.figures + Figure(
                    ItemId(i * 3 + 7), form, if (free && random.nextBoolean()) random.nextInt(-1800, 1800) / 10f else 0f, listOf("", "No.$i").random(random),
                    listOf(null, 0, 4).random(random), if (trapezoid || random.nextBoolean()) null else Point(short(random.nextDouble()), short(random.nextDouble())),
                    if (trapezoid) Labels(station = station) else if (random.nextBoolean()) Labels(station = station) else Labels(three(), three(), random.nextBoolean(), random.nextBoolean(), station, random.nextBoolean()),
                )).joined())
            }
            val solved = solve(drawing)
            assertEquals(drawing.figures.size, solved.shapes.size)
            val spots = solved.shapes.values.map { it.centroid() }.map { Point(it.x, it.y) } + Point(3000.0, 3000.0)
            drawing = drawing.copy(deductions = List(4) { i ->
                val at = spots.random(random)
                val on = solved.figureAt(at)
                val local = solved.frameOf(on).toLocal(at).let { Point(short(it.x), short(it.y)) }
                Deduction(ItemId(900 + i * 2), "桝$i", if (i % 2 == 0) Hole.Circle(0.6f) else Hole.Box(0.5f, 0.8f),
                    Seat(on, local, random.nextInt(-1799, 1801) / 10.0, if (random.nextBoolean()) null else Point(short(local.x + 1), short(local.y - 3))))
            }, nextId = 1000)
            val again = DrawingFile.read(CsvCodec.parse(CsvCodec.serialize(DrawingFile.write(drawing))))
            val ids = (drawing.figures.map { it.id } + drawing.deductions.map { it.id }).withIndex().associate { (i, id) -> id to ItemId(i + 1) }
            val expected = drawing.copy(
                figures = drawing.figures.map { f -> f.copy(id = ids.getValue(f.id), form = f.form.under(ids)) },
                deductions = drawing.deductions.map { d -> d.copy(id = ids.getValue(d.id), seat = d.seat.copy(on = d.seat.on?.let(ids::getValue))) },
                nextId = ids.size + 1,
            )
            if (again != expected) bad += "$n ${firstDifference(expected, again)}"
        }
        assertTrue(bad.isEmpty(), "${bad.size}/1500\n" + bad.take(8).joinToString("\n"))
    }

    /** 打った長さは 1 桁も変わらない。面積は計算書の式と同じ。 */
    @Test
    fun lengthsAndAreasOfRandomShapes() {
        val random = Random(2)
        var apart = 0
        repeat(3000) { n ->
            val a = random.nextFloat() * 30 + 1
            val shape = if (n % 3 == 0) Shape.Trapezoid(a, random.nextFloat() * 20 + 1, random.nextFloat() * 50 + 1, n % 9 / 3)
            else { val b = random.nextFloat() * 30 + 1; Shape.Triangle(a, b, abs(a - b) + (a + b - abs(a - b)) * (random.nextFloat() * 0.9f + 0.05f)) }
            val hole = if (n % 2 == 0) Hole.Circle(random.nextFloat() * 3) else Hole.Box(random.nextFloat() * 3, random.nextFloat() * 3)
            val drawing = Drawing(figures = listOf(Figure(ItemId(1), formOf(shape, null))), deductions = listOf(Deduction(ItemId(2), "桝", hole, Seat(ItemId(1), Point(0.1, 0.1)))), nextId = 3)
            val again = DrawingFile.read(CsvCodec.parse(CsvCodec.serialize(DrawingFile.write(drawing))))
            assertEquals(shape, again.shapeOf(ItemId(1)))
            assertEquals(hole, again.deductions[0].hole)
            val solved = solve(drawing)
            val (figures, holes) = workbook(solved.shapes.values.toList(), solved.deductions)
            assertEquals(figures.toDouble(), solved.figureArea, 1e-6, "$shape")
            assertEquals(holes.toDouble(), solved.deductionArea, 1e-6, "$hole")
            if (abs(solved.shapes.values.first().getArea() - solved.figureArea) > 0.001) apart++
        }
        println("getArea が計算書と違う図形: $apart/3000 (0.01 m より細かい長さ)")
    }
}
