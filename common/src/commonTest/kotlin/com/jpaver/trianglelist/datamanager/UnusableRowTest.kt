package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.web.WebHitTest
import com.jpaver.trianglelist.web.WebDrawingExport
import com.jpaver.trianglelist.web.WebPrimitiveRenderer
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 使えない行 (長さがだめ・閉じない・親がそういう行) が 1 つあっても、残りの図形の親・名前・色・位置が変わらず、
 * 書いても行がずれず、直す・消すが選んだ図形に効くこと。行の番号と図形の番号の対応は CsvCodec.figures だけが決める。
 */
class UnusableRowTest {
    private val head = "koujiname, k\nrosenname, r\ngyousyaname, g\nzumennum, 1/1\n"

    private class Drawing(var doc: CsvCodec.CsvDoc, val list: TriangleList = CsvCodec.build(doc)) {
        constructor(csv: String) : this(CsvCodec.parse(csv))
        val baked = CsvCodec.bake(list, doc)
        val mixed = MixedShapes.of(baked, list)
        val shapes: List<CycleShape> = (1..list.size()).map { list.getBy(it) } + mixed.all.sortedBy { it.mynumber }
        fun named(n: String) = shapes.single { it.name == n }
        fun app() = CsvCodec.serialize(baked)
        fun web() = CsvCodec.serialize(CsvCodec.bakeMixed(CsvCodec.buildMixed(doc, list), doc, list.angle, list.scale))

        /** 名前 → (親の名前, 色, 角)。番号は使えない行の分だけ詰まるので比べない。 */
        fun look() = shapes.associate { s -> s.name to Triple(parentOf(s)?.name, s.mycolor, s.vertices()) }
        private fun parentOf(s: CycleShape) = s.node.a ?: (s as? Triangle)?.nodeA
    }

    private fun different(expected: Map<String, Triple<String?, Int, List<com.example.trilib.PointXY>>>, d: Drawing): String? {
        val actual = d.look()
        if (expected.keys != actual.keys || d.shapes.size != actual.size) return "図形 ${expected.keys} → ${d.shapes.map { it.name }}"
        for ((name, e) in expected) {
            val a = actual.getValue(name)
            if (e.first != a.first || e.second != a.second) return "$name 親と色 ${e.first}/${e.second} → ${a.first}/${a.second}"
            if (e.third.zip(a.third).any { (p, q) -> !(abs(p.x - q.x) < 0.02 && abs(p.y - q.y) < 0.02) }) return "$name の位置 ${e.third} → ${a.third}"
        }
        return null
    }

    private fun t(n: Int, a: String, b: String, c: String, parent: Int, side: Int) = "$n,$a,$b,$c,$parent,$side,N$n,,,,${n % 5}"
    private fun r(n: Int, h: String, a: String, b: String, parent: Int, side: Int) =
        "Rectangle,$n,$h,$a,$b,$parent,$side,1,0,${if (parent > 0) 1 else 0},N$n,,,,${n % 5}"

    /** 名前と、行ごとの親 (0 = 独立)。 */
    private class Case(val name: String, val rows: List<String>, val parents: List<Int>)

    private val drawings = listOf(
        Case("三角形だけ", listOf(t(1, "6", "5", "4", -1, -1), t(2, "5", "4", "4", 1, 1), t(3, "4", "4", "4", 1, 2), t(4, "4", "3", "3", 3, 1), t(5, "3", "3", "3", 2, 5), t(6, "5", "5", "5", -1, -1), t(7, "3", "3", "3", 4, 1)),
            listOf(0, 1, 1, 3, 2, 0, 4)),
        Case("台形だけ", listOf(r(1, "5", "4", "4", -1, 0), r(2, "5", "4", "3", 1, 2), r(3, "5", "6", "4", 1, 1), r(4, "5", "4", "4", 3, 2), r(5, "2", "3", "3", 2, 2)),
            listOf(0, 1, 1, 3, 2)),
        Case("混ざり", listOf(t(1, "6", "5", "4", -1, -1), r(2, "5", "4", "4", 1, 1), t(3, "4", "4", "4", 1, 2), t(4, "4", "3", "3", 2, 2), t(5, "4", "3", "3", 3, 1), r(6, "3", "4", "4", 5, 1), t(7, "3", "3", "3", 4, 1), r(8, "3", "2", "2", 7, 2)),
            listOf(0, 1, 1, 2, 3, 5, 4, 7)),
        Case("台形が先", listOf(r(1, "5", "4", "4", -1, 0), t(2, "4", "3", "3", 1, 2), t(3, "6", "5", "4", -1, -1), t(4, "5", "4", "4", 3, 1), r(5, "3", "4", "4", 4, 1), t(6, "4", "4", "4", 3, 2)),
            listOf(0, 1, 0, 3, 4, 3)),
    )

