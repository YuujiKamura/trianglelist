package com.jpaver.trianglelist.label

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 自動配置の ON/OFF (2026-08-27 user「寸法自動配置は、設定でトグルしてオフに出来たほうが良い」)。
 *
 * 自動が完全でない以上、気に入らない時に切れる口が要る。OFF にしたら自動で動かした配置を
 * 既定へ戻し、user が手で直した配置はそのまま残す。
 */
class LabelArrangePolicyTest {

    private val NL = 10.toChar().toString()

    @AfterTest
    fun restore() {
        LabelArrangePolicy.enabled = false
    }

    private fun chain(): TriangleList = CsvCodec.build(
        CsvCodec.parse(
            buildString {
                val diagonal = kotlin.math.hypot(1.0, 3.0).toFloat()
                append("1,1.0,3.0,$diagonal,-1,-1").append(NL)
                for (i in 2..30) {
                    if (i % 2 == 0) append("$i,$diagonal,1.0,3.0,${i - 1},2").append(NL)
                    else append("$i,1.0,3.0,$diagonal,${i - 1},1").append(NL)
                }
            },
        ),
    )

    private fun placement(list: TriangleList): String = buildString {
        list.forEachItem { s ->
            s as Triangle
            append(s.dimHorizontal.a).append(s.dimHorizontal.b).append(s.dimHorizontal.c)
            append("%.4f,%.4f".format(s.pointnumber.x, s.pointnumber.y)).append('|')
        }
    }

    @Test
    fun `ON で配置が動く`() {
        val list = chain()
        val before = placement(list)

        LabelArrangePolicy.enabled = true
        list.arrangeLabelsForDrawing()

        assertNotEquals(before, placement(list), "ON なのに何も動いていない")
    }

    @Test
    fun `OFF はフル自動配置をせず従来の寄せのみ適用する`() {
        val list = chain()
        val expected = list.clone().also {
            LabelArrangeReset.reset(it)
            LabelArrangeReset.applyLegacyHorizontal(it)
        }

        LabelArrangePolicy.enabled = false
        list.arrangeLabelsForDrawing()

        assertEquals(placement(expected), placement(list), "OFF で従来の寄せ以外の配置が動いた")
    }

    @Test
    fun `OFF の画面接続では細い三角形の番号を外側へ自動寄せしない`() {
        val thin = Triangle(0.3f, 4.0f, 3.8f, PointXY(0f, 0f), 180f)
        val list = TriangleList().apply { add(thin, true) }
        LabelArrangePolicy.enabled = false

        list.attachToTheView(PointXY(0f, 0f), 1f, isArrangeDims = false, isArrangePointNumbers = true)

        assertEquals(thin.pointcenter.x.toDouble(), thin.pointnumber.x.toDouble(), 0.001)
        assertEquals(thin.pointcenter.y.toDouble(), thin.pointnumber.y.toDouble(), 0.001)
        assertFalse(thin.pointNumber.flag.isAutoAligned)
    }

    @Test
    fun `OFF は自動配置を既定へ戻す`() {
        val list = chain()
        LabelArrangePolicy.enabled = true
        list.arrangeLabelsForDrawing(3.5f)
        val standard = list.clone().also {
            LabelArrangeReset.reset(it)
            LabelArrangeReset.applyLegacyHorizontal(it)
        }
        assertNotEquals(placement(standard), placement(list), "ON なのに自動配置されていない")

        LabelArrangePolicy.enabled = false
        list.arrangeLabelsForDrawing(3.5f)

        assertEquals(placement(standard), placement(list), "OFF にしたのに自動配置が残っている")
    }

    @Test
    fun `OFF は手動で置いた番号と寸法位置を変えない`() {
        val list = chain()
        val triangle = list.get(2)
        triangle.pointnumber = PointXY(1.0, 1.5)
        triangle.pointNumber.flag.isMovedByUser = true
        triangle.dimHorizontal.b = 3
        triangle.dim.flag[1].isMovedByUser = true
        val manualPoint = triangle.pointnumber.clone()

        LabelArrangePolicy.enabled = true
        list.arrangeLabelsForDrawing(3.5f)
        val standard = list.clone().also {
            LabelArrangeReset.reset(it)
            LabelArrangeReset.applyLegacyHorizontal(it)
        }
        LabelArrangePolicy.enabled = false
        list.arrangeLabelsForDrawing(3.5f)

        assertEquals(placement(standard), placement(list), "OFF 後に自動配置が残っている")
        assertEquals(manualPoint, triangle.pointnumber)
        assertEquals(3, triangle.dimHorizontal.b)
        assertTrue(triangle.pointNumber.flag.isMovedByUser)
        assertTrue(triangle.dim.flag[1].isMovedByUser)
    }
}
