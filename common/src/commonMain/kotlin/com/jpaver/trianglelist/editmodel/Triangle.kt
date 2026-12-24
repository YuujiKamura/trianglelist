package com.jpaver.trianglelist.editmodel

import com.jpaver.trianglelist.Bounds
import com.jpaver.trianglelist.getAngleBySide
import com.jpaver.trianglelist.getLengthByIndex
import com.jpaver.trianglelist.getPointBySide
import com.jpaver.trianglelist.sharedSideInside
import com.jpaver.trianglelist.setLengthStr
import com.jpaver.trianglelist.setDimPath
import com.jpaver.trianglelist.viewmodel.Cloneable
import com.jpaver.trianglelist.viewmodel.InputParameter
import kotlin.math.roundToInt

// Utilities have been moved to Utils.kt

class Triangle : CycleShape, Cloneable<Triangle> {

    companion object {
        private const val TAG = "Triangle"

        /** 浮かせ 1 段の量 (文字の高さに対する比)。 */
        const val LIFT_STEP = 0.15

        /** 辺に沿った寄せ 1 段の量 (文字の高さに対する比)。 */
        const val SLIDE_STEP = 0.25
    }

    var dim = Dims(this)

    override fun clone(): Triangle {
        return try {
            val b = Triangle()

            b.scaleFactor = scaleFactor
            b.dimHeight = dimHeight
            b.dimScale = dimScale
            b.dimThresholdAngle = dimThresholdAngle
            b.pointNumber = pointNumber.clone()
            b.dimpoint = dimpoint.copy()//cloneArray(dimpoints) // 代入だと参照になるので要素ごとにクローン
            b.dimOnPath = dimOnPath.map { it.copy() }.toTypedArray()
            b.pathS = pathS.copy()
            b.dim = dim.cloneFor(b) // 複製先に紐づける (元の triangle を掴むと画面/書き出しに反映されない)

            b.dimHorizontalA = dimHorizontalA
            b.dimLift = dimLift.copy()
            b.dimSlide = dimSlide.copy()
            b.pointNumberLeaderTip = pointNumberLeaderTip?.copyOf()
            b.dimHorizontalB = dimHorizontalB
            b.dimHorizontalC = dimHorizontalC

            b.length = length.copyOf(length.size)
            b.lengthNotSized = lengthNotSized.copyOf(lengthNotSized.size)
            b.angle = angle
            b.angleInLocal_ = angleInLocal_
            b.restoredAngleInLocal_ = restoredAngleInLocal_
            // Constructors for a child on side B/C use the parent's internal angles to
            // continue from the tapped edge. These are derived in calcPoints(), but a
            // clone keeps its already-built points and must copy the derived angles too.
            b.angleCA = angleCA
            b.angleAB = angleAB
            b.angleBC = angleBC
            b.name = name
            b.mynumber = mynumber
            b.connectionSide = connectionSide
            b.parentnumber = parentnumber

            //b.point = point.clone()
            b.point[0] = point[0].clone()
            b.point[1] = point[1].clone()
            b.point[2] = point[2].clone()
            b.pointAB = pointAB.clone()
            b.pointBC = pointBC.clone()
            b.pointcenter = pointcenter.clone()
            b.pointnumber = pointnumber.clone()
            b.cParam_ = cParam_.clone()
            b.isFloating = isFloating
            b.isColored = isColored
            b.myBP_.left = myBP_.left
            b.myBP_.top = myBP_.top
            b.myBP_.right = myBP_.right
            b.myBP_.bottom = myBP_.bottom
            b.nodeA = nodeA
            b.nodeB = nodeB
            b.nodeC = nodeC
            b.childSide_ = childSide_
            b.mycolor = mycolor
            b.connectionLCR_ = connectionLCR_
            b.connectionType_ = connectionType_
            b.strLengthA = strLengthA
            b.strLengthB = strLengthB
            b.strLengthC = strLengthC

            b
        } catch (e: Exception) {
            TriLog.e(TAG, "clone() failed", e)
            Triangle()
        }
    }

    //region dimAlign
    // --- 以下のディメンション関連メソッドは TriangleDimExtensions.kt へ移動しました ---
    //endregion dimalign

