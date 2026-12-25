package com.jpaver.trianglelist.drawing

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.csvField
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.flagOn
import com.jpaver.trianglelist.editmodel.isValidLengthes
import kotlin.math.abs
import com.jpaver.trianglelist.editmodel.Deduction as DrawnDeduction

/** 図面への操作。画面・写真の読み取り・テストは、全部これを通す。 */
sealed interface Edit {
    /** 末尾に足す。[parent] が null は独立。[side] と [fit] [place] は [Joint] と同じ。 */
    data class AddFigure(val shape: Shape, val name: String = "", val joint: Joint? = null) : Edit
    data class ChangeFigure(val id: ItemId, val shape: Shape, val name: String, val joint: Joint?) : Edit
    data class RemoveFigure(val id: ItemId) : Edit

    /** 幅と延長の入れ替え (形も場所も変えない)。 */
    data class SwapWidthAndLength(val id: ItemId) : Edit

    /** 横腹でつながる台形の進む向きを逆にする (形も場所も変えない)。起点側の先に続ける時に使う。断る時は [Refusal.CannotSwap]。 */
    data class ReverseDirection(val id: ItemId) : Edit

    /** 二重断面の寄せを次へ送る。 */
    data class NextPlace(val id: ItemId) : Edit
    data class Paint(val id: ItemId, val color: Int) : Edit

    /** 番号丸を [to] (図面の座標) へ。null は自動に戻す。 */
    data class MoveNumber(val id: ItemId, val to: Point?) : Edit
    data class PlaceLabels(val id: ItemId, val labels: Labels) : Edit

    /** 図面全体を回す。 */
    data class TurnAll(val degrees: Float) : Edit

    /** 離した図形と、その先につながる図形だけを回す。 */
    data class TurnPart(val id: ItemId, val degrees: Float) : Edit

    /** [at] は図面の座標。乗っている図形に付ける。どれにも乗っていなければ、図面に置く。 */
    data class AddDeduction(val name: String, val hole: Hole, val at: Point) : Edit

    /** [at] が null なら場所は変えない。 */
    data class ChangeDeduction(val id: ItemId, val name: String, val hole: Hole, val at: Point? = null) : Edit
    data class RemoveDeduction(val id: ItemId) : Edit
    data class MoveFlag(val id: ItemId, val to: Point) : Edit
    data class TurnDeduction(val id: ItemId, val degrees: Double) : Edit

    data class SetTitle(val title: Title) : Edit
    data class SetNumbering(val numbering: Numbering) : Edit
    data class SetTextSize(val text: TextSize) : Edit
}

/** 断った理由。文は画面側で付ける。 */
enum class Refusal {
    NoSuchItem, BadSize, NotATriangle, NoSuchParent, ParentNotBefore, BadSide, SideTaken, HasChildren, LastFigure, NotApart, CannotSwap, NoName,
}

sealed interface EditResult {
    /** [outside] は、図形が変わって、付いている図形の外へはみ出した控除。消さず、知らせるために返す。 */
    data class Done(val drawing: Drawing, val outside: List<ItemId> = emptyList()) : EditResult
    data class Refused(val reason: Refusal) : EditResult
}

/** 操作の入口はこれ 1 つ。断る時は理由だけを返す ([Drawing] は書き換えないので、元の図面はそのまま)。 */
fun edit(drawing: Drawing, edit: Edit): EditResult = try {
    Editing(drawing).run(edit)
} catch (e: No) {
    EditResult.Refused(e.reason)
}

/** 「戻す」「やり直す」。前の図面を置き直すだけ。 */
data class History(val now: Drawing, val past: List<Drawing> = emptyList(), val future: List<Drawing> = emptyList()) {
    fun record(next: Drawing, limit: Int = 100): History =
        if (next == now) this else History(next, (past + now).takeLast(limit.coerceAtLeast(0)))

    fun undo(): History = if (past.isEmpty()) this else History(past.last(), past.dropLast(1), listOf(now) + future)
    fun redo(): History = if (future.isEmpty()) this else History(future.first(), past + now, future.drop(1))
}

private class No(val reason: Refusal) : Exception()

private fun no(reason: Refusal): Nothing = throw No(reason)

/** 長さが同じとみなす差 (m)。表は小数 2 桁で見せるので、見せた値を打ち直しても変わらないようにする。 */
private const val SAME = 0.006f

