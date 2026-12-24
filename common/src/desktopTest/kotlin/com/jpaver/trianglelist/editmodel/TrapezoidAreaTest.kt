package com.jpaver.trianglelist.editmodel

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** 台形の面積は、表に書く 0.01 m 単位の長さから (下底 + 上底) × 高さ ÷ 2 を求め、0.005 を切り上げる。 */
class TrapezoidAreaTest {
    /** 延長 × 両幅 × 寄せ × 回転の総当たり。どこにどう置いても同じ面積になる。 */
    @Test
    fun areaRoundsHalfUpFromTheWrittenLengths() {
        var n = 0
        val bad = mutableListOf<String>()
        val placements = (0..2).flatMap { lcr -> listOf(0.0, 37.0, 180.0).map { lcr to it } }
        for (h in 100..1500 step 7) for (a in 200..700 step 13) for (b in 200..700 step 17) {
            val (lcr, angle) = placements[n++ % placements.size]
            val exact = BigDecimal((a + b).toLong() * h).divide(BigDecimal(20000)).setScale(2, RoundingMode.HALF_UP)
            val area = Rectangle(h / 100.0, a / 100.0, b / 100.0, angle, alignment = lcr).getArea()
            if (area != exact.toFloat()) bad += "延長${h / 100.0} 幅${a / 100.0}・${b / 100.0} 寄せ$lcr 角度$angle: $area (正 $exact)"
        }
        assertTrue(bad.isEmpty(), "${bad.size}/$n " + bad.take(6))
    }

    /** 0.005 の境目だけを、親の辺・横腹でつながる場合も含めて見る。 */
    @Test
    fun areaRoundsHalfUpWhereverItIsAttached() {
        val bad = mutableListOf<String>()
        var n = 0
        for (parentKind in listOf("なし", "三角形", "台形")) for (side in 1..2) for (type in 0..2) for (ownSide in listOf(0, 1, 3)) for (lcr in 0..2)
            for ((h, a, b) in listOf(Triple(1.0, 2.13, 2.34), Triple(1.0, 2.26, 6.93), Triple(5.01, 3.0, 3.1), Triple(7.3, 2.11, 2.14))) {
                val parent: CycleShape? = when (parentKind) { "三角形" -> Triangle(6f, 7.21f, 8.37f); "台形" -> Rectangle(9.0, 6.0, 5.0); else -> null }
                if (parent == null && (ownSide != 0 || side != 1 || type != 0)) continue
                val r = Rectangle(h, a, b, nodeA = parent, side = side, alignment = lcr)
                r.cParam_ = ConnParam(side, type, lcr, a.toFloat())
                r.ownSide = ownSide
                n++
                val (ca, cb, ch) = listOf(r.widthA, r.widthB, r.height).map { Math.round(it * 100) }
                val exact = BigDecimal((ca + cb) * ch).divide(BigDecimal(20000)).setScale(2, RoundingMode.HALF_UP)
                if (abs(r.getArea() - exact.toFloat()) > 0f) bad += "$parentKind 辺$side type$type 自分の辺$ownSide 寄せ$lcr $h×$a×$b: ${r.getArea()} (正 $exact)"
            }
        assertTrue(bad.isEmpty(), "${bad.size}/$n " + bad.take(6))
    }
}