    private val badLengths = listOf("", "x", "-", "５．０", "0", "-5", "NaN", "Infinity", "99")

    /** (説明, 使えない行の入った CSV, 残るはずの図形の名前, 元の図面)。 */
    private fun broken(): Sequence<Pair<String, Triple<String, Set<String>, Case>>> = sequence {
        for (case in drawings) for (bad in case.rows.indices) for (value in badLengths) for (column in 0..2) {
            val c = case.rows[bad].split(",").toMutableList()
            val rectangle = c[0] == "Rectangle"
            if (value == "99" && rectangle) continue // 台形はどんな長さでも閉じる
            val onRectangle = !rectangle && case.parents[bad].let { it > 0 && case.rows[it - 1].startsWith("Rectangle") }
            // 台形の先の三角形の A は台形の辺から決まる。閉じなくなった三角形をどうするかは別の話
            if (value == "99" && (onRectangle || case.name == "混ざり" && bad == 6)) continue
            if (value == "0" && column == 0 && !rectangle && case.parents[bad] > 0) continue // A が 0 は親の辺の長さ
            c[(if (rectangle) 2 else 1) + column] = value
            val gone = mutableSetOf(bad + 1)
            case.parents.forEachIndexed { i, p -> if (p in gone) gone += i + 1 }
            val rows = case.rows.toMutableList().also { it[bad] = c.joinToString(",") }
            yield("${case.name} ${bad + 1} 行目 列$column='$value'" to
                Triple(head + rows.joinToString("\n", postfix = "\nListAngle, 30\n"), case.rows.indices.map { it + 1 }.filter { it !in gone }.map { "N$it" }.toSet(), case))
        }
    }

    private fun sound(case: Case) = Drawing(head + case.rows.joinToString("\n", postfix = "\nListAngle, 30\n"))

    private fun check(what: (Drawing, Map<String, Triple<String?, Int, List<com.example.trilib.PointXY>>>, Case) -> String?) {
        val wrong = mutableListOf<String>()
        var count = 0
        for ((label, v) in broken()) {
            count++
            val (csv, left, case) = v
            val expected = sound(case).look().filterKeys { it in left }
            val error = runCatching { what(Drawing(csv), expected, case) }.getOrElse { it.toString() }
            if (error != null) wrong += "$label: $error"
        }
        println("UnusableRow: ${count - wrong.size}/$count")
        assertTrue(count > 500, "件数 $count")
        assertEquals(0, wrong.size, "${wrong.size}/$count\n" + wrong.take(12).joinToString("\n"))
    }

    @Test
    fun theOtherShapesStayAsTheyWere() = check { d, expected, _ -> different(expected, d) }

    @Test
    fun savingKeepsEveryRowInItsPlace() = check { d, expected, case ->
        for (save in listOf(Drawing::app, Drawing::web)) {
            var text = save(d)
            repeat(2) {
                val again = Drawing(text)
                different(expected, again)?.let { return@check "保存後 $it" }
                val names = again.doc.figureRows.map { it.chunks[if (it.chunks[0] == "Rectangle") 10 else 6] }
                if (names != case.rows.indices.map { "N${it + 1}" }) return@check "行の並び $names"
                text = save(again)
            }
        }
        null
    }

    @Test
    fun repairingTheRowBringsTheWholeDrawingBack() = check { d, _, case ->
        // 保存した後でも、だめな長さだけ直せば、その先の図形まで元の図面に戻る
        val rows = CsvCodec.parse(d.app()).figureRows.mapIndexed { i, row ->
            val from = if (row.chunks[0] == "Rectangle") 2 else 1
            val good = case.rows[i].split(",")
            CsvCodec.CsvRow(row.chunks.toMutableList().also { for (k in from until from + 3) it[k] = good[k] })
        }
        different(sound(case).look(), Drawing(d.doc.copy(figureRows = rows)))
    }

    @Test
    fun removingAndRenamingTouchTheChosenShape() = check { d, expected, _ ->
        for (shape in d.mixed.all) {
            val removed = MixedEdit.remove(d.baked, d.list, shape.mynumber)
            val doc = removed.doc
            if (doc != null) different(expected - shape.name, Drawing(CsvCodec.serialize(doc)))?.let { return@check "${shape.name} を消した: $it" }
            else if (removed.error != MixedEdit.Error.HAS_CHILDREN) return@check "${shape.name} を消せない ${removed.error}"

            val row = d.baked.figureRows.single { shape.name in it.chunks }.chunks
            val parent = shape.node.a
            val (a, b, c) = if (shape is Rectangle) listOf(row[3], row[2], row[4]) else row.subList(1, 4)
            val line = MixedEdit.Line(a.toFloat(), b.toFloat(), c.toFloat(), "直した", parent?.mynumber ?: 0, MixedEdit.codeOf(shape))
            val renamed = MixedEdit.replace(d.baked, d.list, shape.mynumber, line).doc ?: return@check "${shape.name} を直せない"
            val want = expected.map { (k, v) ->
                (if (k == shape.name) "直した" else k) to v.copy(first = if (v.first == shape.name) "直した" else v.first)
            }.toMap()
            different(want, Drawing(CsvCodec.serialize(renamed)))?.let { return@check "${shape.name} を直した: $it" }
        }
        null
    }