    // region pointNumber
    // --- 以下の pointNumber 関連メソッドは TrianglePointNumberExtensions.kt へ移動しました ---
    //endregion pointNumber

    //region Parameters
    // ------- 変数・データ定義 -------
    val angleMmCA: Float
        get() = angle - angleCA
    val angleMpAB: Float
        get() = angle + angleAB

    // --- 基本的な保持値 ---
    var valid_ = false
    var length = FloatArray(3)
    var lengthNotSized = FloatArray(3)
    var angle = 180f
    var angleInLocal_ = 0f

    /**
     * CSV 列25 が持つ「この三角形の最終ローカル角」。読み込み時だけ入り、通常は null。
     * 一様なリスト回転なら (listAngle - 180) と等しく、フロート部分回転
     * (TriangleList.rotate の separationFreeMode 経路) だけがそこから外れる。
     * TriangleList.recoverState がこの差分を復元に使う。
     */
    var restoredAngleInLocal_: Float? = null
    var dedcount = 0f
    var strLengthA = ""
    var strLengthB = ""
    var strLengthC = ""

    // --- 座標関連 ---
    var point = arrayOf(
        com.example.trilib.PointXY(0f, 0f),
        com.example.trilib.PointXY(0f, 0f),
        com.example.trilib.PointXY(0f, 0f)
    )
        internal set
    var pointAB: com.example.trilib.PointXY = com.example.trilib.PointXY(0f, 0f)
        internal set
    var pointBC: com.example.trilib.PointXY = com.example.trilib.PointXY(0f, 0f)
        internal set
    var pointcenter = com.example.trilib.PointXY(0f, 0f)
        internal set

    var dimOnPath: Array<DimOnPath> = Array(3) { DimOnPath() }

    data class Dimpoint(
        var a: com.example.trilib.PointXY = com.example.trilib.PointXY(0f, 0f),
        var b: com.example.trilib.PointXY = com.example.trilib.PointXY(0f, 0f),
        var c: com.example.trilib.PointXY = com.example.trilib.PointXY(0f, 0f),
        var s: com.example.trilib.PointXY = com.example.trilib.PointXY(0f, 0f),
        var name: com.example.trilib.PointXY = com.example.trilib.PointXY(0f, 0f)
    )

    var dimpoint = Dimpoint()

    var nameAlign_ = 0
    var angleCA = 0f
    var angleAB = 0f
    var angleBC = 0f

    // --- 接続関連 ---
    var connectionType_ = 0
    var connectionLCR_ = 2
    var cParam_ = ConnParam(0, 0, 2, 0f)

    // --- 識別・表示 ---
    var dimHorizontalA = 0

    /**
     * 寸法値の浮かせ (ADR 0012)。辺の上の位置のまま、辺から文字の高さ × LIFT_STEP × 段だけ離す。
     * 自動配置が書き出しのたびに決める値で、CSV には保存しない。0 = 浮かせない。
     */
    var dimLift = DimAligns(0, 0, 0, 0)

    /** 寸法値の辺に沿った寄せ (ADR 0012)。符号付きの段、文字の高さ × SLIDE_STEP × 段。自動配置が決め、CSV には保存しない。 */
    var dimSlide = DimAligns(0, 0, 0, 0)

    /**
     * 番号丸の引出線の先端。三角形の 3 頂点 (point[0], pointAB, pointBC) の重み。null は重心。
     * 重みで持つので図形を動かしても三角形の中に留まる。自動配置が決め、CSV には保存しない。
     */
    var pointNumberLeaderTip: DoubleArray? = null

    /** 引出線の先端 (三角形の中)。 */
    fun pointNumberLeaderTipPoint(): com.example.trilib.PointXY {
        val w = pointNumberLeaderTip ?: return pointcenter
        return com.example.trilib.PointXY(
            point[0].x * w[0] + pointAB.x * w[1] + pointBC.x * w[2],
            point[0].y * w[0] + pointAB.y * w[1] + pointBC.y * w[2],
        )
    }

