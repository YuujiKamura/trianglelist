package com.jpaver.trianglelist.datamanager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** CP932 で書くファイルの字。JVM と wasm の両方で同じ結果になること。 */
class Cp932TextTest {
    private val sameLook = mapOf("〜" to "～", "\u2212" to "－", "\u2014" to "―", "\u2013" to "-", "\u00A5" to "￥", "\u00A0" to " ")
    private val sameMeaning = mapOf("m²" to "㎡", "²" to "2", "m³" to "m3", "𠮷" to "吉")
    private val none = listOf("é", "한", "😀", "\u3099", "\uD842")
    private val writable = listOf("A", "①", "㎡", "髙", "﨑", "㈱", "～", "－", "ｱ", "\\", "'", "&", "&#", "表")
    private val literal = listOf("&#xE9;", "&#x26;#xE9;", "&#x")

    /** 名前の中の位置 (前・中・後) と、隣り合う字の組合せ。 */
    private val all = writable + sameLook.keys + sameMeaning.keys + none + literal
    private val names = all.flatMap { a -> all.flatMap { b -> listOf("$a$b", "区${a}間$b", "$a 1$b 線") } }

    @Test
    fun namesComeBackFromCsv() {
        for (name in names) {
            val saved = Cp932Text.forCsv(name)
            // 見た目が同じ字は置き換わったままになる。隣の字が普通の字だけなら、ほかは元のまま戻る
            val expected = sameLook.entries.fold(name) { t, (from, to) -> t.replace(from, to) }
            assertEquals(expected, Cp932Text.fromCsv(saved), "保存した形: $saved")
            assertEquals("", Cp932Text.unwritable(saved), saved)
            assertTrue(',' !in saved && '\n' !in saved)
        }
    }

    @Test
    fun drawingsUseCharactersThatReadTheSame() {
        for ((from, to) in sameLook + sameMeaning) {
            assertEquals("区${to}線", Cp932Text.forDrawing("区${from}線"))
            assertEquals("", Cp932Text.unwritable("区${from}線"))
        }
        for (name in names) assertEquals("", Cp932Text.unwritable(Cp932Text.forDrawing(name)), name)
    }

    @Test
    fun charactersThatCannotBeDrawnAreReportedOnce() {
        for (c in none) {
            assertEquals("区?線?", Cp932Text.forDrawing("区${c}線$c"))
            assertEquals(c, Cp932Text.unwritable("区${c}〜²線$c"))
        }
    }

    @Test
    fun writableTextIsNotTouched() {
        for (c in writable) {
            assertEquals(c, Cp932Text.forCsv(c))
            assertEquals(c, Cp932Text.fromCsv(c))
            assertEquals(c, Cp932Text.forDrawing(c))
        }
    }
}
