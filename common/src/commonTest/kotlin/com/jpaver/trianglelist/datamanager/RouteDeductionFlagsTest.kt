package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.label.LabelBox
import kotlin.test.Test
import kotlin.test.assertTrue

class RouteDeductionFlagsTest {
    private val h = 0.625f

    private fun shelf(d: Deduction): Pair<PointXY, PointXY> {
        val len = d.infoStr.length * h + 0.3f
        return d.pointFlag to d.pointFlag.plus(len.toDouble(), 0.0)
    }

    private fun textBox(prims: List<DrawPrim>): LabelBox {
        val t = prims.filterIsInstance<DrawPrim.Text>().single()
        val w = TextFit.estimateWidth(t.text, CapHeight(h)).toDouble()
        return LabelBox(PointXY(t.pos.x + w / 2, t.pos.y + h / 2), w, h.toDouble())
    }

    @Test
    fun 控除の旗は帯の寸法の文字や番号丸をよける() {
        // D 路線 Layout5: 控除の文字が寸法 12.0・3.5 や番号丸 270 の引出線に重なっていた (2026-12-12)
        val d = Deduction(1, "農集排", 0.66f, type = "Circle", point = PointXY(0.0, 0.0), pointFlag = PointXY(1.0, -2.0))
        val asDrawn = textBox(RouteDeductionFlags(h, 1, ::shelf).place(d.clone()))
        // ちょうど旗の文字の上に寸法の文字がある
        val dim = listOf(
            PointXY(asDrawn.center.x - 0.5, asDrawn.center.y - 0.3), PointXY(asDrawn.center.x + 0.5, asDrawn.center.y - 0.3),
            PointXY(asDrawn.center.x + 0.5, asDrawn.center.y + 0.3), PointXY(asDrawn.center.x - 0.5, asDrawn.center.y + 0.3),
        )
        val placed = RouteDeductionFlags(h, 1, ::shelf).place(d.clone(), obstacles = listOf(dim))
        val box = textBox(placed)
        val hit = dim.indices.any { box.intersectsSegment(dim[it], dim[(it + 1) % dim.size]) } || box.intersectsSegment(dim[0], dim[0])
        assertTrue(!hit, "控除の文字が寸法の文字に重なる")
        val leader = placed.filterIsInstance<DrawPrim.Line>().first()
        assertTrue(dim.indices.none { k -> RouteDeductionFlags.crosses(leader.p1, leader.p2, dim[k], dim[(k + 1) % dim.size]) }, "控除の引出線が寸法の文字を横切る")
    }

    @Test
    fun 控除の旗は図形の外に出す() {
        // 旗揚げを図形の外に出せば読める (2026-12-12 ユーザー)。D 路線 Layout4 の 16・21 は三角形の中に文字があった
        val band = listOf(PointXY(-10.0, -3.0), PointXY(10.0, -3.0), PointXY(10.0, 3.0), PointXY(-10.0, 3.0))
        for (flagAt in listOf(PointXY(1.0, 1.0), PointXY(-4.0, -1.5), PointXY(2.0, 2.5))) {
            val d = Deduction(1, "汚水", 0.97f, type = "Circle", point = PointXY(0.0, 0.0), pointFlag = flagAt)
            val placed = RouteDeductionFlags(h, 1, ::shelf).place(d, shapes = listOf(band))
            val box = textBox(placed)
            val inside = box.center.x in -10.0..10.0 && box.center.y in -3.0..3.0
            val cut = band.indices.any { box.intersectsSegment(band[it], band[(it + 1) % band.size]) }
            assertTrue(!inside && !cut, "旗 $flagAt: 文字が図形に掛かる (${box.center})")
            val shelfLine = placed.filterIsInstance<DrawPrim.Line>()[1]
            assertTrue(kotlin.math.abs(shelfLine.p1.y) <= 3.0 + h * 4, "旗 $flagAt: 図形から離れすぎ (${shelfLine.p1.y})")
        }
    }
}