    @Test
    fun addingAfterTheBadRowAttachesToTheChosenShape() = check { d, expected, _ ->
        // 三角形だけの図面に初めて台形を足す時は、数え方も変わる
        for (shape in d.shapes) for (trapezoid in listOf(true, false)) {
            if (!trapezoid && shape in d.shapes.take(d.list.size())) continue
            val line = MixedEdit.Line(2f, 3f, 2f, "足した", shape.mynumber, if (shape is Triangle) 7 else 2)
            val doc = MixedEdit.add(d.baked, d.list, trapezoid, line).doc ?: return@check "${shape.name} に足せない"
            val after = Drawing(CsvCodec.serialize(doc))
            if (after.look()["足した"]?.first != shape.name) return@check "${shape.name} に足したのに ${after.look()["足した"]?.first}"
            val others = Drawing(after.app()).look() - "足した"
            if (others.keys != expected.keys || others.any { (k, v) -> v.first != expected.getValue(k).first }) return@check "足したら他が変わった"
            if (d.mixed.isEmpty) {
                val back = MixedEdit.remove(after.baked, after.list, after.named("足した").mynumber).doc!!
                different(expected, Drawing(CsvCodec.serialize(back)))?.let { return@check "足して消した: $it" }
            }
        }
        if (d.list.size() > 0) {
            val parent = d.list.getBy(d.list.size())
            d.list.add(Triangle(parent, 7, 2f, 2f, 2f).also { it.name = "足した" }, true)
            val after = Drawing(CsvCodec.serialize(CsvCodec.bake(d.list, d.doc))).look()
            if (after["足した"]?.first != parent.name) return@check "一覧に足した三角形の親 ${after["足した"]?.first}"
            different(expected, Drawing(CsvCodec.bake(CsvCodec.build(d.doc), d.doc)))?.let { return@check it }
        }
        null
    }

    @Test
    fun theWebPicksAndMovesTheChosenRow() = check { d, _, case ->
        val csv = CsvCodec.serialize(d.doc)
        for (shape in d.shapes) {
            val row = shape.name.drop(1).toInt()
            val drawn = WebPrimitiveRenderer.renderCsv(csv, 1f)
            if (""""layer":"num","text":"$row",""" !in drawn) return@check "$row 行目の番号が図に無い"
            val number = """{"numbers":[{"tri":$row,"x":${shape.centroid().x},"y":${shape.centroid().y}}]}"""
            if (shape !is Triangle) continue
            val saved = CsvCodec.parse(WebDrawingExport.buildCsvText(csv, number)).figureRows
            val moved = saved.indices.filter { saved[it].chunks[0] != "Rectangle" && saved[it].chunks.getOrNull(9) == "true" }.map { it + 1 }
            if (moved != listOf(row)) return@check "$row 行目の番号丸を動かしたのに $moved"
        }
        val hits = d.shapes.map { s -> s.centroid().let { WebHitTest.hitTriangle(csv, it.x.toFloat(), it.y.toFloat()) } }
        if (hits.any { it == 0 || "N$it" !in d.look() }) "図に無い行が選ばれる $hits / ${case.name}" else null
    }

    @Test
    fun aTriangleTheListRefusesIsNeverCountedAsListed() {
        // 使えるかの判断と、一覧 (TriangleList.add) が受けるかが食い違うと番号がずれる
        val wrong = mutableListOf<String>()
        val v = listOf("0", "0.001", "1", "3", "4", "5", "8", "9", "-3", "NaN", "Infinity", "1e39")
        for (a in v) for (b in v) for (c in v) for (link in listOf("-1,-1", "0,1", "1,0", "1,1", "1,2", "1,3", "1,8", "1,9", "1,11"))
            for (cp in listOf("", ",B,,,,0,,,,,,,1,0,2", ",B,,,,0,,,,,,,2,1,0")) {
                val d = Drawing("${head}1,6,5,4,-1,-1,A,,,,1\n2,$a,$b,$c,$link${cp.ifEmpty { ",B" }}\n3,4,3,3,1,2,C\n")
                val listed = CsvCodec.figures(d.doc).mapNotNull { it.listNumber }
                val names = (1..d.list.size()).map { d.list.getBy(it).name }
                if (listed != (1..d.list.size()).toList() || names.first() != "A" || names.last() != "C") wrong += "$a,$b,$c,$link$cp $listed $names"
            }
        assertEquals(emptyList(), wrong.take(10), "${wrong.size}")
    }

