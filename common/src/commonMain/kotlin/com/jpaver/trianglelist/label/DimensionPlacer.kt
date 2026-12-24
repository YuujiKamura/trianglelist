package com.jpaver.trianglelist.label

import com.jpaver.trianglelist.datamanager.ExportWork

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Triangle

/**
 * 三角形の寸法値の置き場所を決める (ADR 0012)。候補を作って LabelPlacer に選ばせる。
 *
 * 候補の幾何は emitDimensionSpecs (書き出しと画面が使う配置) と TextFootprint (文字の外形) で作る。
 * 判定で見る箱と引出線は、描かれる文字と旗揚げ線そのもの。
 *
 * 候補は CSV に保存される横の配置コード (0=中央, 1/2=辺に沿って寄せる, 3/4=旗揚げ) と、
 * 中央・寄せのまま辺から少し離す浮かせ (Triangle.dimLift、0〜3 段) の組み合わせ。
 * 縦 (辺の内側/外側) は図形の帰属の規則 (Dims.autoDimVertical 等) が決めるので、この版では動かさない。
 * 手で動かした辺は、その位置を強く好む候補として扱い、紙の上で重なる時だけ動かす。
 *
 * seamSideA は、自動割り付けで親と別の紙・帯に分かれ、継ぎ目で A 辺をもう一度書く三角形の番号。
 * その A 辺も描かれる文字なので、候補を持つ寸法として一緒に解く。
 */
object DimensionPlacer {

    /**
     * to = 横の配置コード、lift = 浮かせの段 (Triangle.dimLift)、slide = 辺に沿った寄せの段 (Triangle.dimSlide)。
     * side = SIDE_CIRCLE は番号丸で、circle が新しい位置、tip が引出線の先端の重み (Triangle.pointNumberLeaderTip)。
     */
    data class Move(
        val shapeNumber: Int, val side: Int, val from: Int, val to: Int,
        val lift: Int = 0, val slide: Int = 0, val vertical: Int? = null,
        val circle: PointXY? = null, val tip: DoubleArray? = null,
    )

    const val SIDE_CIRCLE = -1

    /**
     * 好み。元の位置 (中央) から、辺に沿って少しずらす・少し浮かせる、の順に少しずつ嫌い、旗揚げはずっと嫌う。
     * 浮かし過ぎも読みにくい (2026-12-12 user「浮かし過ぎ」)。手で動かした位置はさらに強く好む。
     */
    data class Preferences(
        val center: Double = 0.0,
        val flip: Double = 0.5,
        val slide: Double = 2.0,
        // 旗揚げは寄せ・浮かせ・番号丸の振り直しより必ず重い (引き出しすぎを避ける、2026-12-12 user)
        val flag: Double = SolverProfilePolicy.active.flagCost,
        val liftPerStep: Double = SolverProfilePolicy.active.liftPerStep,
        val slidePerStep: Double = SolverProfilePolicy.active.slidePerStep,
        // 旗揚げ (flag) の嫌いより強く: 手で旗にした辺は重ならない限り旗のまま
        val keepManual: Double = -20.0,
    )

    internal data class Option(val code: Int, val lift: Int, val slide: Int = 0, val flip: Boolean = false)

    /**
     * 中央のまま、辺に沿った寄せ (SLIDE_STEP × ±2 段まで) と浮かせ (LIFT_STEP × 2 段 = 文字高の 0.3 まで、それ以上は浮かし過ぎ) を組み合わせる。
     * 短い辺が一直線に続く所 (D 路線 321 の 1.0 と 322 の 0.9) は、互いに辺に沿って離してから少し浮かせれば
     * 旗揚げせずに済む (2026-12-12 Codex 比較案: 0.30 ずつ離し、0.17 / 0.05 浮かせ、文字高 0.625)。
     */
    private const val MAX_LIFT = 2
    private const val MAX_SLIDE = 2

