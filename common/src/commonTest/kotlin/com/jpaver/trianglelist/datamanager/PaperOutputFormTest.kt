package com.jpaver.trianglelist.datamanager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 図面出力ダイアログの入力 (開始番号・逆順・図面名・寸法文字) を 1 枚にまとめた値
 * (2026-12-18 ユーザー「図面出力時のインプットフォーム群も、一覧にまとめたい」)。
 */
class PaperOutputFormTest {
    private val form = PaperOutputForm(
        startNumber = "1", reverse = false,
        project = "工事", route = "路線", contractor = "業者", number = "1/1",
        textSizeMm = null,
    )

    @Test
    fun startNumber_mustBeAPositiveNumber() {
        assertEquals(1, form.startNumberOrNull())
        assertEquals(12, form.copy(startNumber = " 12 ").startNumberOrNull())
        for (bad in listOf("", "0", "-3", "abc", "1.5")) {
            assertNull(form.copy(startNumber = bad).startNumberOrNull(), bad)
        }
    }

    @Test
    fun params_carryTheFormValues() {
        val p = form.copy(startNumber = "5", reverse = true, textSizeMm = 2.5f).params(singleBandPerSheet = true)
        assertEquals(PaperGateParams(5, true, 2.5f, singleBandPerSheet = true), p)
    }

    @Test
    fun params_areMissingWhileTheStartNumberIsInvalid() {
        assertNull(form.copy(startNumber = "").params(singleBandPerSheet = false))
    }

    /** 文字サイズの選択肢: 自動 (null) と、書き出しの下限 1.8 mm から用紙向けの段。重複なく小さい順。 */
    @Test
    fun textSizeChoices_startWithAutoThenAscendingFromTheMinimum() {
        val choices = PaperOutputForm.textSizeChoices
        assertNull(choices.first())
        val sizes = choices.drop(1).map { it!! }
        assertEquals(DrawingConventions().minimumDimensionTextMm, sizes.first())
        assertEquals(sizes.sorted(), sizes)
        assertEquals(sizes.distinct(), sizes)
        assertTrue(2.5f in sizes && 3.5f in sizes)
    }

    /** A+/A- は CAD 製図基準の段を 1 つずつ動き、段に無い値は隣の段へ寄り、両端で止まる。 */
    @Test
    fun stepTextSizeMm_walksTheStandardSizes() {
        val ladder = listOf(1.8f, 2.5f, 3.5f, 5f, 7f, 10f, 14f, 20f)
        assertEquals(ladder, PaperOutputForm.textSizeChoices.filterNotNull())
        for (i in ladder.indices) {
            assertEquals(ladder.getOrNull(i + 1), PaperOutputForm.stepTextSizeMm(ladder[i], increase = true))
            assertEquals(ladder.getOrNull(i - 1), PaperOutputForm.stepTextSizeMm(ladder[i], increase = false))
        }
        for ((low, high) in ladder.zipWithNext()) {
            val between = (low + high) / 2
            assertEquals(high, PaperOutputForm.stepTextSizeMm(between, increase = true))
            assertEquals(low, PaperOutputForm.stepTextSizeMm(between, increase = false))
        }
        assertEquals(1.8f, PaperOutputForm.stepTextSizeMm(0.5f, increase = true))
        assertNull(PaperOutputForm.stepTextSizeMm(0.5f, increase = false))
        assertEquals(20f, PaperOutputForm.stepTextSizeMm(30f, increase = false))
        assertNull(PaperOutputForm.stepTextSizeMm(30f, increase = true))
    }

    /** 自動で多段にする時に詳細帯で試す文字高も CAD 製図基準の段だけを使う。大きい順、通常の文字高より大きいものだけ。 */
    @Test
    fun detailBandTextSizes_areStandardSizes() {
        val c = DrawingConventions()
        assertEquals(listOf(3.5f, 2.5f), c.detailBandTextSizesMm(1.8f))
        assertEquals(listOf(3.5f), c.detailBandTextSizesMm(2.5f))
        assertEquals(emptyList(), c.detailBandTextSizesMm(3.5f))
        assertEquals(emptyList(), c.copy(preferredDetailBandTextMm = null).detailBandTextSizesMm(1.8f))
    }

    /** 選択肢にない値 (CSV で指定した 3.0 mm など) を持つ図面は、その値も選べるようにする。 */
    @Test
    fun textSizeChoices_includeTheCurrentValue() {
        val sizes = PaperOutputForm.textSizeChoicesWith(3.0f).drop(1).map { it!! }
        assertTrue(3.0f in sizes)
        assertEquals(sizes.sorted(), sizes)
        assertEquals(PaperOutputForm.textSizeChoices, PaperOutputForm.textSizeChoicesWith(null))
        assertEquals(PaperOutputForm.textSizeChoices, PaperOutputForm.textSizeChoicesWith(2.5f))
    }

    @Test
    fun scaleChoices_andRangeClamp() {
        val choices = PaperOutputForm.scaleChoices
        assertNull(choices.first())
        assertEquals(PaperLayoutPlanner.STANDARD_SCALES, choices.drop(1).map { it!! })
        val conv = DrawingConventions(scaleMinDen = 200.0, scaleMaxDen = 100.0)
        assertEquals(100.0, conv.effectiveScaleMinDen())
        assertEquals(200.0, conv.effectiveScaleMaxDen())
        val p = form.copy(scaleMinDen = 100.0, scaleMaxDen = 250.0).params(singleBandPerSheet = false)
        assertEquals(100.0, p?.scaleMinDen)
        assertEquals(250.0, p?.scaleMaxDen)
    }
}
