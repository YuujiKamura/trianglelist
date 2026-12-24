package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.ConnCode
import com.jpaver.trianglelist.editmodel.ConnParam
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.viewmodel.formattedString
import kotlin.math.abs

/**
 * 一覧の外の図形 (台形と、台形から先の三角形) を編集テーブルの 1 行で足す・直す・消す。
 * 正本は CSV の行なので、行を書き換えた文書を返すだけで、形は [MixedShapes.of] が組み直す。
 * 番号は画面の番号 ([MixedShapes] の通し番号)。
 */
object MixedEdit {
    /** 接続の選択肢の D (台形の右脚)。1..10 は [ConnCode]。 */
    const val CODE_D = 11
    private const val SAME = 0.006f

    /** 表の 1 行。台形は [a] = 起点側の幅、[b] = 延長、[c] = 終点側の幅。[code] は 0 = つながない。 */
    data class Line(val a: Float, val b: Float, val c: Float, val name: String, val parent: Int, val code: Int)

    enum class Error { SIZE, TRIANGLE, PARENT, SIDE, HAS_CHILDREN, TURN }

    class Outcome(val doc: CsvCodec.CsvDoc?, val error: Error?) {
        constructor(error: Error) : this(null, error)
    }

    fun sideOf(code: Int): Int = if (code == CODE_D) 3 else ConnCode.toConnParam(code, 0f)?.side ?: 0

    /** 表に出す接続。台形の D 辺は段差の有無によらず D。 */
    fun codeOf(shape: CycleShape): Int {
        if (shape.node.a == null) return 0
        val (side, cp) = connection(shape)
        return if (side == 3) CODE_D else if (side in 1..2) ConnCode.fromParts(side, cp.type, cp.lcr) else 0
    }

    private fun connection(shape: CycleShape): Pair<Int, ConnParam> = when (shape) {
        is Rectangle -> shape.side to shape.cParam_
        is Triangle -> (if (shape.node.a is Rectangle) shape.connectionSide else shape.cParam_.side) to shape.cParam_
        else -> 0 to ConnParam(0, 0, 0, 0f)
    }

    /** 番号 [number] の図形。一覧の三角形も含む。 */
    fun shapeAt(number: Int, trilist: TriangleList, mixed: MixedShapes): CycleShape? =
        if (number in 1..trilist.size()) trilist.getBy(number) else mixed.numbered(number)

    /** [shape] の辺 [side] の長さ (1=B 2=C 3=台形のD)。無い辺は null。 */
    fun edgeLength(shape: CycleShape, side: Int): Float? = when {
        side !in 1 until (if (shape is Rectangle) 4 else 3) -> null
        shape is Triangle -> if (side == 1) shape.lengthB_ else shape.lengthC_
        else -> shape.getLine(side).let { it.left.lengthTo(it.right).toFloat() }
    }

    /** 続きを足す時にまず勧める辺。台形は先の辺 (C)、ふさがっていれば空いている辺。 */
    fun nextSide(shape: CycleShape, mixed: MixedShapes): Int {
        val used = mixed.all.filter { it.node.a === shape }.map { connection(it).first }
        return (if (shape is Rectangle) listOf(2, 1, 3) else listOf(1, 2)).firstOrNull { it !in used } ?: 2
    }

    fun add(doc: CsvCodec.CsvDoc, trilist: TriangleList, trapezoid: Boolean, line: Line): Outcome {
        val mixed = MixedShapes.of(doc, trilist)
        val independent = line.code == 0
        val parent = if (independent) null else shapeAt(line.parent, trilist, mixed) ?: return Outcome(Error.PARENT)
        val rows = numbering(doc)
        val chunks = if (trapezoid) MutableList(11) { "" }.also {
            it[0] = "Rectangle"; it[1] = "${rows.size + 1}"
            // 道は中央寄せで続く。片寄せの台形の先は同じ寄せ
            it[7] = "${(parent as? Rectangle)?.alignment ?: 1}"
        } else MutableList(7) { "" }.also { it[0] = "${rows.size + 1}" }
        write(chunks, line, parent, if (parent == null) -1 else rowNumber(rows, line.parent, trilist), null)?.let { return Outcome(it) }
        val next = doc.copy(figureRows = doc.figureRows + CsvCodec.CsvRow(chunks))
        val number = trilist.size() + mixed.size + 1
        val crossing = trapezoid && MixedShapes.of(next, trilist).numbered(number)?.let(::looksTurned) == true
        return if (crossing) turn(next, trilist, number) else Outcome(next, null)
    }