/** 台形の辺の下限。ファイルは小数 2 桁で書く。 */
private const val SHORTEST = 0.1f

/** これより長いと計算 (Float) があふれる。 */
private const val LONGEST = 100_000f

/** 操作 1 回分。だめな時は [no] で抜ける。 */
private class Editing(private val old: Drawing) {
    private val solved by lazy { solve(old) }

    fun run(edit: Edit): EditResult = when (edit) {
        is Edit.AddFigure -> add(edit)
        is Edit.ChangeFigure -> change(edit)
        is Edit.RemoveFigure -> remove(figure(edit.id))
        is Edit.SwapWidthAndLength -> swap(figure(edit.id))
        is Edit.ReverseDirection -> reverse(figure(edit.id))
        is Edit.NextPlace -> nextPlace(figure(edit.id))
        is Edit.Paint -> done(old.with(figure(edit.id).copy(color = edit.color)))
        is Edit.MoveNumber -> figure(edit.id).let { f ->
            if (f.isTrapezoid) no(Refusal.NotATriangle)
            done(old.with(f.copy(number = edit.to?.let { tidy(solved.frameOf(f.id).toLocal(sound(it))) })))
        }
        is Edit.PlaceLabels -> figure(edit.id).let { f ->
            // 台形が持てるのは測点名の置き方だけ (ファイルに列が無い)
            if (f.isTrapezoid && edit.labels != edit.labels.onlyStation()) no(Refusal.NotATriangle)
            done(old.with(f.copy(labels = edit.labels.whole(f))))
        }
        is Edit.TurnAll -> done(old.copy(angle = sound(old.angle + edit.degrees)))
        is Edit.TurnPart -> turnPart(figure(edit.id), sound(edit.degrees))
        is Edit.AddDeduction -> {
            check(edit.name, edit.hole)
            val added = Deduction(ItemId(old.nextId), clean(edit.name), edit.hole, seatAt(sound(edit.at)))
            done(old.copy(deductions = old.deductions + added, nextId = old.nextId + 1))
        }
        is Edit.ChangeDeduction -> {
            val d = deduction(edit.id)
            check(edit.name, edit.hole)
            done(old.with(d.copy(name = clean(edit.name), hole = edit.hole, seat = edit.at?.let { seatAt(sound(it)) } ?: d.seat)))
        }
        is Edit.RemoveDeduction -> done(old.copy(deductions = old.deductions - deduction(edit.id)))
        is Edit.MoveFlag -> deduction(edit.id).let { d ->
            val to = sound(edit.to)
            done(old.with(plain(solved, d.copy(seat = d.seat.copy(flag = tidy(solved.frameOf(d.seat.on).toLocal(to)))))))
        }
        is Edit.TurnDeduction -> deduction(edit.id).let { d ->
            if (!edit.degrees.isFinite()) no(Refusal.BadSize)
            // 円は回しても同じ
            done(if (d.hole is Hole.Circle) old else old.with(d.copy(seat = d.seat.copy(turn = tidyAngle(d.seat.turn + edit.degrees)))))
        }
        is Edit.SetTitle -> done(old.copy(title = edit.title.run { Title(clean(project), clean(route), clean(company), clean(sheet)) }))
        is Edit.SetNumbering -> done(old.copy(numbering = edit.numbering))
        is Edit.SetTextSize -> edit.text.run {
            // 1.8mm より小さい字は、開く時に読まれない
            if (listOf(screen, paperMm, listScale).any { it != null && !(it > 0f && it.isFinite()) } || (paperMm ?: 2f) < 1.8f) no(Refusal.BadSize)
            done(old.copy(text = this))
        }
    }

    private fun done(next: Drawing) = EditResult.Done(next)

    /** 図になっている図形。図にならない行には触れない (行はそのまま残す)。 */
    private fun figure(id: ItemId) = old.figures.firstOrNull { it.id == id && it.usable } ?: no(Refusal.NoSuchItem)
    private fun deduction(id: ItemId) = old.deductions.firstOrNull { it.id == id } ?: no(Refusal.NoSuchItem)
    private fun Drawing.with(d: Deduction) = copy(deductions = deductions.map { if (it.id == d.id) d else it })
    private fun Drawing.with(f: Figure) = copy(figures = figures.with(f))
    private fun List<Figure>.with(f: Figure) = map { if (it.id == f.id) f else it }
    private fun List<Figure>.of(id: ItemId) = first { it.id == id }