    /**
     * 番号丸の引出線 (先端, 丸の縁)。先端は三角形の中の点、丸の側だけ半径 radius ぶん縮める。
     * 画面・書き出し・自動配置が全部これを使う (2026-12-12 user「322 の引出線が届いていない」)。
     */
    fun pointNumberLeader(radius: Double): Pair<com.example.trilib.PointXY, com.example.trilib.PointXY> {
        val tip = pointNumberLeaderTipPoint()
        return tip to pointnumber.offset(tip, radius)
    }
    var dimHorizontalB = 0
    var dimHorizontalC = 0
    var lastTapSide_ = -1
    var childSide_ = 0

    // --- バウンディングボックス・寸法 ---
    var myBP_ = Bounds(0.0, 0.0, 0.0, 0.0)
    var pathS = DimOnPath()

    override var dimHeight: Float
        get() = super.dimHeight
        set(value) { super.dimHeight = value }

    override var dimScale: Float
        get() = super.dimScale
        set(value) { super.dimScale = value }

    // --- ノード (CycleShape の統一ツリーへのプロキシ) ---
    var nodeA: Triangle?
        get() = node.a as? Triangle
        set(value) { node.a = value }
    var nodeB: Triangle?
        get() = node.b as? Triangle
        set(value) { node.b = value }
    var nodeC: Triangle?
        get() = node.c as? Triangle
        set(value) { node.c = value }

    // --- 派生値 ---
    val lengthA_: Float
        get() = length[0]
    val lengthB_: Float
        get() = length[1]
    val lengthC_: Float
        get() = length[2]
    val lengthAforce: Float
        get() = lengthNotSized[0]
    val lengthBforce: Float
        get() = lengthNotSized[1]
    val lengthCforce: Float
        get() = lengthNotSized[2]
    val pointCA: com.example.trilib.PointXY
        get() = point[0].clone()

    // CycleShape の多態 (user 指針 2026-06-14「あらゆる限定操作を基底クラスに寄せろ」)。
    // 上位の混在リストは sideCount / vertices / getLine の共通契約だけで動き、kind 分岐を消す。
    override val sideCount: Int = 3
    override fun vertices(): List<com.example.trilib.PointXY> = listOf(point[0], pointAB, pointBC)
    override fun getLine(side: Int): Line = when (side) {
        0 -> Line(point[0], pointAB)
        1 -> Line(pointAB, pointBC)
        2 -> Line(pointBC, point[0])
        else -> Line()
    }

    /**
     * SoT 一本化 段3 寸法多態 (2026-06-15): 既存 WebPrimitiveRenderer.render(trilist) の三角形
     * 寸法ループを移植したもの。図形種別に依らない単一 emit ループを上位 (renderer) に許す。
     * A 辺は親と共有していない時 (nodeA == null && node.a == null) または再接続 (connectionSide > 2)
     * のとき出す。Triangle 子接続は Triangle 独自フィールド nodeA に親を保持し、Rectangle 親 trapTri は
     * CycleShape 基底の node.a に親を保持する (継ぎ目が違う)。両方 null = 親共有なし → A 辺寸法 emit。
     * sokutenListVector はリスト全体の回転方向で、測点の角度計算に使用する。
     */
    /**
     * A 辺の寸法。親と共有する A 辺は普段は親が書くので emitDimensionSpecs に出ないが、
     * 自動割り付けで親が別の紙・帯に行くと、継ぎ目でこの三角形の側にもう一度書く (ADR 0012)。
     */
    fun sideADimensionSpec(): DimensionSpec = dimensionSpec(0, null)

    /**
     * 測点名の位置と向き (書き出しの DrawingFileWriter.sokutenPrims と配置の判定が共有する)。
     * 頭は図形の進行方向 (pointA -> pointB)。textHeight は実際に描く文字の高さ。測点名が無ければ null。
     */
    fun sokutenSpec(textHeight: Double): DimensionSpec? {
        if (name.isEmpty()) return null
        val place = com.jpaver.trianglelist.label.DimensionLayout.layout(
            pointAB, point[0],
            com.jpaver.trianglelist.label.DimensionLayout.SIDE_SOKUTEN, dim.horizontal.s,
            scaleFactor.toDouble(), textHeight, 0.0, name, pointBC
        )
        return DimensionSpec(4, name, place, place.pointA.calcSokAngle(place.pointB, 1), dim.horizontal.s,
            com.jpaver.trianglelist.label.DimensionLayout.SIDE_SOKUTEN, true)
    }