    private val OPTIONS = listOf(false, true).flatMap { fl ->
        (-MAX_SLIDE..MAX_SLIDE).sortedBy { kotlin.math.abs(it) }.flatMap { sl -> (0..MAX_LIFT).map { Option(0, it, sl, fl) } }
    } + listOf(Option(3, 0), Option(4, 0))

    private val WIDE_SLIDE_STEPS = listOf(-10, -8, -6, -4, 4, 6, 8, 10)

    private fun optionsForEdge(edgeLen: Double, textWidth: Double, textHeight: Double): List<Option> {
        val usableHalf = (edgeLen - textWidth) * 0.45
        if (usableHalf <= MAX_SLIDE * Triangle.SLIDE_STEP * textHeight) return OPTIONS
        val extra = WIDE_SLIDE_STEPS.filter { kotlin.math.abs(it) * Triangle.SLIDE_STEP * textHeight <= usableHalf }
        if (extra.isEmpty()) return OPTIONS
        return OPTIONS + extra.flatMap { sl -> listOf(Option(0, 0, sl, false), Option(0, 0, sl, true)) }
    }
    /** 手で横の配置を決めた辺は、その配置のまま浮かせだけ選ぶ。 */
    private fun manualOptions(code: Int) = (0..MAX_LIFT).map { Option(code, it) } + OPTIONS.filter { it.code != code && !it.flip }

