package com.jpaver.trianglelist.label

import com.example.trilib.PointXY

/**
 * 固定規約レイヤが生成した合法候補の集合を受け取り、各アイテムの選択インデックスを返すカートリッジ IF。
 * 外部プロセス (Desktop/CLI) と内蔵 Kotlin (commonMain/wasmJs) を同一境界で差し替える。
 */
fun interface PlacementSolver {
    fun solve(scene: PlacementScene): PlacementResult
}

/**
 * 紙面・縮尺確定後に固定規約レイヤが構築する不変の配置シーン。
 * 外部ソルバーは座標変換や DXF 規約を知らずにこのスナップショットだけを見て選択を行う。
 */
class PlacementScene(
    val schemaVersion: Int = 1,
    val textHeightMm: Double,
    val weights: LabelPlacer.Weights,
    val obstacles: LabelPlacer.Obstacles,
    val items: List<LabelPlacer.Item>,
    val triangles: List<TriangleContext> = emptyList(),
) {
    data class TriangleContext(
        val num: Int,
        val vertices: List<PointXY>,
        val center: PointXY,
        val area: Double,
        val sharedEdges: List<Boolean>,
        val circle: PointXY,
        val circleRadius: Double,
        val circleMovedByUser: Boolean,
        val dims: List<DimContext> = emptyList(),
    )

    data class DimContext(
        val id: String,
        val side: Int,
        val horizontal: Int,
        val vertical: Int,
        val lift: Int,
        val slide: Int,
        val manual: Boolean,
        val textWidth: Double,
    )

    fun toJson(): String {
        val sb = StringBuilder(4096)
        sb.append('{')
        sb.append("\"schemaVersion\":").append(schemaVersion).append(',')
        sb.append("\"textHeightMm\":").append(fmtNum(textHeightMm)).append(',')
        sb.append("\"weights\":")
        appendWeights(sb, weights)
        sb.append(',')
        sb.append("\"obstacles\":")
        appendObstacles(sb, obstacles)
        sb.append(',')
        sb.append("\"triangles\":[")
        triangles.forEachIndexed { idx, tri ->
            if (idx > 0) sb.append(',')
            appendTriangle(sb, tri)
        }
        sb.append("],")
        sb.append("\"items\":[")
        items.forEachIndexed { idx, item ->
            if (idx > 0) sb.append(',')
            appendItem(sb, item)
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun appendTriangle(sb: StringBuilder, tri: TriangleContext) {
        sb.append('{')
        sb.append("\"num\":").append(tri.num).append(',')
        sb.append("\"vertices\":[")
        tri.vertices.forEachIndexed { i, p ->
            if (i > 0) sb.append(',')
            sb.append('[').append(fmtNum(p.x)).append(',').append(fmtNum(p.y)).append(']')
        }
        sb.append("],\"center\":[").append(fmtNum(tri.center.x)).append(',').append(fmtNum(tri.center.y)).append("],")
        sb.append("\"area\":").append(fmtNum(tri.area)).append(',')
        sb.append("\"sharedEdges\":[").append(tri.sharedEdges.joinToString(",")).append("],")
        sb.append("\"circle\":[").append(fmtNum(tri.circle.x)).append(',').append(fmtNum(tri.circle.y)).append("],")
        sb.append("\"circleRadius\":").append(fmtNum(tri.circleRadius)).append(',')
        sb.append("\"circleMovedByUser\":").append(tri.circleMovedByUser).append(',')
        sb.append("\"dims\":[")
        tri.dims.forEachIndexed { i, d ->
            if (i > 0) sb.append(',')
            sb.append("{\"id\":"); appendJsonString(sb, d.id)
            sb.append(",\"side\":").append(d.side)
            sb.append(",\"horizontal\":").append(d.horizontal)
            sb.append(",\"vertical\":").append(d.vertical)
            sb.append(",\"lift\":").append(d.lift)
            sb.append(",\"slide\":").append(d.slide)
            sb.append(",\"manual\":").append(d.manual)
            sb.append(",\"textWidth\":").append(fmtNum(d.textWidth)).append('}')
        }
        sb.append("]}")
    }

    private fun appendWeights(sb: StringBuilder, w: LabelPlacer.Weights) {
        sb.append('{')
        sb.append("\"labelOverlap\":").append(fmtNum(w.labelOverlap)).append(',')
        sb.append("\"circleOverlap\":").append(fmtNum(w.circleOverlap)).append(',')
        sb.append("\"edgeOverlap\":").append(fmtNum(w.edgeOverlap)).append(',')
        sb.append("\"leaderCrossesLine\":").append(fmtNum(w.leaderCrossesLine)).append(',')
        sb.append("\"leaderCrossesLeader\":").append(fmtNum(w.leaderCrossesLeader)).append(',')
        sb.append("\"leaderThroughLabel\":").append(fmtNum(w.leaderThroughLabel)).append(',')
        sb.append("\"perHit\":").append(fmtNum(w.perHit)).append(',')
        sb.append("\"touchRatio\":").append(fmtNum(w.touchRatio)).append(',')
        sb.append("\"splitLeaders\":").append(fmtNum(w.splitLeaders))
        sb.append('}')
    }

    private fun appendObstacles(sb: StringBuilder, o: LabelPlacer.Obstacles) {
        sb.append("{\"segments\":[")
        o.segments.forEachIndexed { i, seg ->
            if (i > 0) sb.append(',')
            appendSegment(sb, seg)
        }
        sb.append("],\"circles\":[")
        o.circles.forEachIndexed { i, (c, r) ->
            if (i > 0) sb.append(',')
            sb.append('[').append(fmtNum(c.x)).append(',').append(fmtNum(c.y)).append(',').append(fmtNum(r)).append(']')
        }
        sb.append("],\"boxes\":[")
        o.boxes.forEachIndexed { i, b ->
            if (i > 0) sb.append(',')
            appendBox(sb, b)
        }
        sb.append("]}")
    }

    private fun appendItem(sb: StringBuilder, item: LabelPlacer.Item) {
        sb.append('{')
        sb.append("\"id\":"); appendJsonString(sb, item.id); sb.append(',')
        sb.append("\"initial\":").append(item.initial).append(',')
        sb.append("\"pairedLeaderId\":")
        if (item.pairedLeaderId == null) sb.append("null") else appendJsonString(sb, item.pairedLeaderId)
        sb.append(",\"ownSegments\":[")
        item.ownSegments.forEachIndexed { i, seg ->
            if (i > 0) sb.append(',')
            appendSegment(sb, seg)
        }
        sb.append("],\"candidates\":[")
        item.candidates.forEachIndexed { ci, cand ->
            if (ci > 0) sb.append(',')
            sb.append("{\"index\":").append(ci).append(",\"boxes\":[")
            cand.boxes.forEachIndexed { bi, box ->
                if (bi > 0) sb.append(',')
                appendBox(sb, box)
            }
            sb.append("],\"leaders\":[")
            cand.leaders.forEachIndexed { li, seg ->
                if (li > 0) sb.append(',')
                appendSegment(sb, seg)
            }
            sb.append("],\"preference\":").append(fmtNum(cand.preference)).append('}')
        }
        sb.append("]}")
    }

    private fun appendSegment(sb: StringBuilder, seg: Pair<PointXY, PointXY>) {
        sb.append('[').append(fmtNum(seg.first.x)).append(',').append(fmtNum(seg.first.y))
            .append(',').append(fmtNum(seg.second.x)).append(',').append(fmtNum(seg.second.y)).append(']')
    }

    private fun appendBox(sb: StringBuilder, box: LabelBox) {
        sb.append('[').append(fmtNum(box.center.x)).append(',').append(fmtNum(box.center.y))
            .append(',').append(fmtNum(box.widthMm)).append(',').append(fmtNum(box.heightMm))
            .append(',').append(fmtNum(box.rotationDeg)).append(']')
    }

    private fun fmtNum(v: Double): String {
        if (!v.isFinite()) return "0.0"
        return v.toString()
    }

    private fun appendJsonString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
    }
}

/**
 * カートリッジが返す候補選択結果。candidateIndex に加え、任意の直接座標・配置指定 (directMoves) も受け取れる。
 */
data class PlacementResult(
    val cartridgeId: String,
    val elapsedMs: Long = 0L,
    val choices: Map<String, Int>,
    val directMoves: Map<String, DirectMove> = emptyMap(),
) {
    data class DirectMove(
        val code: Int? = null,
        val lift: Int? = null,
        val slide: Int? = null,
        val vertical: Int? = null,
        val flip: Boolean = false,
        val circle: PointXY? = null,
        val tip: DoubleArray? = null,
    )

    /**
     * 厳格バリデーション付きで各 item の選択インデックス列へ解決する。
     * 範囲外の候補インデックスは即座に拒否する (サイレントフォールバック禁止)。
     */
    fun resolveChosenIndices(items: List<LabelPlacer.Item>): List<Int> {
        return items.map { item ->
            val idx = choices[item.id] ?: item.initial
            require(idx in item.candidates.indices) {
                "Invalid candidate index $idx for item '${item.id}' (valid: 0..${item.candidates.lastIndex}) from cartridge '$cartridgeId'"
            }
            idx
        }
    }

    companion object {
        fun fromJson(json: String): PlacementResult {
            val root = MiniJsonParser(json).parseObject()
            val cartridgeId = (root["cartridgeId"] as? String)
                ?: (root["solverName"] as? String)
                ?: "unknown"
            val elapsedMs = (root["elapsedMs"] as? Number)?.toLong() ?: 0L
            val rawChoices = root["choices"] ?: root["chosen"]
            require(rawChoices is Map<*, *>) {
                "PlacementResult JSON must contain a 'choices' (or 'chosen') object"
            }
            val choices = LinkedHashMap<String, Int>(rawChoices.size)
            for ((k, v) in rawChoices) {
                val key = k as? String ?: continue
                val num = v as? Number
                    ?: throw IllegalArgumentException("Choice for '$key' must be an integer, got: $v")
                val asDouble = num.toDouble()
                val asInt = num.toInt()
                require(asDouble == asInt.toDouble()) {
                    "Choice for '$key' must be an exact integer, got: $num"
                }
                choices[key] = asInt
            }
            val directMoves = LinkedHashMap<String, DirectMove>()
            val rawDirect = root["directMoves"] ?: root["overrides"]
            if (rawDirect is Map<*, *>) {
                for ((k, v) in rawDirect) {
                    val key = k as? String ?: continue
                    val m = v as? Map<*, *> ?: continue
                    val circleArr = m["circle"] as? List<*>
                    val circlePt = if (circleArr != null && circleArr.size >= 2) {
                        val x = (circleArr[0] as? Number)?.toDouble()
                        val y = (circleArr[1] as? Number)?.toDouble()
                        if (x != null && y != null) PointXY(x, y) else null
                    } else null
                    val tipArr = m["tip"] as? List<*>
                    val tipWeights = if (tipArr != null && tipArr.size >= 3) {
                        val w0 = (tipArr[0] as? Number)?.toDouble()
                        val w1 = (tipArr[1] as? Number)?.toDouble()
                        val w2 = (tipArr[2] as? Number)?.toDouble()
                        if (w0 != null && w1 != null && w2 != null) doubleArrayOf(w0, w1, w2) else null
                    } else null
                    directMoves[key] = DirectMove(
                        code = (m["code"] as? Number)?.toInt(),
                        lift = (m["lift"] as? Number)?.toInt(),
                        slide = (m["slide"] as? Number)?.toInt(),
                        vertical = (m["vertical"] as? Number)?.toInt(),
                        flip = (m["flip"] as? Boolean) ?: false,
                        circle = circlePt,
                        tip = tipWeights,
                    )
                }
            }
            return PlacementResult(cartridgeId = cartridgeId, elapsedMs = elapsedMs, choices = choices, directMoves = directMoves)
        }
    }
}

/** 内蔵の既定カートリッジ (LabelPlacer.solve)。 */
object BuiltinPlacementSolver : PlacementSolver {
    override fun solve(scene: PlacementScene): PlacementResult {
        val chosen = LabelPlacer.solve(scene.items, scene.obstacles, scene.textHeightMm, scene.weights)
        val map = LinkedHashMap<String, Int>(scene.items.size)
        for (i in scene.items.indices) {
            map[scene.items[i].id] = chosen[i]
        }
        return PlacementResult(cartridgeId = "builtin:label-placer", choices = map)
    }
}

object CartridgeRegistry {
    val default: PlacementSolver = BuiltinPlacementSolver

    private val builtins: Map<String, PlacementSolver> = mapOf(
        "builtin" to BuiltinPlacementSolver,
        "default" to BuiltinPlacementSolver,
    )

    fun findBuiltin(name: String): PlacementSolver? = builtins[name.lowercase()]
}

internal class MiniJsonParser(private val src: String) {
    private var pos = 0

    fun parseObject(): Map<String, Any?> {
        skipWs()
        expect('{')
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (peek() == '}') {
            pos++
            return map
        }
        while (true) {
            skipWs()
            val key = parseString()
            skipWs()
            expect(':')
            skipWs()
            val value = parseValue()
            map[key] = value
            skipWs()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw IllegalArgumentException("Expected ',' or '}' at pos $pos")
            }
        }
    }

    private fun parseValue(): Any? {
        skipWs()
        return when (val ch = peek()) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> { consumeLiteral("true"); true }
            'f' -> { consumeLiteral("false"); false }
            'n' -> { consumeLiteral("null"); null }
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected char '$ch' at pos $pos")
        }
    }

    private fun parseArray(): List<Any?> {
        expect('[')
        val list = ArrayList<Any?>()
        skipWs()
        if (peek() == ']') {
            pos++
            return list
        }
        while (true) {
            skipWs()
            list += parseValue()
            skipWs()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> throw IllegalArgumentException("Expected ',' or ']' at pos $pos")
            }
        }
    }

    private fun parseString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < src.length) {
            val ch = src[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= src.length) throw IllegalArgumentException("Unterminated escape at pos $pos")
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            require(pos + 4 <= src.length) { "Invalid unicode escape at pos $pos" }
                            val code = src.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Invalid escape '\\$esc' at pos $pos")
                    }
                }
                else -> sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseNumber(): Number {
        val start = pos
        if (src[pos] == '-') pos++
        while (pos < src.length && src[pos] in '0'..'9') pos++
        var isFloat = false
        if (pos < src.length && src[pos] == '.') {
            isFloat = true
            pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
        }
        if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
        }
        val token = src.substring(start, pos)
        return if (isFloat) token.toDouble() else token.toLong()
    }

    private fun consumeLiteral(lit: String) {
        require(src.startsWith(lit, pos)) { "Expected '$lit' at pos $pos" }
        pos += lit.length
    }

    private fun skipWs() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    private fun peek(): Char {
        if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
        return src[pos]
    }

    private fun expect(ch: Char) {
        if (peek() != ch) throw IllegalArgumentException("Expected '$ch' at pos $pos, got '${peek()}'")
        pos++
    }
}