    fun replace(doc: CsvCodec.CsvDoc, trilist: TriangleList, number: Int, line: Line): Outcome {
        val mixed = MixedShapes.of(doc, trilist)
        val shape = mixed.numbered(number) ?: return Outcome(Error.PARENT)
        val rows = numbering(doc)
        val own = rowNumber(rows, number, trilist)
        val parent = if (line.code == 0) null else shapeAt(line.parent, trilist, mixed) ?: return Outcome(Error.PARENT)
        // つながっていた図形を離すと原点へ飛ぶ
        if (parent == null && shape.node.a != null) return Outcome(Error.SIDE)
        val parentRow = if (parent == null) -1 else rowNumber(rows, line.parent, trilist)
        if (parentRow >= own) return Outcome(Error.PARENT)
        val index = rows[own - 1].first
        val chunks = doc.figureRows[index].chunks.toMutableList()
        write(chunks, line, parent, parentRow, shape)?.let { return Outcome(it) }
        val next = doc.copy(figureRows = doc.figureRows.toMutableList().also { it[index] = CsvCodec.CsvRow(chunks) })
        return Outcome(followParents(next, trilist), null)
    }

    fun remove(doc: CsvCodec.CsvDoc, trilist: TriangleList, number: Int): Outcome {
        val mixed = MixedShapes.of(doc, trilist)
        val shape = mixed.numbered(number) ?: return Outcome(Error.PARENT)
        if (mixed.isAttachedTo(shape)) return Outcome(Error.HAS_CHILDREN)
        val rows = numbering(doc)
        val own = rowNumber(rows, number, trilist)
        val gone = rows[own - 1].first
        val figures = rows.map { it.first }.toSet()
        val next = doc.figureRows.mapIndexedNotNull { i, row ->
            if (i == gone) return@mapIndexedNotNull null
            if (i !in figures) return@mapIndexedNotNull row
            val c = row.chunks.toMutableList()
            // 番号と親番号は行の通しなので、後ろを 1 つ詰める
            for (column in if (c[0] == "Rectangle") listOf(1, 5) else listOf(0, 4)) {
                val n = c.getOrNull(column)?.toIntOrNull() ?: continue
                if (n > own) c[column] = "${n - 1}"
            }
            CsvCodec.CsvRow(c)
        }
        return Outcome(doc.copy(figureRows = next), null)
    }

    /** 三角形 (隅切り) の先に付いた、幅より延長が短い四角。路線が変わっていて、付いているのは横腹とみる。 */
    fun looksTurned(shape: CycleShape): Boolean = shape is Rectangle && shape.ownSide == 0 && shape.node.a is Triangle &&
        abs(shape.widthA - shape.widthB) < SAME && shape.height < shape.widthA - SAME

    /**
     * 幅と延長を入れ替える (形も場所も変えない)。幅でつながる ⇄ 横腹でつながる。
     * 先の図形が付いている辺は呼び名が変わるので付け替える。両端の幅が違うと入れ替えられない。
     */
    fun turn(doc: CsvCodec.CsvDoc, trilist: TriangleList, number: Int): Outcome {
        val shape = MixedShapes.of(doc, trilist).numbered(number) as? Rectangle ?: return Outcome(Error.TURN)
        if (shape.node.a == null || abs(shape.widthA - shape.widthB) >= SAME) return Outcome(Error.TURN)
        // 起点側の底辺には何も付けられないので、付いている辺をよける向きを選ぶ
        for (own in if (shape.ownSide == 0) listOf(3, 1) else listOf(0)) {
            rewrite(doc, trilist, shape, own, shape.height, shape.widthA, shape.height, shape.alignment)?.let { return Outcome(it, null) }
        }
        return Outcome(Error.TURN)
    }

    /** 横腹でつながる台形の進む向きを逆にする (形も場所も変えない)。起点側の先に続ける時に使う。 */
    fun reverse(doc: CsvCodec.CsvDoc, trilist: TriangleList, number: Int): Outcome {
        val shape = MixedShapes.of(doc, trilist).numbered(number) as? Rectangle ?: return Outcome(Error.TURN)
        if (shape.ownSide == 0) return Outcome(Error.TURN)
        val align = if (shape.alignment == 1) 1 else 2 - shape.alignment
        return rewrite(doc, trilist, shape, 4 - shape.ownSide, shape.widthB, shape.height, shape.widthA, align)
            ?.let { Outcome(it, null) } ?: Outcome(Error.TURN)
    }

    private fun rewrite(
        doc: CsvCodec.CsvDoc, trilist: TriangleList, shape: Rectangle, own: Int, widthA: Double, length: Double, widthB: Double, align: Int,
    ): CsvCodec.CsvDoc? {
        // 親から見て同じ位置の辺どうしを対応させる (辺は 0→1→2→3 の一周)
        fun moved(side: Int) = (side - shape.ownSide + own + 8) % 4
        val children = MixedShapes.of(doc, trilist).all.filter { it.node.a?.mynumber == shape.mynumber }
        if (children.any { moved(connection(it).first) == 0 }) return null
        val rows = numbering(doc)
        val next = doc.figureRows.toMutableList()
        fun edit(number: Int, change: (MutableList<String>) -> Unit) {
            val i = rows[rowNumber(rows, number, trilist) - 1].first
            next[i] = CsvCodec.CsvRow(next[i].chunks.toMutableList().also(change))
        }
        edit(shape.mynumber) { c ->
            while (c.size <= 20) c.add("")
            c[2] = text(length.toFloat()); c[3] = text(widthA.toFloat()); c[4] = text(widthB.toFloat())
            c[7] = "$align"
            c[19] = if (shape.cParam_.type != 0 && shape.cParam_.lcr != align) "${shape.cParam_.lcr}" else ""
            c[20] = if (own == 0) "" else "$own"
        }
        for (child in children) edit(child.mynumber) { c ->
            val side = "${moved(connection(child).first)}"
            if (child is Rectangle) c[6] = side else {
                c[5] = side
                if (c.size > 17 && c[17].isNotEmpty()) c[17] = side
            }
        }
        return doc.copy(figureRows = next)
    }

