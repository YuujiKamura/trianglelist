package com.jpaver.trianglelist.drawing

import kotlin.random.Random

/*
 * 図面への手順を乱数で作る。1 手は種 (Int) 1 つで、その時の図面を見て操作を決めるので、
 * 途中の手を抜いても残りの手はそのまま流せる。落ちた手順はこれで短くする。
 */

private val bad = listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
private val names = listOf("", "No.1", "測点 2+5", "桝", "人孔")

internal fun Random.length() = when (nextInt(12)) {
    0 -> 3f + nextInt(1, 1000) / 1000f // 打った値は丸めない
    1 -> 0.5f
    else -> 2f + nextInt(0, 500) / 100f
}

internal fun Random.someShape(trapezoid: Boolean = nextInt(3) == 0): Shape {
    if (trapezoid) return length().let { w -> Shape.Trapezoid(w, if (nextBoolean()) w else length(), length(), nextInt(3)) }
    while (true) Shape.Triangle(length(), length(), length()).let { if (it.a + it.b > it.c + 0.2f && it.b + it.c > it.a + 0.2f && it.c + it.a > it.b + 0.2f) return it }
}

/** 寸法の 1 つをだめにする。三角形は閉じない形にもする。 */
private fun Random.spoiled(s: Shape): Shape {
    val v = bad.random(this)
    return when (s) {
        is Shape.Triangle -> listOf(s.copy(a = v), s.copy(b = v), s.copy(c = v), s.copy(c = s.a + s.b), s.copy(b = 99f)).random(this)
        is Shape.Trapezoid -> listOf(s.copy(near = v), s.copy(far = v), s.copy(length = v)).random(this)
    }
}

internal fun Random.someHole() = if (nextBoolean()) Hole.Circle(nextInt(10, 120) / 100f) else Hole.Box(nextInt(10, 150) / 100f, nextInt(10, 150) / 100f)

private fun Random.degrees() = listOf(5f, -5f, 37f, 90f, 180f, -123.4f, 0f).random(this)

/** 図面の座標の 1 点。図形の中、角、外。 */
internal fun Random.somePoint(d: Drawing): Point {
    val shapes = solve(d).shapes.values.toList()
    if (shapes.isEmpty() || nextInt(8) == 0) return Point(nextInt(-200, 200) / 10.0, nextInt(-200, 200) / 10.0)
    val shape = shapes.random(this)
    val (c, v) = shape.centroid() to shape.vertices().random(this)
    val t = listOf(0.0, 0.3, 0.6, 1.4).random(this)
    return Point(c.x + (v.x - c.x) * t, c.y + (v.y - c.y) * t)
}

/** 親の空いている辺。無ければ null。 */
internal fun Random.someJoint(d: Drawing, before: Int = d.figures.size, own: ItemId? = null, crowd: Boolean = false): Joint? {
    val used = if (crowd) emptySet() else d.figures.filter { it.id != own }.mapNotNull { f -> f.joint?.let { it.parent to it.side } }.toSet()
    val free = d.figures.take(before).filter { it.usable }.flatMap { p -> (1..if (p.isTrapezoid) 3 else 2).map { p.id to it } }.filter { it !in used }
    val (parent, side) = free.randomOrNull(this) ?: return null
    return Joint(parent, side, listOf(Joint.Fit.Shared, Joint.Fit.Shared, Joint.Fit.Stepped, Joint.Fit.Apart).random(this), nextInt(3))
}

private fun Random.spoiled(j: Joint?, d: Drawing, own: ItemId?): Joint = when (nextInt(4)) {
    0 -> Joint(ItemId(9999), 1)
    1 -> Joint(own ?: ItemId(d.nextId), 1) // 自分か、まだ無い図形
    2 -> (j ?: Joint(d.figures.last().id, 1)).copy(side = listOf(0, -1, 4, 99).random(this))
    else -> d.figures.last().let { Joint(it.id, 1) } // 後ろの図形か、ふさがった辺のことがある
}

