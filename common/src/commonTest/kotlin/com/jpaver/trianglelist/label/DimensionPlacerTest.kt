package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.DimensionSpec
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0012: 寸法値の配置。D 路線 (2026-12-12) の 37〜45 番のように、幅 1.5〜3 m・長さ 3〜4 m の
 * 細い三角形が交互に並び、文字が辺に入りきらない区間を合成して確かめる。
 */
class DimensionPlacerTest {

    @Test fun fixedFlagOnlyDisplacesTheLabelInItsBand() {
        val field = CollisionField()
        field.addEdge("flag", PointXY(0.0, -2.0), PointXY(0.0, 2.0))
        val options = listOf(0.0, 2.0).map { x ->
            LabelPlacer.Candidate(LabelBox(PointXY(x, 0.0), 1.0, 1.0), emptyList(), x)
        }
        val items = listOf(LabelPlacer.Item("dim", options, 0, fixedFlags = field),
            LabelPlacer.Item("other", options, 0))
        for (item in items) {
            val choice = LabelPlacer.solve(listOf(item), LabelPlacer.Obstacles(), 1.0)
            assertEquals(if (item.fixedFlags == null) 0 else 1, choice.single())
        }
    }

    @Test
    fun doubleSectionFlagsShareTheOuterEndButKeepInnerDimensions() {
        val right = PointXY(1.0, 0.0)
        for ((side, code) in listOf(1 to 4, 2 to 6)) {
            val parent = Triangle(8f, 8f, 8f)
            val child = Triangle(parent, code, 4f, 3f, 4f)
            TriangleList().setDimsUnconnectedSideToOuter(child)
            TriangleList().setDimsUnconnectedSideToOuter(parent)
            val inner = child.dimensionPlacement(0, right)
            assertTrue(inner.dimpoint.lengthTo(child.pointAB.calcMidPoint(child.point[0])) < 1e-5)
            if (side == 1) parent.dim.horizontal.b = 3 else parent.dim.horizontal.c = 3
            child.dim.horizontal.a = 4
            val outer = parent.dimensionPlacement(side, right)
            val flag = child.dimensionPlacement(0, right)
            assertTrue(flag.dimpoint.lengthTo(outer.dimpoint) < 1e-5)
            assertTrue(flag.verticalDxf != outer.verticalDxf)
            child.dim.flag[0].isMovedByUser = true
            assertTrue(child.dimensionPlacement(0, right).dimpoint.lengthTo(inner.dimpoint) > 1e-5)
        }
    }

    private fun route(widths: List<Float>, step: Float, startDeg: Float): TriangleList {
        val list = TriangleList()
        val w0 = widths[0]
        list.add(Triangle(w0, step, hypot(step.toDouble(), w0.toDouble()).toFloat(), PointXY(0f, 0f), startDeg), true)
        for (i in 1 until widths.size) {
            val prev = list.getBy(list.size())
            val w = widths[i]
            if (i % 2 == 1) list.add(Triangle(prev, 2, w, step), true)
            else list.add(Triangle(prev, 1, step, hypot(step.toDouble(), w.toDouble()).toFloat()), true)
        }
        return list
    }

    private fun edit(list: TriangleList): EditList<CycleShape> {
        val e = EditList<CycleShape>()
        for (i in 1..list.size()) e.add(list.getBy(i))
        return e
    }

    private data class Score(val labelOverlaps: Int, val leaderCrossings: Int, val flags: Int)

    private fun score(list: EditList<CycleShape>, ts: Float): Score {
        val report = ModelOverlapAnalyzer.analyze(list, ts)
        val overlaps = report.pairs.count { it.otherKind == ObstacleKind.LABEL && it.depthMm > ts * 0.02 }
        val leaders = mutableListOf<Pair<PointXY, PointXY>>()
        list.forEachItem { s -> s.emitDimensionSpecs(1f, 0).filter { it.side < 3 && it.h > 2 }.forEach { leaders += it.place.pointA to it.place.pointB } }
        var crossings = 0
        for (i in leaders.indices) for (j in i + 1 until leaders.size) if (properCross(leaders[i], leaders[j])) crossings++
        return Score(overlaps, crossings, leaders.size)
    }

