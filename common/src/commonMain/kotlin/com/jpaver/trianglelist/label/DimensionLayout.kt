package com.jpaver.trianglelist.label

import com.example.trilib.PointXY

/**
 * 寸法値のデフォルト配置の計算結果 (ADR 0003 の「式」層の出力)。
 * offsetV は dimpoint に織り込まれない (DimOnPath と同じ。描画側が法線方向に適用する)。
 */
data class DimensionPlacement(
    val dimpoint: PointXY,
    val offsetH: Double,
    val offsetV: Double,
    val verticalDxf: Int,
    val pointA: PointXY,
    val pointB: PointXY,
    val clockwise: String,
    /** 文字の角度 (度、0..360)。pointA -> pointB の向き。書き出しはこれをそのまま使う */
    val angle: Double = 0.0
)

/**
 * 寸法値のデフォルト配置式 (ADR 0003 Phase 1)。
 * app/editmodel/DimOnPath.kt の式を common に引っ越した pure 実装。状態を持たない。
 *
 * gapPaperMm=0 のとき DimOnPath と数値同値であることが唯一最大の要件。
 * gapPaperMm>0 は AutoCAD DIMGAP 相当の口 (Phase 4 で使う)。紙 mm を scale で
 * モデル単位に直し、最終 offsetV と同じ向き (寸法線からテキストを離す向き) に加算する。
 */
object DimensionLayout {

    // 実行時（LiveModelCP等）にリビルドなしで差し替え可能な配置係数
    var flagGapFactor: Double = 0.5
    var flagPadFactor: Double = 0.4
    var flagFallbackFactor: Double = 2.5
    var inwardShiftRatio: Double = 0.1

    // horizontal (DimOnPath と同じ int コード、CSV 永続化済みのため変更不可)
    const val CENTER = 0
    const val INRIGHT = 1
    const val INLEFT = 2
    const val OUTERRIGHT = 3
    const val OUTERLEFT = 4

    // vertical (1=下/外、3=上/内、4=測点名)
    const val SIDE_SOKUTEN = 4
    const val UPPER = 3
    const val LOWER = 1
    const val INNER = 3
    const val OUTER = 1

    /** 旗揚げ線の長さと置き位置に使う文字幅。外形は TextFootprint だけが決める (ADR 0012) */
    internal fun estimateTextWidth(text: String, dimHeight: Double): Double = TextFootprint.width(text, dimHeight)

