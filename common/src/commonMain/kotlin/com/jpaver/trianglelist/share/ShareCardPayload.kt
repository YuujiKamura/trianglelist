package com.jpaver.trianglelist.share

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class ShareCardTriangle(
    val no: Int,
    val a: Double,
    val b: Double,
    val c: Double,
    val area: Double,
    val pts: List<List<Double>>,
)

data class ShareCardPayload(
    val v: Int = 1,
    val anon: Boolean,
    val title: String,
    val date: String,
    val area: Double,
    val count: Int,
    val tris: List<ShareCardTriangle>,
) {
    fun sanitized(): ShareCardPayload = if (anon && title.isNotEmpty()) copy(title = "") else this

    fun toJson(): String {
        require(v == 1 && count >= 0)
        return buildString {
            append("{\"v\":").append(v).append(",\"anon\":").append(anon)
            append(",\"title\":")
            appendJsonString(sanitized().title)
            append(",\"date\":")
            appendJsonString(date)
            append(",\"area\":").append(finite(area))
            append(",\"count\":").append(count).append(",\"tris\":[")
            tris.forEachIndexed { index, tri ->
                if (index > 0) append(',')
                require(tri.pts.size == 3 && tri.pts.all { it.size == 2 })
                append("{\"no\":").append(tri.no)
                append(",\"a\":").append(finite(tri.a))
                append(",\"b\":").append(finite(tri.b))
                append(",\"c\":").append(finite(tri.c))
                append(",\"area\":").append(finite(tri.area))
                append(",\"pts\":[")
                tri.pts.forEachIndexed { pointIndex, point ->
                    if (pointIndex > 0) append(',')
                    append('[').append(finite(point[0])).append(',').append(finite(point[1])).append(']')
                }
                append("]}")
            }
            append("]}")
        }
    }

    companion object {
        fun fromJson(json: String): ShareCardPayload? = runCatching {
            val root = ShareJsonReader(json).read().objectValue()
            val version = root["v"].intValue()
            val count = root["count"].intValue()
            require(version == 1 && count >= 0)
            ShareCardPayload(
                v = version,
                anon = root["anon"] as Boolean,
                title = root["title"] as String,
                date = root["date"] as String,
                area = root["area"].doubleValue(),
                count = count,
                tris = (root["tris"] as List<*>).map {
                    val tri = it.objectValue()
                    val points = (tri["pts"] as List<*>).map { item ->
                        val point = item as List<*>
                        require(point.size == 2)
                        point.map { coordinate -> coordinate.doubleValue() }
                    }
                    require(points.size == 3)
                    ShareCardTriangle(
                        tri["no"].intValue(),
                        tri["a"].doubleValue(),
                        tri["b"].doubleValue(),
                        tri["c"].doubleValue(),
                        tri["area"].doubleValue(),
                        points,
                    )
                },
            ).sanitized()
        }.getOrNull()
    }
}

@OptIn(ExperimentalEncodingApi::class)
fun encodeFragment(payload: ShareCardPayload): String =
    Base64.UrlSafe.encode(payload.toJson().encodeToByteArray()).trimEnd('=')

private val fragmentAlphabet = Regex("[A-Za-z0-9_-]+")

@OptIn(ExperimentalEncodingApi::class)
fun decodeFragment(fragment: String): ShareCardPayload? = runCatching {
    val raw = fragment.removePrefix("#")
    if (!fragmentAlphabet.matches(raw) || raw.length % 4 == 1) return null
    val padded = raw + "=".repeat((4 - raw.length % 4) % 4)
    val json = Base64.UrlSafe.decode(padded).decodeToString(throwOnInvalidSequence = true)
    ShareCardPayload.fromJson(json)
}.getOrNull()

private fun finite(value: Double): Double = value.also { require(it.isFinite()) }

private fun Any?.objectValue(): Map<*, *> = this as Map<*, *>

private fun Any?.intValue(): Int {
    val value = this as Long
    require(value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
    return value.toInt()
}

private fun Any?.doubleValue(): Double = finite((this as Number).toDouble())

internal fun StringBuilder.appendJsonString(value: String) {
    append('"')
    for (char in value) {
        when (char) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000c' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            in '\u0000'..'\u001f', in '\ud800'..'\udfff' -> append("\\u").append(char.code.toString(16).padStart(4, '0'))
            else -> append(char)
        }
    }
    append('"')
}

private val jsonNumber = Regex("""-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?""")

/** Reads a complete JSON document with bounded nesting for externally supplied fragments. */
private class ShareJsonReader(private val json: String) {
    private var index = 0

    fun read(): Any? {
        val value = readValue(0)
        skipWhitespace()
        require(index == json.length)
        return value
    }

    private fun readValue(depth: Int): Any? {
        require(depth <= 12)
        skipWhitespace()
        return when (json.getOrNull(index)) {
            '{' -> readObject(depth)
            '[' -> readArray(depth)
            '"' -> readString()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            '-', in '0'..'9' -> readNumber()
            else -> throw IllegalArgumentException("Expected JSON value at $index")
        }
    }

    private fun readObject(depth: Int): Map<String, Any?> = buildMap {
        expect('{')
        if (consume('}')) return@buildMap
        do {
            skipWhitespace()
            val key = readString()
            require(!containsKey(key))
            expect(':')
            put(key, readValue(depth + 1))
        } while (consume(','))
        expect('}')
    }

    private fun readArray(depth: Int): List<Any?> = buildList {
        expect('[')
        if (consume(']')) return@buildList
        do {
            add(readValue(depth + 1))
        } while (consume(','))
        expect(']')
    }

    private fun readString(): String = buildString {
        expect('"')
        while (index < json.length) {
            when (val char = json[index++]) {
                '"' -> return@buildString
                '\\' -> append(readEscape())
                else -> {
                    require(char >= ' ')
                    append(char)
                }
            }
        }
        throw IllegalArgumentException("Unterminated JSON string")
    }

    private fun readEscape(): Char = when (val char = json[index++]) {
        '"', '\\', '/' -> char
        'b' -> '\b'
        'f' -> '\u000c'
        'n' -> '\n'
        'r' -> '\r'
        't' -> '\t'
        'u' -> {
            val hex = json.substring(index, index + 4)
            require(hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
            index += 4
            hex.toInt(16).toChar()
        }
        else -> throw IllegalArgumentException("Invalid JSON escape")
    }

    private fun readNumber(): Number {
        val token = requireNotNull(jsonNumber.matchAt(json, index)).value
        index += token.length
        return token.toLongOrNull() ?: token.toDouble()
    }

    private fun literal(word: String, value: Any?): Any? {
        require(json.startsWith(word, index))
        index += word.length
        return value
    }

    private fun expect(char: Char) {
        require(consume(char)) { "Expected '$char' at $index" }
    }

    private fun consume(char: Char): Boolean {
        skipWhitespace()
        if (json.getOrNull(index) != char) return false
        index++
        return true
    }

    private fun skipWhitespace() {
        while (index < json.length && json[index] in " \r\n\t") index++
    }
}
