package com.jpaver.trianglelist.label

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
 * 候補は CSV に保存される横の配置コードだけ: 0=中央, 1/2=辺に沿って寄せる, 3/4=旗揚げ。
 * 縦 (辺の内側/外側) は図形の帰属の規則 (Dims.autoDimVertical 等) が決めるので、この版では動かさない。
 * 手で動かした辺は、その位置を強く好む候補として扱い、紙の上で重なる時だけ動かす。
 *
 * seamSideA は、自動割り付けで親と別の紙・帯に分かれ、継ぎ目で A 辺をもう一度書く三角形の番号。
 * その A 辺も描かれる文字なので、候補を持つ寸法として一緒に解く。
 */
object DimensionPlacer {

    data class Move(val shapeNumber: Int, val side: Int, val from: Int, val to: Int)

    /** 好み。中央 < 寄せ < 旗揚げ。手で動かした位置はさらに強く好む。 */
    data class Preferences(
        val center: Double = 0.0,
        val slide: Double = 2.0,
        val flag: Double = 6.0,
        val keepManual: Double = -10.0,
    )

    private val CODES = listOf(0, 1, 2, 3, 4)

    fun solve(
        list: EditList<out CycleShape>,
        textSize: Float,
        preferences: Preferences = Preferences(),
        weights: LabelPlacer.Weights = LabelPlacer.Weights(),
        explain: String? = null,
        seamSideA: Set<Int> = emptySet(),
    ): List<Move> {
        if (textSize <= 0f) return emptyList()
        val h = textSize.toDouble()
        val segments = mutableListOf<Pair<PointXY, PointXY>>()
        val circles = mutableListOf<Pair<PointXY, Double>>()
        val boxes = mutableListOf<LabelBox>()
        val items = mutableListOf<LabelPlacer.Item>()
        val keys = mutableListOf<Triple<Triangle, Int, Int>>() // (図形, 番号, 辺)

        list.forEachItemIndexed { num, shape ->
            shape.applyDimTextSize(textSize)
            shape.edges().forEach { segments += it.left to it.right }
            circles += shape.pointNumberAnchor() to h * 0.85
            val specs = shape.emitDimensionSpecs(1f, 0)
            if (shape !is Triangle) {
                // 台形などは動かさない。描かれる文字と線を障害物にする
                for (spec in specs) {
                    boxes += boxOf(spec.text, h, spec.place.verticalDxf, spec.angle, spec.place.dimpoint)
                    if (spec.emitFlag) segments += spec.place.pointA to spec.place.pointB
                }
                return@forEachItemIndexed
            }
            val seamA = num in seamSideA && specs.none { it.side == 0 }
            for (spec in if (seamA) listOf(shape.sideADimensionSpec()) + specs else specs) {
                if (spec.side == SIDE_SOKUTEN) {
                    boxes += boxOf(spec.text, h, spec.place.verticalDxf, spec.angle, spec.place.dimpoint)
                    segments += spec.place.pointA to spec.place.pointB
                    continue
                }
                val side = spec.side
                val current = horizontal(shape, side)
                val manual = shape.dim.flag.getOrNull(side)?.isMovedByUser == true
                val candidates = CODES.map { code ->
                    setHorizontal(shape, side, code)
                    val s = if (side == 0) shape.sideADimensionSpec() else shape.emitDimensionSpecs(1f, 0).first { it.side == side }
                    val base = when (code) { 0 -> preferences.center; 1, 2 -> preferences.slide; else -> preferences.flag }
                    LabelPlacer.Candidate(
                        boxOf(s.text, h, s.place.verticalDxf, s.angle, s.place.dimpoint),
                        if (code > 2) listOf(s.place.pointA to s.place.pointB) else emptyList(),
                        base + if (manual && code == current) preferences.keepManual else 0.0,
                    )
                }
                setHorizontal(shape, side, current)
                val edge = shape.edges()[side]
                items += LabelPlacer.Item("dim:$num:$side", candidates, CODES.indexOf(current).coerceAtLeast(0), listOf(edge.left to edge.right))
                keys += Triple(shape, num, side)
            }
        }

        val obstacles = LabelPlacer.Obstacles(segments, circles, boxes)
        val chosen = LabelPlacer.solve(items, obstacles, h, weights)
        explain?.let { id ->
            val i = items.indexOfFirst { it.id == id }
            if (i >= 0) println("EXPLAIN $id chosen=${chosen[i]} " + LabelPlacer.candidateCosts(items, obstacles, h, chosen, i, weights))
        }
        return keys.indices.mapNotNull { i ->
            val (shape, num, side) = keys[i]
            val from = horizontal(shape, side)
            val to = CODES[chosen[i]]
            if (from == to) null else Move(num, side, from, to)
        }
    }

    fun apply(list: EditList<out CycleShape>, moves: List<Move>) {
        val byKey = moves.associateBy { it.shapeNumber to it.side }
        list.forEachItemIndexed { num, shape ->
            if (shape !is Triangle) return@forEachItemIndexed
            for (side in 0..2) byKey[num to side]?.let { setHorizontal(shape, side, it.to) }
        }
    }

    private const val SIDE_SOKUTEN = 4

    private fun boxOf(text: String, h: Double, verticalDxf: Int, angle: Double, anchor: PointXY) =
        TextFootprint.box(text, h, alignH = 1, alignV = verticalDxf, angleDeg = angle, anchor = anchor)

    private fun horizontal(t: Triangle, side: Int) = when (side) { 0 -> t.dimHorizontal.a; 1 -> t.dimHorizontal.b; else -> t.dimHorizontal.c }

    private fun setHorizontal(t: Triangle, side: Int, value: Int) {
        when (side) { 0 -> t.dimHorizontal.a = value; 1 -> t.dimHorizontal.b = value; else -> t.dimHorizontal.c = value }
    }
}
