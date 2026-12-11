package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.label.CollisionField
import com.jpaver.trianglelist.label.LabelBox
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

internal class RouteSeamSigns(
    private val conventions: DrawingConventions,
    denominator: Double,
    private val color: Int,
) {
    data class Terminal(val outward: PointXY, val obstacles: List<PointXY>, val otherSigns: List<LabelBox>)
    data class Placement(val primitives: List<DrawPrim>, val frame: List<PointXY>, val clearanceBox: LabelBox?)

    private val unit = denominator / 1000
    private val height = conventions.seamTextMm * unit
    private val padding = conventions.seamPaddingMm * unit
    private val clearance = conventions.seamClearanceMm * unit
    private val extension = conventions.seamExtensionMm * unit
    private val digits = "8".repeat(conventions.maxSheets.toString().length)
    private fun frameWidth(text: String) = TextFit.estimateWidth(text, CapHeight(height.toFloat())).toDouble() + 2 * padding
    private val continuationWidth = listOf(
        sheetText(conventions.previousSheetText, digits, digits),
        sheetText(conventions.nextSheetText, digits, digits),
        conventions.previousRowText,
        conventions.nextRowText,
    ).maxOf(::frameWidth)
    private val frameHeight = height + 2 * padding

    fun text(outgoing: Boolean, sheet: Int, target: Int, total: Int): String = when {
        sheet == target && outgoing -> conventions.nextRowText
        sheet == target -> conventions.previousRowText
        outgoing -> sheetText(conventions.nextSheetText, target.toString(), total.toString())
        else -> sheetText(conventions.previousSheetText, target.toString(), total.toString())
    }

    private fun sheetText(template: String, page: String, total: String) =
        template.replace("{page}", page).replace("{total}", total)

    fun place(
        edge: Pair<PointXY, PointXY>,
        text: String,
        ownCenter: PointXY,
        geometry: CollisionField,
        labels: CollisionField,
        overflow: (LabelBox) -> Double,
        planning: Boolean,
        terminal: Terminal? = null,
    ): Placement {
        val frameWidth = if (terminal == null) continuationWidth else frameWidth(text)
        val (a, b) = if (edge.first.y <= edge.second.y) edge else edge.second to edge.first
        val length = a.lengthTo(b)
        if (length < 1e-9) return Placement(emptyList(), emptyList(), null)
        val direction = b.minus(a).scale(1 / length)
        data class Position(val box: LabelBox, val leader: PointXY, val from: PointXY)

        fun positions(end: PointXY, vector: PointXY, slide: Double): List<Position> {
            val reach = minOf(
                (frameWidth / 2) / abs(vector.x),
                (frameHeight / 2) / abs(vector.y),
            )
            val leader = end.plus(vector.scale(extension + slide))
            val centered = leader.plus(vector.scale(reach))
            // The leader can meet any point along the top or bottom of the frame.
            val horizontalEdge = abs(vector.y) * reach >= frameHeight / 2 - 1e-9
            val centers = if (horizontalEdge) {
                val inside = frameWidth / 2 - padding
                val near = (ownCenter.x - leader.x).coerceIn(-inside, inside)
                listOf(near, 0.0, -near).distinct().map { PointXY(leader.x + it, centered.y) }
            } else listOf(centered)
            return centers.map { center ->
                Position(LabelBox(center, frameWidth + 2 * clearance, frameHeight + 2 * clearance), leader, end)
            }
        }

        val lower = a to direction.scale(-1.0)
        val upper = b to direction
        val directions = if (positions(lower.first, lower.second, 0.0).any { geometry.query(it.box).isEmpty() }) {
            listOf(lower, upper)
        } else listOf(upper, lower)
        val ends = terminal?.outward?.let { outward ->
            val along = direction.x * outward.x + direction.y * outward.y
            val across = direction.x * outward.y - direction.y * outward.x
            // A long, oblique terminal side can also reach the preceding part of the route.
            if (abs(along) > abs(across)) listOf(if (along > 0) upper else lower) else directions
        } ?: directions
        val steps = ceil(conventions.seamSlideLimitMm).toInt()
        fun clear(position: Position) = geometry.query(position.box).isEmpty() &&
            labels.query(position.box).isEmpty() && terminal?.otherSigns.orEmpty().none(position.box::intersects)
        // Prefer existing white space. For equal extents, keep the usual end and shortest leader.
        val selected = ends.asSequence().flatMap { (end, vector) ->
            (0..steps).asSequence().flatMap {
                positions(end, vector, minOf(it.toDouble(), conventions.seamSlideLimitMm) * unit).asSequence()
            }
        }.map { it to overflow(it.box) }
            .sortedBy { it.second }
            .map { it.first }
            .firstOrNull(::clear) ?: terminal?.let { endpoint ->
                val proposed = ends.flatMap { (end, vector) ->
                    // Keep a terminal marker on the same line when its usual extension is crowded.
                    val furthest = endpoint.obstacles.maxOf { point ->
                        (point.x - end.x) * vector.x + (point.y - end.y) * vector.y
                    }
                    val slide = (furthest + hypot(frameWidth, frameHeight) + 3 * clearance).coerceAtLeast(0.0)
                    positions(end, vector, slide)
                }
                proposed.filter(::clear).minByOrNull { overflow(it.box) }
            }

        val start = a.minus(direction.scale(extension))
        val finish = b.plus(direction.scale(extension))
        val (lineStart, lineEnd) = when {
            terminal == null || selected == null -> start to finish
            selected.from == a -> start to a
            else -> b to finish
        }
        val frame = selected?.let { LabelBox(it.box.center, frameWidth, frameHeight).corners() }.orEmpty()
        val drawing = buildList {
            val distance = lineStart.lengthTo(lineEnd)
            var cursor = 0.0
            val pattern = listOf(4.0, 1.25, 0.6, 1.25)
            var phase = 0
            if (planning) add(DrawPrim.Line(lineStart, lineEnd, color))
            while (!planning && cursor < distance) {
                val next = minOf(distance, cursor + pattern[phase] * unit)
                if (phase % 2 == 0) {
                    add(DrawPrim.Line(lineStart.plus(direction.scale(cursor)), lineStart.plus(direction.scale(next)), color))
                }
                cursor = next
                phase = (phase + 1) % pattern.size
            }
            if (selected == null) return@buildList
            val extended = if (selected.from == a) start else finish
            if (extended.lengthTo(selected.leader) > 1e-8) {
                add(DrawPrim.Line(extended, selected.leader, color))
            }
            for (i in frame.indices) add(DrawPrim.Line(frame[i], frame[(i + 1) % frame.size], color))
            if (!planning) add(DrawPrim.Text(text, selected.box.center, color, height.toFloat(), 1, 2))
        }
        return Placement(drawing, frame, selected?.box)
    }
}
