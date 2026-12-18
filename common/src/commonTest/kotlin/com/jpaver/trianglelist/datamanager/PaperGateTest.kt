package com.jpaver.trianglelist.datamanager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

/**
 * 紙面出力の関門。関門で決めた設定 (開始番号・逆順・文字サイズ・1枚に1区間か) と、
 * その時の図面の鍵を覚え、図面が変わっていない間は形式を変えても同じ設定で書き出す。
 */
class PaperGateTest {
    private val free = PaperGateParams(startNumber = 1, reverse = false, textSizeMm = null, singleBandPerSheet = true)
    private val pass = free.copy(singleBandPerSheet = false)

    /** 図面の中身 [model] と設定から鍵を作る (アプリでは DrawingSnapshot.paperKey)。 */
    private fun keyOf(model: String) = { p: PaperGateParams -> "$model|$p" }

    @Test
    fun beforePassing_nothingIsHeld() {
        assertNull(PaperGate().current(keyOf("A")))
    }

    @Test
    fun afterPassing_sameDrawingReturnsTheGateSettings() {
        val gate = PaperGate()
        gate.pass(free, keyOf("A")(free))
        assertEquals(free, gate.current(keyOf("A")))
    }

    @Test
    fun editingTheDrawing_requiresPassingAgain() {
        val gate = PaperGate()
        gate.pass(free, keyOf("A")(free))
        assertNull(gate.current(keyOf("B")))
        // 元に戻せば (同じ鍵なら) 通ったまま
        assertEquals(free, gate.current(keyOf("A")))
    }

    @Test
    fun passingAgain_replacesTheSettings() {
        val gate = PaperGate()
        gate.pass(free, keyOf("A")(free))
        gate.pass(pass, keyOf("A")(pass))
        assertEquals(pass, gate.current(keyOf("A")))
    }

    @Test
    fun close_forgetsTheGate() {
        val gate = PaperGate()
        gate.pass(free, keyOf("A")(free))
        gate.close()
        assertNull(gate.current(keyOf("A")))
    }

    /**
     * 図面を直して関門を通り直す時も、紙面の文字 mm は前に決めた値を使う。
     * 関門のあと画面の文字サイズを紙面に合わせるので、画面から mm を求め直すと縮尺の違う路線で文字が変わる。
     */
    @Test
    fun editingTheDrawing_keepsTheDecidedTextSize() {
        val gate = PaperGate()
        val decided = free.copy(textSizeMm = 2.5f)
        gate.pass(decided, keyOf("A")(decided))
        assertNull(gate.current(keyOf("B")))
        assertEquals(2.5f, gate.decidedTextSizeMm)
    }

    @Test
    fun close_forgetsTheDecidedTextSize() {
        val gate = PaperGate()
        val decided = free.copy(textSizeMm = 2.5f)
        gate.pass(decided, keyOf("A")(decided))
        gate.close()
        assertNull(gate.decidedTextSizeMm)
    }

    /**
     * 開始番号は番号丸の数字だけを変え、紙面 (配置・割り付け) は変えない。開始番号だけを変えた時は
     * 関門を通ったまま新しい番号を持つ (無料版に比較を出し直さない)。アプリの鍵は開始番号を含まない。
     */
    @Test
    fun changingOnlyTheStartNumber_keepsTheGatePassed() {
        val gate = PaperGate()
        val key = { p: PaperGateParams -> "A|${p.copy(startNumber = 0)}" }
        gate.pass(free, key(free))
        gate.renumber(7)
        assertEquals(free.copy(startNumber = 7), gate.current(key))
    }

    @Test
    fun renumber_beforePassing_doesNothing() {
        val gate = PaperGate()
        gate.renumber(7)
        assertNull(gate.current(keyOf("A")))
    }

    @Test
    fun sameLayout_ignoresOnlyTheStartNumber() {
        assertTrue(free.sameLayout(free.copy(startNumber = 9)))
        assertFalse(free.sameLayout(pass))
        assertFalse(free.sameLayout(free.copy(reverse = true)))
        assertFalse(free.sameLayout(free.copy(textSizeMm = 2.5f)))
    }
}