    // ---- 親の番号 ----

    @Test
    fun aRowSavedWithoutCountingAnUnreadableOneIsStillRead() {
        // 前の版は、長さの読めない行を番号に数えずに保存した
        val d = Drawing("${head}1,6,5,4,-1,-1,A\n2,5,x,4,1,1,B\n2,4,4,4,1,2,C\n3,4,3,3,2,1,D\n")
        for (again in listOf(d, Drawing(d.app()), Drawing(d.web()), Drawing(Drawing(d.web()).app())))
            assertEquals(listOf("A" to null, "C" to "A", "D" to "C"), again.look().map { (k, v) -> k to v.first })
        assertEquals(listOf("1", "2", "3", "4"), d.baked.figureRows.map { it.chunks[0] })
    }

    @Test
    fun aTrapezoidWithoutItsParentStaysAlone() {
        // 親の番号は、後から足した図形の番号になりうる
        for (parent in 3..8) for (count in 1..6) {
            val d = Drawing("${head}1,6,6,6,-1,-1,A\nRectangle,2,5,4,4,$parent,1,1,0,1,B\n")
            for (i in 1..count) d.list.add(Triangle(d.list.getBy(i), 1, 6f, 6f), true)
            for (saved in listOf(d.doc, CsvCodec.parse(d.web())).map { CsvCodec.serialize(CsvCodec.bake(d.list, it)) }) {
                val after = Drawing(saved)
                assertEquals(null, after.mixed.rectangles.single().node.a, "親=$parent 足した数=$count")
                assertEquals(count + 1, after.list.size())
            }
        }
    }

    @Test
    fun removingAnythingKeepsTheParentsOfOldStyleTrapezoids() {
        // 台形 B は後ろに書かれた三角形を一覧の番号で指す旧形式
        for (at in 1..3) for (parent in 3..5) for (extra in 1..3) {
            val rects = (1..3).map { i ->
                if (i == at) "Rectangle,$i,5,4,4,$parent,1,1,0,1,B" else "Rectangle,$i,5,4,4,-1,0,1,0,0,R$i"
            }
            val tris = (1..5).map { "${it + 3},6,6,6,${if (it == 1) -1 else it + 2},${if (it == 1) -1 else 1},T$it" }
            val d = Drawing(head + (rects + tris).joinToString("\n", postfix = "\n"))
            val inFront = parent < at // 前の行を指すなら、旧形式ではなく行の番号
            val expected = if (inFront) "R$parent" else "T$parent"
            assertEquals(expected, d.look().getValue("B").first, "$at $parent")
            val target = if (extra == at) continue else "R$extra"
            val doc = MixedEdit.remove(d.baked, d.list, d.named(target).mynumber).doc ?: continue
            assertEquals(null, different(d.look() - target, Drawing(CsvCodec.serialize(doc))), "B は $at 行目、親 $parent、$target を消す")
        }
    }

    @Test
    fun anOrphanRowDoesNotShiftTheNumbersWhenTheFirstTrapezoidIsAdded() {
        // 台形の無い図面では、親の見つからない行は番号に数えない。台形が入ると数える
        val rows = "1,6,5,4,-1,-1,A\n2,5,5,5,9,1,迷子\n3,4,4,4,1,2,C\n4,4,3,3,2,1,D\n"
        val d = Drawing(head + rows)
        assertEquals("C", (d.named("D") as Triangle).nodeA?.name)
        for (parent in 1..3) {
            val doc = MixedEdit.add(d.baked, d.list, true, MixedEdit.Line(2f, 3f, 2f, "足した", parent, 7)).doc!!
            val after = Drawing(CsvCodec.serialize(doc))
            assertEquals(3, after.list.size())
            assertEquals(listOf(null, "A", "C"), listOf("A", "C", "D").map { after.look().getValue(it).first })
            assertEquals(d.list.getBy(parent).name, after.look().getValue("足した").first)
            val back = Drawing(CsvCodec.serialize(MixedEdit.remove(after.baked, after.list, after.named("足した").mynumber).doc!!))
            assertEquals(listOf("A", "C", "D"), (1..back.list.size()).map { back.list.getBy(it).name })
            assertEquals("C", (back.named("D") as Triangle).nodeA?.name)
        }
    }
}