    /**
     * 辺 side (0=A, 1=B, 2=C) の寸法を、文字の向きの基準 viewRight (ADR 0011) で置いたもの。
     * 自動割り付けで区間を回して置く時は、その用紙の右を渡す (配置の判定と書き出しを同じ向きにする)。
     */
    fun dimensionSpec(side: Int, viewRight: com.example.trilib.PointXY?): DimensionSpec {
        val place = dimensionPlacement(side, viewRight) // strLengthA..C もここで作り直す
        val (text, h, v) = when (side) {
            0 -> Triple(strLengthA, dim.horizontal.a, dim.vertical.a)
            1 -> Triple(strLengthB, dim.horizontal.b, dim.vertical.b)
            else -> Triple(strLengthC, dim.horizontal.c, dim.vertical.c)
        }
        return DimensionSpec(side, text, place, place.angle, h, v, h > 2)
    }

    /**
     * 辺 side (0=A, 1=B, 2=C) の寸法値の置き方。画面・書き出し・自動配置が全部これを使う。
     * viewRight は文字の向きの基準 (ADR 0011)、null は画面と同じモデルの +x。
     */
    fun dimensionPlacement(side: Int, viewRight: com.example.trilib.PointXY? = null): com.jpaver.trianglelist.label.DimensionPlacement {
        setLengthStr()
        val s = scaleFactor.toDouble()
        val dh = dimHeight.toDouble()
        val (from, to, forward) = when (side) {
            0 -> Triple(pointAB, point[0], pointBC)
            1 -> Triple(pointBC, pointAB, sharedSideInside(1))
            else -> Triple(point[0], pointBC, sharedSideInside(2))
        }
        val text = when (side) { 0 -> strLengthA; 1 -> strLengthB; else -> strLengthC }
        val v = when (side) { 0 -> dim.vertical.a; 1 -> dim.vertical.b; else -> dim.vertical.c }
        val h = when (side) { 0 -> dim.horizontal.a; 1 -> dim.horizontal.b; else -> dim.horizontal.c }
        val lift = when (side) { 0 -> dimLift.a; 1 -> dimLift.b; else -> dimLift.c } * LIFT_STEP * dh
        val slide = when (side) { 0 -> dimSlide.a; 1 -> dimSlide.b; else -> dimSlide.c } * SLIDE_STEP * dh
        // 二重断面の短い A 辺をそのまま延長すると、親辺の途中に旗が載る。
        // 旗だけ共通の外端から出し、辺上の寸法と手動配置は元の基準を保つ。
        if (side == 0 && h in 3..4 && viewRight != null && !dim.flag[0].isMovedByUser) {
            doubleSectionSpan()?.let { span ->
                return com.jpaver.trianglelist.label.DimensionLayout.layout(span.start, span.end, v, h, s, dh, 0.0,
                    text = text, forward = forward, viewRight = viewRight)
            }
        }
        return com.jpaver.trianglelist.label.DimensionLayout.layout(from, to, v, h, s, dh, 0.0,
            text = text, forward = forward, viewRight = viewRight, lift = lift, slide = slide)
    }

    internal class SectionSpan(val side: Int, val start: com.example.trilib.PointXY, val end: com.example.trilib.PointXY)

    /** 親の接続辺を子の A 辺と同じ向きに並べる。フロートと通常の共有辺は対象外。 */
    internal fun doubleSectionSpan(): SectionSpan? {
        val parent = nodeA ?: return null
        val side = when (connectionSide) {
            3, 4, 7 -> 1
            5, 6, 8 -> 2
            1, 2 -> if (connectionType_ == 1) connectionSide else return null
            else -> return null
        }
        val a = if (side == 1) parent.pointAB else parent.pointBC
        val b = if (side == 1) parent.pointBC else parent.point[0]
        return if (a.lengthTo(b) > pointAB.lengthTo(point[0])) SectionSpan(side, a, b) else null
    }

