package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.label.LabelBox

internal class RouteDeductionFlags(
    private val textHeight: Float,
    private val color: Int,
    private val shelfAt: (Deduction) -> Pair<PointXY, PointXY>,
) {
    private data class Flag(val leader: DrawPrim.Line, val shelf: DrawPrim.Line, val text: DrawPrim.Text, val box: LabelBox)

    private val placed = mutableListOf<Flag>()

    /** The input deduction belongs to the temporary, horizontally aligned band scene. */
    fun place(deduction: Deduction): List<DrawPrim> {
        val original = deduction.pointFlag
        val height = textHeight.toDouble()
        val textWidth = TextFit.estimateWidth(deduction.infoStr, CapHeight(textHeight)).toDouble()
        val clearance = height / 4
        fun flagAt(point: PointXY): Flag {
            deduction.pointFlag = point
            val (start, end) = shelfAt(deduction)
            val anchor = start.plus(height, height * 0.2)
            val left = minOf(start.x, end.x)
            val right = maxOf(start.x, end.x, anchor.x + textWidth)
            val top = anchor.y + height
            return Flag(
                DrawPrim.Line(deduction.point, point, color, annotation = true),
                DrawPrim.Line(start, end, color, annotation = true),
                DrawPrim.Text(deduction.infoStr, anchor, color, textHeight, 0, 1),
                LabelBox(PointXY((left + right) / 2, (start.y + top) / 2),
                    right - left + 2 * clearance, top - start.y + 2 * clearance),
            )
        }

        fun coversFlag(candidate: Flag, other: Flag): Boolean = candidate.box.intersects(other.box) ||
            candidate.box.intersectsSegment(other.leader.p1, other.leader.p2)

        val asDrawn = flagAt(original)
        val selected = if (placed.none { coversFlag(asDrawn, it) || coversFlag(it, asDrawn) }) asDrawn else {
            val rowStep = 1.5 * height
            val highest = placed.maxOf { maxOf(it.box.center.y + it.box.heightMm / 2, it.leader.p1.y, it.leader.p2.y) }
            val lowest = placed.minOf { minOf(it.box.center.y - it.box.heightMm / 2, it.leader.p1.y, it.leader.p2.y) }
            val positions = sequence {
                for (row in 1..12) {
                    val step = row * rowStep
                    yield(original.plus(0.0, step))
                    yield(original.plus(0.0, -step))
                    yield(original.plus(step, 0.0))
                    yield(original.plus(-step, 0.0))
                }
                yield(PointXY(original.x, highest + rowStep))
                yield(PointXY(original.x, lowest - rowStep * 2))
            }
            val clearShelves = positions.map(::flagAt).filter { candidate ->
                placed.none { coversFlag(candidate, it) }
            }
            // If the deduction itself lies under another flag, its leader starts in that footprint.
            clearShelves.firstOrNull { candidate -> placed.none { coversFlag(it, candidate) } }
                ?: clearShelves.first()
        }
        placed += selected
        return listOf(selected.leader, selected.shelf, selected.text)
    }
}