    private fun Labels.onlyStation() = Labels(station = station, movedStation = movedStation)

    /** ファイルには横と縦の両方がそろわないと残らないので、片方だけなら既定の置き方で埋める ([DrawingFile] と同じ)。 */
    private fun Labels.whole(f: Figure) = if ((horizontal == null) == (vertical == null)) this
        else copy(horizontal = horizontal ?: Triple(0, 0, 0), vertical = vertical ?: Triple(if (f.joint == null) 1 else 3, 1, 1))

    /** ファイルに書くと変わる文字は、初めから書ける形にする (書いて読み直しても同じ図面になるように)。 */
    private fun clean(name: String) = csvField(name).trim()

    private fun sound(p: Point) = if (abs(p.x) <= LONGEST * 100 && abs(p.y) <= LONGEST * 100) p else no(Refusal.BadSize)
    private fun sound(degrees: Float) = if (degrees.isFinite()) degrees else no(Refusal.BadSize)
    private fun check(name: String, hole: Hole) {
        if (clean(name).isEmpty()) no(Refusal.NoName)
        val sizes = when (hole) { is Hole.Circle -> listOf(hole.diameter); is Hole.Box -> listOf(hole.width, hole.height) }
        if (!sizes.all { it in SHORTEST..LONGEST }) no(Refusal.BadSize)
    }

    // ---- 図形 ----

    private fun add(edit: Edit.AddFigure): EditResult {
        // 独立の図形は原点に置くので、2 つ目は重なる
        if (edit.joint == null && old.figures.any { it.usable }) no(Refusal.NoSuchParent)
        val added = Figure(ItemId(old.nextId), formOf(edit.shape, edit.joint), name = clean(edit.name))
        var figures = attach(old.figures + added, added, edit.shape, null)
        val f = figures.of(added.id)
        val s = figures.shapes()[f.id]
        // 三角形 (隅切り) の先に付いた、幅より延長が短い四角は、横腹で付いているとみる
        if (s is Shape.Trapezoid && s.ownSide == 0 && abs(s.near - s.far) < SAME && s.length < s.near - SAME &&
            f.joint?.let { figures.of(it.parent).isTrapezoid } == false
        ) figures = figures.with(f.copy(form = formOf(s.swapped(3), f.joint)))
        return reshaped(old.copy(figures = figures, nextId = old.nextId + 1))
    }

    private fun change(edit: Edit.ChangeFigure): EditResult {
        val was = figure(edit.id)
        // 閉じない寸法のまま読み込まれた行も、同じ入力では組み直さない
        if (edit.joint == was.joint && edit.shape == old.shapeOf(edit.id) && edit.name == was.name) return EditResult.Done(old)
        // つながっていた図形を離すと原点へ飛ぶ
        if (edit.joint == null && was.joint != null) no(Refusal.BadSide)
        val sameKind = was.isTrapezoid == (edit.shape is Shape.Trapezoid)
        val f = was.copy(
            form = formOf(edit.shape, edit.joint), name = clean(edit.name),
            // 列の意味は図形の種類で違う
            unread = if (sameKind) was.unread else was.unread.filterKeys { it >= 28 },
            labels = if (sameKind) was.labels else was.labels.onlyStation(),
            number = was.number.takeIf { sameKind },
        )
        var figures = attach(old.figures.with(f), f, edit.shape, was)
        val now = figures.of(f.id)
        if (now.form != was.form) figures = figures.with(now.copy(unread = now.unread - (1..3)))
        val own = now.glued()
        for (child in figures) if (child.usable && child.joint?.parent == f.id) {
            if (edit.shape.edge(child.joint!!.side) == null) no(Refusal.BadSide)
            if (own == child.joint!!.side && own != was.glued()) no(Refusal.SideTaken)
        }
        return reshaped(old.copy(figures = returned(figures, f.id)))
    }

    private fun remove(f: Figure): EditResult {
        if (old.figures.count { it.usable } == 1) no(Refusal.LastFigure)
        if (old.figures.any { it.joint?.parent == f.id }) no(Refusal.HasChildren)
        val left = old.deductions.filter { it.seat.on == f.id }.map { it.copy(seat = moved(it.seat, old.frame, null)) }
        return settled(left.fold(old.copy(figures = old.figures - f)) { drawing, d -> drawing.with(d) })
    }