    private fun properCross(s: Pair<PointXY, PointXY>, t: Pair<PointXY, PointXY>): Boolean {
        val (p, p2) = s; val (q, q2) = t
        val rx = p2.x - p.x; val ry = p2.y - p.y; val sx = q2.x - q.x; val sy = q2.y - q.y
        val den = rx * sy - ry * sx
        if (kotlin.math.abs(den) < 1e-12) return false
        val u = ((q.x - p.x) * sy - (q.y - p.y) * sx) / den
        val v = ((q.x - p.x) * ry - (q.y - p.y) * rx) / den
        return u > 1e-6 && u < 1 - 1e-6 && v > 1e-6 && v < 1 - 1e-6
    }

    private val widths = listOf(1.55f, 3.4f, 1.58f, 3.37f, 1.9f, 3.4f, 1.6f, 4.35f, 2.65f, 2.18f, 3.0f, 1.6f, 2.2f, 3.1f)

    @Test
    fun `細い区間で今の退避より重なりが少なく引出線は交わらず旗揚げはほぼ増えない`() {
        val ts = 0.625f
        var flagsBefore = 0
        var flagsAfter = 0
        for (deg in listOf(0f, 37f, 90f, 180f, 271f)) for (step in listOf(3.0f, 4.0f)) {
            val escape = edit(route(widths, step, deg))
            LabelArrangeReset.reset(escape)
            NumberCircleEscape.apply(escape, NumberCircleEscape.solve(escape, ts))
            DimensionTextEscape.apply(escape, DimensionTextEscape.solve(escape, ts))
            val before = score(escape, ts)

            val placed = edit(route(widths, step, deg))
            LabelArrangeReset.reset(placed)
            NumberCircleEscape.apply(placed, NumberCircleEscape.solve(placed, ts))
            DimensionPlacer.apply(placed, DimensionPlacer.solve(placed, ts))
            val after = score(placed, ts)

            val tag = "deg=$deg step=$step 退避 $before / 新 $after"
            assertTrue(after.labelOverlaps <= before.labelOverlaps, tag)
            assertEquals(0, after.leaderCrossings, tag)
            // 今の退避は文字高の 1.2 倍まで浮かせて旗揚げを避けるが、それは浮かし過ぎ (2026-12-12 user)。
            // 浮かせを文字高の 0.3 までにした分、旗揚げが 1 つ増える所は許す (全体でも 1 つまで)
            assertTrue(after.flags <= before.flags + 1, tag)
            flagsBefore += before.flags
            flagsAfter += after.flags
        }
        assertTrue(flagsAfter <= flagsBefore + 1, "旗揚げの合計 退避 $flagsBefore / 新 $flagsAfter")
    }

    @Test
    fun `余裕のある図形では寸法を動かさない`() {
        val list = edit(route(listOf(6f, 6f, 6f, 6f), 10f, 0f))
        LabelArrangeReset.reset(list)
        assertEquals(emptyList(), DimensionPlacer.solve(list, 0.25f))
    }

    @Test
    fun `手で動かした寸法は重ならなければそのまま`() {
        val list = edit(route(listOf(6f, 6f, 6f, 6f), 10f, 0f))
        val t = list.get(2) as Triangle
        t.dimHorizontal.b = 1
        t.dim.flag[1].isMovedByUser = true
        LabelArrangeReset.reset(list)
        assertTrue(DimensionPlacer.solve(list, 0.25f).none { it.shapeNumber == 2 && it.side == 1 })
    }

