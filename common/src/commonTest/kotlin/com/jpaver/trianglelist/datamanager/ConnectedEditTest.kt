package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.*
import com.jpaver.trianglelist.viewmodel.InputParameter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConnectedEditTest {
    private val origin = PointXY(0f, 0f)
    private class Rows {
        private val names = mutableListOf<String>()
        val all: List<String> get() = names
        private val body = StringBuilder()
        fun number(name: String) = names.indexOf(name) + 1
        fun triangle(name: String, a: Number, b: Number, c: Number, parent: String?, code: Int) = apply {
            names += name
            body.append("${names.size}, $a, $b, $c, ${parent?.let(::number) ?: -1}, ${if (parent == null) -1 else code}\n")
        }
        /** 延長 4 の台形。 */
        fun trapezoid(name: String, width: Number, parent: String, side: Int, type: Int) = apply {
            names += name
            body.append("Rectangle, ${names.size}, 4.0, $width, 5.0, ${number(parent)}, $side, 1, 0, $type\n")
        }
        val csv get() = "koujiname, k\n" + body
    }


    private fun edit(list: TriangleList, side: Int, length: Double, operation: String) {
        if (operation == "足す") {
            assertTrue(list.add(1, side, (length + 0.4).toFloat(), 7f, 8f))
            return
        }
        val n = list.trilist.first { it.parentnumber == 1 && it.connectionSide == side }.mynumber
        val params = list.getParams(n)
        when (operation) {
            "A を長く" -> params.a += 0.4f
            "A を短く" -> params.a -= 0.4f
            else -> params.b = 7.5f
        }
        assertTrue(list.resetFromParam(params))
    }

    private fun checkCorners(expected: List<PointXY>, shape: CycleShape) {
        assertEquals(expected.size, shape.vertices().size)
        expected.zip(shape.vertices()).forEach { (p, q) -> assertTrue(p.lengthTo(q) < 0.02, "$p != $q") }
    }
    @Test fun changingAChildMovesWhateverIsOnTheOtherSideOfItsParent() {
        var cases = 0
        for (side in 1..2) for (other in listOf("そのまま", "右", "左", "中央", "離す", "離して回す", "台形", "台形の段差"))
                for (operation in listOf("A を長く", "A を短く", "B を直す", "足す")) for (editedFirst in if (operation == "足す") listOf(false) else listOf(true, false))
                for (child in if (operation == "足す") listOf(false) else listOf(false, true)) for (alone in listOf(false, true))
                for (turned in listOf(false, true)) for (holes in listOf(false, true)) {
                    cases++
                    val length = if (side == 1) 9.0 else 10.0
                    val rows = Rows().triangle("親", 8.0, 9.0, 10.0, null, 0)
                    fun edited() { if (operation != "足す") rows.triangle("直す", length, 7.0, 8.0, "親", side); if (child) rows.triangle("先", 7.0, 6.0, 5.0, "直す", 1) }
                    if (editedFirst) edited()
                    if (alone) rows.triangle("独立", 3.0, 4.0, 5.0, null, 0)
                    val o = 3 - side
                    val edge = if (o == 1) 9.0 else 10.0
                    when (other) {
                        "台形" -> rows.trapezoid("他", edge, "親", o, 0)
                        "台形の段差" -> rows.trapezoid("他", 6.0, "親", o, 1)
                        else -> rows.triangle("他", if (other == "そのまま") edge else 6.0, 7.0, 8.0, "親", when (other) {
                            "そのまま" -> o; "右" -> 1 + 2 * o; "左" -> 2 + 2 * o; "中央" -> 6 + o; else -> 8 + o
                        })
                    }
                    if (other.startsWith("台形")) rows.triangle("他の先", 5.0, 6.0, 6.0, "他", 2) else rows.triangle("他の先", 7.0, 6.0, 5.0, "他", 1)
                    if (!editedFirst) edited()

                    val doc = CsvCodec.parse(rows.csv)
                    val list = CsvCodec.build(doc)
                    if (turned) list.rotate(origin, 15f, 1)
                    if (other == "離して回す") list.rotate(origin, -10f, rows.number("他"), true)
                    val deductions = DeductionList()
                    if (holes) list.trilist.forEach { deductions.add(InputParameter("桝", "Circle", it.mynumber, 0.5f, pn = it.mynumber, point = it.centroid())) }
                    val area = deductions.getArea()
                    edit(list, side, length, operation)
                    val mixed = MixedShapes.of(MixedEdit.followParents(doc, list), list)
                    for (t in list.trilist.filter { it.parentnumber > 0 && it.connectionSide in 1..2 }) {
                        val parent = list.getBy(t.parentnumber)
                        val edge = parent.getLine(t.connectionSide)
                        assertTrue(t.point[0].lengthTo(edge.right) < 0.02 || t.point[0].lengthTo(edge.left) < 0.02)
                    }
                    assertEquals(if (other.startsWith("台形")) 2 else 0, mixed.all.size)
                    assertEquals(area, deductions.getArea())
            }
        assertEquals(1664, cases)
    }

    @Test fun undoBringsBackTheOtherSide() {
        var cases = 0
        for (side in 1..2) for (trapezoid in listOf(false, true)) for (add in listOf(false, true)) {
                cases++
                val o = 3 - side
                val length = if (side == 1) 9.0 else 10.0
                val rows = Rows().triangle("親", 8.0, 9.0, 10.0, null, 0)
                if (trapezoid) rows.trapezoid("他", 19.0 - length, "親", o, 0) else rows.triangle("他", 19.0 - length, 7.0, 8.0, "親", o)
                if (!add) rows.triangle("直す", length, 7.0, 8.0, "親", side)

                val list = CsvCodec.build(CsvCodec.parse(rows.csv))
                val before = list.clone()
                val corners = list.trilist.map { it.vertices().map { p -> p.clone() } }
                edit(list, side, length, if (add) "足す" else "A を長く")
                before.trilist.forEachIndexed { i, t -> checkCorners(corners[i], t) }
            }
        assertEquals(8, cases)
    }

    @Test fun turningASeparateFigureLeavesWhateverIsNotOnIt() {
        var cases = 0
        for (side in 1..2) for (next in listOf("なし", "そのまま", "段差", "離す", "台形")) for (other in listOf("なし", "そのまま", "段差", "離す", "台形"))
                for (otherFirst in listOf(false, true)) for (alone in listOf(false, true)) for (turned in listOf(false, true)) for (holes in listOf(false, true)) {
                    if (other == "なし" && otherFirst) continue
                    cases++
                    val rows = Rows().triangle("親", 8.0, 9.0, 10.0, null, 0)
                    val moving = mutableSetOf("離した")
                    fun put(name: String, parent: String, kind: String, s: Int, edge: Double) {
                        when (kind) {
                            "なし" -> return
                            "台形" -> rows.trapezoid(name, edge, parent, s, 0).triangle("$name の先", 5.0, 6.0, 6.0, name, 2)
                            else -> rows.triangle(name, if (kind == "そのまま") edge else 6.0, 7.0, 8.0, parent, when (kind) { "そのまま" -> s; "段差" -> 2 + 2 * s; else -> 8 + s })
                                .triangle("$name の先", 7.0, 6.0, 5.0, name, 1)
                        }
                        if (parent == "離した") moving += listOf(name, "$name の先")
                    }
                    val o = 3 - side
                    fun putOther() = put("ほか", "親", other, o, if (o == 1) 9.0 else 10.0)
                    if (otherFirst) putOther()
                    rows.triangle("離した", 6.0, 7.0, 8.0, "親", 8 + side)
                    if (alone) rows.triangle("独立", 3.0, 4.0, 5.0, null, 0)
                    if (!otherFirst) putOther()
                    put("つぎ", "離した", next, 1, 7.0)

                    val doc = CsvCodec.parse(rows.csv)
                    val list = CsvCodec.build(doc)
                    if (turned) list.rotate(origin, 15f, 1)
                    fun shapes() = list.trilist + MixedShapes.of(doc, list).all.sortedBy { it.mynumber }
                    val before = shapes().map { it.vertices().map { p -> p.clone() } }
                    val outside = setOf(if (other == "台形") "ほか" else "", if (next == "台形") "つぎ" else "")
                    val order = rows.all.filter { it.removeSuffix(" の先") !in outside } + rows.all.filter { it.removeSuffix(" の先") in outside }
                    val number = order.indexOf("離した") + 1
                    val deductions = DeductionList()
                    if (holes) shapes().forEach { deductions.add(InputParameter("桝", "Circle", deductions.size()+1, 0.5f, point = it.centroid())) }
                    val area = deductions.getArea()
                    list.rotate(origin, 10f, number, true)
                    shapes().forEachIndexed { i, t ->
                        checkCorners(if (order[i] in moving) before[i].map { it.rotate(origin, 10.0) } else before[i], t)
                    }
                    assertEquals(area, deductions.getArea())
                    list.rotate(origin, -10f, number, true)
                    shapes().forEachIndexed { i, t -> checkCorners(before[i], t) }
            }
        assertEquals(720, cases)
    }

    @Test fun deletingADeductionRemovesTheSelectedOne() {
        var cases = 0
        for (count in 1..4) for (box in listOf(false, true)) for (sameName in listOf(false, true)) for (way in listOf("本体を触る", "旗を触る", "上下ボタン", "選ばない"))
                for (chosen in if (way == "選ばない") listOf(count) else (1..count).toList()) {
                    cases++

                    val list = DeductionList()
                    for (n in 1..count) list.add(Deduction(InputParameter(if (sameName) "桝" else "桝$n", if (box) "Box" else "Circle", n, 0.5f, if (box) 0.3f else 0f, point = PointXY(n.toFloat(), 1f))))
                    val saved = list.clone()
                    list.dedlist_.forEach { it.pointFlag = PointXY(it.point.x, -2.0) }
                    when (way) {
                        "本体を触る" -> list.current = list.getTapIndex(list[chosen].point) + 1
                        "旗を触る" -> list.current = list.getTapIndex(list[chosen].pointFlag) + 1
                        "上下ボタン" -> repeat(count - chosen) { list.addCurrent(-1) }
                        "選ばない" -> assertEquals(count, list.current)
                    }
                    assertEquals(chosen, list.current)
                    list.remove(list.current)
                    assertEquals(count - 1, list.current)
                    assertEquals((1..count).filter { it != chosen }, list.dedlist_.map { it.point.x.toInt() })
                    assertEquals((1 until count).toList(), list.dedlist_.map { it.num })
                    assertEquals(count, saved.size())
            }
        assertEquals(136, cases)
    }

    @Test fun aDeductionOutsideTheFiguresKeepsItsFlagBesideIt() {
        var cases = 0
        for (trapezoid in listOf(false, true)) for (box in listOf(false, true)) for (way in listOf("外に足す", "外へ移す", "移して名前を直す"))
                for (at in listOf(-15.0, 0.4, 15.0).let { all -> all.flatMap { x -> all.map { PointXY(x, it) } } }) {
                    cases++

                    val doc = CsvCodec.parse(Rows().triangle("親", 8, 9, 10, null, 0).also { if (trapezoid) it.trapezoid("他", 9, "親", 1, 0) }.csv)
                    val list = CsvCodec.build(doc)
                    val shapes = list.trilist + MixedShapes.of(doc, list).all
                    val d = Deduction(InputParameter("桝", if (box) "Box" else "Circle", 1, 0.6f, if (box) 0.5f else 0f, point = PointXY(at.x, -at.y)))
                    val deductions = DeductionList()
                    if (way == "外に足す") {
                        deductions.add(d)
                    } else {
                        val old = d.clone()
                        old.point = shapes.last().centroid()
                        old.flagOn(shapes.last(), 1f)
                        deductions.add(old)
                        deductions.replace(1, d)
                    }
                    if (way == "移して名前を直す") deductions[1].name = "直した桝"
                    assertTrue(deductions[1].point.lengthTo(PointXY(at.x, -at.y)) < 0.001)
                    if (shapes.none { it.containsPoint(at) }) {
                        d.flagOutside(1f)
                        assertTrue(d.point.lengthTo(d.pointFlag).toDouble() in 0.3..2.0)
                    }
            }
        assertEquals(108, cases)
    }

}