/** 種 [seed] の 1 手。 */
internal fun moveOn(d: Drawing, seed: Int): Edit = with(Random(seed)) {
    val spoil = nextInt(8) == 0
    val gone = nextInt(25) == 0
    fun figure() = if (gone || d.figures.isEmpty()) ItemId(nextInt(5000, 5010)) else d.figures.random(this).id
    fun hole() = if (gone || d.deductions.isEmpty()) ItemId(nextInt(5000, 5010)) else d.deductions.random(this).id
    val name = names.random(this)
    when (val kind = nextInt(27)) {
        in 0..5 -> {
            // たまに、ふさがった辺や、親の辺と違う長さも打つ
            val joint = someJoint(d, crowd = nextInt(6) == 0).takeIf { nextInt(20) != 0 }
            val shape = someShape().let { if (nextInt(5) == 0) it else fitted(d, it, joint) }
            if (!spoil) Edit.AddFigure(shape, name, joint)
            else if (nextBoolean() || d.figures.isEmpty()) Edit.AddFigure(spoiled(shape), name, joint)
            else Edit.AddFigure(shape, name, spoiled(joint, d, null))
        }
        in 6..8 -> {
            val id = figure()
            val at = d.figures.indexOfFirst { it.id == id }
            val was = d.figures.getOrNull(at)
            val joint = if (nextBoolean()) was?.joint else someJoint(d, maxOf(at, 0), id, crowd = nextInt(6) == 0)
            val loose = nextInt(5) == 0
            val shape = (if (nextInt(3) == 0 && was?.let { d.shapeOf(it.id) } != null) d.shapeOf(was.id)!! else someShape(trapezoid = (was?.let { d.shapeOf(it.id) } is Shape.Trapezoid) != (nextInt(10) == 0))).let { if (loose) it else fitted(d, it, joint) }
            if (!spoil) Edit.ChangeFigure(id, shape, name, joint)
            else if (nextBoolean() || d.figures.isEmpty()) Edit.ChangeFigure(id, spoiled(shape), name, joint)
            else Edit.ChangeFigure(id, shape, name, spoiled(joint, d, id))
        }
        9 -> Edit.RemoveFigure(figure())
        10 -> Edit.SwapWidthAndLength(d.figures.filter { it.isTrapezoid }.randomOrNull(this)?.id ?: figure())
        11 -> Edit.NextPlace(d.figures.filter { it.joint?.fit == Joint.Fit.Stepped }.randomOrNull(this)?.id ?: figure())
        12 -> Edit.Paint(figure(), nextInt(5))
        13 -> Edit.MoveNumber(figure(), if (spoil) Point(Double.NaN, 1.0) else if (nextInt(4) == 0) null else somePoint(d))
        14 -> figure().let { id -> Edit.PlaceLabels(id, labels(d.shapeOf(id))) }
        15, 16 -> Edit.TurnAll(if (spoil) bad.drop(2).random(this) else degrees())
        17 -> Edit.TurnPart(d.figures.filter { it.joint == null || it.joint!!.fit == Joint.Fit.Apart }.randomOrNull(this)?.id ?: figure(), if (spoil) Float.NaN else degrees())
        18, 19 -> Edit.AddDeduction(if (spoil && nextBoolean()) "" else name.ifEmpty { "桝" }, if (spoil) Hole.Box(bad.random(this), 1f) else someHole(), somePoint(d))
        20 -> Edit.ChangeDeduction(hole(), name.ifEmpty { "桝" }, if (spoil) Hole.Circle(bad.random(this)) else someHole(), if (nextBoolean()) null else somePoint(d))
        21 -> Edit.RemoveDeduction(hole())
        22 -> Edit.MoveFlag(hole(), if (spoil) Point(1.0, Double.POSITIVE_INFINITY) else somePoint(d))
        23 -> Edit.TurnDeduction(hole(), if (spoil) Double.NaN else degrees().toDouble())
        24 -> if (nextBoolean()) Edit.SetTitle(Title("市道1号", name, "架空建設", "${nextInt(9)}/9")) else Edit.SetNumbering(Numbering(nextInt(1, 60), nextBoolean()))
        25 -> Edit.SetTextSize(TextSize(nextInt(5, 60).toFloat().takeIf { nextBoolean() }, (nextInt(20, 60) / 10f).takeIf { nextBoolean() }, 1f.takeIf { nextBoolean() }))
        26 -> Edit.ReverseDirection(d.figures.filter { it.isTrapezoid }.randomOrNull(this)?.id ?: figure())
        else -> error("$kind")
    }
}