    override fun emitDimensionSpecs(scale: Float, sokutenListVector: Int): List<DimensionSpec> {
        val s = scaleFactor.toDouble()
        val dh = dimHeight.toDouble()
        val placeB = dimensionPlacement(1)
        val placeC = dimensionPlacement(2)
        this.setLengthStr()
        val specs = mutableListOf<DimensionSpec>()
        // connectionSide (コード 3-10) だけでなく connectionType_ (ConnParam.type) も見る:
        // CSV ロード経路 (ConnParam コンストラクタ、Triangle.kt:383) は connectionSide に
        // cParam.side (1 or 2 のみ) を入れ、type/lcr は connectionType_/connectionLCR_ に
        // 別で持つ。connectionSide だけで判定すると二重断面/フロート接続の A 辺が
        // 「未接続」扱いになり、寸法が消える (TriangleList.setDimsUnconnectedSideToOuter:338-341
        // が既に同じ理由で connectionType_ も見る修正済み、emitA だけ漏れていた)。
        val emitA = (nodeA == null && node.a == null) || connectionSide > 2 || connectionType_ > 0
        if (emitA) specs.add(sideADimensionSpec())
        specs.add(DimensionSpec(1, strLengthB, placeB, placeB.angle, dim.horizontal.b, dim.vertical.b, dim.horizontal.b > 2))
        specs.add(DimensionSpec(2, strLengthC, placeC, placeC.angle, dim.horizontal.c, dim.vertical.c, dim.horizontal.c > 2))

        // 測点 (Station Flag) - 2026-06-19 SoT 統合
        if (name.isNotEmpty()) {
            val ln0 = getLine(0)
            val horizontalS = sokutenHorizontal()
            val ds = sokutenScale(scale.toDouble())
            val dhS = sokutenHeight(dh)

            val place = com.jpaver.trianglelist.label.DimensionLayout.layout(
                ln0.right, ln0.left,
                com.jpaver.trianglelist.label.DimensionLayout.SIDE_SOKUTEN, horizontalS,
                ds, dhS, 0.0, name, pointBC
            )
            val ang = place.pointB.calcSokAngle(place.pointA, sokutenListVector)
            specs.add(DimensionSpec(4, name, place, ang, horizontalS, com.jpaver.trianglelist.label.DimensionLayout.SIDE_SOKUTEN, true))
        }

        return specs
    }

    fun pointAB_(): com.example.trilib.PointXY = com.example.trilib.PointXY(pointAB)
    fun pointBC_(): com.example.trilib.PointXY = com.example.trilib.PointXY(pointBC)

    // --- pointNumber 保持のみ ---
    var pointnumber = com.example.trilib.PointXY(0f, 0f)
    init { pointnumber = com.example.trilib.PointXY(0f, 0f) }
    var pointNumber = PointNumberManager()

    // 番号表示位置は user 手動移動を保持する pointnumber を返す (CycleShape 既定の centroid とは別概念)。
    override fun pointNumberAnchor(): com.example.trilib.PointXY = pointnumber

    // hit test は既存の符号判定 (TriangleExtensions.kt:292 の isCollide) を委譲、上位の kind 分岐を消す。
    override fun containsPoint(p: com.example.trilib.PointXY): Boolean = isCollide(p)

    // 段階0 の textSize 配布: 拡張関数 setDimPath(size) で寸法位置キャッシュを再構築する。
    override fun applyDimTextSize(size: Float) { setDimPath(size) }

    // 測点パラメータ: Triangle 固有値 (dim.horizontal.s / scaleFactor / dimHeight) を返す。
    override fun sokutenHorizontal(): Int = dim.horizontal.s
    override fun sokutenScale(fallback: Double): Double = scaleFactor.toDouble()
    override fun sokutenHeight(fallback: Double): Double = dimHeight.toDouble()

    // --- スケール係数 ---
    var scaleFactor: Float
        get() = dimScale
        set(value) { dimScale = value }

    //region constructor
    // 基本引数設定共通処理
    internal fun initBasicArguments(
        A: Float,
        B: Float,
        C: Float,
        pCA: com.example.trilib.PointXY?,
        baseAngle: Float
    ) {
        length[0] = A
        length[1] = B
        length[2] = C
        lengthNotSized[0] = A
        lengthNotSized[1] = B
        lengthNotSized[2] = C
        valid_ = isValidLengthes()
        point[0] = com.example.trilib.PointXY(pCA!!.x, pCA.y)
        pointAB = com.example.trilib.PointXY(0f, 0f)
        pointBC = com.example.trilib.PointXY(0f, 0f)
        pointcenter = com.example.trilib.PointXY(0f, 0f)
        this.angle = baseAngle
        angleCA = 0f
        angleAB = 0f
        angleBC = 0f
    }

