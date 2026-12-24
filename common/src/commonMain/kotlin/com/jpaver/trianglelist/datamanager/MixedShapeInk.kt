package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY

/** 編集画面に描く台形と、台形から先の三角形。図面の書き出しと同じ組み方をそのまま使う (実寸)。 */
object MixedShapeInk {
    fun of(shapes: MixedShapes, textSize: Float): List<DrawPrim> =
        if (shapes.isEmpty) emptyList() else Builder(textSize).build(shapes)

    private class Builder(textSize: Float) : DrawingFileWriter() {
        override var textscale_ = textSize
        override var BLUE = 5 // 画面の番号丸の青 (MyView が色番号 5 を青で描く)
        override fun writeLine(p1: PointXY, p2: PointXY, color: Int, scale: Float) = Unit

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
                shapes.triangles.flatMap { buildTrianglePrims(it) }).map(::onScreen)
        }
    }
}
