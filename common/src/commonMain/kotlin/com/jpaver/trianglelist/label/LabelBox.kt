package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * テキスト実寸の回転付き矩形 (OBB = Oriented Bounding Box)。
 *
 * ラベル当たり判定 (ADR 0002 採用) の最下層 Measurement の中核。寸法値・番号サークル・
 * 控除名は「中心・幅・高さ・回転」で表せる実寸の矩形として扱い、辺や他ラベルとの
 * 「重なっている」事実を分離軸定理 (SAT) で判定する。状態は持たない (純幾何)。
 *
 * 交差判定に加えて重なり深さ (penetration depth, model mm) を返す。深さは
 * 「分離に必要な最小移動量」(SAT の MTV 大きさ、Ericson "Real-Time Collision
 * Detection" の標準形)。深さ 0 = 境界接触 (寄り添い)、深さ > 0 = めり込み、を
 * 観測層が区別できる素材になる ── 寸法値が自分の辺に接して置かれるのは正常配置
 * なので、接触とめり込みを同一視しない (rev1)。閾値での足切りはここではしない。
 *
 * 変数名規約 (ADR 0001 由来、scale/TextSizePolicy.kt に倣う): 寸法は単位 suffix を必ず持たせる。
 * widthMm / heightMm は model 空間のミリ (= paper mm × 縮尺分母)。無印 Float で渡り歩かない。
 *
 * @param center  矩形の中心 (model 空間)。
 * @param widthMm  回転前のローカル X 方向の幅 (model mm)。
 * @param heightMm 回転前のローカル Y 方向の高さ (model mm)。
 * @param rotationDeg 中心まわりの回転角 (度、反時計回り正 = PointXY.rotate と同じ向き)。
 */
class LabelBox(
    val center: PointXY,
    val widthMm: Double,
    val heightMm: Double,
    val rotationDeg: Double = 0.0,
) {
    /**
     * 4 隅を返す。順序は回転前ローカルで左下→右下→右上→左上 (反時計回り) を
     * 中心まわりに rotationDeg 回転したもの。SAT の軸算出と投影に使う。
     */
    fun corners(): List<PointXY> {
        val halfWidthMm = widthMm / 2.0
        val halfHeightMm = heightMm / 2.0
        val local = listOf(
            PointXY(center.x - halfWidthMm, center.y - halfHeightMm),
            PointXY(center.x + halfWidthMm, center.y - halfHeightMm),
            PointXY(center.x + halfWidthMm, center.y + halfHeightMm),
            PointXY(center.x - halfWidthMm, center.y + halfHeightMm),
        )
        return local.map { it.rotate(center, rotationDeg) }
    }

    /**
     * 外接 AABB の半径 (中心から角までの距離)。回転に依らない上限なので、
     * 「中心間距離がこれの和より遠ければ絶対に当たらない」の粗判定に使える。
     * 総当たりの前段でここを見るだけで、判定の大半 (遠い相手) を SAT に入れずに捨てられる。
     */
    val boundingRadiusMm: Double = sqrt(widthMm * widthMm + heightMm * heightMm) / 2.0

    /**
     * OBB 同士の交差判定 (分離軸定理)。
     * 境界接触 (面積ゼロのかすめ) は交差として扱う ── 重なりリスクを保守側に検出する。
     */
    fun intersects(other: LabelBox): Boolean = penetrationDepth(other) != null

    /**
     * OBB 同士の重なり深さ (model mm)。分離していれば null。
     * 0 = 境界接触 (contact)、> 0 = めり込み (intrusion) の素材。
     */
    fun penetrationDepth(other: LabelBox): Double? {
        val reach = boundingRadiusMm + other.boundingRadiusMm + 2 * EPS
        if (kotlin.math.abs(center.x - other.center.x) > reach ||
            kotlin.math.abs(center.y - other.center.y) > reach) return null
        val a = geometry()
        val b = other.geometry()
        var depth = Double.POSITIVE_INFINITY
        for (i in 0..3) {
            val c = if (i < 2) a else b
            val k = i % 2 * 2
            depth = min(depth, axisDepth(a, b, c[k], c[k + 1], c[k + 2], c[k + 3]))
            if (depth < -EPS) return null
        }
        return max(0.0, depth)
    }

    /**
     * OBB と線分 (辺セグメント) の交差判定 (SAT)。
     * 端点が box の辺にちょうど接触するケースは交差として扱う。
     */
    fun intersectsSegment(start: PointXY, end: PointXY): Boolean =
        penetrationDepthSegment(start, end) != null

    /**
     * OBB と線分の重なり深さ (model mm)。分離していれば null。
     * 線分が box の辺上を走る (寸法値が自分の辺に接して置かれる正常配置) なら 0、
     * 線分が box 内部を横切るなら「線分を box の外へ出すのに必要な移動量」> 0。
     * 退化線分 (長さ 0 = 点) は線分法線が消えるので box 2 軸だけで判定する。
     */
    fun penetrationDepthSegment(start: PointXY, end: PointXY): Double? {
        val reach = boundingRadiusMm + 2 * EPS
        if (center.x < min(start.x, end.x) - reach || center.x > max(start.x, end.x) + reach ||
            center.y < min(start.y, end.y) - reach || center.y > max(start.y, end.y) + reach) return null
        val a = geometry()
        val segment = doubleArrayOf(start.x, start.y, end.x, end.y)
        var depth = Double.POSITIVE_INFINITY
        for (i in 0..2) {
            val c = if (i == 2) segment else a
            val k = i % 2 * 2
            depth = min(depth, axisDepth(a, segment, c[k], c[k + 1], c[k + 2], c[k + 3]))
            if (depth < -EPS) return null
        }
        return max(0.0, depth)
    }

    /**
     * OBB と円の重なり深さ (model mm)。分離していれば null。
     * 閉形式: box ローカル座標で円中心を矩形にクランプした最近点との距離 d に対し
     * d ≤ r なら交差、深さ = r - d (境界接触で 0)。円中心が box 内部なら深さ = r。
     */
    fun penetrationDepthCircle(circleCenter: PointXY, radiusMm: Double): Double? {
        // 円中心を box ローカル (center 原点、回転を戻した軸並行) へ
        val unrotated = circleCenter.rotate(center, -rotationDeg)
        val localX = unrotated.x - center.x
        val localY = unrotated.y - center.y
        val clampedX = localX.coerceIn(-widthMm / 2.0, widthMm / 2.0)
        val clampedY = localY.coerceIn(-heightMm / 2.0, heightMm / 2.0)
        val distance = hypot(localX - clampedX, localY - clampedY)
        if (distance > radiusMm + EPS) return null
        return max(0.0, radiusMm - distance)
    }

    // PointXY is mutable. Reuse private corners only while the center stays put.
    private var cachedX = Double.NaN
    private var cachedY = Double.NaN
    private var cached: DoubleArray? = null

    /** [corners] を x, y の順に並べたもの。判定のたびに点を作らないために持つ。 */
    private fun geometry(): DoubleArray {
        val old = cached
        if (old != null && cachedX == center.x && cachedY == center.y) return old
        val points = corners()
        val xy = DoubleArray(8) { if (it % 2 == 0) points[it / 2].x else points[it / 2].y }
        cachedX = center.x
        cachedY = center.y
        cached = xy
        return xy
    }

    // 辺 (px,py)-(qx,qy) の法線への射影の重なり。b は箱 (4 点) か線分 (2 点)。
    private fun axisDepth(a: DoubleArray, b: DoubleArray, px: Double, py: Double, qx: Double, qy: Double): Double {
        val x = -(qy - py)
        val y = qx - px
        val length = sqrt(x * x + y * y)
        if (length == 0.0) return Double.POSITIVE_INFINITY
        val ux = x / length
        val uy = y / length
        var minA = Double.POSITIVE_INFINITY
        var maxA = Double.NEGATIVE_INFINITY
        var i = 0
        while (i < a.size) {
            val value = a[i] * ux + a[i + 1] * uy
            if (value < minA) minA = value
            if (value > maxA) maxA = value
            i += 2
        }
        var minB = Double.POSITIVE_INFINITY
        var maxB = Double.NEGATIVE_INFINITY
        i = 0
        while (i < b.size) {
            val value = b[i] * ux + b[i + 1] * uy
            if (value < minB) minB = value
            if (value > maxB) maxB = value
            i += 2
        }
        return min(maxA - minB, maxB - minA)
    }

    companion object {
        /**
         * 境界接触を交差に含めるための許容幅 (model mm)。図面知識ではなく幾何ロバスト性のため。
         * 観測層が contact (深さ ≤ EPS) / intrusion (深さ > EPS) を分ける基準にも使う。
         *
         * 値の根拠: 座標は model mm で ~2.4e4 に達し、Float の相対精度 ~1.2e-7 から
         * 絶対ノイズは ~3e-3 mm、回転 (sin/cos 経由) でさらに積む。1e-4 ではノイズが
         * EPS を超えて「辺上に正確に置かれた回転寸法値」が偽 intrusion になった
         * (sample.dxf rot=84°/349°/76° で実測)。1e-2 mm はノイズの上、かつ視認可能な
         * 幾何のはるか下 (1/50 図面で紙 0.0002 mm)。
         */
        const val EPS: Double = 1e-2
    }
}
