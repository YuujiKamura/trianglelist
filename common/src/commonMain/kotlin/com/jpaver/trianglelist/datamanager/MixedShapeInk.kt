package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle

/** 編集画面に描く台形と、台形から先の三角形。図面の書き出しと同じ組み方をそのまま使う (実寸)。 */
object MixedShapeInk {
    fun of(shapes: MixedShapes, textSize: Float): List<DrawPrim> =
        if (shapes.isEmpty) emptyList() else Builder(textSize).build(shapes)

    private class Builder(textSize: Float) : DrawingFileWriter() {
        override var textscale_ = textSize
        override var BLUE = 5 // 画面の番号丸の青 (MyView が色番号 5 を青で描く)
        override fun writeLine(p1: PointXY, p2: PointXY, color: Int, scale: Float) = Unit

        /** 必ず親があるので、付け根の寸法は親の辺と違う時だけ書く (DxfFileWriter と同じ)。 */
        override fun showsSideA(tri: Triangle) = tri.connectionSide > 2 || tri.cParam_.type != 0

        /**
         * 段差で付いた三角形の付け根の数字は、親の幅の数字と同じ線に並ぶ。親の側に出すと 1 つの数字に見えるので、
         * 自分の図形の中で、辺と番号丸に掛からない所へ置く。手で動かした数字はそのまま。置き方は図形に残さない (保存に入れない)。
         */
        private fun stepPrims(tri: Triangle): List<DrawPrim> {
            if (!showsSideA(tri) || tri.dim.flag[0].isMovedByUser || tri.dim.horizontal.a > 2) return buildTrianglePrims(tri)
            val (vertical, slide) = tri.dimVertical to tri.dimSlide
            try {
                val best = listOf(1, 3).flatMap { v -> (-8..8).map { v to it } }.minBy { (v, s) ->
                    tri.dimVertical = vertical.copy(a = v)
                    tri.dimSlide = slide.copy(a = s)
                    outside(tri) + kotlin.math.abs(s) * 0.01
                }
                tri.dimVertical = vertical.copy(a = best.first)
                tri.dimSlide = slide.copy(a = best.second)
                return buildTrianglePrims(tri)
            } finally {
                tri.dimVertical = vertical
                tri.dimSlide = slide
            }
        }

        /** A 辺の数字が三角形からはみ出すか番号丸に掛かる度合い。親の側へ出るのが一番悪い。 */
        private fun outside(tri: Triangle): Double {
            val place = tri.dimensionPlacement(0, viewRight)
            val rad = place.angle * kotlin.math.PI / 180
            val (cos, sin) = kotlin.math.cos(rad) to kotlin.math.sin(rad)
            val half = tri.strLengthA.trim().length * 0.25 * textscale_
            val low = when (place.verticalDxf) { 1 -> 0.0; 3 -> -1.0; else -> -0.5 } * textscale_
            fun at(x: Double, y: Double) = place.dimpoint.plus(x * cos - y * sin, x * sin + y * cos)
            val box = listOf(-half, 0.0, half).flatMap { x -> listOf(low, low + textscale_ / 2, low + textscale_).map { at(x, it) } }
            val corners = tri.vertices()
            // 辺ごとに、内側なら正になる距離
            fun inner(i: Int, p: PointXY): Double {
                val (a, b, c) = List(3) { corners[(i + it) % 3] }
                val along = b.minus(a)
                val sign = if (along.outerProduct(c.minus(a)) < 0) -1 else 1
                return sign * along.outerProduct(p.minus(a)) / a.lengthTo(b)
            }
            val gap = textscale_ * 0.05
            val middle = at(0.0, low + textscale_ / 2)
            return (if (inner(0, middle) < 0) 100.0 else 0.0) +
                box.count { p -> (1..2).any { inner(it, p) < gap } } +
                box.count { it.lengthTo(tri.pointnumber) < textscale_ * 0.85 + gap }
        }

        /** 画面の三角形と同じ色にする。青いのは番号の丸と中心線だけで、測点名 (旗の線は annotation) や数字は白 (図面の色分けとは別)。 */
        private fun onScreen(prim: DrawPrim): DrawPrim = when (prim) {
            is DrawPrim.Text -> prim.copy(color = WHITE)
            is DrawPrim.Line -> if (prim.annotation) prim.copy(color = WHITE) else prim
            else -> prim
        }

        fun build(shapes: MixedShapes): List<DrawPrim> {
            shapes.rectangles.forEach { it.applyDimTextSize(textscale_) } // 数字と番号丸のよけ幅は文字の大きさで決まる
            return (shapes.rectangles.flatMap { buildRectangleHatchPrims(it) } +
                shapes.triangles.flatMap { buildTriangleHatchPrims(it) } +
                shapes.rectangles.flatMap { buildRectanglePrims(it, it.mynumber) } +
                shapes.triangles.flatMap { stepPrims(it) }).map(::onScreen)
        }
    }
}
