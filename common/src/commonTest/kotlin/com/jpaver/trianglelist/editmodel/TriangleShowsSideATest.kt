package com.jpaver.trianglelist.editmodel

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import kotlin.test.Test
import kotlin.test.assertEquals

/** 付け根 (A 辺) の寸法を自分で書くかは、番号や親の参照の残り方によらず、親の辺をそのまま使うかで決まる。 */
class TriangleShowsSideATest {
    private fun list(csv: String) = CsvCodec.build(CsvCodec.parse(csv))
    private fun shown(list: TriangleList) = (1..list.size()).map { list.getBy(it).showsSideA }
    private val chain = "1,3.0,4.0,5.0,-1,-1\n2,5.0,4.2,4.4,1,2\n3,4.4,4.6,4.8,2,2\n"

    @Test
    fun onlyTheRootOfAChainShowsItUnderAnyNumbering() {
        val expected = listOf(true, false, false)
        for (start in listOf(1, 2, 50)) {
            assertEquals(expected, shown(list(chain).numbered(start)), "開始 $start")
            assertEquals(expected, shown(list(chain).numbered(start).resetNumReverse()), "開始 $start 逆順")
        }
        assertEquals(expected, shown(list(chain).clone()))
    }

    /** 並びを逆にした一覧の先頭は、前の親を指したままでも親が無い。 */
    @Test
    fun theRootOfAReversedListShowsIt() = assertEquals(listOf(true, false, false), shown(list(chain).reverse()))

    @Test
    fun aTriangleOnATrapezoidDoesNotShowItEvenAsACopy() {
        val doc = CsvCodec.parse("Rectangle,1,6,4,3.5,-1,0,1,0,0\n2,3.5,3.1,3.2,1,2\n3,3.2,2.1,2.2,2,2\n")
        val triangles = MixedShapes.of(doc, CsvCodec.build(doc)).triangles
        assertEquals(listOf(false, false), triangles.map { it.showsSideA })
        assertEquals(listOf(false, false), triangles.map { it.clone().showsSideA })
    }

    /** A 辺に台形が付いても、三角形の親にはならない。 */
    @Test
    fun aRootWithATrapezoidOnItsBaseShowsIt() {
        val doc = CsvCodec.parse("1,3.0,4.0,5.0,-1,-1\nRectangle,2,6,3,2.5,1,0,0,0,0\n")
        val list = CsvCodec.build(doc)
        MixedShapes.of(doc, list)
        assertEquals(true, list.getBy(1).showsSideA)
        assertEquals(listOf(0, 1, 2), list.getBy(1).emitDimensionSpecs(1f).map { it.side })
    }

    /** 編集の表で先頭の三角形に親の番号を入れても、親は付かない。 */
    @Test
    fun aParentNumberTypedOnTheRootIsNotAParent() {
        for (parent in listOf(-1, 0, 1, 5)) {
            val list = list("1,3.0,4.0,5.0,-1,-1\n")
            list.resetFromParam(list.getBy(1).getParams().copy(pn = parent, pl = 1))
            assertEquals(true, list.getBy(1).showsSideA, "親 $parent")
        }
    }
}