    fun solve(
        list: EditList<out CycleShape>,
        textSize: Float,
        preferences: Preferences = Preferences(),
        weights: LabelPlacer.Weights = LabelPlacer.Weights(),
        explain: String? = null,
        viewRight: (Int) -> PointXY? = { null },
        seamSideA: Set<Int> = emptySet(),
        fixedFlags: Map<Int, CollisionField> = emptyMap(),
        solver: PlacementSolver? = null,
        movable: Set<Int>? = null,
        allowExtraClearance: Boolean = false,
    ): List<Move> {
        if (textSize <= 0f) return emptyList()
        val h = textSize.toDouble()
        val building = ExportWork.active?.mark()
        val segments = mutableListOf<Pair<PointXY, PointXY>>()
        val circles = mutableListOf<Pair<PointXY, Double>>()
        val boxes = mutableListOf<LabelBox>()
        val annotations = mutableListOf<PlacementAnnotation>()
        val triangles = mutableListOf<PlacementScene.TriangleContext>()

        val radius = h * 0.85
        val pointNumbers = mutableListOf<Pair<Int, Triangle>>()
        list.forEachItemIndexed { num, shape ->
            shape.applyDimTextSize(textSize)
            shape.edges().forEach { segments += it.left to it.right }
            // 近所の外 (movable に無い) の三角形は今の配置のまま障害物にする (LabelArrange.runAround)
            val fixed = movable != null && num !in movable
            if (shape is Triangle && !fixed && !shape.pointNumber.flag.isMovedByUser) {
                pointNumbers += num to shape
            } else {
                circles += shape.pointNumberAnchor() to radius
            }
            val specs = shape.emitDimensionSpecs(1f, 0)
            if (shape !is Triangle || fixed) {
                // 台形など・近所の外は動かさない。描かれる文字と線を障害物にする
                for (spec in specs) {
                    val drawn = if (shape is Triangle && spec.side == SIDE_SOKUTEN) shape.sokutenSpec(h) ?: continue else spec
                    boxes += boxOf(drawn.text, h, drawn.place.verticalDxf, drawn.angle, drawn.place.dimpoint)
                    if (drawn.emitFlag || drawn.side == SIDE_SOKUTEN) segments += drawn.place.pointA to drawn.place.pointB
                }
                return@forEachItemIndexed
            }
            val seamA = num in seamSideA && specs.none { it.side == 0 }
            val dimContexts = mutableListOf<PlacementScene.DimContext>()
            for (spec in if (seamA) listOf(shape.sideADimensionSpec()) + specs else specs) {
                if (spec.side == SIDE_SOKUTEN) {
                    // 書き出しと同じ測点名の位置 (Triangle.sokutenSpec)
                    val st = shape.sokutenSpec(h) ?: continue
                    boxes += boxOf(st.text, h, st.place.verticalDxf, st.angle, st.place.dimpoint)
                    segments += st.place.pointA to st.place.pointB
                    continue
                }
                val side = spec.side
                val origVertical = vertical(shape, side)
                val current = Option(horizontal(shape, side), lift(shape, side), slide(shape, side))
                val manual = shape.dim.flag.getOrNull(side)?.isMovedByUser == true
                val baseBox = boxOf(spec.text, h, spec.place.verticalDxf, spec.angle, spec.place.dimpoint)
                dimContexts += PlacementScene.DimContext(
                    id = "dim:$num:$side",
                    side = side,
                    horizontal = current.code,
                    vertical = origVertical,
                    lift = current.lift,
                    slide = current.slide,
                    manual = manual,
                    textWidth = baseBox.widthMm,
                )
                val edge = shape.edges()[side]
                val edgeLen = edge.left.lengthTo(edge.right)
                val options = if (manual) manualOptions(current.code) else {
                    val prof = SolverProfilePolicy.active
                    val regular = optionsForEdge(edgeLen, baseBox.widthMm, h)
                    if (!allowExtraClearance) regular else regular + listOf(false, true).flatMap { flipped ->
                        prof.screenExtraLiftLevels.flatMap { level ->
                            prof.screenExtraSlideSteps.map { step -> Option(0, level, step, flipped) }
                        }
                    }
                }
                val wideDir = if (manual) 0 else wideAngleSlideDirection(shape, side)
                val span = if (side == 0 && !manual && viewRight(num) != null) shape.doubleSectionSpan() else null
                val baseVertical = shape.dim.autoDimVertical(side)
                val candidates = options.map { o ->
                    val candVertical = if (o.flip) flipVertical(origVertical) else origVertical
                    setHorizontal(shape, side, o.code)
                    setLift(shape, side, o.lift)
                    setSlide(shape, side, o.slide)
                    setVertical(shape, side, candVertical)
                    // 書き出しと同じ文字の向き (区間を置いた用紙の右) で判定する (ADR 0011)
                    val s = shape.dimensionSpec(side, viewRight(num))
                    val rawSlidePenalty = minOf(kotlin.math.abs(o.slide) * preferences.slidePerStep, preferences.flag * 0.5)
                    val wideBias = if (wideDir != 0 && o.slide * wideDir > 0) -0.15 * minOf(kotlin.math.abs(o.slide), 4) else 0.0
                    val base = when (o.code) { 0 -> preferences.center; 1, 2 -> preferences.slide; else -> preferences.flag } +
                        (if (candVertical != baseVertical) preferences.flip else 0.0) +
                        (rawSlidePenalty + wideBias).coerceAtLeast(0.0)
                    // 親辺の反対端まで出すと、短い A 辺の所属が読み取りにくい。
                    val distant = span != null && when (o.code) {
                        DimensionLayout.OUTERRIGHT -> span.end.lengthTo(shape.point[0]) > h
                        DimensionLayout.OUTERLEFT -> span.start.lengthTo(shape.pointAB) > h
                        else -> false
                    }
                    LabelPlacer.Candidate(
                        boxOf(s.text, h, s.place.verticalDxf, s.angle, s.place.dimpoint),
                        if (o.code > 2) listOf(s.place.pointA to s.place.pointB) else emptyList(),
                        base + (if (distant) preferences.slide else 0.0) + o.lift * preferences.liftPerStep + if (manual && o.code == current.code) preferences.keepManual else 0.0,
                    )
                }
                setHorizontal(shape, side, current.code)
                setLift(shape, side, current.lift)
                setSlide(shape, side, current.slide)
                setVertical(shape, side, origVertical)
                val paired = span?.let { "dim:${shape.parentnumber}:${it.side}" }
                annotations += DimensionAnnotation(
                    id = "dim:$num:$side",
                    shape = shape,
                    num = num,
                    side = side,
                    options = options,
                    initialIndex = options.indexOf(current).coerceAtLeast(0),
                    candidates = candidates,
                    edge = edge.left to edge.right,
                    pairedLeaderId = paired,
                    fixedFlags = fixedFlags[num],
                )
            }
            triangles += PlacementScene.TriangleContext(
                num = num,
                vertices = listOf(shape.point[0], shape.pointAB, shape.pointBC),
                center = shape.pointcenter,
                area = shape.getArea().toDouble(),
                sharedEdges = listOf(shape.parentnumber > 0, shape.node.b != null, shape.node.c != null),
                circle = shape.pointnumber,
                circleRadius = radius,
                circleMovedByUser = shape.pointNumber.flag.isMovedByUser,
                dims = dimContexts,
            )
        }

        for ((num, t) in pointNumbers) {
            val isCramped = !t.containsPoint(t.pointnumber) ||
                ownClearance(t, t.pointnumber, radius) < -h * 0.02 ||
                !fixedFlags[num]?.queryCircle(t.pointnumber, radius).isNullOrEmpty()
            val circleOpts = if (isCramped) {
                circleOptions(t, radius, list)
            } else {
                val stay = Pair<PointXY, DoubleArray?>(t.pointnumber, null) to
                    LabelPlacer.Candidate(LabelBox(t.pointnumber, radius * 2, radius * 2), emptyList(), 0.0)
                val nudges = insideOptions(t, radius, limit = 3).map { p ->
                    Pair<PointXY, DoubleArray?>(p, null) to
                        LabelPlacer.Candidate(LabelBox(p, radius * 2, radius * 2), emptyList(), 0.8)
                }
                listOf(stay) + nudges
            }
            annotations += CircleAnnotation(
                id = "circle:$num",
                num = num,
                shape = t,
                places = circleOpts.map { it.first },
                candidates = circleOpts.map { it.second },
                fixedFlags = fixedFlags[num],
            )
        }

        val items = annotations.map { it.toPlacerItem() }
        val obstacles = LabelPlacer.Obstacles(segments, circles, boxes)
        building?.let { ExportWork.active?.add(ExportWork.DIM_CANDIDATES, it) }
        val result = solver?.let {
            val scene = PlacementScene(textHeightMm = h, weights = weights, obstacles = obstacles, items = items, triangles = triangles)
            it.solve(scene)
        }
        val chosen = result?.resolveChosenIndices(items) ?: LabelPlacer.solve(items, obstacles, h, weights)
        explain?.let { id ->
            val i = items.indexOfFirst { it.id == id }
            if (i >= 0) {
                println("EXPLAIN $id chosen=${chosen[i]} " + LabelPlacer.candidateCosts(items, obstacles, h, chosen, i, weights))
            }
        }
        return annotations.mapIndexedNotNull { i, ann ->
            ann.toMove(chosen[i], result?.directMoves?.get(ann.id))
        }
    }

