package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.DimAligns
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Triangle
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 配置の集計 (単位 6)。手で置いた箱・丸・辺で、各数が手で数えた値と一致することを確かめる。
 * 文字高 h = 1 なので、隙間と長さはそのまま文字高を 1 とした値になる。
 */
class PlacementStatsTest {
    private val h = 1.0
    private val r = 0.85
    private fun p(x: Double, y: Double) = PointXY(x, y)
    private fun box(x: Double, y: Double, w: Double = 2.0, hh: Double = 1.0) = LabelBox(p(x, y), w, hh)
    private fun dim(b: LabelBox, own: Pair<PointXY, PointXY>? = null) = PlacementStats.Dim(b, own)
    private fun gaps(overlap: Int, tight: Int, near: Int, clear: Int) = listOf(overlap, tight, near, clear)
    private fun PlacementStats.Gaps.counts() = listOf(overlap, under02, under05, clear)

    @Test
    fun 辺から離れた寸法は隙間の区分に入る() {
        // 辺 y=0。箱の下端は 0.5 と 0.3 (中心 1.0 と 0.8、高さ 1)
        val s = PlacementStats.measure(
            listOf(dim(box(2.0, 1.0)), dim(box(6.0, 0.8))), emptyList(), listOf(p(0.0, 0.0) to p(10.0, 0.0)), h)
        assertEquals(gaps(0, 0, 1, 1), s.dimensionGaps.counts())
        assertEquals(0.3, s.dimensionGaps.min, 1e-9)
    }

    @Test
    fun 重なる寸法は両方とも負の隙間() {
        // 幅 2 の箱を中心 1.5 だけずらす: x 方向に 0.5 めり込む
        val s = PlacementStats.measure(listOf(dim(box(0.0, 5.0)), dim(box(1.5, 5.0))), emptyList(), emptyList(), h)
        assertEquals(gaps(2, 0, 0, 0), s.dimensionGaps.counts())
        assertEquals(-0.5, s.dimensionGaps.min, 1e-9)
    }

    @Test
    fun 接する寸法は隙間0で重なりに数えない() {
        val s = PlacementStats.measure(listOf(dim(box(0.0, 5.0)), dim(box(2.0, 5.0))), emptyList(), emptyList(), h)
        assertEquals(gaps(0, 2, 0, 0), s.dimensionGaps.counts())
        assertEquals(0.0, s.dimensionGaps.min, 1e-9)
    }

    @Test
    fun 自分の辺は数えずほかの辺を横切れば重なり() {
        val edge = p(0.0, 0.0) to p(10.0, 0.0)
        // 自分の辺 (向きが逆でも同じ辺) にまたがる箱は、ほかに何も無ければ離れている
        val own = PlacementStats.measure(listOf(dim(box(5.0, 0.0), own = edge.second to edge.first)), emptyList(), listOf(edge), h)
        assertEquals(gaps(0, 0, 0, 1), own.dimensionGaps.counts())
        // 自分の辺でなければ重なり
        val other = PlacementStats.measure(listOf(dim(box(5.0, 0.0))), emptyList(), listOf(edge), h)
        assertEquals(gaps(1, 0, 0, 0), other.dimensionGaps.counts())
        // 縦の辺が箱を横切る
        val cross = PlacementStats.measure(listOf(dim(box(5.0, 3.0), own = edge)), emptyList(),
            listOf(edge, p(5.0, -5.0) to p(5.0, 5.0)), h)
        assertEquals(gaps(1, 0, 0, 0), cross.dimensionGaps.counts())
    }

