package com.jpaver.trianglelist.label

/**
 * 寸法ラベルの自動配置を効かせるかどうか (2026-08-27 user「寸法自動配置は、設定でトグルして
 * オフに出来たほうが良い」)。
 *
 * 自動配置は「衝突している所だけを避難させる」もので完全ではない ── 図形の繋がり方に
 * よってはむしろ重なる向きへ出すことがある (user 指摘)。気に入らない時に切れる口を
 * 持たせておく。
 *
 * OFF にすると、自動配置が動かした値を既定へ戻す。user が手で動かした配置は
 * ON/OFF に関わらず不可侵。
 *
 * アプリ側の設定 (SharedPreferences) からここに反映する。プロセス全体で 1 つの設定なので
 * 状態はここに置く ── 呼び出し側 (画面 / 3 つの書き出し経路) が個別に判定を持つと、
 * どれか 1 つ書き換え忘れて「画面だけ効いている」ような食い違いが生まれる。
 */
object LabelArrangePolicy {
    var enabled: Boolean = true
}

/**
 * 自動配置を「毎回、既定から決め直す」ための巻き戻し (2026-08-28)。
 *
 * これが無いと配置が**前回の結果に依存する**。自動配置の結果は pointnumber / dimHorizontal
 * という CSV に載るフィールドに入るので、保存 → 開き直しの後は「既に退避済みの状態」から
 * 探索が始まり、別の解に落ちる ── 「保存して開き直すたびに寸法の位置が変わる」。
 * 実際 AutoArrangeRoundTripTest が往復後の番号位置のずれとして検出した。
 *
 * 巻き戻すのは**自動処理が置いた分だけ**。user が手で動かした配置 (isMovedByUser) は
 * 不可侵なので触らない。これで配置は (図形 + user の手動配置 + 文字サイズ) の純関数になり、
 * 冪等性と往復不変が構造的に保証される (探索側の努力ではなく前提として)。
 *
 * 巻き戻し先:
 *   - dimHorizontal → 0 (中央)。horizontal を自動で入れるのは退避だけ (Dims.controlHorizontal は
 *     user 操作で isMovedByUser を立てる、autoDimHorizontalByAngle は封印済み)
 *   - 番号 → isEscaped を落として既定位置 (autoAlign = 内心) を計算し直す
 */
object LabelArrangeReset {

    /** [only] を渡すと、その番号の三角形だけ巻き戻す (周りだけの置き直し、LabelArrange.runAround)。 */
    fun reset(
        list: com.jpaver.trianglelist.editmodel.EditList<out com.jpaver.trianglelist.editmodel.CycleShape>,
        only: Set<Int>? = null,
    ) {
        list.forEachItemIndexed { num, shape ->
            if (only != null && num !in only) return@forEachItemIndexed
            val tri = shape as? com.jpaver.trianglelist.editmodel.Triangle ?: return@forEachItemIndexed
            if (!tri.dim.flag.getOrNull(0)?.isMovedByUser.let { it == true }) tri.dimHorizontal.a = 0
            if (!tri.dim.flag.getOrNull(1)?.isMovedByUser.let { it == true }) tri.dimHorizontal.b = 0
            if (!tri.dim.flag.getOrNull(2)?.isMovedByUser.let { it == true }) tri.dimHorizontal.c = 0
            for (side in 0..2) {
                val f = tri.dim.flag.getOrNull(side) ?: continue
                if (!f.isMovedByUser && f.isAutoFlipped) {
                    when (side) {
                        0 -> tri.dimVertical.a = DimensionPlacer.flipVertical(tri.dimVertical.a)
                        1 -> tri.dimVertical.b = DimensionPlacer.flipVertical(tri.dimVertical.b)
                        2 -> tri.dimVertical.c = DimensionPlacer.flipVertical(tri.dimVertical.c)
                    }
                    f.isAutoFlipped = false
                }
            }
            if (!tri.dim.flagS.isMovedByUser) tri.dimHorizontal.s = 0
            tri.dimLift = com.jpaver.trianglelist.editmodel.DimAligns(0, 0, 0, 0)
            tri.dimSlide = com.jpaver.trianglelist.editmodel.DimAligns(0, 0, 0, 0)
            if (!tri.pointNumber.flag.isMovedByUser) {
                tri.pointNumberLeaderTip = null
                tri.pointNumber.flag.isEscaped = false
                tri.pointNumber.flag.isAutoAligned = false
                tri.pointnumber = tri.pointNumber.autoAlign(tri)
            }
        }
    }

    fun applyLegacyHorizontal(list: com.jpaver.trianglelist.editmodel.EditList<out com.jpaver.trianglelist.editmodel.CycleShape>) {
        list.forEachItem { shape ->
            val tri = shape as? com.jpaver.trianglelist.editmodel.Triangle ?: return@forEachItem
            tri.dim.applyAutoHorizontalByAngle()
        }
    }
}


