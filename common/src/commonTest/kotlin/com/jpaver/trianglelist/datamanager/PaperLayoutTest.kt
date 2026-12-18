package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelArrangePolicy
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 紙面のレイアウト (縮尺・紙面の文字サイズ・配置・割り付け・各ページ) を 1 回だけ計算して保持する
 * (2026-12-18 ユーザー「dxfプレビューの度にレイアウト生成が走っているが、内部保持されるべき」)。
 * 課金の比較・保存・共有・閲覧は保持した結果を使い、図面が変わった時だけ計算し直す。
 */
class PaperLayoutTest {

    private val NL = 10.toChar().toString()

    @AfterTest
    fun restore() {
        LabelArrangePolicy.enabled = true
    }

    private fun chain(n: Int = 12): TriangleList = CsvCodec.build(
        CsvCodec.parse(
            buildString {
                val diagonal = kotlin.math.hypot(1.0, 3.0).toFloat()
                append("1,1.0,3.0,$diagonal,-1,-1").append(NL)
                for (i in 2..n) {
                    if (i % 2 == 0) append("$i,$diagonal,1.0,3.0,${i - 1},2").append(NL)
                    else append("$i,1.0,3.0,$diagonal,${i - 1},1").append(NL)
                }
            },
        ),
    )

    private fun writerOf(list: TriangleList, deductions: DeductionList = DeductionList()) =
        DxfFileWriter(list.clone()).apply {
            drawingLength = list.measureMostLongLine()
            dedlist_ = deductions.clone()
            setNames("", "", "", "1")
            setStartNumber(1)
        }

    @Test
    fun `同じ図面なら1回しか計算しない`() {
        val store = PaperLayoutStore()
        var computed = 0
        fun layout(key: String) = store.get(key) { computed++; PaperLayout.compute(key, writerOf(chain())) }

        val first = layout("a")
        val again = layout("a")
        assertEquals(1, computed, "同じ鍵で計算し直した")
        assertTrue(first === again, "保持した結果を返していない")

        layout("b")
        assertEquals(2, computed, "鍵が変わったのに計算し直していない")
        layout("a")
        assertEquals(2, computed, "無料版とパス版を行き来すると計算し直す")
        layout("c")
        layout("a")
        assertEquals(3, computed, "直近に使った結果を捨てた")
        layout("b")
        assertEquals(4, computed, "直近 2 件より古い結果を保持し続けている")
    }

    /** 保持の件数を 0 にすると毎回計算する (保持なしの重い書き出しを確かめるテスト用)。 */
    @Test
    fun `保持の件数を0にすると毎回計算する`() {
        val store = PaperLayoutStore()
        store.capacity = 0
        var computed = 0
        fun layout(key: String) = store.get(key) { computed++; PaperLayout.compute(key, writerOf(chain())) }
        layout("a")
        layout("a")
        assertEquals(2, computed)
        store.capacity = 2
        layout("a")
        layout("a")
        assertEquals(3, computed, "件数を戻したのに保持しない")
    }

    @Test
    fun `鍵は自動の配置では変わらず、辺長と手で動かした配置で変わる`() {
        val list = chain()
        val base = PaperLayout.keyOf(list, DeductionList(), "p")

        list.arrangeLabelsForDrawing(0.25f)
        assertEquals(base, PaperLayout.keyOf(list, DeductionList(), "p"), "自動の配置で鍵が変わった")

        assertNotEquals(base, PaperLayout.keyOf(list, DeductionList(), "q"), "条件が変わっても鍵が同じ")

        val moved = chain().also {
            it.getBy(3).dimHorizontal.b = com.jpaver.trianglelist.label.DimensionLayout.OUTERRIGHT
            it.getBy(3).dim.flag[1].isMovedByUser = true
        }
        assertNotEquals(base, PaperLayout.keyOf(moved, DeductionList(), "p"), "手で動かした配置で鍵が変わらない")

        val longer = CsvCodec.build(CsvCodec.parse("1,1.0,3.2,3.3,-1,-1"))
        val shorter = CsvCodec.build(CsvCodec.parse("1,1.0,3.0,3.3,-1,-1"))
        assertNotEquals(
            PaperLayout.keyOf(longer, DeductionList(), "p"),
            PaperLayout.keyOf(shorter, DeductionList(), "p"),
            "辺長が変わっても鍵が同じ",
        )
    }

    @Test
    fun `保持したDXFは書き出しと同じ`() {
        val layout = PaperLayout.compute("k", writerOf(chain()))
        val direct = StringBuilder()
        writerOf(chain()).apply { writer = direct }.save()

        assertEquals(direct.toString(), layout.dxf)
        assertTrue(layout.sheets.isNotEmpty(), "ページが保持されていない")
        assertTrue(layout.textSize > 0f, "紙面の文字サイズが保持されていない")
    }

    @Test
    fun `配置は図面の番号ごとに保持され、図面に写しても書き出しは変わらない`() {
        val list = chain()
        val layout = PaperLayout.compute("k", writerOf(list))
        assertEquals((1..list.size()).toSet(), layout.placements.keys, "番号ごとの配置がそろっていない")

        val standard = chain().also { com.jpaver.trianglelist.label.LabelArrangeReset.reset(it) }
        assertTrue(
            (1..list.size()).any { layout.placements.getValue(it) != LabelPlacement.of(standard.getBy(it)) },
            "保持した配置が既定のままで、書き出しの配置を写していない",
        )

        layout.applyPlacements(list)
        for (i in 1..list.size()) {
            assertEquals(layout.placements.getValue(i), LabelPlacement.of(list.getBy(i)), "$i の配置が写っていない")
        }
        assertEquals(layout.dxf, PaperLayout.compute("k2", writerOf(list)).dxf, "写した配置で書き出しが変わった")
    }
}
