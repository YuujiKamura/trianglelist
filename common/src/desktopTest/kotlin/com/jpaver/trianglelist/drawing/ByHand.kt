package com.jpaver.trianglelist.drawing

import kotlin.random.Random

/*
 * 図面を、操作 (edit) を通さずに手で組む。読み書きと計算だけを確かめる時と、総当たりの前提に使う。
 * ファイルに残る形 (名前の字、台形の番号丸は無し、寸法の置き方は 6 つそろう) だけを作る。
 */

internal fun Drawing.with(shape: Shape, name: String = "", joint: Joint? = null, change: (Figure) -> Figure = { it }): Drawing =
    copy(figures = figures + change(Figure(ItemId(nextId), formOf(fitted(this, shape, joint), joint), name = name)), nextId = nextId + 1)

/** 図面の [at] に置く。[on] を渡すと、外に居てもその図形に付ける (はみ出した控除)。 */
internal fun Drawing.hole(name: String, hole: Hole, at: Point, turn: Double = 0.0, flag: Point? = null, on: ItemId? = null): Drawing {
    val look = Look(this)
    val to = mayBeOn(look, on, at).let { if (it.size > 1) return this else it.first() } // 図形の縁の上には置かない
    val shape = to?.let { look.solved.shapes.getValue(it) }
    fun local(p: Point) = if (shape == null) turned(p, -angle.toDouble()) else localIn(shape, p)
    return copy(deductions = deductions + Deduction(ItemId(nextId), name, hole, Seat(to, local(at), turn, flag?.let(::local))), nextId = nextId + 1)
}

/** 種 [seed] の図面。つなぎ方・寸法・色・番号丸・寸法の置き方・向き・控除・読まない列を取り混ぜる。 */
internal fun drawingOf(seed: Int): Drawing = with(Random(seed)) {
    var d = Drawing(
        title = Title("市道1号", listOf("", "中央橋").random(this), "架空建設", "1/2"), angle = listOf(0f, 37f, -123.4f, 180f, 93.55927f).random(this),
        numbering = Numbering(nextInt(1, 60), nextBoolean()), text = TextSize(25f.takeIf { nextBoolean() }, 3.5f.takeIf { nextBoolean() }, 1f.takeIf { nextBoolean() }),
        unread = Unread(listOf("memo, x").filter { nextBoolean() }, listOf("なぞの行, 1").filter { nextBoolean() }),
    )
    repeat(nextInt(1, 14)) {
        val joint = if (nextInt(6) == 0) null else someJoint(d)
        val next = d.with(someShape(), listOf("", "No.1", "測点 2+5").random(this), joint) { f ->
            val triangle = !f.isTrapezoid
            val free = triangle && (joint == null || joint.fit == Joint.Fit.Apart) && (joint == null || d.listed(joint.parent))
            f.copy(
                turn = if (free && nextBoolean()) nextInt(-1790, 1790) / 10f else 0f, color = nextInt(5).takeIf { nextBoolean() },
                number = Point(nextInt(-50, 50) / 10.0, nextInt(-50, 50) / 10.0).takeIf { triangle && nextInt(3) == 0 }, labels = labels(d.copy(figures = d.figures + f).shapeOf(f.id)!!),
                unread = if (nextInt(6) == 0) mapOf(30 to "余り") else emptyMap(),
            )
        }
        d = next
    }
    repeat(nextInt(0, 5)) {
        val at = somePoint(d)
        val on = d.figures.random(this).id.takeIf { nextInt(4) == 0 }
        d = d.hole(listOf("桝", "人孔").random(this), someHole(), at, nextInt(-179, 180).toDouble(), somePoint(d).takeIf { nextBoolean() }, on)
    }
    d
}