    @Test
    fun 丸と辺_丸どうし_丸と寸法の隙間() {
        val edge = p(-5.0, 0.0) to p(5.0, 0.0)
        // 中心 y=1.0: 1.0 - 0.85 = 0.15。中心 y=0.5: 0.5 - 0.85 = -0.35
        val near = PlacementStats.measure(emptyList(), listOf(PlacementStats.Circle(p(0.0, 1.0), r, null)), listOf(edge), h)
        assertEquals(gaps(0, 1, 0, 0), near.circleGaps.counts())
        assertEquals(0.15, near.circleGaps.min, 1e-9)
        val on = PlacementStats.measure(emptyList(), listOf(PlacementStats.Circle(p(0.0, 0.5), r, null)), listOf(edge), h)
        assertEquals(gaps(1, 0, 0, 0), on.circleGaps.counts())
        // 丸どうしは中心間 2: 2 - 1.7 = 0.3
        val pair = PlacementStats.measure(emptyList(),
            listOf(PlacementStats.Circle(p(0.0, 10.0), r, null), PlacementStats.Circle(p(2.0, 10.0), r, null)), emptyList(), h)
        assertEquals(gaps(0, 0, 2, 0), pair.circleGaps.counts())
        // 丸と寸法: 箱の左端 x=1、丸の中心 x=0 → 1 - 0.85 = 0.15 (両方の側で数える)
        val mixed = PlacementStats.measure(listOf(dim(box(2.0, 0.0))), listOf(PlacementStats.Circle(p(0.0, 0.0), r, null)), emptyList(), h)
        assertEquals(gaps(0, 1, 0, 0), mixed.circleGaps.counts())
        assertEquals(gaps(0, 1, 0, 0), mixed.dimensionGaps.counts())
        assertEquals(0.15, mixed.dimensionGaps.min, 1e-9)
    }

    @Test
    fun 引出線の交差と長さ() {
        fun c(x: Double, y: Double, leader: Pair<PointXY, PointXY>?) = PlacementStats.Circle(p(x, y), r, leader)
        // 交わる 2 本 (X 字)
        val crossing = PlacementStats.measure(emptyList(), listOf(
            c(100.0, 0.0, p(0.0, 0.0) to p(4.0, 4.0)),
            c(200.0, 0.0, p(0.0, 4.0) to p(4.0, 0.0)),
        ), emptyList(), h)
        assertEquals(2, crossing.leaders)
        assertEquals(1, crossing.crossings)
        // 平行な 2 本と、端点で触れるだけの 1 本は交差に数えない。長さは 3, 4, 5
        val parallel = PlacementStats.measure(emptyList(), listOf(
            c(100.0, 0.0, p(0.0, 0.0) to p(3.0, 0.0)),
            c(200.0, 0.0, p(0.0, 1.0) to p(4.0, 1.0)),
            c(300.0, 0.0, p(0.0, 0.0) to p(-3.0, -4.0)),
            c(400.0, 0.0, null),
        ), emptyList(), h)
        assertEquals(4, parallel.circles)
        assertEquals(3, parallel.leaders)
        assertEquals(0, parallel.crossings)
        assertEquals(5.0, parallel.leaderMax, 1e-9)
        assertEquals(4.0, parallel.leaderMedian, 1e-9)
    }

    @Test
    fun 三角形の並びから寸法の置き方を数える() {
        val parent = Triangle(6f, 5f, 4f, PointXY(0f, 0f), 0f)
        val child = Triangle(parent, 1, 4f, 3f)
        val list = EditList<CycleShape>()
        list.add(parent)
        list.add(child)
        parent.dimVertical = DimAligns(1, 1, 3, 0) // C 辺が外
        child.dimVertical = DimAligns(1, 1, 1, 0)
        parent.dimHorizontal.b = 3 // B 辺を旗揚げ
        child.dimLift.b = 1 // 子の B 辺を浮かせ
        child.dimSlide.c = -1 // 子の C 辺を寄せ
        parent.pointnumber = parent.pointcenter // 中: 引出線なし
        child.pointnumber = PointXY(child.pointcenter.x + 20.0, child.pointcenter.y + 20.0) // 外: 引出線あり
        val s = PlacementStats.of(list, 0.5f)
        // 親は A・B・C、子は親と共有する A を書かないので B・C
        assertEquals(5, s.dimensions)
        assertEquals(1, s.flags)
        assertEquals(1, s.lifts)
        assertEquals(1, s.slides)
        assertEquals(1, s.outside)
        assertEquals(5, s.dimensionGaps.counts().sum())
        assertEquals(2, s.circles)
        assertEquals(1, s.leaders)
        assertEquals(0, s.crossings)
    }
}