    fun apply(list: EditList<out CycleShape>, moves: List<Move>) {
        val byKey = moves.associateBy { it.shapeNumber to it.side }
        list.forEachItemIndexed { num, shape ->
            if (shape !is Triangle) return@forEachItemIndexed
            for (side in 0..2) byKey[num to side]?.let {
                setHorizontal(shape, side, it.to); setLift(shape, side, it.lift); setSlide(shape, side, it.slide)
                it.vertical?.let { v ->
                    if (v != vertical(shape, side)) {
                        setVertical(shape, side, v)
                        shape.dim.flag[side].isAutoFlipped = !shape.dim.flag[side].isAutoFlipped
                    }
                }
            }
            byKey[num to SIDE_CIRCLE]?.let { m ->
                m.circle?.let {
                    shape.pointnumber = it
                    shape.pointNumber.flag.isEscaped = true
                }
                shape.pointNumberLeaderTip = m.tip
            }
        }
    }

    private const val SIDE_SOKUTEN = 4

    /**
     * 丸がまるごと三角形の内側に入る位置 (辺との余白が大きい順に数点)。入れば引出線が要らないので好む。
     * 重心から少しずらすと入る三角形がある (D 路線 320 は重心から約 0.21 で入る、2026-12-12 Codex 実測)。
     */
    internal fun insideOptions(t: Triangle, radius: Double, limit: Int = 6): List<PointXY> {
        val minClearance = radius * SolverProfilePolicy.active.minInsideClearanceRatio
        val edges = t.edges().map { it.left to it.right }
        fun clearance(p: PointXY) = edges.minOf { (a, b) -> segmentDistance(p, a, b) } - radius
        // 内接円の中心がいちばん余白が大きい。そこで足りなければ、どこに置いても入らない
        val center = incenter(t)
        val centerClearance = center?.let(::clearance)
        if (centerClearance != null && centerClearance < minClearance - radius * 1e-6) return emptyList()
        val pc = t.pointcenter
        val span = edges.maxOf { (a, b) -> a.lengthTo(b) } / 2
        val step = radius * 0.2
        val n = (span / step).toInt().coerceIn(1, 40)
        val fits = mutableListOf<PointXY>()
        val clearances = mutableListOf<Double>()
        val slack = radius * 1e-6
        val minX = edges.minOf { it.first.x } - slack; val maxX = edges.maxOf { it.first.x } + slack
        val minY = edges.minOf { it.first.y } - slack; val maxY = edges.maxOf { it.first.y } + slack
        for (ix in -n..n) {
            val x = pc.x + ix * step
            if (x < minX || x > maxX) continue
            for (iy in -n..n) {
                val y = pc.y + iy * step
                if (y < minY || y > maxY) continue
                val p = PointXY(x, y)
                var nearest = Double.POSITIVE_INFINITY
                for (e in edges) {
                    nearest = minOf(nearest, segmentDistance(p, e.first, e.second))
                    if (nearest - radius < minClearance) break
                }
                val c = nearest - radius
                if (c >= minClearance && t.containsPoint(p)) { fits += p; clearances += c }
            }
        }
        // 格子に乗らない細い三角形でも、内接円の半径が足りれば入る
        if (center != null && centerClearance != null && centerClearance >= minClearance && t.containsPoint(center)) {
            fits += center; clearances += centerClearance + 1e-9
        }
        val picked = mutableListOf<PointXY>()
        val open = BooleanArray(fits.size) { true }
        while (picked.size < limit) {
            // 余白が同じなら先に見つけた方
            var best = -1
            for (k in fits.indices) if (open[k] && (best < 0 || clearances[k] > clearances[best])) best = k
            if (best < 0) break
            val at = fits[best]
            picked += at
            open[best] = false
            for (k in fits.indices) if (open[k] && at.lengthTo(fits[k]) < radius) open[k] = false
        }
        return picked
    }

