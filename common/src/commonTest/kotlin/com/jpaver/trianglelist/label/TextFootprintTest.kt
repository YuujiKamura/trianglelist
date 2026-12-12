package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CapHeight
import com.jpaver.trianglelist.datamanager.TextFit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0012 A: 文字の外形は TextFootprint だけが決め、置く・避ける・割り付ける処理が同じ大きさを見る */
class TextFootprintTest {

    private val texts = listOf("3.42", "10.0", "No.12", "1", "上段からの続き", "3.農集排 670")
    private val heights = listOf(0.25, 0.625, 2.5, 625.0)

    @Test
    fun `幅は半角0_5em・全角1em で em は文字高をキャップ比で割った値`() {
        val em = 2.0 / TextFit.ASSUMED_CAP_HEIGHT_RATIO
        assertEquals(em * (0.5 * 4), TextFootprint.width("3.42", 2.0), 1e-9)
        assertEquals(em * (1.0 * 2), TextFootprint.width("図面", 2.0), 1e-9)
    }

    @Test
    fun `旗揚げ線と置き位置が使う幅は外形の幅と同じ`() {
        for (t in texts) for (h in heights)
            assertEquals(TextFootprint.width(t, h), DimensionLayout.estimateTextWidth(t, h), 1e-9 * h, "$t $h")
    }

    @Test
    fun `割り付けと表題が使う幅は外形の幅と同じ`() {
        for (t in texts) for (h in heights)
            assertEquals(TextFootprint.width(t, h), TextFit.estimateWidth(t, CapHeight(h.toFloat())).toDouble(), 1e-5 * h, "$t $h")
    }

    @Test
    fun `自動配置と検査が使う箱の幅と高さは外形と同じ`() {
        for (t in texts) for (h in heights) for (alignV in listOf(0, 1, 2, 3)) {
            val ink = LabelMetrics.Approximate.inkBoxLocal(t, h, 1, alignV)
            assertEquals(TextFootprint.width(t, h), ink.rightMm - ink.leftMm, 1e-9 * h, "$t $h")
            assertEquals(TextFootprint.height(h), ink.topMm - ink.bottomMm, 1e-9 * h, "$t $h")
        }
    }

    @Test
    fun `箱は基準点まわりに回り、寄せ方で基準点の位置が変わる`() {
        val h = 1.0
        val w = TextFootprint.width("10.0", h)
        val center = TextFootprint.box("10.0", h, alignH = 1, alignV = 2, angleDeg = 0.0, anchor = PointXY(5.0, 5.0))
        assertEquals(5.0, center.center.x, 1e-9); assertEquals(5.0, center.center.y, 1e-9)
        val left = TextFootprint.box("10.0", h, alignH = 0, alignV = 1, angleDeg = 90.0, anchor = PointXY(0.0, 0.0))
        // 左寄せ・下揃えを 90° 回すと、箱の中心は (−高さ/2, 幅/2)
        assertEquals(-TextFootprint.height(h) / 2, left.center.x, 1e-9)
        assertEquals(w / 2, left.center.y, 1e-9)
        assertTrue(left.rotationDeg == 90.0)
    }
}
