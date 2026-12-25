package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.datamanager.CsvCodec

/*
 * 編集画面の状態。Android / Desktop / Web で共通で、画面はこれを持ち替えるだけにする。
 * 図面の書き換えは全部 [edit] と [History] を通るので、戻せるかどうかはここだけで決まる。
 */

enum class EditorMode { FIGURE, DEDUCTION }

sealed interface SessionResult {
    /** 次の状態。断った時は元のまま (打った内容も残る)。 */
    val session: EditorSession

    /** [outside] は [EditResult.Done.outside] と同じ。 */
    data class Ok(override val session: EditorSession, val outside: List<ItemId> = emptyList()) : SessionResult

    /** 図面の操作が断られた。文は画面側で付ける。 */
    data class Refused(override val session: EditorSession, val reason: Refusal) : SessionResult

    /** 控除の位置をまだタップしていない。 */
    data class NoCanvasTap(override val session: EditorSession) : SessionResult {
        val message: String get() = "図面をタップして配置位置を指定してください"
    }
}

/**
 * @property draft 確定していない入力 (欄の名前 → 打った文字)。画面を作り直しても残る。
 * @property pendingCanvasTap 控除を置くためにタップした場所 (図面の座標)。
 */
data class EditorSession(
    val history: History = History(Drawing()),
    val mode: EditorMode = EditorMode.FIGURE,
    val selectedFigure: ItemId? = null,
    val selectedDeduction: ItemId? = null,
    val paperMode: Boolean = false,
    val draft: Map<String, String> = emptyMap(),
    val pendingCanvasTap: Point? = null,
) {
    val drawing: Drawing get() = history.now
    val canUndo: Boolean get() = history.past.isNotEmpty()
    val canRedo: Boolean get() = history.future.isNotEmpty()

    /** 今の図面を CSV にする。選択・入力中の文字・戻す履歴は入らない。 */
    fun toCsv(): String = CsvCodec.serialize(DrawingFile.write(drawing))

    /** 今の図面の配置と面積。呼ぶたびに計算する。 */
    fun solved(): Solved = solve(drawing)

    /** 図面を書き換える入口はこれ 1 つ。足した物は選んだ状態にする。 */
    fun apply(edit: Edit): SessionResult = when (val result = edit(drawing, edit)) {
        is EditResult.Refused -> SessionResult.Refused(this, result.reason)
        is EditResult.Done -> {
            val added = ItemId(drawing.nextId)
            val next = copy(
                history = history.record(result.drawing),
                selectedFigure = if (edit is Edit.AddFigure) added else selectedFigure,
                selectedDeduction = if (edit is Edit.AddDeduction) added else selectedDeduction,
            )
            SessionResult.Ok(next.pruned(), result.outside)
        }
    }

    /** タップした場所に控除を足す。足せた時だけ、タップと入力を片付ける。 */
    fun addDeduction(name: String, hole: Hole): SessionResult {
        val at = pendingCanvasTap ?: return SessionResult.NoCanvasTap(this)
        return when (val result = apply(Edit.AddDeduction(name, hole, at))) {
            is SessionResult.Ok -> result.copy(session = result.session.copy(pendingCanvasTap = null, draft = emptyMap()))
            else -> result
        }
    }

    fun undo(): EditorSession = copy(history = history.undo()).pruned()
    fun redo(): EditorSession = copy(history = history.redo()).pruned()

    /**
     * 図面の [at] をタップした。何も無い所では選択を変えない。
     * 控除モードでは置く場所として覚える。紙面配置の表示中は、隠れている三角形を選ばない。
     */
    fun tap(at: Point): EditorSession {
        val deducting = mode == EditorMode.DEDUCTION
        val hit = if (paperMode && deducting) null else solve(drawing).figureAt(at)
        return copy(selectedFigure = hit ?: selectedFigure, pendingCanvasTap = if (deducting) at else pendingCanvasTap)
    }

    /** モードを替えると、置きかけの場所は捨てる (後で違う所に控除が出ないように)。入力は残す。 */
    fun withMode(next: EditorMode): EditorSession =
        if (next == mode) this else copy(mode = next, pendingCanvasTap = null)

    fun withPaperMode(on: Boolean): EditorSession = copy(paperMode = on)
    fun withDraft(field: String, value: String): EditorSession = copy(draft = draft + (field to value))
    fun clearDraft(): EditorSession = copy(draft = emptyMap())

    /** 消えた物を選んだままにしない。 */
    private fun pruned(): EditorSession = copy(
        selectedFigure = selectedFigure?.takeIf { id -> drawing.figures.any { it.id == id } },
        selectedDeduction = selectedDeduction?.takeIf { id -> drawing.deductions.any { it.id == id } },
    )

    companion object {
        /** 測点ごとの区間から図面を組んだ状態。戻す履歴は空から始まる。 */
        fun fromStationRoad(road: StationRoad): EditorSession = EditorSession(History(road.toDrawing()))

        /** CSV を開いた状態。戻す履歴は空から始まる。 */
        fun fromCsv(csv: String): EditorSession = EditorSession(History(DrawingFile.read(CsvCodec.parse(csv))))
    }
}
