package com.jpaver.trianglelist.editmodel

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.viewmodel.InputParameter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 親番号の検査 (TriangleList.resetFromParam / replace):
 * 1 番は親を持たず (pn <= 0)、2 番以降は自分より前の番号 (1 until number) のみ親にできる。
 * 自分自身・後ろの番号・範囲外の番号は拒否し、状態と CSV 保存行数を壊さないこと。
 */
class ParentNumberValidationTest {
    private val header = "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n"

    private fun sampleDrawing(): Pair<CsvCodec.CsvDoc, TriangleList> {
        val doc = CsvCodec.parse(
            header +
                "1,6.0,6.0,6.0,-1,-1,A\n" +
                "2,6.0,6.0,6.0,1,1,B\n" +
                "3,6.0,6.0,6.0,2,1,C\n" +
                "4,6.0,6.0,6.0,3,2,D\n"
        )
        return doc to CsvCodec.build(doc)
    }

    @Test
    fun resetFromParamRejectsSelfForwardOutOfRangeAndDetachParents() {
        for (number in 0..5) for (pn in -1..6) for (pl in listOf(1, 2)) {
            val (initialDoc, list) = sampleDrawing()
            val expectedValid = when {
                number !in 1..4 -> false
                number == 1 -> pn <= 0
                else -> pn in 1 until number
            }
            val beforeParents = (1..list.size()).map { list.getBy(it).parentnumber }
            val beforeNames = (1..list.size()).map { list.getBy(it).name }

            val ok = list.resetFromParam(InputParameter("X", "", number, 6f, 6f, 6f, pn, pl))
            assertEquals(expectedValid, ok, "number=$number, pn=$pn, pl=$pl")

            if (!expectedValid) {
                assertEquals(beforeParents, (1..list.size()).map { list.getBy(it).parentnumber }, "親番号が変わらない: number=$number, pn=$pn")
                assertEquals(beforeNames, (1..list.size()).map { list.getBy(it).name }, "名前が変わらない: number=$number, pn=$pn")
            } else if (number > 1) {
                assertEquals(pn, list.getBy(number).parentnumber, "正当な親番号へ更新: number=$number, pn=$pn")
            }

            // 保存を繰り返しても行数が増えず、再読み込みでも全 4 三角形が残ること
            var doc = initialDoc
            val sizes = List(5) { doc = CsvCodec.bake(list, doc); doc.figureRows.size }
            assertEquals(List(5) { 4 }, sizes, "保存ごとの行数: number=$number, pn=$pn")
            val reloaded = CsvCodec.build(CsvCodec.parse(CsvCodec.serialize(doc)))
            assertEquals(4, reloaded.size(), "再読み込み件数: number=$number, pn=$pn")
        }
    }

    @Test
    fun savingAgainDoesNotAddRowsWhenATriangleNamesItselfAsParent() {
        val doc0 = CsvCodec.parse(
            header +
                "1,6,6,6,-1,-1,A\n" +
                "2,6,6,6,1,1,B\n" +
                "3,6,6,6,2,1,C\n"
        )
        val list = CsvCodec.build(doc0)
        assertFalse(list.resetFromParam(InputParameter("B", "", 2, 6f, 6f, 6f, 2, 1)))
        var doc = doc0
        val sizes = List(5) { doc = CsvCodec.bake(list, doc); doc.figureRows.size }
        assertEquals(List(5) { 3 }, sizes, "保存するたびの図形の行数")
        assertEquals(1, list.getBy(2).parentnumber)
    }

    @Test
    fun resetFromParamAllowsEditingExistingIndependentNonRootTriangle() {
        val doc = CsvCodec.parse(
            header +
                "1,6.0,6.0,6.0,-1,-1,A\n" +
                "2,5.0,5.0,5.0,-1,-1,B\n"
        )
        val list = CsvCodec.build(doc)
        assertTrue(list.resetFromParam(InputParameter("B2", "", 2, 7f, 7f, 7f, -1, 0)))
        assertEquals("B2", list.getBy(2).name)
        assertEquals(7f, list.getBy(2).lengthA_)
        assertFalse(list.resetFromParam(InputParameter("B3", "", 2, 7f, 7f, 7f, 2, 1)))
    }

    @Test
    fun replaceRejectsSelfForwardAndOutOfRangeParents() {
        for (number in 0..5) for (pnum in -1..6) {
            val (_, list) = sampleDrawing()
            val expectedValid = number in 2..4 && pnum in 1 until number
            val beforeParents = (1..list.size()).map { list.getBy(it).parentnumber }

            val ok = list.replace(number, pnum)
            assertEquals(expectedValid, ok, "replace($number, $pnum)")

            if (!expectedValid) {
                assertEquals(beforeParents, (1..list.size()).map { list.getBy(it).parentnumber }, "replace($number, $pnum) で変わらない")
            } else {
                assertEquals(pnum, list.getBy(number).parentnumber, "replace($number, $pnum) で親が更新される")
            }
        }
    }
}
