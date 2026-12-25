package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.HeaderValues
import com.jpaver.trianglelist.editmodel.ConnCode
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Triangle

/** [Drawing] と CSV の行き来。ファイルの形は変えない。文字にするのは [CsvCodec]。 */
object DrawingFile {
    private const val DEDUCTION = "Deduction"
    private val HEADERS = setOf("koujiname", "rosenname", "gyousyaname", "zumennum")
    private val TRIANGLE_COLUMNS = (0..27).toSet()
    private val RECTANGLE_COLUMNS = (0..10).toSet() + setOf(14, 19, 20, 26, 27)
    private val DEDUCTION_COLUMNS = (0..12).toSet() - setOf(4, 7)

    // ---------- 読む ----------

    /** 読む。印は図形、控除の順に 1 から振る。控除と番号丸は、乗っている図形の中の位置に直す。 */
    fun read(doc: CsvCodec.CsvDoc): Drawing {
        val angle = doc.listAngle?.takeIf { it.isFinite() } ?: 0f
        val rows = CsvCodec.figures(doc)
        val figures = FigureReader(rows, angle).read()
        val (deductions, broken) = doc.dedRows.partition { isDeduction(it.chunks) }
        val header = CsvCodec.extractHeader(doc)
        val bare = Drawing(
            title = Title(header.koujiname, header.rosenname, header.gyousyaname, header.zumennum),
            figures = figures.map { it.second },
            angle = angle,
            text = TextSize(doc.textSize, doc.textSizeMm, doc.listScale),
            unread = Unread(
                doc.preLines.filter { it.substringBefore(',').trim() !in HEADERS },
                doc.postLines + broken.map { it.chunks.joinToString(",") },
            ),
        )
        // 位置を直す元の座標は、書く時に使うのと同じ計算から取る
        val solved = solve(bare)
        val numbers = screenNumbers(rows).mapValues { (_, row) -> figures.first { it.first === row }.second.id }
        var id = figures.size
        return bare.copy(
            figures = figures.map { (row, figure) ->
                val solvedShape = solved.shapes[figure.id]
                val shape = figure.shape
                figure.copy(
                    number = movedNumber(row.row.chunks, solvedShape),
                    shape = if (shape is Shape.Triangle && shape.a == 0f && solvedShape is Triangle) shape.copy(a = solvedShape.lengthA_) else shape,
                )
            },
            deductions = deductions.map { deduction(it.chunks, ItemId(++id), solved, numbers) },
            nextId = id + 1,
        )
    }

    private fun List<String>.int(i: Int) = getOrNull(i)?.toIntOrNull()
    private fun List<String>.number(i: Int) = getOrNull(i)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun List<String>.unread(known: Set<Int>) = withIndex().filter { (i, v) -> i !in known && v.isNotEmpty() }.associate { (i, v) -> i to v }

    private class FigureReader(private val rows: List<CsvCodec.Figure>, private val angle: Float) {
        private val hasRectangle = rows.any { it.isRectangle }

        /** 台形と、台形から先の図形。 */
        private val pastRectangle = HashSet<CsvCodec.Figure>()

        /**
         * 親の行が見つからないなどで、図にはなるのに一覧に入らない三角形。今の画面では図面を回しても付いてこない。
         * ここで普通の独立 (とその先) にする。形と場所は変わらない。
         */
        private val stray = HashSet<CsvCodec.Figure>()

        fun read(): List<Pair<CsvCodec.Figure, Figure>> {
            repeat(2) { for (f in rows) if (f.isRectangle || f.parent in pastRectangle) pastRectangle += f } // 親が後ろの行もある
            for (f in rows) if (f.drawn && f.listNumber == null && f !in pastRectangle) stray += f
            val order = ordered()
            val ids = order.withIndex().associate { (i, f) -> f to ItemId(i + 1) }
            val done = HashMap<CsvCodec.Figure, Figure>()
            return order.map { f -> f to figure(f, ids.getValue(f), f.parent?.let { done.getValue(it) }).also { done[f] = it } }
        }

        /** 親を必ず前に置く。画面の番号 (一覧の三角形、残りの図形の順) は変えない。 */
        private fun ordered(): List<CsvCodec.Figure> {
            if (!hasRectangle) {
                val last = HashSet<CsvCodec.Figure>()
                for (f in rows) if (f in stray || f.parent in last) last += f
                return rows.sortedBy { it in last }
            }
            val order = LinkedHashSet<CsvCodec.Figure>()
            for (f in rows) {
                // 旧形式: 接続先の三角形より前に書かれた台形。三角形の並びは保って、接続先までを先に出す
                val parent = f.parent
                if (parent != null && parent !in order) {
                    order += rows.subList(0, rows.indexOf(parent) + 1).filter { it.inTriangles }
                    order += parent
                }
                order += f
            }
            return order.toList()
        }

