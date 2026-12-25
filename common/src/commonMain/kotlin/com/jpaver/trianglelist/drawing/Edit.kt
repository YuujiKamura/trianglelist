package com.jpaver.trianglelist.drawing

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
fun edit(drawing: Drawing, edit: Edit): EditResult = TODO("edit 担当")

/** 「戻す」「やり直す」。前の図面を置き直すだけ。 */
data class History(val now: Drawing, val past: List<Drawing> = emptyList(), val future: List<Drawing> = emptyList()) {
    fun record(next: Drawing, limit: Int = 100): History = TODO("edit 担当")
    fun undo(): History = TODO("edit 担当")
    fun redo(): History = TODO("edit 担当")
}