    private fun swap(f: Figure): EditResult {
        val s = shape(f) as? Shape.Trapezoid ?: no(Refusal.CannotSwap)
        if (abs(s.near - s.far) >= SAME) no(Refusal.CannotSwap)
        return rewrite(f, (if (s.ownSide == 0) listOf(3, 1) else listOf(0)).map { s.swapped(it) })
    }

    private fun reverse(f: Figure): EditResult {
        val s = shape(f) as? Shape.Trapezoid ?: no(Refusal.CannotSwap)
        if (s.ownSide == 0) no(Refusal.CannotSwap)
        return rewrite(f, listOf(s.copy(near = s.far, far = s.near, align = 2 - s.align, ownSide = 4 - s.ownSide)))
    }

    /** 同じ形の別の書き方 [ways] のうち、先の図形を付け替えられる最初の物にする。何も動かない。 */
    private fun rewrite(f: Figure, ways: List<Shape.Trapezoid>): EditResult {
        if (f.joint == null) no(Refusal.CannotSwap)
        // 親から見て同じ位置の辺どうしを対応させる (辺は 0→1→2→3 の一周)。底辺には何も付けられない
        fun moved(side: Int, to: Shape.Trapezoid) = (side - f.ownSide + to.ownSide + 8) % 4
        val children = old.figures.filter { it.joint?.parent == f.id }
        val to = ways.firstOrNull { w -> children.none { moved(it.joint!!.side, w) == 0 } } ?: no(Refusal.CannotSwap)
        val figures = old.figures.map {
            when {
                it.id == f.id -> it.copy(form = formOf(to, f.joint), unread = f.unread - (1..3))
                it.joint?.parent == f.id -> when (val form = it.form) {
                    is Form.Shared -> it.copy(form = form.copy(side = moved(form.side, to)))
                    is Form.Own -> it.copy(form = form.copy(side = moved(form.side, to)))
                    else -> it
                }
                else -> it
            }
        }
        val next = old.copy(figures = fitted(figures))
        val shape = drawn(next).shapes.getValue(f.id)
        // A 辺が変わるので、図形の中の位置で持つ物は、図面の同じ場所を指すように直す
        val frame = shape.frame()
        val here = next.figures.of(f.id)
        val number = here.number?.let { tidy(frame.toLocal(solved.frameOf(f.id).toDrawing(it))) }
        return done(next.with(here.copy(number = number)).copy(
            deductions = next.deductions.map { if (it.seat.on == f.id) it.copy(seat = moved(it.seat, frame, shape).copy(on = f.id)) else it },
        ))
    }

    private fun Shape.Trapezoid.swapped(own: Int) = copy(near = length, far = length, length = near, ownSide = own)

    private fun nextPlace(f: Figure): EditResult {
        val j = f.joint ?: no(Refusal.BadSide)
        // 長さが同じなら、寄せても動かない
        val own = f.form as? Form.Own ?: no(Refusal.BadSide)
        if (j.fit.type == 0 || abs(own.shape.attached - old.shapeOf(j.parent)!!.edge(j.side)!!) < SAME) no(Refusal.BadSide)
        return reshaped(old.with(f.copy(form = own.copy(place = if (j.place == 0) 2 else j.place - 1))))
    }

    private fun turnPart(f: Figure, degrees: Float): EditResult {
        if (!old.figures.canTurn(f)) no(Refusal.NotApart)
        return settled(old.copy(figures = old.figures.turned(f.id, degrees)))
    }

    // ---- つなぎ ----

    private fun shape(f: Figure): Shape = old.shapeOf(f.id)!!