        private fun figure(f: CsvCodec.Figure, id: ItemId, parent: Figure?): Figure {
            val c = f.row.chunks
            val joint = parent?.let { joint(f, it) }
            if (!f.drawn) {
                // 番号と親番号は書く時に入れ直す。番号に数えない行だけは元のまま持つ
                fun counted(row: CsvCodec.Figure) = hasRectangle || row.counted
                val rewritten = listOfNotNull(
                    f.numberColumn.takeIf { counted(f) }, f.parentColumn.takeIf { f.parent != null && counted(f) && counted(f.parent!!) },
                )
                return Figure(id, null, joint, unread = c.indices.filter { it !in rewritten }.associateWith { c[it] })
            }
            val common = Figure(
                id, shape(f, joint, parent), joint, turn(f, joint),
                name = c.getOrNull(if (f.isRectangle) 10 else 6) ?: "",
                color = c.int(if (f.isRectangle) 14 else 10),
                unread = c.unread(if (f.isRectangle) RECTANGLE_COLUMNS else TRIANGLE_COLUMNS),
            )
            val station = c.int(26)
            val movedStation = c.getOrNull(27).toBoolean()
            if (f.isRectangle) return common.copy(labels = Labels(station = station, movedStation = movedStation))
            val aligns = (11..16).mapNotNull { c.int(it) }.takeIf { it.size == 6 }
            val hasMoved = c.size > 21
            return common.copy(labels = Labels(
                aligns?.let { Triple(it[0], it[1], it[2]) }, aligns?.let { Triple(it[3], it[4], it[5]) },
                hasMoved && c[20].toBoolean(), hasMoved && c[21].toBoolean(), station, movedStation,
            ))
        }

        private fun joint(f: CsvCodec.Figure, parent: Figure): Joint {
            val c = f.row.chunks
            fun fit(type: Int) = when (type) { 0 -> Joint.Fit.Shared; 2 -> Joint.Fit.Apart; else -> Joint.Fit.Stepped }
            if (f.isRectangle) return Joint(parent.id, c.int(6) ?: 0, fit(c.int(9) ?: 0), c.int(19) ?: c.int(7) ?: 0)
            val code = c.int(5) ?: 0
            val side = c.int(17)
            val type = c.int(18)
            val place = c.int(19)
            if (side != null && type != null && place != null) {
                // 一覧に入らない三角形は、寄せの 0 と 2 が一覧の三角形と逆に組まれている
                return Joint(parent.id, side, fit(type), if (f in stray) 2 - place else place)
            }
            if (f.parent!!.isRectangle) return Joint(parent.id, code, place = place ?: 2)
            val cp = ConnCode.toConnParam(code, 0f) ?: return Joint(parent.id, code)
            return Joint(parent.id, cp.side, fit(cp.type), if (f in stray) 2 - cp.lcr else cp.lcr)
        }

        private fun shape(f: CsvCodec.Figure, joint: Joint?, parent: Figure?): Shape {
            val c = f.row.chunks
            if (f.isRectangle) return Shape.Trapezoid(
                near = c[3].toFloat(), far = c[4].toFloat(), length = c[2].toFloat(), align = c.int(7) ?: 0,
                ownSide = c.int(20)?.takeIf { joint != null && (it == 1 || it == 3) } ?: 0,
            )
            var a = c[1].toFloat()
            // A を書かない行は親の辺の長さ。台形の辺の長さは、計算した後で入れる
            val above = parent?.shape
            if (a == 0f && joint?.fit == Joint.Fit.Shared && above is Shape.Triangle) a = if (joint.side == 1) above.b else above.c
            return Shape.Triangle(a, c[2].toFloat(), c[3].toFloat())
        }

        private fun turn(f: CsvCodec.Figure, joint: Joint?): Float =
            if (f in pastRectangle || (joint != null && joint.fit != Joint.Fit.Apart)) 0f else ownTurn(f).toFloat()

        /** 図面全体の向きとの差。決め方は TriangleList.recoverState と同じ (離していない図形は、つながっている先の値に従う)。 */
        private fun ownTurn(f: CsvCodec.Figure): Double {
            val parent = f.parent
            if (f in stray) return if (parent == null) 180.0 - angle else ownTurn(parent)
            if (parent != null && (f.row.chunks.int(5) ?: -1) < 9) return ownTurn(parent)
            return f.row.chunks.number(25)?.let { it - (angle.toDouble() - 180) } ?: 0.0
        }
    }