    fun layout(
        leftP: PointXY,
        rightP: PointXY,
        vertical: Int,
        horizontal: Int,
        scale: Double = 1.0,
        dimheight: Double = 0.05,
        gapPaperMm: Double = 0.0,
        text: String = "",
        forward: PointXY? = null,
        viewRight: PointXY? = null,
        lift: Double = 0.0,
        slide: Double = 0.0,
    ): DimensionPlacement {
        val offsetUpper = -dimheight * 0.2
        val offsetLower = dimheight * 0.9

        var v = vertical
        var pointA = leftP
        var pointB = rightP
        var offsetH = 0.0
        var offsetV = 0.0
        var clockwise = "C"

        if (v == 1) offsetV = offsetLower
        if (v == 3) offsetV = offsetUpper

        if (vertical == SIDE_SOKUTEN) {
            // 測点名: 辺の進行方向の手前外側に旗状に置く。horizontal は左右の別 (1 で逆側)
            var lp = leftP
            var rp = rightP
            if (horizontal == 1) {
                lp = rightP
                rp = leftP
            }
            val span = flagSpan(lp, rp, text, dimheight, scale)
            pointA = span.pointA
            pointB = span.pointB
            // 文字は pointA -> pointB に沿って書かれ、文字の頭は進行の左を向く。
            // forward (測点を持つ図形の内側 = 次の番号 = 終点の側) があれば頭をそちらへ向ける。
            // 無ければ従来どおり y 降順 (横に流れる路線で上下逆さまにならない) に正規化する。
            // y 降順は路線を回して置くと辺のわずかな傾きで向きが入れ替わる (2026-12-12 実例の本線)。
            val swap = if (forward != null) !headsToward(pointA, pointB, forward) else pointA.y < pointB.y
            if (swap) {
                val tmp = pointA
                pointA = pointB
                pointB = tmp
            }
        } else {
            val lineLength = leftP.lengthTo(rightP)
            val habayose = lineLength * inwardShiftRatio

            when (horizontal) {
                CENTER -> {}
                INRIGHT -> offsetH = -habayose
                INLEFT -> offsetH = habayose
                OUTERRIGHT -> {
                    val outer = if (SolverProfilePolicy.active.useTextWidthForDimFlags) {
                        flagSpan(rightP, leftP, text, dimheight, scale)
                    } else {
                        pointsOuter(rightP, leftP, lineLength, scale, text, dimheight)
                    }
                    pointA = outer.pointA
                    pointB = outer.pointB
                    offsetH = outer.offsetH
                    // DimOnPath.kt:74 の vertical=flip(vertical) は、OUTER/INNER (L102-105) が
                    // init ブロックより後に宣言されているため init 実行中は両方 0 のままで、
                    // 実際には常に vertical=0 を代入する (意図された上下反転は機能していない)。
                    // Phase 1 は数値同値が要件のためこの実挙動を保存する。
                    v = 0
                }
                OUTERLEFT -> {
                    val outer = if (SolverProfilePolicy.active.useTextWidthForDimFlags) {
                        flagSpan(leftP, rightP, text, dimheight, scale)
                    } else {
                        pointsOuter(leftP, rightP, lineLength, scale, text, dimheight)
                    }
                    pointA = outer.pointA
                    pointB = outer.pointB
                    offsetH = outer.offsetH
                }
            }

            // 寄せ (ADR 0012): 中央・寄せの位置から辺に沿って slide だけずらす。leftP -> rightP の向きが正
            if (horizontal <= INLEFT) offsetH += slide

            // 上下逆さまにならない様に反転 (DimOnPath は AB swap + offsetH 符号反転 +
            // offsetV の入れ替えのみ。vertical 変数は反転しない)
            if (reversed(pointA, pointB, viewRight, forward)) {
                clockwise = "A"
                offsetH = -offsetH
                val tmp = pointA
                pointA = pointB
                pointB = tmp
                if (v == 1) offsetV = offsetUpper
                if (v == 3) offsetV = offsetLower
            }
        }

        // pointA==pointB (長さ 0 の旗線) だと offset の normalize() が零ベクトルを割って
        // NaN を返し、DXF に "NaN" 座標が出て CAD が原点に描く (2026-06-22 552070ca の回帰)。
        // 移動量が無い / 移動方向が定まらない場合は中点をそのまま使う。
        val mid = pointA.calcMidPoint(pointB)
        var dimpoint = if (offsetH == 0.0 || pointA.lengthTo(pointB) == 0.0) mid
                       else mid.offset(pointB, offsetH)
        val dxfVertical = verticalDxf(reversed(leftP, rightP, viewRight, forward), v)

        // 浮かせ (ADR 0012): 辺の上の位置のまま、辺から離れる向きへ lift だけずらす。
        // 文字の側 (DXF の垂直位置合わせ / 画面の offsetV の符号) へ遠ざける。旗揚げと測点には使わない。
        if (lift != 0.0 && vertical != SIDE_SOKUTEN && horizontal <= INLEFT && offsetV != 0.0 && pointA.lengthTo(pointB) > 0.0) {
            offsetV += if (offsetV > 0.0) lift else -lift
            val a = textAngle(pointA, pointB) * kotlin.math.PI / 180
            val sign = if (dxfVertical == LOWER) 1.0 else -1.0
            dimpoint = PointXY(dimpoint.x - kotlin.math.sin(a) * lift * sign, dimpoint.y + kotlin.math.cos(a) * lift * sign)
        }

        // DIMGAP 相当 (Phase 4 の口)。gap=0 なら一切触らない = DimOnPath と同値。
        // 測点名 (offsetV=0) は寸法値ではないため gap 対象外。
        if (gapPaperMm != 0.0 && offsetV != 0.0) {
            val gapModel = gapPaperMm * scale
            offsetV += if (offsetV > 0.0) gapModel else -gapModel
        }

        return DimensionPlacement(
            dimpoint = dimpoint,
            offsetH = offsetH,
            offsetV = offsetV,
            verticalDxf = dxfVertical,
            pointA = pointA,
            pointB = pointB,
            clockwise = clockwise,
            angle = textAngle(pointA, pointB)
        )
    }

    private data class OuterPoints(
        val pointA: PointXY,
        val pointB: PointXY,
        val offsetH: Double
    )

    // 測点下線・左右旗揚げ共通: 文字幅 + 余白ぶんだけ延長線上に隙間をとって旗区間を置く
    private fun flagSpan(
        anchor: PointXY,
        away: PointXY,
        text: String,
        dimheight: Double,
        scale: Double,
    ): OuterPoints {
        val textWidth = estimateTextWidth(text, dimheight)
        val sukima = flagGapFactor * scale
        val flagLength = if (text.isNotEmpty()) textWidth + (dimheight * flagPadFactor) else flagFallbackFactor * scale
        return OuterPoints(
            pointA = anchor.offset(away, -(sukima + flagLength)),
            pointB = anchor.offset(away, -sukima),
            offsetH = 0.0,
        )
    }