    @Test
    fun `二度回しても同じ配置 (冪等)`() {
        val ts = 0.625f
        val list = edit(route(widths, 3.5f, 20f))
        LabelArrangeReset.reset(list)
        DimensionPlacer.apply(list, DimensionPlacer.solve(list, ts))
        LabelArrangeReset.reset(list)
        val first = (1..list.size()).map { (list.get(it) as Triangle).let { t -> Triple(t.dimHorizontal.a, t.dimHorizontal.b, t.dimHorizontal.c) } }
        DimensionPlacer.apply(list, DimensionPlacer.solve(list, ts))
        val second = (1..list.size()).map { (list.get(it) as Triangle).let { t -> Triple(t.dimHorizontal.a, t.dimHorizontal.b, t.dimHorizontal.c) } }
        assertEquals(first.size, second.size)
        LabelArrangeReset.reset(list)
        DimensionPlacer.apply(list, DimensionPlacer.solve(list, ts))
        val third = (1..list.size()).map { (list.get(it) as Triangle).let { t -> Triple(t.dimHorizontal.a, t.dimHorizontal.b, t.dimHorizontal.c) } }
        assertEquals(second, third)
    }
    // D 路線 313→314 (2026-12-12): 314 が次の紙の先頭に来ると、親と共有する A 辺 5.57 を
    // 314 の側にもう一度書く。細い三角形なので B 辺 5.16 の文字と重なっていた。
    @Test
    fun ページ頭でもう一度書くA辺も判定に入る() {
        val ts = 0.625f
        // 313, 314 の行から番号と座標だけ外したもの (縦の配置 313: 3,1,3 / 314: 3,3,1 を含む)
        val nl = 10.toChar().toString()
        val list = com.jpaver.trianglelist.web.WebCsvReader.read(
            "1, 6.5, 7.5, 5.57, -1, -1, , 0, 0, false, 4, 0, 0, 0, 3, 1, 3, 1, 0, 2, false, false, 225.49492, 0, 0, -86.44071" + nl +
            "2, 5.57, 5.16, 2.05, 1, 2, , 0, 0, false, 4, 0, 0, 0, 3, 3, 1, 2, 0, 2, false, false, 149.09367, 0, 0, -86.44071" + nl,
        ).apply { setChildsToAllParents() }
        val e = edit(list)
        LabelArrangeReset.reset(e)
        val t = list.getBy(2)
        fun box(spec: DimensionSpec) = TextFootprint.box(spec.text, ts.toDouble(), alignH = 1,
            alignV = spec.place.verticalDxf, angleDeg = spec.angle, anchor = spec.place.dimpoint)
        t.applyDimTextSize(ts)
        assertTrue(box(t.sideADimensionSpec()).intersects(box(t.emitDimensionSpecs(1f, 0).first { it.side == 1 })),
            "前提: 何もしなければ A 辺と B 辺の文字が重なる")
        DimensionPlacer.apply(e, DimensionPlacer.solve(e, ts, seamSideA = setOf(2)))
        val a = box(t.sideADimensionSpec())
        val others = t.emitDimensionSpecs(1f, 0).filter { it.side in 1..2 }.map(::box)
        assertTrue(others.none { it.intersects(a) }, "ページ頭の A 辺の文字が B/C 辺の文字と重なっている")
    }
    // D 路線 318〜324 (2026-12-12、番号を付け直し、番号丸の位置は各三角形からの相対を保つ): 321 の B 辺 1.0 は 322 の 0.9 と近いだけで、旗揚げすると
    // かえって読みづらい。元の位置のまま少し浮かせれば済む (user「元の位置に据え置きつつ、微妙に浮かせればいい」)。
    private val around321 = listOf(
        "1, 5.7, 1.48, 5.5, -1, -1, , 0.84681, 3.60319, false, 4, 0, 0, 0, 3, 3, 1, 2, 0, 2, false, false, 84.15858, 685.7167, 58.80838, -86.44071",
        "2, 1.48, 4.7, 4.88, 1, 1, No.43, 0.78644, 7.18686, false, 4, 0, 0, 0, 3, 1, 1, 1, 0, 2, false, false, 158.93465, 687.67725, 63.94676, -86.44071",
        "3, 4.88, 2.08, 6.3, 2, 2, , 2.00250, 8.96890, false, 4, 0, 0, 0, 3, 3, 1, 2, 0, 2, false, true, 84.65917, 687.67725, 63.94676, -86.44071",
        "4, 2.08, 1.0, 1.54, 3, 1, , 1.25514, 11.20032, false, 4, 0, 0, 3, 3, 1, 3, 1, 0, 2, false, false, 209.33257, 689.9442, 69.82441, -86.44071",
        "5, 1.54, 0.9, 1.6, 4, 2, , 1.40288, 11.81553, false, 4, 0, 3, 0, 3, 1, 1, 2, 0, 2, false, true, 182.1338, 689.9442, 69.82441, -86.44071",
        "6, 1.6, 11.0, 11.05, 5, 2, , 3.48169, 15.16862, false, 4, 0, 0, 0, 3, 1, 3, 2, 0, 2, true, false, 148.89247, 689.9442, 69.82441, -86.44071",
        "7, 11.05, 1.62, 10.7, 6, 2, , 5.90692, 17.86732, false, 4, 0, 0, 0, 3, 3, 3, 2, 0, 2, false, false, 64.83773, 689.9442, 69.82441, -86.44071",
    )