    private fun movedNumber(c: List<String>, shape: CycleShape?): Point? {
        if (shape !is Triangle || !c.getOrNull(9).toBoolean()) return null
        val at = Point(c.number(7) ?: return null, c.number(8) ?: return null)
        return tidy(shape.frame().toLocal(at))
    }

    /** 読める控除の行か ([CsvCodec.buildDeductions] が受け取る行)。 */
    private fun isDeduction(c: List<String>) = c.int(1) != null && listOf(3, 4, 8, 9, 10, 11).all { c.number(it) != null }

    /** 今のアプリの画面の番号。控除の接続先はこの番号で書かれている。 */
    private fun screenNumbers(rows: List<CsvCodec.Figure>): Map<Int, CsvCodec.Figure> {
        val drawn = rows.filter { it.drawn }
        return (drawn.filter { it.listNumber != null } + drawn.filter { it.listNumber == null }).withIndex().associate { (i, f) -> i + 1 to f }
    }

    private fun deduction(c: List<String>, id: ItemId, solved: Solved, numbers: Map<Int, ItemId>): Deduction {
        val at = Point(c[8].toDouble(), c[9].toDouble())
        val flag = Point(c[10].toDouble(), c[11].toDouble())
        val written = numbers[c.int(5)]
        val frame = solved.frameOf(written)
        val hole = if (c[6] == "Box") Hole.Box(c[3].toFloat(), c[4].toFloat()) else Hole.Circle(c[3].toFloat())
        val empty = setOf(4, 7).filter { c[it].toFloatOrNull() == 0f || (it == 4 && hole is Hole.Box) }
        val seat = Seat(written, tidy(frame.toLocal(at)), tidyAngle(-(c.number(12) ?: 0.0) - frame.angle), tidy(frame.toLocal(flag)))
        val read = reseat(solved, Deduction(id, c[2], hole, seat, c.unread(DEDUCTION_COLUMNS + empty)))
        return if (isAutomatic(flag, at, solved.shapes[read.seat.on])) read.copy(seat = read.seat.copy(flag = null)) else read
    }

    // ---------- 書く ----------

    /** 書く。前の版でも開けるよう、控除と番号丸は図面の座標に戻し、三角形の計算済みの列も埋める。 */
    fun write(drawing: Drawing): CsvCodec.CsvDoc {
        val solved = solve(drawing)
        val doc = figureDoc(drawing)
        val rows = doc.figureRows.mapIndexed { i, row ->
            val shape = solved.shapes[drawing.figures[i].id] as? Triangle ?: return@mapIndexed row
            val c = row.chunks.toMutableList()
            c[7] = "${shape.pointnumber.x}"
            c[8] = "${shape.pointnumber.y}"
            c[9] = "${shape.pointNumber.flag.isMovedByUser}"
            c[22] = "${shape.angle}"
            c[23] = "${shape.point[0].x}"
            c[24] = "${shape.point[0].y}"
            CsvCodec.CsvRow(c)
        }
        return doc.copy(figureRows = rows, dedRows = deductionRows(drawing, solved.shapes) + doc.dedRows)
    }

    /** 計算しなくても書ける所まで。控除は、読めなかった行だけが入る。行は [Drawing.figures] と 1 対 1。 */
    internal fun figureDoc(drawing: Drawing): CsvCodec.CsvDoc {
        val rows = HashMap<ItemId, CsvCodec.Figure>()
        val figures = drawing.figures.associateBy { it.id }
        val list = drawing.figures.map { f ->
            val joint = f.joint?.takeIf { it.parent in rows }
            val parent = joint?.let { rows.getValue(it.parent) }
            val cells = when (val shape = f.shape) {
                null -> List((f.unread.keys.maxOrNull() ?: 0) + 1) { f.unread[it] ?: if (it == 0) "0" else "" }
                is Shape.Triangle -> triangleCells(f, shape, joint, parent?.isRectangle == true, localAngle(drawing, f, figures))
                is Shape.Trapezoid -> rectangleCells(f, shape, joint, parent?.isRectangle == true)
            }
            CsvCodec.Figure(CsvCodec.CsvRow(cells), parent).also { row ->
                row.counted = when {
                    f.shape != null -> true
                    parent != null -> parent.counted
                    else -> (cells.int(4) ?: -1) < 1 || (cells.int(5) ?: -1) < 1
                }
                rows[f.id] = row
            }
        }
        val (deductions, after) = drawing.unread.after.partition { it.substringBefore(',').trim() == DEDUCTION }
        val doc = CsvCodec.CsvDoc(
            drawing.unread.before, drawing.angle, after, deductions.map { line -> CsvCodec.CsvRow(line.split(",").map { it.trim() }) },
            drawing.text.screen, drawing.text.listScale, textSizeMm = drawing.text.paperMm,
        )
        val title = drawing.title
        return CsvCodec.withFigures(CsvCodec.bakeHeader(HeaderValues(title.project, title.route, title.company, title.sheet), doc), list)
    }