    // 既定の DimOnPath 互換旗揚げ式 (useTextWidthForDimFlags=false 時)。
    // 大縮尺 (1/50 等) で scale=1.0 のままだと 0.5m の隙間と 3m の旗が紙面上で数 cm に膨れ、
    // 短い辺の寸法が図から大きく離れて浮くため、文字高が scale より十分小さい時は文字幅基準の旗に抑える。
    private fun pointsOuter(
        leftP: PointXY,
        rightP: PointXY,
        lineLength: Double,
        scale: Double,
        text: String = "",
        dimheight: Double = 0.05,
    ): OuterPoints {
        if (text.isNotEmpty() && dimheight > 0.0 && dimheight < 0.25 * scale && lineLength < 0.5 * scale) {
            val textWidth = estimateTextWidth(text, dimheight)
            val sukima = dimheight * 1.0
            val flagLength = textWidth + dimheight * 0.6
            return OuterPoints(
                pointA = leftP.offset(rightP, -(sukima + flagLength)),
                pointB = leftP.offset(rightP, -sukima),
                offsetH = 0.0,
            )
        }
        val sukima = 0.5 * scale
        val movement = sukima + lineLength
        val hataage = -3 * scale
        val habayose = -lineLength * 0.05
        return OuterPoints(
            pointA = leftP.offset(rightP, hataage),
            pointB = rightP.offset(leftP, movement),
            offsetH = habayose,
        )
    }

    // 文字を裏返したかで上下を反転する (DXF の垂直位置合わせコード)。置く側は辺に対して変わらない
    private fun verticalDxf(reversed: Boolean, vertical: Int): Int {
        if (vertical == OUTER) return if (reversed) LOWER else UPPER
        return if (reversed) UPPER else LOWER
    }

    /** a -> b の向き (度、0..360)。式は旧 calcDimAngle と同じで、向きが変わらない文字の数値を保つ */
    private fun textAngle(a: PointXY, b: PointXY): Double {
        var angle = -(kotlin.math.atan2(b.x - a.x, b.y - a.y) * 180 / kotlin.math.PI) + 90.0
        if (angle < 0.0) angle += 360.0
        if (angle >= 360.0) angle -= 360.0
        return angle
    }

    /** 縦の文字を右から読む側に寄せる幅 (度)。JIS B 0001:2019 の寸法数値の向き (MONOist の抜粋で確認、原文未確認) */
    const val READABLE_SLACK_DEG = 30.0

    /**
     * 文字の読む向きの規則 (ADR 0011)。アプリで文字の向きを決めるのはここだけ。
     * from -> to に沿って書く文字を裏返すべきか。
     *  - forward がある文字 (A 辺の寸法。親側で B/C 辺として書く子の A 辺も含む) は、ビューの上で縦に近い (右向きと 45 度を超えて交わる) とき
     *    図形の進む向きに従い、文字の頭を forward の側 (自分の図形の内側 = 終点の側) へ向ける。
     *    横に近い A 辺は下の規則のまま (頭を内側へ向けると逆さになるため)。
     *  - それ以外はビューの右向き viewRight (省略時はモデルの +x = 画面の右) から見た角度が
     *    [-90+30, 90+30) に入るように置く。紙の下辺か右辺から読め、縦は下から上へ読む。
     * 自動割り付けは区間を回して置くので、その区間を置いた用紙の右向き (モデルでの向き) を viewRight に渡す。
     */
    fun reversed(from: PointXY, to: PointXY, viewRight: PointXY?, forward: PointXY? = null): Boolean {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val view = if (viewRight == null) 0.0 else kotlin.math.atan2(viewRight.y, viewRight.x) * 180 / kotlin.math.PI
        val a = ((kotlin.math.atan2(dy, dx) * 180 / kotlin.math.PI - view) % 360.0 + 540.0) % 360.0 - 180.0
        if (forward != null && kotlin.math.abs(kotlin.math.abs(a) - 90.0) < 45.0) return !headsToward(from, to, forward)
        // ちょうど -60 度 (正三角形の辺など) は従来どおり右から読む側に残す
        return a >= 90.0 + READABLE_SLACK_DEG || a < -90.0 + READABLE_SLACK_DEG
    }

    /** from -> to に沿う文字の頭 (左法線) が点 p の側を向くか。測点名は常にこれで決める */
    fun headsToward(from: PointXY, to: PointXY, p: PointXY): Boolean =
        (to.x - from.x) * (p.y - from.y) - (to.y - from.y) * (p.x - from.x) >= 0.0
}