    private fun load(rows: List<String>): TriangleList {
        val nl = 10.toChar().toString()
        // 書き出しと同じく番号丸の位置は読み込み後に置き直す (WebDrawingExport.buildDxfText)
        return com.jpaver.trianglelist.web.WebCsvReader.read(rows.joinToString(nl) + nl).apply { setChildsToAllParents(); arrangePointNumbers() }
    }

    @Test
    fun 近いだけの短い辺は片方だけ旗揚げし重ねない() {
        val ts = 0.625f
        val list = load(around321)
        LabelArrange.run(edit(list), ts, enabled = true)
        // 両方とも旗揚げしないのは、文字を三角形の辺に重ねない限り解がない (2026-12-12 Codex 全探索:
        // 辺との重なりを禁じると 321B・321C・322B・322C で矛盾)。旗揚げは多くても片方だけ。
        val flagged = listOf(4, 5).count { list.getBy(it).dimHorizontal.b > 2 }
        assertTrue(flagged <= 1, "1.0 と 0.9 が両方旗揚げされた")
        val boxes = (1..list.size()).flatMap { n ->
            list.getBy(n).let { it.applyDimTextSize(ts); it.emitDimensionSpecs(1f, 0) }.filter { it.side in 0..2 }
                .map { "$n:${it.side}" to TextFootprint.box(it.text, ts.toDouble(), alignH = 1, alignV = it.place.verticalDxf, angleDeg = it.angle, anchor = it.place.dimpoint) }
        }
        val hits = boxes.indices.flatMap { i -> (i + 1 until boxes.size).filter { boxes[i].second.intersects(boxes[it].second) }.map { boxes[i].first + "x" + boxes[it].first } }
        assertTrue(hits.isEmpty(), "寸法どうしが重なる: $hits")
    }
    @Test
    fun 区間を回した用紙の文字の向きで重なりを判定する() {
        // 自動割り付けは区間を回して置き、文字の向きはその用紙の右 (viewRight) で決まる (ADR 0011)。
        // 置き場所もその向きで判定しないと、書き出した図面で文字が重なる (D 路線 Layout6 の 4.70 と 2.08、2026-12-12 Codex 検査)
        val ts = 0.625f
        for (deg in listOf(90.0, 180.0, 250.0)) {
            val r = deg * kotlin.math.PI / 180
            val right = PointXY(kotlin.math.cos(r), kotlin.math.sin(r))
            val list = load(around321)
            val e = edit(list)
            LabelArrange.run(e, ts, enabled = true, viewRight = { right })
            val boxes = (1..list.size()).flatMap { n ->
                val t = list.getBy(n).also { it.applyDimTextSize(ts) }
                (0..2).filter { it > 0 || n == 1 }.map { side ->
                    val sp = t.dimensionSpec(side, right)
                    "$n:$side" to TextFootprint.box(sp.text, ts.toDouble(), alignH = 1, alignV = sp.place.verticalDxf, angleDeg = sp.angle, anchor = sp.place.dimpoint)
                }
            }
            val hits = boxes.indices.flatMap { i -> (i + 1 until boxes.size).filter { boxes[i].second.intersects(boxes[it].second) }.map { boxes[i].first + "x" + boxes[it].first } }
            assertTrue(hits.isEmpty(), "deg=$deg 寸法どうしが重なる: $hits")
        }
    }

