package com.jpaver.trianglelist.datamanager

/**
 * CSV・DXF・SFC は CP932 で書く (ADR 0008)。CP932 に無い字はそのまま書くと「?」になって元の字が分からなくなるので、
 * 書く直前にここを通す。Android・desktop・web のどれも同じ規則で書く。
 */
object Cp932Text {
    /** 見た目が同じで CP932 にある字。端末や web の入力では左の字が普通に出る。 */
    private val SAME_LOOK = mapOf(
        '\u301C' to '\uFF5E', // 〜 → ～
        '\u2212' to '\uFF0D', // − → －
        '\u2014' to '\u2015', // — → ―
        '\u2013' to '-', // –
        '\u2011' to '\u2010', // 改行しないハイフン
        '\u2016' to '\u2225', // ‖ → ∥
        '\u00B7' to '\u30FB', // · → ・
        '\u2022' to '\u30FB', // • → ・
        '\u00A5' to '\uFFE5', // ¥ → ￥
        '\u00A2' to '\uFFE0', // ¢ → ￠
        '\u00A3' to '\uFFE1', // £ → ￡
        '\u00AC' to '\uFFE2', // ¬ → ￢
        '\u00A0' to ' ', // 改行しない空白
    )

    /** 見た目は少し違うが、図面で同じ意味に読める書き方。元に戻せないので CSV には使わない。 */
    private val SAME_MEANING = listOf("m²" to "㎡", "²" to "2", "³" to "3", "𠮷" to "吉")

    private const val ESCAPE = "&#x"
    private val ESCAPED = Regex("&#x([0-9A-F]{1,6});")

    private val writable: BooleanArray by lazy { cp932Writable() }

    private fun isWritable(c: Char) = c.code < 0x80 || writable[c.code]

    /**
     * CSV に書く形。同じ見た目の字が無い字は「&#xE9;」の形で残し、[fromCsv] で元の字に戻す。
     * 文字コードも列も変わらないので、古い版でも開ける (その字だけ符号のまま見え、保存し直しても失われない)。
     */
    fun forCsv(text: String): String =
        if (ESCAPE !in text && text.all(::isWritable)) text
        else convert(text.replace(ESCAPE, "&#x26;#x")) { ESCAPE + it.toString(16).uppercase() + ";" }

    /** [forCsv] で書いた CSV を元の字に戻す。 */
    fun fromCsv(text: String): String =
        if (ESCAPE !in text) text
        else ESCAPED.replace(text) { found ->
            val code = found.groupValues[1].toInt(16)
            if (code <= 0x10FFFF) charsOf(code) else found.value
        }

    /** DXF・SFC に書く形。図面で読める書き方が無い字 ([unwritable]) は ? になる。 */
    fun forDrawing(text: String): String =
        if (text.all(::isWritable)) text
        else convert(SAME_MEANING.fold(text) { t, (from, to) -> t.replace(from, to) }) { "?" }

    /** DXF・SFC で ? になる字 (重複なし)。空でなければ利用者に知らせる。 */
    fun unwritable(text: String): String {
        if (text.all(::isWritable)) return ""
        val found = linkedSetOf<Int>()
        convert(SAME_MEANING.fold(text) { t, (from, to) -> t.replace(from, to) }) { found += it; "" }
        return found.joinToString("", transform = ::charsOf)
    }

    private fun convert(text: String, other: (Int) -> String): String = buildString(text.length) {
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            val look = SAME_LOOK[c] ?: c
            when {
                isWritable(look) -> append(look)
                c.isHighSurrogate() && i < text.length && text[i].isLowSurrogate() ->
                    append(other(0x10000 + ((c.code - 0xD800) shl 10) + (text[i++].code - 0xDC00)))
                else -> append(other(c.code))
            }
        }
    }

    private fun charsOf(code: Int): String =
        if (code < 0x10000) code.toChar().toString()
        else charArrayOf((0xD800 + ((code - 0x10000) shr 10)).toChar(), (0xDC00 + ((code - 0x10000) and 0x3FF)).toChar()).concatToString()
}

/** 添字の文字 (UTF-16) を、この環境の CP932 の書き出しが ? にせず書けるか。 */
internal expect fun cp932Writable(): BooleanArray
