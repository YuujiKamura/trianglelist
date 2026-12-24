package com.jpaver.trianglelist.editmodel

import com.example.trilib.PointXY
import com.jpaver.trianglelist.Bounds
import com.jpaver.trianglelist.viewmodel.formattedString
import com.jpaver.trianglelist.viewmodel.InputParameter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

class Rectangle(
    height: Double,  // 垂線方向の延長 (旧 length)
    widthA: Double,
    widthB: Double,
    angle: Double = 0.0,
    basepoint: PointXY = PointXY(0f, 0f),
    nodeA: CycleShape? = null,
    side: Int = 1,
    alignment: Int = 0
) : CycleShape() {

    // 三角形と同格の接続パラメータプロパティを追加
    var cParam_ = ConnParam(side, 0, alignment, widthA.toFloat())
        set(value) { field = value; geoCache = null }

    init {
        nodeA?.setNode2(this, side)
    }

    /**
     * 親の辺に載せる自分の辺。0 = 底辺 (幅でつながる)、1 = 左脚、3 = 右脚 (横腹でつながる = 路線が変わる所)。
     * 横腹でつながる台形は、親の辺に沿って進む。
     */
    var ownSide: Int = 0; set(value) { field = value; geoCache = null }
    private val isTurned get() = nodeA != null && ownSide != 0

    /** 起点側の幅の寸法を書くか。親の辺をそのまま使う底辺は、親の側に寸法がある。 */
    val showsWidthA: Boolean get() = nodeA == null || cParam_.type != 0 || isTurned

    /** 横腹が底辺に対してずれる量。0 なら底辺に直角。 */
    private fun legShift(side: Int): Double {
        val wA = widthA
        val x = when (alignment) { 1 -> (wA + widthB) / 2.0; 2 -> widthB; else -> wA }
        return if (side == 1) x - wA else x - widthB
    }

    /** 親の辺に載る自分の辺の長さ。 */
    val attachedLength: Double get() = if (ownSide == 0) widthA else kotlin.math.hypot(legShift(ownSide), height)

    val height: Double = height
        get() {
            val parent = nodeA
            if (parent == null || ownSide == 0 || cParam_.type != 0) return field
            // 親の辺をそのまま使う横腹。斜めの分を引いたものが延長
            val edge = parent.getLine(side).length
            val shift = legShift(ownSide)
            return if (edge > kotlin.math.abs(shift)) kotlin.math.sqrt(edge * edge - shift * shift) else field
        }

    var widthA: Double = widthA
        get() = nodeA?.let { parent ->
            if (cParam_.type == 0 && ownSide == 0) parent.getLine(side).length else field
        } ?: field
        set(value) { field = value; geoCache = null }

    var widthB: Double = widthB; set(value) { field = value; geoCache = null }

    var angle: Double = angle
        get() = nodeA?.let { parent ->
            parent.getLine(side).getAngle()
        } ?: field
        set(value) { field = value; geoCache = null }

    var basepoint: PointXY = basepoint
        get() = nodeA?.let { parent ->
            val refLine = parent.getLine(side)
            val parentLen = refLine.length
            val wA = attachedLength

            // type = 0 (完全共有) の場合は LCR シフトを行わず、親辺の終点をそのまま起点(DA)とする。
            // それ以外（type = 1, 2）は LCR アライメントに応じた基準点（DA=右下）の算出を行う。
            val ptLcr = if (cParam_.type == 0) {
                refLine.right.clone()
            } else {
                when (cParam_.lcr) {
                    0 -> refLine.left.offset(refLine.right, wA) // 左寄せ (AB を親辺の始点にそろえる)
                    1 -> refLine.left.offset(refLine.right, parentLen * 0.5 + wA * 0.5) // 中央寄せ
                    else -> refLine.right.clone() // 右寄せ (親辺の終点をそのまま起点とする)
                }
            }

            // type = 2 (二重断面接続 / Floating) の場合は垂直方向（外側）に 1.0 浮かせる
            if (cParam_.type == 2) {
                val outward = parent.outwardPerpUnit(side)
                ptLcr + outward.scale(1.0)
            } else {
                ptLcr
            }
        } ?: field
        set(value) { field = value; geoCache = null }

    var nodeA: CycleShape? = nodeA; set(value) { field = value; geoCache = null }
    var side: Int = side; set(value) { field = value; geoCache = null }
    var alignment: Int = alignment; set(value) { field = value; geoCache = null }

    /** 図全体を回した分の角度 ([angle] に含まれている)。左右の割り当ては回す前の向きで決める。 */
    var turn: Double = 0.0; set(value) { field = value; geoCache = null }

    data class RectangleGeometry(
        val pointDA: PointXY, val pointAB: PointXY, val pointBC: PointXY, val pointCD: PointXY,
        val midA: PointXY, val midC: PointXY, val angle: Double,
        val spine: Line, val rightAngleMark: Line2, val guideLine: Line?
    )

    private var geoCache: RectangleGeometry? = null

    /** 幾何形状の再計算。副作用なし。 */
    private fun updateGeometry(): RectangleGeometry {
        if (isTurned) return turnedGeometry(nodeA!!)
        val ptDA: PointXY
        val ptAB: PointXY
        val curAngle: Double
        val effectiveWidthA = widthA

        val parent = nodeA
        if (parent != null) {
            // 親接続時は、ゲッターから返る basepoint=DA, angle=(DA->ABの方向) をそのまま使用する
            ptDA = basepoint
            curAngle = angle
            ptAB = ptDA.moveX(effectiveWidthA, curAngle + 180.0)
        } else {
            // 独立時のみ、 angle の向きによって起点と終点の左右割当を切り替える
            val rad = (angle - turn) / 180.0 * PI
            if (cos(rad) >= 0.0) {
                // 右向き (angle = 0 など) : 起点 = 左下 (ptAB), 終点 = 右下 (ptDA)
                ptAB = basepoint
                ptDA = basepoint.moveX(effectiveWidthA, angle)
                curAngle = angle + 180.0 // DA -> AB は逆方向
            } else {
                // 左向き (angle = 180 など) : 起点 = 右下 (ptDA), 終点 = 左下 (ptAB)
                ptDA = basepoint
                ptAB = basepoint.moveX(effectiveWidthA, angle)
                curAngle = angle
            }
        }

        // 2. 成長方向 (垂直方向) の単位ベクトルを決定
        val rawPerp = ptDA.crossOffset(ptAB, height, 90.0) - ptDA
        val perp = if (nodeA != null && rawPerp.innerProduct(nodeA!!.outwardPerpUnit(side)) < 0.0) {
            ptDA.crossOffset(ptAB, height, -90.0) - ptDA
        } else {
            rawPerp
        }

        // 3. 上辺の頂点を決定 (BC -> CD)
        val xShift = when (alignment) {
            1 -> (effectiveWidthA + widthB) / 2.0 // 中央寄せ
            2 -> widthB                          // 右寄せ
            else -> effectiveWidthA              // 左寄せ
        }
        val ptBC = ptDA.offset(ptAB, xShift) + perp
        val ptCD = ptBC + ptDA.vectorTo(ptAB).normalize().scale(-widthB)

        return finish(ptDA, ptAB, ptBC, ptCD, curAngle)
    }

    /** 横腹 [ownSide] を親の辺に載せる。形は底辺でつなぐ時と同じで、置く向きだけが違う。 */
    private fun turnedGeometry(parent: CycleShape): RectangleGeometry {
        val along = parent.getLine(side).let { it.right.vectorTo(it.left).normalize() }
        val outward = parent.outwardPerpUnit(side)
        // 底辺を (0,0)→(wA,0)、延長を +y に置いた形。親の辺に載る横腹が along、内側が outward を向くよう回す
        val wA = widthA
        val h = height
        val x = when (alignment) { 1 -> (wA + widthB) / 2.0; 2 -> widthB; else -> wA }
        val local = listOf(PointXY(0.0, 0.0), PointXY(wA, 0.0), PointXY(x, h), PointXY(x - widthB, h))
        val from = if (ownSide == 1) local[1] else local[3]
        val to = if (ownSide == 1) local[2] else local[0]
        val u = from.vectorTo(to).normalize()
        val n = PointXY(-u.y, u.x)
        val origin = basepoint
        val (da, ab, bc, cd) = local.map { p ->
            val v = from.vectorTo(p)
            origin + along.scale(v.innerProduct(u)) + outward.scale(v.innerProduct(n))
        }
        return finish(da, ab, bc, cd, da.calcAngleWithXAxis(ab))
    }

    private fun finish(ptDA: PointXY, ptAB: PointXY, ptBC: PointXY, ptCD: PointXY, curAngle: Double): RectangleGeometry {
        // 4. 垂線 (spine)
        val midA = ptDA.calcMidPoint(ptAB)
        val midC = ptBC.calcMidPoint(ptCD)
        val spine = when (alignment) {
            // 中央寄せは道路の中心線なので真ん中に通す (2026-12-24 ユーザー)。幅の数字と番号丸の方をよける
            1 -> Line(midA, midC)
            2 -> Line(ptDA, ptCD)
            else -> Line(ptAB, ptBC)
        }

        // 5. 直角マーカー
        val sqSize = minOf(widthA, widthB, height) * 0.05
        val up = spine.left.vectorTo(spine.right).normalize()
        val center = PointXY((ptDA.x + ptAB.x + ptBC.x + ptCD.x) * 0.25, (ptDA.y + ptAB.y + ptBC.y + ptCD.y) * 0.25)
        val toCenter = spine.left.vectorTo(center)
        val rightDir = PointXY(up.y, -up.x)
        val inDir = if (toCenter.innerProduct(rightDir) > 0.0) rightDir else PointXY(-up.y, up.x)
        
        val p1 = spine.left + inDir.scale(sqSize)
        val p3 = spine.left + up.scale(sqSize)
        val p2 = p1 + up.scale(sqSize)
        val rightAngleMark = Line2(Line(p1, p2), Line(p2, p3))

        return RectangleGeometry(
            pointDA = ptDA, pointAB = ptAB, pointBC = ptBC, pointCD = ptCD,
            midA = midA, midC = midC, angle = curAngle,
            spine = spine, rightAngleMark = rightAngleMark,
            guideLine = if (alignment != 0) spine else null
        )
    }

    private fun geo() = geoCache ?: updateGeometry().also { geoCache = it }

    /** 座標のペア (底辺 Line(bl,br) と 上辺 Line(tl,tr)) を返す。 互換性維持のためのメソッド。 */
    fun calcPoint(): Line2 {
        val g = geo()
        return Line2(Line(g.pointAB, g.pointDA), Line(g.pointBC, g.pointCD))
    }

    fun getSpine(): Line = geo().spine
    fun getRightAngleMark(): Line2 = geo().rightAngleMark
    fun getGuideLine(): Line? = geo().guideLine

    var perpFrom: String = "B"
        get() = if (alignment == 2) "D" else "B"

    /** 幅の数字を中心線の AB 側に置くか。横腹でつながる時は親の寸法がある側に数字を置き、番号丸を離す。 */
    private val numbersOnAB get() = !isTurned || ownSide == 1

    /** 底辺の寸法の頭を向ける点。横腹でつながる時は進む向きが決まらないので、上辺と同じ読みやすい向きにする。 */
    fun widthAForward(): PointXY? = if (isTurned) null else centroid()

    /** 終わりの幅の寸法の頭を向ける点。始まりの幅・測点名と同じ進む向き = 上辺の外側。 */
    fun widthCForward(): PointXY? = if (isTurned) null else geo().let { it.midC + (it.midC - it.midA) }

    /** 中心線をよける量。番号丸が線に掛からない分は離す。 */
    private fun besideCenterline(): Double =
        if (alignment != 1) 0.0 else maxOf(minOf(widthA, widthB) * 0.25, dimHeight * 1.05)

    /** 幅の数字を中心線の AB 側へ寄せる量。[leftP] から [rightP] の向きが正 (DimensionLayout の slide)。 */
    fun widthSlide(leftP: PointXY, rightP: PointXY): Double {
        val g = geo()
        val toAB = leftP.vectorTo(rightP).innerProduct(g.pointDA.vectorTo(g.pointAB)) > 0.0
        return if (toAB == numbersOnAB) besideCenterline() else -besideCenterline()
    }

    /** 番号丸は中心線をはさんで数字の反対側。 */
    override fun pointNumberAnchor(): PointXY {
        val g = geo()
        // 横腹でつながる時は延長の数字と同じ側に来ることがあるので、中心線に沿ってもずらす
        val along = if (isTurned) g.midA.vectorTo(g.midC).normalize().scale(minOf(height * 0.25, dimHeight * 2.0)) else PointXY(0f, 0f)
        return centroid() + along + g.pointAB.vectorTo(g.pointDA).normalize().scale(if (numbersOnAB) besideCenterline() else -besideCenterline())
    }

    override fun getLine(side: Int): Line {
        val g = geo()
        // CW 巡回順の辺 (A -> B -> C -> D)
        return when (side) {
            0 -> Line(g.pointDA, g.pointAB) // A 底辺 (DA -> AB)
            1 -> Line(g.pointAB, g.pointBC) // B 左脚 (AB -> BC)
            2 -> Line(g.pointBC, g.pointCD) // C 上辺 (BC -> CD)
            3 -> Line(g.pointCD, g.pointDA) // D 右脚 (CD -> DA)
            else -> Line()
        }
    }

    override val sideCount: Int = 4
    
    /** 頂点列 (CW 巡回)。 br 起点。 */
    override fun vertices(): List<PointXY> {
        val g = geo()
        return listOf(g.pointDA, g.pointAB, g.pointBC, g.pointCD) // CW
    }

    /** 環閉合 (isClosed) を成立させる巡回順の Line リスト。 A -> B -> C -> D */
    override fun edges(): List<Line> = listOf(getLine(0), getLine(1), getLine(2), getLine(3))

    var showSide3: Boolean = false
    var dimHorizontalD: Int = 0
    var dimVerticalD: Int = 1

    override fun emitDimensionSpecs(scale: Float, sokutenListVector: Int): List<DimensionSpec> {
        val g = geo()
        val ds = dimScale.toDouble()
        val dh = dimHeight.toDouble()
        val specs = mutableListOf<DimensionSpec>()

        // 文字の向きは DimensionLayout の 1 か所で決まる (ADR 0011)。幅員の辺はどれもほぼ平行なので、
        // 旧来の「上辺の向きに固定」(2026-06-19) と同じく全部同じ向きに揃う。

        // 幅は始まりも終わりも、三角形の A 辺と同じく進む向きを見る (ADR 0011)
        fun spec(side: Int, line: Line, v: Int, h: Int): DimensionSpec {
            val place = com.jpaver.trianglelist.label.DimensionLayout.layout(line.right, line.left, v, h, ds, dh, 0.0,
                forward = when (side) { 0 -> widthAForward(); 2 -> widthCForward(); else -> null },
                slide = if (side == 3) 0.0 else widthSlide(line.right, line.left))
            val len = (line.left.lengthTo(line.right) / scale).toFloat()
            return DimensionSpec(side, len.formattedString(2), place, place.angle, h, v, h > 2)
        }

        if (showsWidthA) specs.add(spec(0, Line(g.pointDA, g.pointAB), dimVertical.a, dimHorizontal.a))
        specs.add(spec(2, Line(g.pointBC, g.pointCD), dimVertical.c, dimHorizontal.c))
        if (showSide3) {
            specs.add(spec(3, Line(g.pointCD, g.pointDA), dimVerticalD, dimHorizontalD))
        }

        val spine = getSpine()
        val placeB = com.jpaver.trianglelist.label.DimensionLayout.layout(spine.right, spine.left, dimVertical.b, dimHorizontal.b, ds, dh, 0.0)
        val extLen = (height / scale).toFloat()
        specs.add(DimensionSpec(1, extLen.formattedString(2), placeB, placeB.angle, dimHorizontal.b, dimVertical.b, dimHorizontal.b > 2))

        // 測点 (Station Flag) - 2026-06-19 SoT 統合
        if (name.isNotEmpty()) {
            val ln0 = getLine(0)
            val placeS = com.jpaver.trianglelist.label.DimensionLayout.layout(
                ln0.right, ln0.left,
                com.jpaver.trianglelist.label.DimensionLayout.SIDE_SOKUTEN, dimHorizontal.s,
                ds, dh, 0.0, name, geo().pointBC
            )
            // 測点も補正済み角度に固定
            specs.add(DimensionSpec(4, name, placeS, placeS.pointB.calcSokAngle(placeS.pointA, sokutenListVector), dimHorizontal.s, com.jpaver.trianglelist.label.DimensionLayout.SIDE_SOKUTEN, true))
        }

        return specs
    }

    override fun centroid(): PointXY {
        val g = geo()
        return PointXY((g.pointDA.x + g.pointAB.x + g.pointBC.x + g.pointCD.x) * 0.25, (g.pointDA.y + g.pointAB.y + g.pointBC.y + g.pointCD.y) * 0.25)
    }

    override fun applyDimTextSize(size: Float) {
        dimHeight = size
        geoCache = null
    }

    fun expandBoundaries(bounds: Bounds): Bounds {
        val g = geo()
        val vs = listOf(g.pointDA, g.pointAB, g.pointBC, g.pointCD)
        var left = bounds.left; var right = bounds.right
        var top = bounds.top; var bottom = bounds.bottom
        for (v in vs) {
            left = minOf(left, v.x); right = maxOf(right, v.x)
            top = maxOf(top, v.y); bottom = minOf(bottom, v.y)
        }
        return Bounds(left, top, right, bottom)
    }

    override fun getParams(): InputParameter {
        return InputParameter(
            name = name,
            type = "Rectangle",
            number = mynumber,
            a = widthA.toFloat(),
            b = widthB.toFloat(),
            c = height.toFloat()
        )
    }

    override fun getArea(): Float {
        val area = kotlin.math.abs(signedArea()).toFloat()
        return (area * 100f).roundToInt() / 100f
    }

    fun rotateBy(center: PointXY, degrees: Float) {
        if (nodeA != null) return
        basepoint = basepoint.rotate(center, degrees.toDouble())
        angle += degrees.toDouble()
        turn += degrees.toDouble()
        geoCache = null
    }
}

class Line(val left: PointXY = PointXY(0f, 0f), val right: PointXY = PointXY(0f, 0f)) {
    fun getAngle(): Double = left.calcAngleWithXAxis(right)
    val length = left.lengthTo(right)
}

data class Line2(val a: Line, val b: Line)