/** 図形に置ける寸法の置き方。台形は測点の置き方だけがファイルにある。 */
internal fun Random.labels(shape: Shape?) = Labels(
    horizontal = Triple(nextInt(5), nextInt(5), nextInt(5)).takeIf { shape is Shape.Triangle && nextBoolean() },
    vertical = Triple(nextInt(1, 4), nextInt(1, 4), nextInt(1, 4)),
    movedB = nextBoolean(), movedC = nextBoolean(), station = nextInt(5).takeIf { nextBoolean() }, movedStation = nextBoolean(),
).let { if (shape is Shape.Triangle && it.horizontal != null) it else Labels(station = it.station, movedStation = it.movedStation) }

/** 手順を流し、最初に守られなかった所で止まる。守られたら null。[each] は 1 手ごと、[last] は最後の図面の確かめ。 */
internal class Failure(val edits: List<Edit>, val wrong: List<String>)

internal fun play(start: Drawing, seeds: List<Int>, each: (Drawing) -> List<String>, last: (Drawing) -> List<String> = { emptyList() }): Failure? {
    var d = start
    val edits = mutableListOf<Edit>()
    var history = History(start)
    val seen = mutableListOf(start)
    for (seed in seeds) {
        val edit = try { moveOn(d, seed) } catch (e: Throwable) { return Failure(edits, listOf("次の手を選ぶための計算の例外 $e ${e.stackTrace.take(3)}")) }
        edits += edit
        val (next, wrong) = step(d, edit)
        if (wrong.isNotEmpty()) return Failure(edits, wrong)
        if (next == d) continue
        each(next).let { if (it.isNotEmpty()) return Failure(edits, it) }
        history = history.record(next, seeds.size + 1)
        seen += next
        d = next
    }
    last(d).let { if (it.isNotEmpty()) return Failure(edits, it) }
    // 端まで戻し、端までやり直す。どの段も、その時の図面と完全に同じ
    for (want in seen.dropLast(1).reversed()) { history = history.undo(); if (history.now != want) return Failure(edits, listOf("戻すと違う ${different(want, history.now)}")) }
    for (want in seen.drop(1)) { history = history.redo(); if (history.now != want) return Failure(edits, listOf("やり直すと違う ${different(want, history.now)}")) }
    return null
}

/** 落ち方の見出し。縮める間に別の不具合へ移らないように、数字と印を除いて比べる。 */
private fun kind(wrong: List<String>) = wrong.first().replace(Regex("[-0-9.E]+"), "#").take(24)

/** 落ちた手順を、同じ落ち方をする一番短い手順まで縮める。 */
internal fun shortest(start: Drawing, seeds: List<Int>, each: (Drawing) -> List<String>, last: (Drawing) -> List<String> = { emptyList() }): Failure {
    var failure = play(start, seeds, each, last)!!
    val same = kind(failure.wrong)
    var now = seeds.take(failure.edits.size)
    var chunk = now.size / 2
    while (chunk >= 1) {
        var i = 0
        while (i < now.size) {
            val less = now.take(i) + now.drop(i + chunk)
            val f = play(start, less, each, last)
            if (f != null && kind(f.wrong) == same) { failure = f; now = less.take(f.edits.size) } else i += chunk
        }
        chunk /= 2
    }
    return failure
}

internal fun report(label: String, f: Failure) =
    "$label (${f.edits.size} 手)\n" + f.edits.joinToString("\n") { "    $it" } + "\n  → " + f.wrong.take(4).joinToString("\n  → ") { it.take(600) }

/** 落ちた物を、落ち方ごとに 1 つずつ (短い物) 並べる。 */
internal fun summary(failures: List<Pair<String, List<String>>>, cases: Int): String {
    val groups = failures.groupBy { kind(it.second) }.entries.sortedByDescending { it.value.size }
    return "${failures.size}/$cases 件\n" + groups.take(15).joinToString("\n") { (_, all) ->
        val (label, wrong) = all.minBy { it.first.length }
        "【${all.size} 件】 $label\n  → " + wrong.take(3).joinToString("\n  → ") { it.take(500) }
    } + "\n"
}
