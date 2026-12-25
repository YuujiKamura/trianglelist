package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.share.appendJsonString

/*
 * 文字列と数値だけで [EditorSession] を動かす口 (Web の JS 境界用)。状態の移り方は EditorSession のまま。
 *
 * セッションはメモリに持ち、id で指す。使い終わったら [EditorSessionBridge.close]。
 * どの操作も {"ok":…,"error":…,"message":…,"state":…} を返す。
 * 座標は図面の座標 (実寸・上が正)。画面の座標からの変換は呼ぶ側で行う。
 */
object EditorSessionBridge {
    private val sessions = mutableMapOf<Int, EditorSession>()
    private var lastId = 0

    /** [csv] が空なら新しい図面。 */
    fun create(csv: String): String {
        val session = try {
            if (csv.isBlank()) EditorSession() else EditorSession.fromCsv(csv)
        } catch (e: Exception) {
            return reply("BadCsv", e.message)
        }
        return register(session)
    }

    /**
     * 測点の区間からセッションを作る。[spans] は起点から順に 1 行 1 区間で、
     * `測点名,延長,左起点幅,左終点幅[,右起点幅,右終点幅[,寄せ]]` ([StationSpan])。空行は飛ばす。
     */
    fun createFromStationSpans(spans: String): String {
        val session = try {
            EditorSession.fromStationRoad(StationRoad(spans.lines().filter { it.isNotBlank() }.map(::parseSpan)))
        } catch (e: IllegalArgumentException) {
            return reply("BadSpans", e.message)
        }
        if (session.drawing.figures.isEmpty()) return reply("BadSpans", "区間がありません")
        return register(session)
    }

    private fun parseSpan(line: String): StationSpan {
        val cells = line.split(',').map { it.trim() }
        require(cells.size == 4 || cells.size == 6 || cells.size == 7) { "列の数は 4, 6, 7: $line" }
        fun number(i: Int): Float = cells[i].toFloat().also { require(it.isFinite()) { "数値が不正: $line" } }
        val span = StationSpan(cells[0], number(1), number(2), number(3))
        if (cells.size == 4) return span
        return span.copy(rightStart = number(4), rightEnd = number(5), align = if (cells.size == 7) cells[6].toInt() else span.align)
    }

    private fun register(session: EditorSession): String {
        val id = ++lastId
        sessions[id] = session
        return reply(id = id)
    }

    fun close(id: Int) {
        sessions.remove(id)
    }

    fun stateJson(id: Int): String = if (id in sessions) reply(id = id) else reply("NoSession")

    fun toggleMode(id: Int): String = change(id) {
        it.withMode(if (it.mode == EditorMode.FIGURE) EditorMode.DEDUCTION else EditorMode.FIGURE)
    }

    fun setDraft(id: Int, field: String, value: String): String = change(id) { it.withDraft(field, value) }

    fun tapCanvas(id: Int, x: Double, y: Double): String =
        if (!x.isFinite() || !y.isFinite()) reply(Refusal.BadSize.name, id = id) else change(id) { it.tap(Point(x, y)) }

    /** [height] が 0 より大きければ角 (幅 [width])、そうでなければ直径 [width] の円。 */
    fun addDeduction(id: Int, name: String, width: Float, height: Float): String {
        val session = sessions[id] ?: return reply("NoSession")
        val hole = if (height > 0f) Hole.Box(width, height) else Hole.Circle(width)
        return when (val result = session.addDeduction(name, hole)) {
            is SessionResult.Ok -> {
                sessions[id] = result.session
                reply(id = id, outside = result.outside)
            }
            is SessionResult.Refused -> reply(result.reason.name, id = id)
            is SessionResult.NoCanvasTap -> reply("NoCanvasTap", result.message, id)
        }
    }

    fun undo(id: Int): String = change(id) { it.undo() }
    fun redo(id: Int): String = change(id) { it.redo() }

    private fun change(id: Int, next: (EditorSession) -> EditorSession): String {
        sessions[id] = next(sessions[id] ?: return reply("NoSession"))
        return reply(id = id)
    }

    private fun reply(error: String? = null, message: String? = null, id: Int? = null, outside: List<ItemId> = emptyList()): String =
        buildString {
            append("{\"ok\":").append(error == null)
            append(",\"error\":").appendNullable(error)
            append(",\"message\":").appendNullable(message)
            append(",\"state\":")
            val session = sessions[id]
            if (session == null) append("null") else appendState(id!!, session, outside)
            append('}')
        }

    private fun StringBuilder.appendNullable(value: String?) {
        if (value == null) append("null") else appendJsonString(value)
    }

    private fun StringBuilder.appendState(id: Int, s: EditorSession, outside: List<ItemId>) {
        append("{\"id\":").append(id)
        append(",\"mode\":\"").append(s.mode.name).append('"')
        append(",\"canUndo\":").append(s.canUndo)
        append(",\"canRedo\":").append(s.canRedo)
        append(",\"paperMode\":").append(s.paperMode)
        append(",\"selectedFigure\":").append(s.selectedFigure?.value)
        append(",\"selectedDeduction\":").append(s.selectedDeduction?.value)
        append(",\"pendingCanvasTap\":")
        val tap = s.pendingCanvasTap
        if (tap == null) append("null") else append("{\"x\":").append(tap.x).append(",\"y\":").append(tap.y).append('}')
        append(",\"draft\":{")
        s.draft.entries.forEachIndexed { i, (field, value) ->
            if (i > 0) append(',')
            appendJsonString(field)
            append(':')
            appendJsonString(value)
        }
        append('}')
        append(",\"figureCount\":").append(s.drawing.figures.size)
        append(",\"deductionCount\":").append(s.drawing.deductions.size)
        append(",\"outside\":[").append(outside.joinToString(",") { it.value.toString() }).append(']')
        val area = s.solved().area
        append(",\"area\":").append(if (area.isFinite()) area else null)
        append(",\"csv\":")
        appendJsonString(s.toCsv())
        append('}')
    }
}
