package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.test.Test
import kotlin.test.assertEquals

/** ページを描いても、書き直しても、控除は図の同じ所に同じ向きで出る。 */
class DeductionPlaceTest {
    private fun writer(type: String, angle: Int, sheetsInModel: Boolean = false) = CsvCodec.parse(
        "1,3.0,4.0,5.0,-1,-1\n2,5.0,4.0,4.0,1,1\nDeduction,1,枡,0.5,0.5,1,$type,0,1.0,-1.0,1.5,-1.5,$angle\n",
    ).let { doc ->
        DxfFileWriter(CsvCodec.build(doc)).apply {
            dedlist_ = CsvCodec.buildDeductions(doc)
            setNames("工事", "路線", "業者", "1")
            modelSpaceSheets = sheetsInModel
        }
    }

    private fun plain(w: DxfFileWriter) = StringBuilder().also { w.writer = it; w.save() }.toString()

    @Test
    fun pagesAndRewritesDoNotMoveOrTurnDeductions() {
        for (type in listOf("Box", "Circle")) for (angle in listOf(0, 30)) {
            val expected = plain(writer(type, angle))
            val layout = PaperLayout.compute("k", writer(type, angle))
            assertEquals(expected, layout.dxf, "$type $angle ページを描いた DXF")
            val again = layout.withTitles(layout.titles.copy(route = "別")).let { it.withTitles(layout.titles) }
            assertEquals(expected, again.dxf, "$type $angle 書き直した DXF")
            assertEquals(layout.sheets, again.sheets, "$type $angle 書き直したページ")
        }
    }

    @Test
    fun movingACopyLeavesTheOriginal() {
        val list = CsvCodec.buildDeductions(CsvCodec.parse("1,3.0,4.0,5.0,-1,-1\nDeduction,1,枡,0.5,0.5,1,Box,0,1.0,-1.0,1.5,-1.5,0\n"))
        val before = list.get(1).let { listOf(it.point.x, it.point.y, it.pointFlag.x, it.pointFlag.y) }
        list.clone().move(PointXY(10.0, 20.0))
        assertEquals(before, list.get(1).let { listOf(it.point.x, it.point.y, it.pointFlag.x, it.pointFlag.y) })
    }
}