/**
 * 自動配置の入口 (2026-08-28)。**手順を 1 箇所に集約する**。
 *
 * これまでアプリ経路 (TriangleList.arrangeLabelsWithoutCollision) と書き出し経路
 * (WebDrawingExport.buildDxfText) に同じ順番が別々に書かれていた。片方だけ直すと
 * 「画面と図面で配置が違う」が起きる ── 2026-08-27 に user が「基本アプリと図面が
 * 食い違うのはバグだと思っていい。期待値と違うわけだから」と言った類の事故が、
 * 手順の写し間違いという形でいつでも入り得る状態だった。
 *
 * 順番: 巻き戻し → 番号 (自由に動ける方が先) → 寸法 (辺に紐づいた離散スロット)。
 * 設定 (LabelArrangePolicy.enabled) の判定もここに置く ── 書き出し側が policy を見て
 * いなかったので、アプリでトグルを切っても書き出しには効いていなかった。
 */
object LabelArrange {

    fun run(
        list: com.jpaver.trianglelist.editmodel.EditList<out com.jpaver.trianglelist.editmodel.CycleShape>,
        textSize: Float,
        enabled: Boolean = LabelArrangePolicy.enabled,
        seamSideA: Set<Int> = emptySet(),
        fixedFlags: Map<Int, CollisionField> = emptyMap(),
        viewRight: (Int) -> com.example.trilib.PointXY? = { null },
        solver: PlacementSolver? = null,
        movable: Set<Int>? = null,
        allowExtraClearance: Boolean = false,
    ) {
        if (textSize <= 0f) return
        LabelArrangeReset.reset(list, movable)
        if (!enabled) {
            LabelArrangeReset.applyLegacyHorizontal(list)
            return
        }
        val number = com.jpaver.trianglelist.datamanager.ExportWork.timeActive(
            com.jpaver.trianglelist.datamanager.ExportWork.NUMBER_ESCAPE) { NumberCircleEscape.solve(list, textSize, movable = movable) }
        NumberCircleEscape.apply(list, number)
        // 寸法値は候補 × 費用の最小化で決める (ADR 0012)
        DimensionPlacer.apply(list, DimensionPlacer.solve(list, textSize, seamSideA = seamSideA, fixedFlags = fixedFlags,
            viewRight = viewRight, solver = solver, movable = movable, allowExtraClearance = allowExtraClearance))
    }

    /**
     * 変わった三角形 [focus] の周りだけ置き直す (2026-12-18 ユーザー「自動配置の探索は、実際ターゲットの
     * 周り以外やらなければ軽くなるだろ」)。近所 ([neighborhood]) の自動配置だけ巻き戻して探索し、
     * それ以外の寸法・番号丸は今の位置のまま障害物にする。画面の編集ごとの配置に使う。
     * 書き出しは図面全体を [run] で置く。
     */
    fun runAround(
        list: com.jpaver.trianglelist.editmodel.EditList<out com.jpaver.trianglelist.editmodel.CycleShape>,
        textSize: Float,
        focus: Set<Int>,
        enabled: Boolean = LabelArrangePolicy.enabled,
        allowExtraClearance: Boolean = false,
    ) {
        if (textSize <= 0f || focus.isEmpty()) return
        val near = neighborhood(list, focus, textSize)
        LabelArrangeReset.reset(list, near)
        if (!enabled) {
            LabelArrangeReset.applyLegacyHorizontal(list)
            return
        }
        NumberCircleEscape.apply(list, NumberCircleEscape.solve(list, textSize, movable = near))
        DimensionPlacer.apply(list, DimensionPlacer.solve(list, textSize, movable = near, allowExtraClearance = allowExtraClearance))
    }

    /** 近所の広さ (文字高の倍数)。旗揚げ・寄せ・引き出した番号丸が届く範囲。 */
    const val NEIGHBOR_MARGIN = 6.0

    /**
     * [focus] の三角形の外形を文字高 × [NEIGHBOR_MARGIN] だけ広げた範囲にかかる図形の番号。
     * 数は図面の大きさによらず、周りの混み具合だけで決まる。
     */
    fun neighborhood(
        list: com.jpaver.trianglelist.editmodel.EditList<out com.jpaver.trianglelist.editmodel.CycleShape>,
        focus: Set<Int>,
        textSize: Float,
    ): Set<Int> {
        val margin = textSize * SolverProfilePolicy.active.neighborMargin
        val boxes = mutableMapOf<Int, DoubleArray>()
        list.forEachItemIndexed { num, shape ->
            val pts = shape.vertices()
            if (pts.isEmpty()) return@forEachItemIndexed
            boxes[num] = doubleArrayOf(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
        }
        val zones = focus.mapNotNull { boxes[it] }.map {
            doubleArrayOf(it[0] - margin, it[1] - margin, it[2] + margin, it[3] + margin)
        }
        return boxes.filter { (_, b) ->
            zones.any { z -> b[0] <= z[2] && b[2] >= z[0] && b[1] <= z[3] && b[3] >= z[1] }
        }.keys + focus.filter { it in boxes }
    }
}
