package com.jpaver.trianglelist.adapter

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.jpaver.trianglelist.dxf.DxfText
import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextRendererBoundsTest {

    private val renderer = TextRenderer()
    private val density = Density(1f, 1f)
    private val textMeasurer = TextMeasurer(createFontFamilyResolver(), density, LayoutDirection.Ltr)

    @Test
    fun `widthFactor はアンカーを維持したまま水平幅だけを伸縮する`() {
        val baseLeft = renderer.calculateTextBounds(
            DxfText(x = 100.0, y = 200.0, text = "123456", height = 20.0, alignH = 0, alignV = 2, widthFactor = 1.0),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        val narrowLeft = renderer.calculateTextBounds(
            DxfText(x = 100.0, y = 200.0, text = "123456", height = 20.0, alignH = 0, alignV = 2, widthFactor = 0.5),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        assertEquals(100f, baseLeft[0], 1e-3f)
        assertEquals(100f, narrowLeft[0], 1e-3f, "左揃えは minX=アンカーを維持")
        assertEquals((baseLeft[1] - baseLeft[0]) * 0.5f, narrowLeft[1] - narrowLeft[0], 1e-2f)
        assertEquals(baseLeft[2], narrowLeft[2], 1e-3f, "Y範囲は変化しない")
        assertEquals(baseLeft[3], narrowLeft[3], 1e-3f)

        val baseRight = renderer.calculateTextBounds(
            DxfText(x = 100.0, y = 200.0, text = "123456", height = 20.0, alignH = 2, alignV = 2, widthFactor = 1.0),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        val narrowRight = renderer.calculateTextBounds(
            DxfText(x = 100.0, y = 200.0, text = "123456", height = 20.0, alignH = 2, alignV = 2, widthFactor = 0.5),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        assertEquals(100f, baseRight[1], 1e-3f)
        assertEquals(100f, narrowRight[1], 1e-3f, "右揃えは maxX=アンカーを維持")
        assertEquals((baseRight[1] - baseRight[0]) * 0.5f, narrowRight[1] - narrowRight[0], 1e-2f)

        val narrowCenter = renderer.calculateTextBounds(
            DxfText(x = 100.0, y = 200.0, text = "123456", height = 20.0, alignH = 1, alignV = 2, widthFactor = 0.5),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        assertEquals(100f, (narrowCenter[0] + narrowCenter[1]) / 2f, 1e-3f, "中央揃えは中心=アンカーを維持")
    }

    @Test
    fun `rotation 90度でアンカー回りに -90度回転した外接AABBを返す`() {
        val unrotated = renderer.calculateTextBounds(
            DxfText(x = 100.0, y = 200.0, text = "12345678", height = 20.0, rotation = 0.0, alignH = 0, alignV = 2),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        val rotated = renderer.calculateTextBounds(
            DxfText(x = 100.0, y = 200.0, text = "12345678", height = 20.0, rotation = 90.0, alignH = 0, alignV = 2),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        val origW = unrotated[1] - unrotated[0]
        val origH = unrotated[3] - unrotated[2]
        val rotW = rotated[1] - rotated[0]
        val rotH = rotated[3] - rotated[2]

        assertTrue(origW > origH * 2f, "横長テキストである前提")
        assertEquals(origH, rotW, 1e-2f, "90度回転後の幅は元の高さと一致")
        assertEquals(origW, rotH, 1e-2f, "90度回転後の高さは元の幅と一致")
        // DXF +90度 = 画面(Y下向き)で上方向 (-Y) に伸びる
        assertEquals(200f, rotated[3], 1e-2f, "左揃えアンカー(y=200)から上方向に伸びるので maxY=200")
        assertEquals(200f - origW, rotated[2], 1e-2f, "minY = 200 - origW")
    }

    @Test
    fun `rotation 45度と widthFactor の組み合わせが正しく外接AABBに反映される`() {
        val rot45Full = renderer.calculateTextBounds(
            DxfText(x = 50.0, y = 50.0, text = "12345678", height = 20.0, rotation = 45.0, alignH = 1, alignV = 2, widthFactor = 1.0),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        val rot45Half = renderer.calculateTextBounds(
            DxfText(x = 50.0, y = 50.0, text = "12345678", height = 20.0, rotation = 45.0, alignH = 1, alignV = 2, widthFactor = 0.5),
            scale = 1f,
            textMeasurer = textMeasurer,
            density = density,
        )
        val spanXFull = rot45Full[1] - rot45Full[0]
        val spanYFull = rot45Full[3] - rot45Full[2]
        val spanXHalf = rot45Half[1] - rot45Half[0]
        val spanYHalf = rot45Half[3] - rot45Half[2]

        assertTrue(abs(spanXFull - spanYFull) < 1e-2f, "45度回転した矩形はX/Yスパンが等しい")
        assertTrue(spanXHalf < spanXFull * 0.75f, "widthFactor=0.5 で45度回転後のAABBも縮小する")
        assertTrue(spanYHalf < spanYFull * 0.75f)
    }
}