    constructor()

    constructor(A: Float, B: Float, C: Float) {
        setNumber(1)
        point[0] = com.example.trilib.PointXY(0f, 0f)
        angle = 180f
        initBasicArguments(A, B, C, point[0], angle)
        if (A <= 0f) return
        calcPoints(point[0], angle)
    }

    constructor(A: Float, B: Float, C: Float, pCA: com.example.trilib.PointXY, baseAngle: Float) {
        setNumber(1)
        initBasicArguments(A, B, C, pCA, baseAngle)
        calcPoints(pCA, baseAngle)
    }

    constructor(myParent: Triangle?, pbc: Int, A: Float, B: Float, C: Float) {
        setOn(myParent, pbc, A, B, C)
    }

    constructor(myParent: Triangle, cParam: ConnParam, B: Float, C: Float) {
        setOn(myParent, cParam, B, C)
    }

    constructor(parent: Triangle, pbc: Int, B: Float, C: Float) {
        initBasicArguments(
            parent.getLengthByIndex(pbc),
            B,
            C,
            parent.getPointBySide(pbc),
            parent.getAngleBySide(pbc)
        )
        setOn(parent, pbc, B, C)
    }

    // 親 (三角形でも台形でも) の共有辺に底辺(A)を乗せて構築する。混在リストの接続土台:
    // initByParent (CycleShape 共通の継ぎ目) が親種別を問わず getLine(side) で辺を返し node も繋ぐ。
    // これで「台形に三角形を接続」が三角形側でも成立する (Rectangle は既に同じ継ぎ目を使う)。
    // side は親の辺番号 (台形 1=B/2=C/3=D、三角形 1=B/2=C)。A長は共有辺の実長になる。
    constructor(parent: CycleShape, side: Int, B: Float, C: Float) {
        // initByParent は既に反転（親辺の終端→始端）した基線を返す。
        val base = initByParent(parent, side)
        val a = base.left.lengthTo(base.right).toFloat()
        val start = base.left
        val angle = base.getAngle().toFloat()

        initBasicArguments(a, B, C, start, angle)
        if (!isValidLengthes()) return
        calcPoints(start, angle)

        // 親 Rectangle (環閉合順統一規約 2026-06-18) では子 pointBC を outward 側 (= 親辺の外側)
        // に揃える。 calcPoints の Triangle 内部規約と Rectangle.getLine の forward 方向が乖離する
        // ケースで pointBC が親内側に出る、 これを親辺軸の線対称鏡映で外側に折り返す。
        if (parent is Rectangle) {
            val outward = parent.outwardPerpUnit(side)
            val midX = (point[0].x + pointAB.x) / 2f
            val midY = (point[0].y + pointAB.y) / 2f
            val dot = (pointBC.x - midX) * outward.x + (pointBC.y - midY) * outward.y
            if (dot < 0f) {
                val ex = (pointAB.x - point[0].x).toDouble()
                val ey = (pointAB.y - point[0].y).toDouble()
                val len2 = ex * ex + ey * ey
                if (len2 > 0.0) {
                    val tx = (pointBC.x - point[0].x).toDouble()
                    val ty = (pointBC.y - point[0].y).toDouble()
                    val t = (tx * ex + ty * ey) / len2
                    val projX = point[0].x + (t * ex).toFloat()
                    val projY = point[0].y + (t * ey).toFloat()
                    pointBC = com.example.trilib.PointXY(2f * projX - pointBC.x, 2f * projY - pointBC.y)
                }
            }
            // 鏡映後 pointcenter / pointnumber 再計算 (setOnRectangle と同じ理由)。
            calculatePointCenter()
            // 退避 (NumberCircleEscape) 済みの番号も既定位置へ戻さない ── 戻すと
            // 書き出し時のクローン経路で退避が消える (2026-08-27 実バグ)
            if (!pointNumber.flag.isMovedByUser && !pointNumber.flag.isEscaped) pointnumber = pointcenter
        }
    }

