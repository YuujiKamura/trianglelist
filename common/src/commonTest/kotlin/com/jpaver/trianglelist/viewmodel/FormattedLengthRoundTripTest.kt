package com.jpaver.trianglelist.viewmodel

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedEdit
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.setLengthStr
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 0.01 m 刻みの長さを文字にして戻しても、値が変わらない。末尾の 0 は落として 1 桁にする。 */
class FormattedLengthRoundTripTest {
    private val all = 1..99999

    /** 0.01 m 単位の整数 [cents] の正しい書き方。1 桁の時は前に空白が付いて桁がそろう。 */
    private fun expected(cents: Int): String {
        val s = "${cents / 100}." + "${cents % 100}".padStart(2, '0')
        return if (cents % 10 == 0) " " + s.dropLast(1) else s
    }

    private fun none(bad: List<String>) = assertTrue(bad.isEmpty(), "${bad.size} 個: ${bad.take(12)}")

    @Test
    fun everyCentimetreIsWrittenAsEntered() = none(all.mapNotNull {
        val s = (it / 100f).formattedString(2)
        "${expected(it)}→$s".takeIf { _ -> s != expected(it) }
    })

    @Test
    fun everyCentimetreReadsBackAsTheSameValue() = none(all.mapNotNull {
        val v = it / 100f
        val s = v.formattedString(2)
        "$v→$s".takeIf { s.trim().toFloat() != v }
    })

    /** 面積のように 0.01f を掛けて作った値も同じに書く。負の値も桁の決めは同じ。 */
    @Test
    fun roundedAreasAndNegativeValuesFollowTheSameRule() {
        none(all.mapNotNull { "$it→${(it * 0.01f).formattedString(2)}".takeIf { _ -> (it * 0.01f).formattedString(2) != expected(it) } })
        none(all.mapNotNull {
            val s = (-it / 100f).formattedString(2)
            "$it→$s".takeIf { _ -> s.trim() != "-" + expected(it).trim() }
        })
    }

    /** 刻みに乗らない値は 2 桁へ四捨五入する。切り捨てない。 */
    @Test
    fun valuesOffTheGridAreRounded() = none((1..99999).mapNotNull {
        val v = it / 1000f
        "$v→${v.formattedString(2)}".takeIf { _ -> abs(v.formattedString(2).trim().toDouble() - v.toDouble()) > 0.005 + 1e-9 }
    })

    /** 桁数の決めが違う所。面積の略記は 1 桁、図面の文字の高さは整数 (末尾が 0 なら 1 桁)。 */
    @Test
    fun otherDigitCountsKeepTheirRule() {
        assertEquals(listOf(" 2.1", " 4.2", " 0.0"), listOf(2.11f, 4.2f, 0f).map { it.formattedString(1) })
        assertEquals(listOf(" 350.0", "  13", "  2"), listOf(350f, 12.51f, 2.11f).map { it.formattedString(0) })
        assertEquals("", (null as Float?).formattedString(2))
    }

    /** 台形は書いた文字が正本になる。表で足す・開く・保存し直すのどれでも変わらない。 */
    @Test
    fun aTrapezoidKeepsItsLengths() {
        val bad = mutableListOf<String>()
        for (i in 10..99999 step 7) {
            val cents = listOf(i, (i * 31) % 99990 + 10, (i * 57) % 99990 + 10)
            val (a, b, c) = cents.map { it / 100f }
            val want = listOf(b, a, c)
            fun lengths(doc: CsvCodec.CsvDoc) = doc.figureRows.single().chunks.subList(2, 5).map { it.trim().toFloat() }
            val doc = MixedEdit.add(CsvCodec.parse(""), TriangleList(), true, MixedEdit.Line(a, b, c, "", 0, 0)).doc!!
            val saved = CsvCodec.bakeMixed(CsvCodec.buildAll(doc), doc, null, null)
            val again = CsvCodec.parse(CsvCodec.serialize(saved))
            if (lengths(doc) != want || lengths(again) != want) bad += "$want→${lengths(doc)}→${lengths(again)}"
        }
        none(bad)
    }

    /** 台形の名前だけ直しても、どの長さも変わらない。 */
    @Test
    fun renamingATrapezoidKeepsItsLengths() {
        val list = TriangleList()
        val line = MixedEdit.Line(2.11f, 8.61f, 100.25f, "", 0, 0)
        val doc = MixedEdit.add(CsvCodec.parse(""), list, true, line).doc!!
        val next = MixedEdit.replace(doc, list, 1, line.copy(name = "No.1")).doc!!
        assertEquals(MixedShapes.of(doc, list).area(), MixedShapes.of(next, list).area())
        assertEquals(listOf("8.61", "2.11", "100.25"), next.figureRows.single().chunks.subList(2, 5))
    }

    /** 三角形の寸法の文字 (画面・紙・DXF・SFC の共通の元)。 */
    @Test
    fun aTriangleShowsItsLengths() {
        val t = CsvCodec.build(CsvCodec.parse("1,2.11,8.11,8.61,-1,-1\n")).get(1)
        t.setLengthStr()
        assertEquals(listOf("2.11", "8.11", "8.61"), listOf(t.strLengthA, t.strLengthB, t.strLengthC))
    }

    /** 円の控除は mm で書く。 */
    @Test
    fun everyMillimetreOfACircleIsWrittenAsEntered() = none((1..9999).mapNotNull {
        val info = Deduction(num = 1, name = "a", lengthX = it / 1000f, type = "Circle").getInfo()
        "$it→$info".takeIf { _ -> info != "1.a φ$it" }
    })
}
