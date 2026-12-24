package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.viewmodel.InputParameter
import com.jpaver.trianglelist.web.WebDeduction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 名前に区切り文字が入っていても、保存した CSV の列と行がずれないこと。
 * 公開済みの版と Web は囲みを知らず、行とカンマで切るだけなので、そう切って比べる。
 */
class CsvFieldTest {
    /** 入れる名前 → 保存される名前。 */
    private val names = buildMap {
        val signs = mapOf("," to "，", ",," to "，，", "\n" to " ", "\r\n" to " ", "\r" to " ", ",\n" to "，", "\n1,3,3,3\n" to " 1，3，3，3 ", "\"" to "\"", "\",\"" to "\"，\"", "，" to "，", "、" to "、")
        for ((raw, kept) in signs) for ((before, after) in listOf("甲" to "乙", "" to "乙", "甲" to "", "\"甲" to "乙\"")) {
            put(before + raw + after, (before + kept + after).let { if (raw == ",\n" ) before + "， " + after else it }.trim())
        }
    }

    private val base = "koujiname, k\nrosenname, r\ngyousyaname, g\nzumennum, 1/1\n" +
        "1,6,5,4,-1,-1,T,,,,2\n2,5,4,3,1,1\n" +
        "Rectangle,3,8,4,3,1,2,1,0,0,R,,,,3\n4,3,3,3,3,2,C\nListAngle, 0.0\nListScale, 1.0\nMemo, x\n"
    private val doc = CsvCodec.parse(base)

    private fun cells(csv: String) = csv.lines().map { line -> line.split(",").map { it.trim() } }

    /** [write] に目印の名前を渡した時と比べて、名前の欄のほかは何も変わらない。 */
    private fun assertOnlyTheNameChanges(place: String, write: (String) -> String) {
        val plain = cells(write(MARK))
        assertTrue(plain.any { MARK in it }, "$place: 名前が書かれていない")
        for ((raw, kept) in names) {
            val expected = plain.map { row -> row.map { if (it == MARK) kept else it } }
            assertEquals(expected, cells(write(raw)), "$place: ${raw.map { it.code }}")
        }
    }

    @Test
    fun aHeaderNameStaysInItsColumn() {
        val places = mapOf<String, (String) -> HeaderValues>(
            "工事名" to { HeaderValues(it, "r", "g", "1") }, "路線名" to { HeaderValues("k", it, "g", "1") },
            "施工会社" to { HeaderValues("k", "r", it, "1") }, "図面番号" to { HeaderValues("k", "r", "g", it) },
        )
        for ((place, header) in places) assertOnlyTheNameChanges(place) { CsvCodec.serialize(CsvCodec.bakeHeader(header(it), doc)) }
    }

    @Test
    fun aTriangleNameStaysInItsColumn() = assertOnlyTheNameChanges("三角形") { name ->
        val list = CsvCodec.build(doc)
        list.getBy(2).name = name
        CsvCodec.serialize(CsvCodec.bake(list, doc))
    }

    @Test
    fun aNameSavedOnTheWebStaysInItsColumn() {
        for (number in 1..4) assertOnlyTheNameChanges("Web の図形 $number") { name ->
            val list = CsvCodec.build(doc)
            val mixed = CsvCodec.buildMixed(doc, list)
            mixed.get(number).name = name
            CsvCodec.serialize(CsvCodec.bakeMixed(mixed, doc, list.angle, list.scale))
        }
    }

    @Test
    fun aNameTypedForATrapezoidOrItsChildStaysInItsColumn() {
        val list = CsvCodec.build(doc)
        val mixed = MixedShapes.of(doc, list)
        for (number in 3..4) assertOnlyTheNameChanges("表の図形 $number") { name ->
            val shape = mixed.numbered(number)!!
            val (a, b, c) = if (number == 3) Triple(4f, 8f, 3f) else Triple(3f, 3f, 3f)
            val line = MixedEdit.Line(a, b, c, name, shape.parentnumber, MixedEdit.codeOf(shape))
            CsvCodec.serialize(MixedEdit.replace(doc, list, number, line).doc!!)
        }
    }

    @Test
    fun aDeductionNameStaysInItsColumn() {
        for (type in listOf("Box", "Circle")) assertOnlyTheNameChanges("控除 $type") { name ->
            val input = InputParameter(name, type, 1, 0.5f, 0.4f, 0f, 1, CsvCodec.typeToInt(type), PointXY(1f, 1f), PointXY(2f, 2f))
            CsvCodec.serialize(CsvCodec.bakeDeductions(DeductionList().also { it.add(Deduction(input)) }, doc, 1f))
        }
    }

    @Test
    fun aDeductionPlacedOnTheWebStaysInItsColumn() = assertOnlyTheNameChanges("Web の控除") { name ->
        WebDeduction.placeDeduction(base, 1f, 1f, name, 0.5f, 0.4f, 1).also { assertTrue(it.isNotEmpty()) }
    }

    @Test
    fun aHeaderNameGivenToTheSketchStaysInItsColumn() {
        val answer = "三角,1,6,5,4,-,-,-\n三角,2,5,4,3,1,B,-"
        val places = mapOf<String, (String) -> SketchParseResult>(
            "工事名" to { SketchText.parseToCsv(answer, projectName = it) }, "路線名" to { SketchText.parseToCsv(answer, routeName = it) },
            "施工会社" to { SketchText.parseToCsv(answer, contractor = it) }, "図面番号" to { SketchText.parseToCsv(answer, drawingNumber = it) },
        )
        for ((place, parse) in places) assertOnlyTheNameChanges("写真 $place") { parse(it).csvText }
    }

    private companion object { const val MARK = "目印" }
}