    /** 自分の辺に丸が掛かる時の費用 (辺への重なり 1 件と同じ重さ)。 */
    private const val OWN_EDGE_PENALTY = 108.0

    /** 丸 (中心 p、半径 radius) と三角形 t の辺との余白。負なら辺に掛かる。 */
    private fun ownClearance(t: Triangle, p: PointXY, radius: Double): Double =
        t.edges().minOf { segmentDistance(p, it.left, it.right) } - radius

    private fun incenter(t: Triangle): PointXY? {
        val a = t.point[0]; val b = t.pointAB; val c = t.pointBC
        val la = b.lengthTo(c); val lb = c.lengthTo(a); val lc = a.lengthTo(b)
        val sum = la + lb + lc
        if (sum <= 0.0) return null
        return PointXY((la * a.x + lb * b.x + lc * c.x) / sum, (la * a.y + lb * b.y + lc * c.y) / sum)
    }

    private fun segmentDistance(p: PointXY, a: PointXY, b: PointXY): Double {
        val dx = b.x - a.x; val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val u = if (len2 == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0.0, 1.0)
        val qx = a.x + u * dx - p.x; val qy = a.y + u * dy - p.y
        return kotlin.math.sqrt(qx * qx + qy * qy)
    }

    /** 番号丸の置き場所を、いまの向きから回した角度 (度) と、先端からの距離の倍率で振る。 */
    private val CIRCLE_TURNS = listOf(0.0, 15.0, -15.0, 30.0, -30.0, 45.0, -45.0, 60.0, -60.0, 90.0, -90.0, 120.0, -120.0, 150.0, -150.0, 180.0)
    private val CIRCLE_REACH = listOf(1.0, 1.3, 1.6)