    /** [f] ([figures] に入っている) を、打った寸法 [typed] を確かめて、つなぎに合う形にする。[was] は直す前。 */
    private fun attach(figures: List<Figure>, f: Figure, typed: Shape, was: Figure?): List<Figure> {
        val shape = sized(typed)
        var j = f.joint ?: return figures.with(f.copy(form = formOf(if (shape is Shape.Trapezoid) shape.copy(ownSide = 0) else shape, null), turn = if (shape is Shape.Trapezoid) 0f else f.turn))
        val parent = figures.firstOrNull { it.id == j.parent && it.usable } ?: no(Refusal.NoSuchParent)
        if (figures.indexOfFirst { it.id == parent.id } >= figures.indexOfFirst { it.id == f.id }) no(Refusal.ParentNotBefore)
        val above = figures.shapes().getValue(parent.id)
        val edge = above.edge(j.side) ?: no(Refusal.BadSide)
        if (j.place !in 0..2) no(Refusal.BadSide)
        val moved = was?.joint.let { it?.parent != j.parent || it.side != j.side }
        if (moved && parent.glued() == j.side) no(Refusal.SideTaken)
        val turn = when {
            !figures.canTurn(f) -> 0f
            !moved && was != null && old.figures.canTurn(was) -> was.turn
            else -> figures.turnOf(parent)
        }
        val length = shape.attached
        val typedLength = was == null || was.isTrapezoid != f.isTrapezoid || abs(length - shape(was).attached) >= SAME
        fun put(shape: Shape, joint: Joint) = figures.with(f.copy(form = formOf(shape, joint), turn = turn))
        // 書いてあった長さのままにするのは、その長さもつなぎ先も直していない間だけ
        if (j.fit == Joint.Fit.Loose && (moved || typedLength)) j = j.copy(fit = Joint.Fit.Shared)
        if (j.fit != Joint.Fit.Shared) return put(shape, j)

        // 親か辺だけを替えて長さを打ち替えていない時は、動かした図形の方を新しい辺に合わせる
        val same = abs(length - edge) < SAME || (moved && !typedLength)
        // 台形が絡む所で長さが違えば段差になる。真ん中でそろえる
        if (!same && (shape is Shape.Trapezoid || above is Shape.Trapezoid)) return put(shape, j.copy(fit = Joint.Fit.Stepped, place = 1))
        if ((moved || was?.joint?.fit?.type != 0) &&
            figures.any { it.id != f.id && it.usable && it.joint?.parent == parent.id && it.joint!!.side == j.side && it.joint!!.fit.type == 0 }
        ) no(Refusal.SideTaken) // 同じ場所に重なる
        val shared = j.copy(place = was?.joint?.takeIf { !moved && it.fit == Joint.Fit.Shared }?.place ?: 2)
        if (same) return put(sized(shape.on(edge) ?: no(Refusal.BadSize)), shared)
        // 三角形どうしは、A に打った長さが親の辺の長さにもなる
        val p = above as Shape.Triangle
        return put(shape, shared).with(parent.copy(form = formOf(sized(if (j.side == 1) p.copy(b = length) else p.copy(c = length)), parent.joint)))
    }

    /** 親の辺の長さが変わった図形も、寸法が正しいか確かめる。長さは親から読むので、写す物は無い。 */
    private fun fitted(figures: List<Figure>): List<Figure> = figures.joined().also { next ->
        val shapes = next.shapes()
        for (f in next) if (f.form is Form.Shared && shapes[f.id].let { it == null || it != old.shapeOf(f.id) }) sized(shapes[f.id] ?: no(Refusal.BadSize))
    }

    /** 親に付いている横腹。底辺で付いていれば null (底辺には何も付けられない)。 */
    private fun Figure.glued(): Int? = ownSide.takeIf { joint != null && it != 0 }

    private fun sized(shape: Shape): Shape = shape.also {
        when (it) {
            is Shape.Triangle -> {
                if (listOf(it.a, it.b, it.c).any { l -> !(l > 0f && l <= LONGEST) }) no(Refusal.BadSize)
                if (!Triangle().isValidLengthes(it.a, it.b, it.c)) no(Refusal.NotATriangle)
            }
            is Shape.Trapezoid -> {
                if (listOf(it.near, it.far, it.length).any { l -> l !in SHORTEST..LONGEST }) no(Refusal.BadSize)
                if (it.align !in 0..2 || it.ownSide !in listOf(0, 1, 3)) no(Refusal.BadSide)
            }
        }
    }

    /** 図形の向き (図面全体の向きからの差)。つながっている図形は、元の図形と一緒に回っている。 */
    private fun List<Figure>.turnOf(f: Figure): Float =
        if (f.joint == null || f.joint!!.fit == Joint.Fit.Apart) f.turn else turnOf(of(f.joint!!.parent))

    /** 自分だけの向きを持てる図形か。離した三角形で、根元まで三角形だけのもの (台形が挟まる図形の向きはファイルに残らない)。 */
    private fun List<Figure>.canTurn(f: Figure): Boolean =
        f.usable && f.joint?.fit == Joint.Fit.Apart && generateSequence(f) { it.joint?.let { j -> of(j.parent) } }.none { it.isTrapezoid }

