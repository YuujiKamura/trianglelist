package com.jpaver.trianglelist.label

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 編集した三角形の周りだけ置き直す (2026-12-18 ユーザー「自動配置の探索は、実際ターゲットの周り以外
 * やらなければ軽くなるだろ」)。
 *
 * 画面は 1 か所の編集ごとに図面全体を置き直していたため、図形が増えるほど重く、25 個を超えると
 * 画面の自動配置を止めていた。置き直すのは変わった三角形の近くだけにし、遠くの配置は今の位置のまま
 * 障害物として扱う。
 */
class LabelArrangeFocusTest {

    private val NL = 10.toChar().toString()
    private val TEXT = 0.25f // 1/100 で紙面 2.5 mm

    @BeforeTest
    fun on() {
        LabelArrangePolicy.enabled = true
    }

    @AfterTest
    fun restore() {
        LabelArrangePolicy.enabled = true
    }

    /** 細い三角形 (1×3) を交互に B/C 辺へつないだ路線。寸法と番号丸が混み合う。 */
    private fun chain(n: Int): TriangleList = CsvCodec.build(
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

    private fun placementOf(t: Triangle): String = buildString {
        append(t.dimHorizontal.a).append(t.dimHorizontal.b).append(t.dimHorizontal.c)
        append(t.dimVertical.a).append(t.dimVertical.b).append(t.dimVertical.c)
        append(t.dimLift.a).append(t.dimLift.b).append(t.dimLift.c)
        append(t.dimSlide.a).append(t.dimSlide.b).append(t.dimSlide.c)
        append("%.4f,%.4f".format(t.pointnumber.x, t.pointnumber.y))
    }

    private fun placements(list: TriangleList): Map<Int, String> = buildMap {
        list.forEachItemIndexed { num, s -> put(num, placementOf(s as Triangle)) }
    }

    @Test
    fun `近所は変わった三角形の近くだけで、路線の長さに比例しない`() {
        val short = LabelArrange.neighborhood(chain(30), setOf(30), TEXT)
        val long = LabelArrange.neighborhood(chain(120), setOf(120), TEXT)

        assertTrue(30 in short && 120 in long, "変わった三角形自身が近所に入っていない")
        assertTrue(1 !in short && 1 !in long, "路線の反対の端まで近所に入っている: $short")
        assertEquals(short.size, long.size, "近所の数が路線の長さで変わる: $short / $long")
    }

    @Test
    fun `周りだけ置き直すと遠くの配置は動かない`() {
        val list = chain(40)
        list.arrangeLabelsForDrawing(TEXT)
        // 遠くの三角形に、全体の配置では選ばれない状態を置く (自動の配置なので全体なら巻き戻る)
        val far = list.getBy(1) as Triangle
        far.dimHorizontal.b = DimensionLayout.OUTERRIGHT
        val before = placements(list)

        list.arrangeLabelsAround(TEXT, setOf(40))

        val after = placements(list)
        val near = LabelArrange.neighborhood(list, setOf(40), TEXT)
        for ((num, p) in before) if (num !in near) assertEquals(p, after[num], "近所でない $num の配置が動いた")
    }

    @Test
    fun `周りだけ置き直すと近所の古い自動配置は置き直される`() {
        val list = chain(40)
        list.arrangeLabelsForDrawing(TEXT)
        val expected = placements(list)
        val target = list.getBy(40) as Triangle
        target.dimHorizontal.b = DimensionLayout.OUTERRIGHT
        target.dimLift.b = 2
        assertNotEquals(expected[40], placementOf(target))

        list.arrangeLabelsAround(TEXT, setOf(40))

        assertEquals(expected[40], placementOf(list.getBy(40) as Triangle), "近所の自動配置が置き直されていない")
    }

    @Test
    fun `全部を近所にすると全体の配置と同じ`() {
        val whole = chain(30).also { it.arrangeLabelsForDrawing(TEXT) }
        val focused = chain(30).also { it.arrangeLabelsAround(TEXT, (1..30).toSet()) }

        assertEquals(placements(whole), placements(focused))
    }

    @Test
    fun `手で動かした配置は近所でも動かさない`() {
        val list = chain(20)
        val target = list.getBy(20) as Triangle
        target.dimHorizontal.b = DimensionLayout.OUTERLEFT
        target.dim.flag[1].isMovedByUser = true

        list.arrangeLabelsAround(TEXT, setOf(20))

        assertEquals(DimensionLayout.OUTERLEFT, (list.getBy(20) as Triangle).dimHorizontal.b)
    }
}
