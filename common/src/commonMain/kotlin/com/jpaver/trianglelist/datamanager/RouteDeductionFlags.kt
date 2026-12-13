package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Deduction

/**
 * 帯の向きに回転済みのモデル座標で、控除の旗揚げを群ごとに置く (規則は FlagRule)。
 * 境目サインは見ない。サインは割り付けで決まるペーパー空間のラベルで、旗の後から置く。
 */
internal object RouteDeductionFlags {
    /**
     * occupied は帯の外形 (横線の高さを決める)、labels は配置済みの固定物。可動の寸法・番号丸は含めない。
     * labels を省くと occupied 全部を相手に数える。
     */
    fun place(
        flags: List<Deduction>, road: List<PointXY>, occupied: List<List<PointXY>>,
        paperWidth: Double, height: Float, color: Int,
        seams: List<Pair<PointXY, PointXY>> = emptyList(),
        labels: List<List<PointXY>> = occupied,
        exposed: List<Pair<PointXY, PointXY>> = emptyList(),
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
        val up = points.map { p -> nearestExit(p, exposed) ?: FlagRule.upper(p.y, bottom, top) }
        val placed = FlagRule.layout(points, widths, outline, labels, limits, h * 0.5, h * 1.6, h * 1.4,
            preferUp = { up[it] })
        for (f in placed) {
            add(DrawPrim.Line(f.point, f.knee, color, annotation = true))
            add(DrawPrim.Line(f.lineStart, f.lineEnd, color, annotation = true))
            add(DrawPrim.Text(flags[f.index].infoStr, f.lineStart.plus(h * 0.5, h * 0.2), color, height, 0, 1))
        }
    }

    // 垂直に引いたとき最初に抜ける外周を選ぶ。共有辺と用紙の切れ目は出口にしない。
    private fun nearestExit(p: PointXY, edges: List<Pair<PointXY, PointXY>>): Boolean? {
        var above = Double.POSITIVE_INFINITY
        var below = Double.POSITIVE_INFINITY
        var onBoundary = false
        for ((a, b) in edges) {
            if (kotlin.math.abs(a.x - b.x) < 1e-9) continue
            val t = (p.x - a.x) / (b.x - a.x)
            if (t !in 0.0..1.0) continue
            val dy = a.y + t * (b.y - a.y) - p.y
            when {
                dy > 1e-9 -> above = minOf(above, dy)
                dy < -1e-9 -> below = minOf(below, -dy)
                else -> onBoundary = true
            }
        }
        // 外周上なら反対側の辺から離れる。等距離では帯全体の上下を使う。
        if (above == below) return null
        return if (onBoundary) above > below else above < below
    }
}
