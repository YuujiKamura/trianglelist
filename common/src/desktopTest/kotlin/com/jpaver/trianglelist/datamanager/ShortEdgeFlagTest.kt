package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.label.DimensionLayout
import com.jpaver.trianglelist.web.WebDrawingExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ShortEdgeFlagTest {

    private fun loadCase1Csv(): String =
        checkNotNull(javaClass.classLoader.getResource("route-cases/case1.csv")) {
            "route-cases/case1.csv not found"
        }.readText()

    @Test
    fun `case1 2ページ目の短い辺0_18が図から離れて浮かない`() {
        val layout = WebDrawingExport.paperLayout(loadCase1Csv())
        val page2 = layout.paperSheets[1]
        // 0.18 の文字がある帯 (S=1:50, mmPerUnit=20.0) を探す
        val band = page2.parts.first { part ->
            part.kind == PaperPart.Kind.BAND &&
                part.prims.any { it is DrawPrim.Text && it.text == "0.18" }
        }
        val text018 = band.prims.filterIsInstance<DrawPrim.Text>().single { it.text == "0.18" }
        // 長さ 0.18m の辺 (annotation でない線分) を探す
        val edge018 = band.prims.filterIsInstance<DrawPrim.Line>().firstOrNull { line ->
            !line.annotation && kotlin.math.abs(line.p1.lengthTo(line.p2) - 0.18) < 0.01
        }
        assertNotNull("0.18m の辺が見つかること", edge018)
        val e = edge018!!
        val distToEdgeMm = minOf(
            hypot(text018.pos.x - e.p1.x, text018.pos.y - e.p1.y),
            hypot(text018.pos.x - e.p2.x, text018.pos.y - e.p2.y),
        ) * band.mmPerUnit
        assertTrue(
            "0.18 の文字が辺から離れすぎている (${"%.1f".format(distToEdgeMm)} mm > 12.0 mm)",
            distToEdgeMm <= 12.0,
        )
    }

    @Test
    fun `case1 の0_18以外の寸法配置は変わらない`() {
        val layout = WebDrawingExport.paperLayout(loadCase1Csv())
        // 0.18 (三角形 1 の辺 A) 以外の全三角形の dimHorizontal / dimLift / dimSlide が既定配置と一致すること
        // 特に帯 2 (S=1:150) で旗揚げされる 1.02 / 1.03 や帯 1 の他辺が動かないことを確認
        val p1 = checkNotNull(layout.placements[1])
        assertEquals(0, p1.horizontal.b)
        assertEquals(0, p1.horizontal.c)
        for (n in 2..11) {
            val p = checkNotNull(layout.placements[n])
            assertEquals("tri#$n side A", 0, p.horizontal.a)
            assertEquals("tri#$n side B", 0, p.horizontal.b)
            assertEquals("tri#$n side C", 0, p.horizontal.c)
        }
        // 帯 2 (S=1:150) の旗揚げ (15, 16, 18, 20 など) は dimheight=0.375 >= 0.25*scale のため従来座標のまま
        val p150 = DimensionLayout.layout(
            PointXY(0f, 0f), PointXY(1.02f, 0f),
            vertical = 1, horizontal = DimensionLayout.OUTERLEFT,
            scale = 1.0, dimheight = 0.375, text = "1.02",
        )
        assertEquals(-3.0, p150.pointA.x, 1e-4)
        assertEquals(-0.5, p150.pointB.x, 1e-4)
    }

    @Test
    fun `大縮尺の短い辺の旗揚げは文字高に比例した近い位置に置く`() {
        // S=1:50 (dimheight=0.125) の短い辺 0.18m
        val p50 = DimensionLayout.layout(
            PointXY(0f, 0f), PointXY(0.18f, 0f),
            vertical = 1, horizontal = DimensionLayout.OUTERLEFT,
            scale = 1.0, dimheight = 0.125, text = "0.18",
        )
        // 隙間は 0.5m (10mm) ではなく文字高の 2 倍以内
        assertTrue("pointB が辺に近いこと: ${p50.pointB.x}", kotlin.math.abs(p50.pointB.x) <= 0.25)
        // 文字中心は辺端から 0.5m (10mm) 以内
        assertTrue("dimpoint が辺に近いこと: ${p50.dimpoint.x}", kotlin.math.abs(p50.dimpoint.x) <= 0.50)

        // S=1:20 (dimheight=0.05) のさらに小さい図の短い辺 0.12m (OUTERRIGHT)
        val p20 = DimensionLayout.layout(
            PointXY(0f, 0f), PointXY(0.12f, 0f),
            vertical = 1, horizontal = DimensionLayout.OUTERRIGHT,
            scale = 1.0, dimheight = 0.05, text = "0.12",
        )
        val distFromRight = kotlin.math.abs(p20.dimpoint.x - 0.12)
        assertTrue("S=1:20 でも dimpoint が辺に近いこと: $distFromRight", distFromRight <= 0.25)
    }

    @Test
    fun `通常縮尺やtext空の旗揚げは従来式を変えない`() {
        val legacyEmpty = DimensionLayout.layout(
            PointXY(0f, 0f), PointXY(10f, 0f),
            vertical = 1, horizontal = DimensionLayout.OUTERLEFT,
            scale = 1.0, dimheight = 0.05, text = "",
        )
        assertEquals(-3.0, legacyEmpty.pointA.x, 1e-4)
        assertEquals(-0.5, legacyEmpty.pointB.x, 1e-4)

        val scale100 = DimensionLayout.layout(
            PointXY(0f, 0f), PointXY(5f, 0f),
            vertical = 1, horizontal = DimensionLayout.OUTERLEFT,
            scale = 1.0, dimheight = 0.25, text = "5.0",
        )
        assertEquals(-3.0, scale100.pointA.x, 1e-4)
        assertEquals(-0.5, scale100.pointB.x, 1e-4)
    }
}
