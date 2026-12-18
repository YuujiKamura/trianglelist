package com.jpaver.trianglelist.datamanager

import kotlin.test.Test
import kotlin.test.assertEquals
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
}