    /**
     * 引出線の先端の候補 (三角形の 3 頂点の重み)。null が重心、ほかは重心から各頂点へ寄せた点。
     * どれも三角形の中なので、引出線は必ず自分の三角形に届く (2026-12-12 user「322 の引出線が届いていない」)。
     */
    private val TIPS: List<DoubleArray?> = listOf<DoubleArray?>(null) +
        (1..4).flatMap { i -> (1..4).mapNotNull { j -> val k = 6 - i - j; if (k < 1) null else doubleArrayOf(i / 6.0, j / 6.0, k / 6.0) } }
            .filterNot { it[0] == 2 / 6.0 && it[1] == 2 / 6.0 }

    /**
     * 引き出した番号丸の候補 (丸の位置, 先端の重み)。先頭がいまの位置と先端。丸は外接する正方形の箱、
     * 引出線は Triangle.pointNumberLeader と同じ (先端は三角形の中、丸の側だけ半径を引く)。
     * 自分の図形の中に入る位置は引出線が要らなくなるので外す。ほかの図形の中は好まない。
     */
    internal fun circleOptions(t: Triangle, radius: Double, list: EditList<out CycleShape>): List<Pair<Pair<PointXY, DoubleArray?>, LabelPlacer.Candidate>> {
        val pn = t.pointnumber
        val keepTip = t.pointNumberLeaderTip
        // 丸の候補が届く範囲 (先端から最も遠い候補まで) にかかる図形だけ調べる
        val reachMax = t.pointcenter.lengthTo(pn) * (CIRCLE_REACH.maxOrNull() ?: 1.0) + radius * 2
        val cx = t.pointcenter.x; val cy = t.pointcenter.y
        val others = mutableListOf<CycleShape>()
        list.forEachItemIndexed { _, s ->
            if (s === t) return@forEachItemIndexed
            val near = (s as? Triangle)?.let { o ->
                listOf(o.point[0], o.pointAB, o.pointBC).let { ps ->
                    ps.minOf { it.x } <= cx + reachMax && ps.maxOf { it.x } >= cx - reachMax &&
                        ps.minOf { it.y } <= cy + reachMax && ps.maxOf { it.y } >= cy - reachMax
                }
            } ?: true
            if (near) others += s
        }
        fun tipPoint(w: DoubleArray?): PointXY {
            t.pointNumberLeaderTip = w
            return t.pointNumberLeaderTipPoint().also { t.pointNumberLeaderTip = keepTip }
        }
        fun candidate(p: PointXY, w: DoubleArray?, preference: Double): Pair<Pair<PointXY, DoubleArray?>, LabelPlacer.Candidate> {
            val tip = tipPoint(w)
            val inOther = others.any { it.containsPoint(p) }
            val inside = t.containsPoint(p)
            val leaderEnd = p.offset(tip, radius)
            val leaderLen = if (inside) 0.0 else tip.lengthTo(leaderEnd)
            val prof = SolverProfilePolicy.active
            val maxRatio = prof.maxLeaderRadiusRatio
            val leaderOverPenalty = if (!inside && maxRatio > 0.0 && leaderLen > radius * maxRatio) {
                (leaderLen - radius * maxRatio) / radius * 8.0 + 12.0
            } else 0.0
            val leaderLenCost = if (!inside && prof.leaderLengthWeight > 0.0) {
                (leaderLen / radius) * prof.leaderLengthWeight
            } else 0.0
            return (p to w) to LabelPlacer.Candidate(
                LabelBox(p, radius * 2, radius * 2),
                if (inside) emptyList() else listOf(tip to leaderEnd),
                preference + (if (inOther) 4.0 else 0.0) + (if (w != null) 0.3 else 0.0) +
                    leaderLenCost + leaderOverPenalty +
                    // 自分の辺は箱ではなく丸で測る (LabelPlacer は自分の辺を数えない)
                    (if (ownClearance(t, p, radius) < -radius * 0.04) OWN_EDGE_PENALTY else 0.0),
            )
        }
        val pc = t.pointcenter
        val d = pc.lengthTo(pn)
        val currentClearance = ownClearance(t, pn, radius)
        val current = candidate(pn, keepTip, 0.0)
        // 中にある丸が辺に掛かる場合、内側に収まる場所があればそこから、無ければ外周の自由辺の外側へ出す
        if (t.containsPoint(pn)) {
            if (currentClearance >= -radius * 0.02) return listOf(current)
            val inside = insideOptions(t, radius).map { p ->
                (p to null) to LabelPlacer.Candidate(LabelBox(p, radius * 2, radius * 2), emptyList(), 0.5)
            }
            if (inside.isNotEmpty()) return listOf(current) + inside
            return listOf(current) + freeEdgeOutsideOptions(t, radius, ::candidate)
        }
        if (d <= radius * 2) return listOf(current) + insideOptions(t, radius).map { p ->
            (p to null) to LabelPlacer.Candidate(LabelBox(p, radius * 2, radius * 2), emptyList(), 0.5)
        } + freeEdgeOutsideOptions(t, radius, ::candidate)
        val base = kotlin.math.atan2(pn.y - pc.y, pn.x - pc.x)
        val places = CIRCLE_TURNS.flatMap { turn -> CIRCLE_REACH.map { turn to it } }.mapNotNull { (turn, reach) ->
            val a = base + turn * kotlin.math.PI / 180
            val p = PointXY(pc.x + kotlin.math.cos(a) * d * reach, pc.y + kotlin.math.sin(a) * d * reach)
            if (t.containsPoint(p)) null else Triple(p, turn, reach)
        }
        return listOf(current) + insideOptions(t, radius).map { p ->
            (p to null) to LabelPlacer.Candidate(LabelBox(p, radius * 2, radius * 2), emptyList(), -1.0)
        } + freeEdgeOutsideOptions(t, radius, ::candidate) + places.flatMap { (p, turn, reach) ->
            TIPS.mapNotNull { w ->
                if (turn == 0.0 && reach == 1.0 && w.contentEquals(keepTip)) null
                else candidate(p, w, kotlin.math.abs(turn) / 15 * 0.6 + (reach - 1) * 3)
            }
        }
    }