    /** 列 25。離していない図形は、つながっている先と同じ値になる。台形から先の三角形では使われない。 */
    private fun localAngle(drawing: Drawing, figure: Figure, figures: Map<ItemId, Figure>): Double {
        var root = figure
        while (root.joint.let { it != null && it.fit != Joint.Fit.Apart }) root = figures[root.joint!!.parent] ?: break
        return drawing.angle.toDouble() - 180 + root.turn
    }

    private fun Figure.cells(known: Set<Int>): MutableList<String> =
        MutableList(maxOf(28, (unread.keys.maxOrNull() ?: 0) + 1)) { if (it in known) "" else unread[it] ?: "" }

    private fun triangleCells(f: Figure, shape: Shape.Triangle, joint: Joint?, onRectangle: Boolean, localAngle: Double): List<String> {
        val c = f.cells(TRIANGLE_COLUMNS)
        fun put(from: Int, vararg values: Any?) = values.forEachIndexed { i, v -> c[from + i] = v?.toString() ?: "" }
        val type = joint?.fit?.ordinal ?: 0
        val code = when {
            joint == null -> -1
            // 台形の子の接続の列は辺の番号そのもの。[ConnCode] にすると別の辺になる
            onRectangle -> joint.side.coerceAtLeast(1)
            else -> ConnCode.fromParts(joint.side, type, joint.place).coerceAtLeast(1)
        }
        put(0, 0, shape.a, shape.b, shape.c, -1, code, f.name)
        put(9, false, f.color)
        val labels = f.labels
        if (labels.horizontal != null || labels.vertical != null) {
            // ファイルでは 6 つそろわないと読まれない
            val h = labels.horizontal ?: Triple(0, 0, 0)
            val v = labels.vertical ?: Triple(if (joint == null) 1 else 3, 1, 1)
            put(11, h.first, h.second, h.third, v.first, v.second, v.third)
        }
        when {
            joint == null -> put(17, 0, 0, 2)
            // 台形の辺をそのまま使う時は、辺の長さを計算で取らせるため side と type を書かない
            onRectangle && type == 0 -> if (joint.place != 2) put(19, joint.place)
            else -> put(17, joint.side, type, joint.place)
        }
        put(20, labels.movedB, labels.movedC)
        put(25, localAngle, labels.station, labels.movedStation)
        return c
    }

    private fun rectangleCells(f: Figure, shape: Shape.Trapezoid, joint: Joint?, onRectangle: Boolean): List<String> {
        val c = f.cells(RECTANGLE_COLUMNS)
        listOf("Rectangle", 0, shape.length, shape.near, shape.far, -1, joint?.side ?: 0, shape.align, if (onRectangle) 1 else 0,
            joint?.fit?.ordinal ?: 0, f.name).forEachIndexed { i, v -> c[i] = "$v" }
        c[14] = f.color?.toString() ?: ""
        if (joint != null && joint.place != shape.align) c[19] = "${joint.place}"
        if (joint != null && shape.ownSide != 0) c[20] = "${shape.ownSide}"
        c[26] = f.labels.station?.toString() ?: ""
        c[27] = "${f.labels.movedStation}"
        return c
    }

    /** 控除の行。座標は図面の座標 (上が正)、向きは今のファイルと同じ下向きの座標での角度。 */
    internal fun deductionRows(drawing: Drawing, shapes: Map<ItemId, CycleShape>): List<CsvCodec.CsvRow> = drawing.deductions.mapIndexed { i, d ->
        val shape = shapes[d.seat.on]
        val frame = shape?.frame() ?: drawing.frame
        val at = frame.toDrawing(d.seat.at)
        val flag = d.seat.flag?.let(frame::toDrawing) ?: automaticFlag(at, shape)
        val (type, x, y) = when (val hole = d.hole) {
            is Hole.Circle -> Triple("Circle", hole.diameter, d.unread[4] ?: "0.0")
            is Hole.Box -> Triple("Box", hole.width, "${hole.height}")
        }
        val c = MutableList(maxOf(13, (d.unread.keys.maxOrNull() ?: 0) + 1)) { d.unread[it] ?: "" }
        listOf(DEDUCTION, i + 1, d.name, x, y, shape?.mynumber ?: 0, type, d.unread[7] ?: "0.0", at.x, at.y, flag.x, flag.y, -(d.seat.turn + frame.angle))
            .forEachIndexed { n, v -> c[n] = "$v" }
        CsvCodec.CsvRow(c)
    }
}
