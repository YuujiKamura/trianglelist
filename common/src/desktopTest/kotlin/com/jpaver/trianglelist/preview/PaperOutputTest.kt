package com.jpaver.trianglelist.preview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 図面出力ダイアログのボタンが押せる条件。 */
class PaperOutputTest {
    @Test
    fun view_needsExactlyOneOpenableFormat() {
        for (f in PaperOutput.formats) assertEquals(f in PaperOutput.viewable, PaperOutput.canView(setOf(f)), f)
        assertFalse(PaperOutput.canView(emptySet()))
        assertFalse(PaperOutput.canView(setOf("DXF", "PDF")))
    }

    @Test
    fun shareAndSave_needAtLeastOneFormat() {
        assertFalse(PaperOutput.canShare(emptySet()))
        assertFalse(PaperOutput.canSave(emptySet()))
        assertTrue(PaperOutput.canShare(setOf("DXF", "CSV")))
        assertTrue(PaperOutput.canSave(setOf("SFC")))
    }
}