    @Test
    fun 測点名は書き出しと同じ位置で判定する() {
        // 書き出しの測点名 (DrawingFileWriter.sokutenPrims) と配置の判定が別の式だと、
        // 図面で寸法が測点名に重なる (D 路線 Layout6 の 4.15 と No.44、2026-12-12 Codex 検査)
        val ts = 0.625f
        val list = load(around329)
        LabelArrange.run(edit(list), ts, enabled = true)
        val station = list.getBy(1).sokutenSpec(ts.toDouble())!!
        val stationBox = TextFootprint.box(station.text, ts.toDouble(), alignH = 1, alignV = station.place.verticalDxf, angleDeg = station.angle, anchor = station.place.dimpoint)
        val hits = (1..list.size()).flatMap { n ->
            val t = list.getBy(n).also { it.applyDimTextSize(ts) }
            (1..2).map { side -> t.dimensionSpec(side, null) }.filter { sp ->
                TextFootprint.box(sp.text, ts.toDouble(), alignH = 1, alignV = sp.place.verticalDxf, angleDeg = sp.angle, anchor = sp.place.dimpoint).intersects(stationBox)
            }.map { "$n:${it.side}" }
        }
        assertTrue(hits.isEmpty(), "測点名に重なる寸法: $hits")
    }

    @Test
    fun triangleEdgeContactIsCheckedAgainstAllThreeSides() {
        val t = load(around321).getBy(1)
        val radius = 0.625 * 0.85
        val centers = listOf(
            PointXY((t.point[0].x + t.pointAB.x) / 2, (t.point[0].y + t.pointAB.y) / 2),
            PointXY((t.pointAB.x + t.pointBC.x) / 2, (t.pointAB.y + t.pointBC.y) / 2),
            PointXY((t.pointBC.x + t.point[0].x) / 2, (t.pointBC.y + t.point[0].y) / 2),
        )
        fun clearance(p: PointXY) = t.edges().minOf { e ->
            val a = e.left; val b = e.right
            val dx = b.x - a.x; val dy = b.y - a.y
            val u = (((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            kotlin.math.hypot(a.x + u * dx - p.x, a.y + u * dy - p.y)
        } - radius
        for (center in centers) {
            t.pointnumber = PointXY(t.pointcenter.x + (center.x - t.pointcenter.x) * 0.8,
                t.pointcenter.y + (center.y - t.pointcenter.y) * 0.8)
            assertTrue(t.containsPoint(t.pointnumber) && clearance(t.pointnumber) < 0)
            LabelArrange.run(edit(TriangleList().also { it.add(t, true) }), 0.625f, enabled = true)
            assertTrue(clearance(t.pointnumber) >= -radius * 0.02)
        }
    }

    @Test
    fun 中の番号丸が辺に掛かるなら入る所へ寄せる() {
        // 置いた所では辺に掛かるが、内接円の中心なら収まる (D 路線 318 は紙で 0.47 mm 掛かっていた、2026-12-12 Codex 検査)
        val ts = 0.625f
        val r = ts * 0.85
        val list = load(around321)
        val t = list.getBy(1) // D 路線 318
        fun clearance() = t.edges().minOf { e ->
            val a = e.left; val b = e.right
            val dx = b.x - a.x; val dy = b.y - a.y
            val u = (((t.pointnumber.x - a.x) * dx + (t.pointnumber.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            kotlin.math.hypot(a.x + u * dx - t.pointnumber.x, a.y + u * dy - t.pointnumber.y)
        } - r
        // 自動の位置 (autoAlign) が辺寄りに置いた状態を作る: 重心から A 辺の中点へ 6 割寄せる
        val midA = PointXY((t.point[0].x + t.pointAB.x) / 2, (t.point[0].y + t.pointAB.y) / 2)
        t.pointnumber = PointXY(t.pointcenter.x + (midA.x - t.pointcenter.x) * 0.6, t.pointcenter.y + (midA.y - t.pointcenter.y) * 0.6)
        assertTrue(t.containsPoint(t.pointnumber) && clearance() < 0, "前提: 中にあって辺に掛かる (${clearance()})")
        LabelArrange.run(edit(list), ts, enabled = true)
        assertTrue(t.containsPoint(t.pointnumber), "丸は中のまま")
        assertTrue(clearance() >= -ts * 0.02, "丸が辺に掛かる (${clearance()})")
    }

    // D 路線 327〜331 (2026-12-12): 329 の番号丸の引出線が寸法 1.0 を貫き、3.15 の旗揚げ線とも交わっていた。
    private val around329 = listOf(
        "1, 2.34, 5.31, 5.0, -1, -1, No.44, 0.34432, 1.87658, false, 4, 0, 0, 0, 3, 3, 3, 1, 0, 2, false, false, 139.99599, 697.6522, 81.39248, -86.44071",
        "2, 5.31, 8.5, 3.83, 1, 1, , 3.76343, 1.14455, false, 4, 0, 0, 0, 3, 3, 3, 1, 0, 2, false, false, 209.57286, 700.47705, 85.51702, -86.44071",
        "3, 3.83, 3.15, 1.0, 2, 2, , 5.58570, 2.19447, false, 4, 0, 0, 0, 3, 1, 1, 2, 0, 2, false, false, 73.31621, 700.47705, 85.51702, -86.44071",
        "4, 3.15, 5.4, 6.98, 3, 1, , 7.83285, 3.00897, false, 4, 0, 0, 0, 3, 3, 3, 1, 0, 2, false, false, 85.43336, 701.32654, 86.04610, -86.44071",
        "5, 6.98, 3.09, 5.5, 4, 2, , 9.54090, 2.35135, false, 4, 0, 0, 0, 3, 3, 3, 2, 0, 2, false, false, 37.53598, 701.32654, 86.04610, -86.44071",
    )

    /** 番号丸の引出線 (DrawingFileWriter.pointNumberPrims と同じ線) が寸法の文字や旗揚げ線に当たっている所。 */
    private fun leaderHits(list: TriangleList, ts: Float): List<String> {
        val r = ts * 0.85
        val dims = (1..list.size()).flatMap { n ->
            list.getBy(n).let { it.applyDimTextSize(ts); it.emitDimensionSpecs(1f, 0) }.filter { it.side in 0..2 }.map { n to it }
        }
        return (1..list.size()).flatMap { n ->
            val t = list.getBy(n)
            if (t.containsPoint(t.pointnumber)) return@flatMap emptyList()
            val (a, b) = t.pointNumberLeader(r)
            val reach = if (t.containsPoint(a)) emptyList() else listOf("丸$n の引出線が三角形に届かない")
            dims.flatMap { (m, spec) ->
                val box = TextFootprint.box(spec.text, ts.toDouble(), alignH = 1, alignV = spec.place.verticalDxf, angleDeg = spec.angle, anchor = spec.place.dimpoint)
                val hitText = box.intersectsSegment(a, b)
                val hitFlag = spec.emitFlag && LabelPlacer.properlyCross(a, b, spec.place.pointA, spec.place.pointB)
                listOfNotNull(if (hitText) "丸$n→文字$m:${spec.side}" else null, if (hitFlag) "丸$n→旗$m:${spec.side}" else null)
            } + reach
        }
    }

    @Test
    fun 番号丸の引出線は寸法の文字と旗揚げ線をよける() {
        val ts = 0.625f
        for ((name, rows) in listOf("321" to around321, "329" to around329)) {
            val list = load(rows)
            LabelArrange.run(edit(list), ts, enabled = true)
            val hits = leaderHits(list, ts)
            assertTrue(hits.isEmpty(), "$name 付近: $hits")
            // 浮かし過ぎない (2026-12-12 user「浮かし過ぎ」): 文字高の 0.3 まで
            val lifted = (1..list.size()).flatMap { n -> val l = list.getBy(n).dimLift; listOf(l.a, l.b, l.c).withIndex().filter { it.value * Triangle.LIFT_STEP > 0.3 + 1e-9 }.map { "$n:${it.index}" } }
            assertTrue(lifted.isEmpty(), "$name 付近 浮かし過ぎ: $lifted")
        }
    }

    @Test
    fun 番号丸の引出線は先端から円周までの実長制限に従う() {
        val ts = 0.5f
        val r = ts * 0.85
        val list = route(listOf(0.5f, 0.5f, 0.5f), 8f, 0f)
        val shapes = edit(list)
        LabelArrangeReset.reset(shapes)
        LabelArrange.run(shapes, ts, enabled = true)
        for (i in 1..shapes.size()) {
            val t = shapes.get(i) as Triangle
            if (t.containsPoint(t.pointnumber)) continue
            val (tip, end) = t.pointNumberLeader(r)
            val len = tip.lengthTo(end)
            assertTrue(len <= r * SolverProfilePolicy.active.maxLeaderRadiusRatio + 1e-6,
                "丸${t.mynumber} の引出線長 $len > 上限 ${r * SolverProfilePolicy.active.maxLeaderRadiusRatio}")
        }
    }
}
