package com.jpaver.trianglelist

/** DXF の文字高さを、図形と同じ座標系で Android Paint の文字サイズに換算する。 */
internal fun drawingTextPaintSize(textHeight: Float, drawingScale: Float): Float =
    textHeight * drawingScale * 1.15f
