package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.TriangleList

/**
 * [Drawing] から計算した物。画面・題名・計算書・図面は全部ここから読む。
 * [triangles] [mixed] [deductions] は今の描画と出力がそのまま受け取れる形 (控除は実寸・下向き)。
 */
class Solved(
    val drawing: Drawing,
    val triangles: TriangleList,
    val mixed: MixedShapes,
    val deductions: DeductionList,
    val shapes: Map<ItemId, CycleShape>,
    val figureArea: Double,
    val deductionArea: Double,
) {
    val area: Double get() = figureArea - deductionArea

    /** 画面に出る番号 (1 から)。図にならない行には無い。 */
    fun numberOf(id: ItemId): Int? = shapes[id]?.mynumber
}

/** 図形の中の位置と、図面の座標 (実寸・上向き) の行き来。原点は A 辺の始点、x は A 辺の向き。 */
class Frame(val origin: Point, val angle: Double) {
    fun toDrawing(local: Point): Point = TODO("solve 担当")
    fun toLocal(p: Point): Point = TODO("solve 担当")
}

fun CycleShape.frame(): Frame = TODO("solve 担当")

/** 図面を計算する。同じ [Drawing] からは必ず同じ結果が出る。 */
fun solve(drawing: Drawing): Solved = TODO("solve 担当")