    /** 自由辺（他と未接続の外周辺）の法線方向・斜め外側へ、引出長上限付きで出す候補。 */
    private fun freeEdgeOutsideOptions(
        t: Triangle,
        radius: Double,
        makeCandidate: (PointXY, DoubleArray?, Double) -> Pair<Pair<PointXY, DoubleArray?>, LabelPlacer.Candidate>,
    ): List<Pair<Pair<PointXY, DoubleArray?>, LabelPlacer.Candidate>> {
        val prof = SolverProfilePolicy.active
        val edges = t.edges()
        val freeFlags = listOf(t.parentnumber <= 0, t.node.b == null, t.node.c == null)
        val targetEdges = edges.indices.filter { freeFlags[it] }.ifEmpty { edges.indices.toList() }
        val pc = t.pointcenter
        val minReach = prof.circleReaches.minOrNull() ?: 1.4
        val out = mutableListOf<Pair<Pair<PointXY, DoubleArray?>, LabelPlacer.Candidate>>()
        for (idx in targetEdges) {
            val e = edges[idx]
            val dx = e.right.x - e.left.x
            val dy = e.right.y - e.left.y
            val len = kotlin.math.hypot(dx, dy)
            if (len < 1e-9) continue
            var nx = -dy / len
            var ny = dx / len
            val mid = PointXY((e.left.x + e.right.x) * 0.5, (e.left.y + e.right.y) * 0.5)
            if ((mid.x - pc.x) * nx + (mid.y - pc.y) * ny < 0) {
                nx = -nx; ny = -ny
            }
            val tipWeights = when (idx) {
                0 -> doubleArrayOf(0.45, 0.45, 0.10)
                1 -> doubleArrayOf(0.10, 0.45, 0.45)
                else -> doubleArrayOf(0.45, 0.10, 0.45)
            }
            for (angleDeg in prof.circleAnglesDeg) {
                val rad = angleDeg * kotlin.math.PI / 180.0
                val ca = kotlin.math.cos(rad)
                val sa = kotlin.math.sin(rad)
                val rx = nx * ca - ny * sa
                val ry = nx * sa + ny * ca
                val angPen = if (angleDeg == 0.0) 0.0 else prof.anglePenaltyDeg
                for (u in listOf(0.2, 0.5, 0.8)) {
                    val base = PointXY(e.left.x + dx * u, e.left.y + dy * u)
                    for (reach in prof.circleReaches) {
                        val p = PointXY(base.x + rx * radius * reach, base.y + ry * radius * reach)
                        val pref = 2.2 + angPen + (if (u == 0.5) 0.3 else 0.0) +
                            (reach - minReach) * 1.0
                        out += makeCandidate(p, tipWeights, pref)
                    }
                }
            }
        }
        return out
    }

