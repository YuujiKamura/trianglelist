package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Deduction

/**
 * 帯の向きに回転済みのモデル座標で、控除の旗揚げを群ごとに置く (規則は FlagRule)。
 * 境目サインは見ない。サインは割り付けで決まるペーパー空間のラベルで、旗の後から置く。
 */
internal object RouteDeductionFlags {
    /**
     * occupied は帯の外形 (横線の高さを決める)、labels はその中の寸法・番号丸 (横切る数を少なくする相手)。
     * labels を省くと occupied 全部を相手に数える。
     */
    fun place(
        flags: List<Deduction>, road: List<PointXY>, occupied: List<List<PointXY>>,
        paperWidth: Double, height: Float, color: Int,
        seams: List<Pair<PointXY, PointXY>> = emptyList(),
        labels: List<List<PointXY>> = occupied,
    ): List<DrawPrim> = buildList {
        val h = height.toDouble()
        val top = road.maxOf { it.y }
        val bottom = road.minOf { it.y }
        val outline = occupied + road.chunked(3)
        val bounds = occupied.flatten() + road + flags.map { it.point }
        val center = (bounds.minOf { it.x } + bounds.maxOf { it.x }) / 2
        val limits = FlagRule.Limits(seams, center - paperWidth / 2, center + paperWidth / 2, h)
        val points = flags.map { it.point }
        val widths = flags.map { TextFit.estimateWidth(it.infoStr, CapHeight(height)) + h }
        // 文字は横線の上に載る。下側は文字の高さぶん余計に外へ出す。同じ側を選ぶ順は群の中心に近い側が先。
        val placed = FlagRule.layout(points, widths, outline, labels, limits, h * 0.5, h * 1.6, h * 1.4) { group ->
            FlagRule.upper(group.sumOf { points[it].y } / group.size, bottom, top)
        }
        for (f in placed) {
            add(DrawPrim.Line(f.point, f.knee, color, annotation = true))
            add(DrawPrim.Line(f.lineStart, f.lineEnd, color, annotation = true))
            add(DrawPrim.Text(flags[f.index].infoStr, f.lineStart.plus(h * 0.5, h * 0.2), color, height, 0, 1))
        }
    }
}
