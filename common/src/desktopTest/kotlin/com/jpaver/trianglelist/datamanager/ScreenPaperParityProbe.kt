package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelBox
import com.jpaver.trianglelist.label.TextFootprint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos

/** 編集画面に描く図と、書き出した紙面を同じモデル座標にそろえて比べる道具。 */
internal class ScreenPaperParityProbe(val csv: String, val list: TriangleList, val shapes: MixedShapes, val layout: PaperLayout, val screenSize: Float) {
    class Placed(val prim: DrawPrim, val paperAngle: Double, val twist: Double, val size: Double)

    val figures: List<CycleShape> = (list.trilist + shapes.all).sortedBy { it.mynumber }
    private val listed: List<DrawPrim> = listedInk().sortedBy { it !is DrawPrim.Hatch }

    /** MyView.onDraw と同じ順: 一覧の三角形の塗り、台形とその先の三角形、一覧の三角形の線と文字。 */
    val screen: List<DrawPrim> = listed.filterIsInstance<DrawPrim.Hatch>() + MixedShapeInk.of(shapes, screenSize) + listed.filter { it !is DrawPrim.Hatch }

    /** 後から塗られる図形の下に隠れる文字。 */
    val hiddenOnScreen: List<DrawPrim.Text> = screen.withIndex().filter { (i, t) ->
        t is DrawPrim.Text && box(t).center.let { c -> screen.drop(i + 1).any { it is DrawPrim.Hatch && it.points.dropLast(1).surround(c) } }
    }.map { it.value as DrawPrim.Text }

    private fun List<PointXY>.surround(q: PointXY): Boolean {
        val v = this
        val signs = v.indices.map { i -> v[i].vectorTo(v[(i + 1) % v.size]).outerProduct(v[i].vectorTo(q)) }
        return signs.all { it > 0 } || signs.all { it < 0 }
    }

    /** 三角形だけの図は用紙の中央へ動かして書くので、その分。 */
    private val shift: PointXY = if (!shapes.isEmpty) PointXY(0.0, 0.0) else {
        val hatches = layout.paperSheets.flatMapIndexed { i, sheet -> sheet.parts.filter { it.kind == PaperPart.Kind.BAND }.flatMapIndexed { j, part ->
            val band = layout.plan!!.sheets[i].bands[j]
            part.prims.filterIsInstance<DrawPrim.Hatch>().flatMap { it.points.dropLast(1) }.map { it.minus(band.paperOffset()).rotate(PointXY(0.0, 0.0), -band.twistAngleDeg) }
        } }
        val own = list.trilist.flatMap { it.vertices() }
        PointXY(hatches.map { it.x }.average() - own.map { it.x }.average(), hatches.map { it.y }.average() - own.map { it.y }.average())
    }

    /** 紙面の図 (帯ごと) をモデルへ戻したもの。文字の角度もモデルでの角度。 */
    val paper: List<List<Placed>> = run {
        val bands = layout.plan!!.sheets.map { it.bands }
        layout.paperSheets.flatMapIndexed { i, sheet ->
            sheet.parts.filter { it.kind == PaperPart.Kind.BAND }.mapIndexed { j, part ->
                val band = bands[i][j]
                val offset = band.paperOffset()
                val zero = PointXY(0.0, 0.0)
                fun back(p: PointXY) = p.minus(offset).rotate(zero, -band.twistAngleDeg).minus(shift)
                part.prims.map { p ->
                    val a = if (p is DrawPrim.Text) p.angle else 0.0
                    Placed(when (p) {
                        is DrawPrim.Line -> p.copy(p1 = back(p.p1), p2 = back(p.p2))
                        is DrawPrim.Circle -> p.copy(center = back(p.center))
                        is DrawPrim.Hatch -> p.copy(points = p.points.map(::back))
                        is DrawPrim.Text -> p.copy(pos = back(p.pos), angle = p.angle - band.twistAngleDeg)
                        is DrawPrim.Rect -> p
                    }, a, band.twistAngleDeg, part.mmPerUnit)
                }
            }
        }
    }

    /** 画面の三角形の一覧 (MyView.drawTriangle と同じ出所・同じ条件)。 */
    private fun listedInk(): List<DrawPrim> {
        if (list.size() == 0) return emptyList()
        list.arrangeLabelsForDrawing(screenSize)
        return list.trilist.flatMap { t ->
            buildList {
                val v = t.vertices()
                add(DrawPrim.Hatch(v + v.first(), 0, t.mycolor))
                for (i in v.indices) add(DrawPrim.Line(v[i], v[(i + 1) % v.size], 8))
                fun dim(side: Int, text: String) = t.dimensionPlacement(side).let {
                    DrawPrim.Text(text, it.dimpoint, 8, screenSize, 1, it.verticalDxf, it.angle)
                }
                val a = dim(0, ""); if (t.mynumber == 1 || t.connectionSide > 2 || t.cParam_.type != 0) add(a.copy(text = t.strLengthA))
                add(dim(1, t.strLengthB)); add(dim(2, t.strLengthC))
                add(DrawPrim.Circle(t.pointnumber, screenSize * 0.6f, 5, triangle = t.mynumber))
                add(DrawPrim.Text("${t.mynumber}", t.pointnumber, 5, screenSize, 1, 2, triangle = t.mynumber))
                t.sokutenSpec(screenSize.toDouble())?.let { add(DrawPrim.Text(t.name, it.place.dimpoint, 8, screenSize, 1, 1, it.angle)) }
            }
        }
    }

