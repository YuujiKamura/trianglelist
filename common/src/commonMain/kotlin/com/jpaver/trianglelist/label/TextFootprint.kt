package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.TextFit

/**
 * 文字の外形 (ADR 0012 A)。図面に書く文字の大きさを決めるのはここだけ。
 *
 * 置く処理 (旗揚げ線の長さ・置き位置)、避ける処理 (自動配置)、割り付け (帯の外形)、検査は
 * すべてこの幅と高さを使う。見積もりが 1 つなので、判定で見た箱と描いた文字がずれない。
 *
 * 決定的に計算する (実フォントは測らない)。DXF を開く CAD がどのフォントで描くかは
 * こちらで決められないので、手元のフォントを測っても相手の幅にはならない (TextFit の方針)。
 *
 * height は文字高 = キャップハイト (DXF の group code 40)。座標系は呼び出し側のまま。
 */
object TextFootprint {

    /** 数字のインクの高さ / キャップハイト。MS Gothic の実測 (LabelMetricsDivergenceTest)。 */
    const val INK_PER_CAP: Double = 1.0146

    /** 1 em / キャップハイト。 */
    val EM_PER_CAP: Double get() = 1.0 / TextFit.ASSUMED_CAP_HEIGHT_RATIO

    fun isHalfWidth(ch: Char): Boolean {
        val code = ch.code
        return code in 0x20..0x7E || code in 0xFF61..0xFF9F
    }

    /** 文字列の幅。半角 0.5 em、全角 1.0 em。 */
    fun width(text: String, height: Double): Double {
        val em = height * EM_PER_CAP
        return text.sumOf { if (isHalfWidth(it)) 0.5 else 1.0 } * em
    }

    /** 文字の箱の高さ。 */
    fun height(height: Double): Double = height * INK_PER_CAP

    /**
     * 基準点から見た、回す前の箱 (左, 右, 下, 上)。
     * alignH: 0=左 1=中央 2=右。alignV: 0=ベースライン 1=下 2=中央 3=上 (DXF と同じ)。
     */
    fun local(text: String, height: Double, alignH: Int, alignV: Int): LabelMetrics.InkBox {
        // 寄せは送り幅 (空白を含む) で決まり、インクは前後の空白を除いた範囲に乗る。
        // 寸法の文字列は先頭に空白を持つ (" 1.6") ので、空白まで箱に入れると短い辺で箱が辺より長くなる
        val w = width(text, height)
        val h = height(height)
        val left = when (alignH) { 1 -> -w / 2; 2 -> -w; else -> 0.0 }
        val bottom = when (alignV) { 2 -> -h / 2; 3 -> -h; else -> 0.0 }
        val lead = width(text.takeWhile { it == ' ' }, height)
        val trail = width(text.takeLastWhile { it == ' ' }, height)
        val inkLeft = if (lead + trail >= w) left else left + lead
        val inkRight = if (lead + trail >= w) left + w else left + w - trail
        return LabelMetrics.InkBox(inkLeft, inkRight, bottom, bottom + h)
    }

    /** 基準点 anchor のまわりに angleDeg 回した箱。 */
    fun box(text: String, height: Double, alignH: Int, alignV: Int, angleDeg: Double, anchor: PointXY): LabelBox {
        val l = local(text, height, alignH, alignV)
        val center = PointXY(anchor.x + (l.leftMm + l.rightMm) / 2, anchor.y + (l.bottomMm + l.topMm) / 2)
            .rotate(anchor, angleDeg)
        return LabelBox(center, l.rightMm - l.leftMm, l.topMm - l.bottomMm, angleDeg)
    }
}