    /** [id] と、その先につながる図形を回す。向きの差を持つのは離した図形だけ。 */
    private fun List<Figure>.turned(id: ItemId, degrees: Float): List<Figure> {
        val part = mutableSetOf(id)
        return map { f ->
            if (f.joint?.parent in part) part += f.id
            if (f.id in part && canTurn(f)) f.copy(turn = sound(f.turn + degrees)) else f
        }
    }

    /** つなぎ替えや種類の変更で [id] の向きが変わった時、その先の離した図形も同じだけ回す。 */
    private fun returned(figures: List<Figure>, id: ItemId): List<Figure> {
        val next = figures.toMutableList()
        val part = mutableSetOf(id)
        val degrees = figures.turnOf(figures.of(id)) - old.figures.turnOf(old.figures.of(id))
        for ((i, f) in figures.withIndex()) if (f.usable && f.joint?.parent in part) {
            part += f.id
            val turn = when {
                !next.canTurn(f) -> 0f
                old.figures.canTurn(old.figures.of(f.id)) -> sound(f.turn + degrees)
                else -> next.turnOf(next.of(f.joint!!.parent))
            }
            if (turn != f.turn) next[i] = f.copy(turn = turn)
        }
        return next
    }

    /** 寸法かつなぎが変わった図面。先の図形も合わせる。 */
    private fun reshaped(next: Drawing) = settled(next.copy(figures = fitted(next.figures)))

    /** 計算する。全部が図にならなければ断る。 */
    private fun drawn(next: Drawing): Solved = solve(next).also { after ->
        val all = next.figures.all { f -> !f.usable || after.shapes[f.id]?.vertices()?.all { it.x.isFinite() && it.y.isFinite() } == true }
        if (!all) no(Refusal.BadSize)
    }

    // ---- 控除 ----

    /** 図形が変わったり動いたりした後、控除の付く先を [Seat] の決まりに合わせ、付いていた図形の外へ出た物を知らせる。 */
    private fun settled(next: Drawing): EditResult {
        val after = drawn(next)
        val deductions = next.deductions.map { plain(after, reseat(after, it)) }
        fun Solved.covers(seat: Seat) = figureAt(frameOf(seat.on).toDrawing(seat.at)) != null
        val outside = old.deductions.zip(deductions).filter { (was, now) ->
            was.seat.on != null && solved.covers(was.seat) && (now.seat.on != was.seat.on || !after.covers(now.seat))
        }
        return EditResult.Done(next.copy(deductions = deductions), outside.map { it.second.id })
    }

    /** 自動の場所にある旗は、自動にする。 */
    private fun plain(solved: Solved, d: Deduction): Deduction {
        val frame = solved.frameOf(d.seat.on)
        val flag = d.seat.flag ?: return d
        val auto = isAutomatic(frame.toDrawing(flag), frame.toDrawing(d.seat.at), solved.shapes[d.seat.on])
        return if (auto) d.copy(seat = d.seat.copy(flag = null)) else d
    }

    /** 図面の [at] に置く時の置き場所。向きは [flagOn] と同じ。 */
    private fun seatAt(at: Point): Seat {
        val on = solved.figureAt(at) ?: return Seat(null, tidy(old.frame.toLocal(at)), tidyAngle(-old.angle.toDouble()))
        val shape = solved.shapes.getValue(on)
        val placed = DrawnDeduction(point = PointXY(at.x, -at.y)).also { it.flagOn(shape, 1f) }
        return Seat(on, tidy(shape.frame().toLocal(at)), tidyAngle(-placed.shapeAngle - shape.frame().angle))
    }

    /** 図面の同じ場所を、別の座標 [to] で書いたもの。旗は [shape] の自動の場所でなければ固定する。 */
    private fun moved(seat: Seat, to: Frame, shape: CycleShape?): Seat {
        val from = solved.frameOf(seat.on)
        val at = from.toDrawing(seat.at)
        val flag = seat.flag?.let(from::toDrawing) ?: automaticFlag(at, solved.shapes[seat.on])
        return Seat(
            null, tidy(to.toLocal(at)), tidyAngle(seat.turn + from.angle - to.angle),
            if (isAutomatic(flag, at, shape)) null else tidy(to.toLocal(flag)),
        )
    }
}
