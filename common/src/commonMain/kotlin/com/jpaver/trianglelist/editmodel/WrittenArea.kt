package com.jpaver.trianglelist.editmodel

import kotlin.math.roundToLong

/*
 * 数量に使う面積。表に書く 0.01 m 単位の長さから整数で求めて 0.01 m2 に四捨五入する (0.005 は切り上げ)。
 * 座標や Float の長さから求めると、ちょうど 0.005 の面積がわずかに小さくなって切り捨てられ、計算書 (XLSX) と合わない。
 */

/** 表と計算書に書く長さ (0.01 m 単位)。 */
internal fun centimetres(length: Double): Long = (length * 100).roundToLong()

private fun hundredths(area: Long): Float = (area / 100.0).toFloat()

/** 台形。(下底 + 上底) × 高さ ÷ 2。 */
internal fun trapezoidArea(widthA: Double, widthB: Double, height: Double): Float =
    hundredths(((centimetres(widthA) + centimetres(widthB)) * centimetres(height) + 100) / 200)