    /** 親の辺をそのまま使う図形の幅を、直したあとの親の辺の長さに合わせる。 */
    fun followParents(doc: CsvCodec.CsvDoc, trilist: TriangleList): CsvCodec.CsvDoc {
        var current = doc
        // 脚の長さは幅で変わるので、先の図形まで順に伝える
        repeat(doc.figureRows.size) {
            val mixed = MixedShapes.of(current, trilist)
            val rows = numbering(current)
            val next = current.figureRows.toMutableList()
            var changed = false
            for (shape in mixed.all) {
                val parent = shape.node.a ?: continue
                val (side, cp) = connection(shape)
                if (cp.type != 0) continue
                val edge = edgeLength(parent, side) ?: continue
                val index = rows[rowNumber(rows, shape.mynumber, trilist) - 1].first
                val turned = shape is Rectangle && shape.ownSide != 0
                val column = if (turned) 2 else if (shape is Rectangle) 3 else 1
                val length = if (turned) (shape as Rectangle).height.toFloat() else edge
                val c = next[index].chunks.toMutableList()
                if (abs((c[column].toFloatOrNull() ?: 0f) - length) < SAME) continue
                c[column] = text(length)
                next[index] = CsvCodec.CsvRow(c)
                changed = true
            }
            if (!changed) return current
            current = current.copy(figureRows = next)
        }
        return current
    }

    /** 行の列を書く。だめなら理由を返す。[was] は直す前の図形。 */
    private fun write(c: MutableList<String>, line: Line, parent: CycleShape?, parentRow: Int, was: CycleShape?): Error? {
        val trapezoid = c[0] == "Rectangle"
        if (listOf(line.a, line.b, line.c).any { it < 0.1f || !it.isFinite() }) return Error.SIZE
        if (!trapezoid && (line.a + line.b <= line.c || line.b + line.c <= line.a || line.c + line.a <= line.b)) return Error.TRIANGLE
        var side = 0
        var type = 0
        var lcr = 1
        if (parent != null) {
            side = sideOf(line.code)
            val edge = edgeLength(parent, side) ?: return Error.SIDE
            val own = (was as? Rectangle)?.ownSide ?: 0
            // 親の辺に載るのは底辺か横腹か
            val attached = if (own == 0) line.a else Rectangle(line.b.toDouble(), line.a.toDouble(), line.c.toDouble(), alignment = was.let { it as Rectangle }.alignment)
                .also { it.ownSide = own }.attachedLength.toFloat()
            if (was != null && was.node.a === parent && codeOf(was) == line.code && connection(was).second.type != 0) {
                type = connection(was).second.type
                lcr = connection(was).second.lcr
            } else if (line.code in 3..10) {
                ConnCode.toConnParam(line.code, attached)!!.let { type = it.type; lcr = it.lcr }
            } else if (abs(attached - edge) >= SAME) {
                type = 1 // 長さが違えば段差。真ん中でそろえる
            }
        }
        fun put(i: Int, v: String) {
            while (c.size <= i) c.add("")
            c[i] = v
        }
        if (trapezoid) {
            put(2, text(line.b)); put(3, text(line.a)); put(4, text(line.c))
            put(5, "$parentRow"); put(6, "$side"); put(8, if (parent is Rectangle) "1" else "0"); put(9, "$type"); put(10, line.name)
            if (type != 0 && "$lcr" != c[7]) put(19, "$lcr") else if (c.size > 19) c[19] = ""
        } else {
            put(1, text(line.a)); put(2, text(line.b)); put(3, text(line.c)); put(4, "$parentRow")
            put(5, "${if (parent == null) -1 else if (parent is Rectangle) side else ConnCode.fromParts(side, type, lcr)}"); put(6, line.name)
            if (type != 0) { put(17, "$side"); put(18, "$type"); put(19, "$lcr") }
            else for (i in 17..19) if (c.size > i) c[i] = ""
        }
        return null
    }

    private fun text(v: Float) = v.formattedString(2).trim()

    /** 図形の行の (figureRows の位置, 一覧の番号)。並びが行の通し番号。 */
    private fun numbering(doc: CsvCodec.CsvDoc) = CsvCodec.figurePositions(doc)

    private fun rowNumber(rows: List<Pair<Int, Int?>>, number: Int, trilist: TriangleList): Int {
        if (number <= trilist.size()) return rows.indexOfFirst { it.second == number } + 1
        var left = number - trilist.size()
        return rows.indexOfFirst { it.second == null && --left == 0 } + 1
    }
}