    data class Seg(val a: PointXY, val b: PointXY, val text: String, val what: String, val owner: Int) {
        val key = listOf(a, b).map { "%.2f,%.2f".format(it.x + 0.0, it.y + 0.0).replace("-0.00", "0.00") }.sorted().joinToString("/")
    }

    /** 寸法になり得る線 (辺と延長)。 */
    val segments: List<Seg> = figures.flatMap { s ->
        val v = s.vertices()
        fun f(x: Double) = "%.2f".format(x)
        v.indices.map { i -> Seg(v[i], v[(i + 1) % v.size], f(v[i].lengthTo(v[(i + 1) % v.size])), "ABCD"[i].toString(), s.mynumber) } +
            if (s is Rectangle) listOf(s.getSpine().let { Seg(it.left, it.right, f(s.height), "延長", s.mynumber) }) else emptyList()
    }

    /** 数字 1 つがどの線の、どちら側の、どこにあるか。[side] は線の左が正 (文字の高さ単位)、[along] は 0..1 が線の上。 */
    data class Dim(val seg: Seg, val text: String, val side: Double, val along: Double, val angle: Double, val paperAngle: Double, val box: LabelBox)

    fun box(t: DrawPrim.Text) = TextFootprint.box(t.text, t.size.toDouble(), t.alignH, t.alignV, t.angle, t.pos)

    fun dim(t: DrawPrim.Text, paperAngle: Double): Dim? {
        val value = t.text.trim().toDoubleOrNull() ?: return null
        val b = box(t)
        return segments.filter { abs(it.text.toDouble() - value) < 0.011 }.map { s ->
            val d = s.a.vectorTo(s.b)
            val n = d.normalize()
            val w = s.a.vectorTo(b.center)
            val along = w.innerProduct(n) / s.a.lengthTo(s.b)
            Dim(s, t.text.trim(), n.outerProduct(w) / t.size, along, t.angle, paperAngle, b)
        }.minByOrNull { abs(it.side) + maxOf(0.0, -it.along, it.along - 1) * it.seg.a.lengthTo(it.seg.b) / t.size }
    }

    private fun isDim(t: DrawPrim.Text) = t.triangle == 0 && '.' in t.text && t.text.trim().toDoubleOrNull() != null
    val screenDims get() = screen.filterIsInstance<DrawPrim.Text>().filter(::isDim).mapNotNull { dim(it, it.angle) }
    val paperDims get() = paper.map { b -> b.filter { it.prim is DrawPrim.Text && isDim(it.prim) }.mapNotNull { dim(it.prim as DrawPrim.Text, it.paperAngle) } }

    companion object {
        fun of(csv: String, den: Double? = null, paper: Paper = Paper.A3_LAND, mm: Float = 2.5f, screenSize: Float? = null, reverse: Boolean = false, start: Int = 1, rotate: Float = 0f): ScreenPaperParityProbe {
            val doc = CsvCodec.parse(csv)
            fun make() = CsvCodec.build(doc).also { if (rotate != 0f) it.rotate(PointXY(0.0, 0.0), rotate, 0, false) }.let { it to MixedShapes.of(doc, it) }
            val (l, m) = make()
            val w = DxfFileWriter(l).apply {
                traps_ = m.rectangles; trapTris_ = m.triangles; dedlist_ = CsvCodec.buildDeductions(doc).also { if (rotate != 0f) it.rotate(PointXY(0.0, 0.0), -rotate) }
                viewscale_ = 1f; dimensionTextPaperMm = mm; this.paper = paper; areaTablePages = false; isReverse_ = reverse; setStartNumber(start)
                setNames("工事", "路線", "会社", "1/1")
                den?.let { customPrintScale = PrintScale(1f, it.toFloat()) }
            }
            val layout = PaperLayout.compute("k", w)
            val (sl, sm) = make()
            return ScreenPaperParityProbe(csv, sl, sm, layout, screenSize ?: layout.textSize)
        }
        fun turn(a: Double, b: Double) = abs(atan2(kotlin.math.sin((a - b) * PI / 180), cos((a - b) * PI / 180))) * 180 / PI
    }
}