    private fun boxOf(text: String, h: Double, verticalDxf: Int, angle: Double, anchor: PointXY) =
        TextFootprint.box(text, h, alignH = 1, alignV = verticalDxf, angleDeg = angle, anchor = anchor)

    internal fun horizontal(t: Triangle, side: Int) = when (side) { 0 -> t.dimHorizontal.a; 1 -> t.dimHorizontal.b; else -> t.dimHorizontal.c }

    internal fun slide(t: Triangle, side: Int) = when (side) { 0 -> t.dimSlide.a; 1 -> t.dimSlide.b; else -> t.dimSlide.c }

    private fun setSlide(t: Triangle, side: Int, value: Int) {
        when (side) { 0 -> t.dimSlide.a = value; 1 -> t.dimSlide.b = value; else -> t.dimSlide.c = value }
    }

    internal fun lift(t: Triangle, side: Int) = when (side) { 0 -> t.dimLift.a; 1 -> t.dimLift.b; else -> t.dimLift.c }

    private fun setLift(t: Triangle, side: Int, value: Int) {
        when (side) { 0 -> t.dimLift.a = value; 1 -> t.dimLift.b = value; else -> t.dimLift.c = value }
    }

    private fun setHorizontal(t: Triangle, side: Int, value: Int) {
        when (side) { 0 -> t.dimHorizontal.a = value; 1 -> t.dimHorizontal.b = value; else -> t.dimHorizontal.c = value }
    }

    internal fun vertical(t: Triangle, side: Int) = when (side) { 0 -> t.dim.vertical.a; 1 -> t.dim.vertical.b; else -> t.dim.vertical.c }

    private fun setVertical(t: Triangle, side: Int, value: Int) {
        when (side) { 0 -> t.dim.vertical.a = value; 1 -> t.dim.vertical.b = value; else -> t.dim.vertical.c = value }
    }

    internal fun flipVertical(v: Int) = when (v) {
        DimensionLayout.LOWER -> DimensionLayout.UPPER
        DimensionLayout.UPPER -> DimensionLayout.LOWER
        else -> v
    }
}