    /**
     * CycleShape (三角形/台形) を親に、ConnParam に従って三角形を構築する (2026-06-16 混成対応)。
     */
    constructor(parent: CycleShape, cParam: ConnParam, B: Float, C: Float) {
        val base = initByParent(parent, cParam.side)

        // ConnParam 考慮の初期化
        initBasicArguments(cParam.lenA, B, C, base.left, base.getAngle().toFloat())
        cParam_ = cParam.clone()
        connectionSide = cParam.side
        connectionType_ = cParam.type
        connectionLCR_ = cParam.lcr

        // 二重断面 / フロートのオフセット適用
        // base (initByParent が返した既に反転済みの線) を基準に解決する。
        val l = getBaseOffsetPoint(base, cParam.lenA, cParam.type, cParam.lcr)
        initBasicArguments(cParam.lenA, B, C, l.left, l.getAngle().toFloat())
        calcPoints(l.left, l.getAngle().toFloat())
    }

    /**
     * 親の種別に依存せず、親の接続辺 (base) と指定された LCR / Type に基づいて
     * 実際に接続する「新しい基線 (Line)」を返す。
     * type=1 (フロート), type=2 (二重断面), lcr=0(左), 1(中), 2(右)
     */
    private fun getBaseOffsetPoint(base: Line, lenA: Float, type: Int, lcr: Int): Line {
        // base は既に反転済み (親の終端→始端) である前提。
        // 通常接続 (type=0) かつ LCR=左(0) なら base そのもの。
        
        val baseLen = base.left.lengthTo(base.right).toFloat()
        
        // 基点の決定。lcr=0:左端(base.left), 1:中央, 2:右端(base.right - lenA)
        // base が既に反転しているので、lcr=0 が親辺の終端（legacy の接続点）になる。
        val pStart = when (lcr) {
            0 -> base.left.clone()
            1 -> base.left.offset(base.right, (baseLen * 0.5 - lenA * 0.5))
            2 -> base.left.offset(base.right, (baseLen - lenA).toDouble())
            else -> base.left.clone()
        }
        
        // 方向は base の向きを維持。
        val angle = base.getAngle()
        
        // type=2 (二重断面) なら、左側に 1.0 はみ出す
        val finalPStart = if (type == 2) {
            pStart.crossOffset(base.right, -1.0)
        } else {
            pStart
        }
        
        // 新しい基線
        return Line(finalPStart, finalPStart.offset(lenA.toDouble(), angle))
    }

    constructor(myParent: Triangle?, dP: InputParameter) {
        setOn(myParent, dP.pl, dP.a, dP.b, dP.c)
        name = dP.name
    }

    constructor(dP: InputParameter, baseAngle: Float) {
        mynumber = dP.number
        name = dP.name
        initBasicArguments(dP.a, dP.b, dP.c, dP.point, baseAngle)
        calcPoints(dP.point, baseAngle)
    }
    //endregion constructor

    //region setter (moved to TriangleSetters.kt)
    /*
    // Moved to TriangleSetters.kt
    // ... existing code ...
    //endregion
    */

    //region node and boundaries
    // --- 以下の node / rotation / boolean 実装は TriangleExtensions.kt へ移動しました ---

    //endregion　isIt

    //region CycleShape implementation
    override fun getParams(): InputParameter = InputParameter(
        name,
        "",
        mynumber,
        length[0],
        length[1],
        length[2],
        parentnumber,
        connectionSide,
        point[0],
        pointcenter
    )
    //endregion

    // 従来プロパティ (他ファイル互換用)
    val lengthA: Float
        get() = length[0]
    val lengthB: Float
        get() = length[1]
    val lengthC: Float
        get() = length[2]

    //region compatibility wrappers
    // （旧メソッド呼び出しは同名の拡張関数で代替可能）
    //endregion

    //--- area (needed for unit tests)
    override fun getArea(): Float {
        val (a, b, c) = lengthNotSized
        val s = (a + b + c) / 2f            // 半周長
        val heron = s * (s - a) * (s - b) * (s - c)
        if (heron <= 0f) return 0f          // 不正値を防止

        val area = kotlin.math.sqrt(heron.toDouble()).toFloat()
        // 小数第 2 位で四捨五入
        return (area * 100f).roundToInt() / 100f
    }

}
