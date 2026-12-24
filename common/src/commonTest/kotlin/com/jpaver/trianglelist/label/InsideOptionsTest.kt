package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 番号丸を三角形の中へ収める候補。 */
class InsideOptionsTest {
    @Test
    fun `候補は三角形の中にあり、件数を絞っても先頭から同じ並び`() {
        var found = 0
        var empty = 0
        for (seed in 0 until 300) {
            val r = Random(seed)
            val a = r.nextDouble(0.3, 12.0).toFloat()
            val b = r.nextDouble(0.3, 12.0).toFloat()
            val c = (abs(a - b) + r.nextDouble(0.01, 0.99) * (a + b - abs(a - b))).toFloat()
            val t = Triangle(a, b, c, PointXY(r.nextDouble(100.0), r.nextDouble(100.0)), r.nextDouble(360.0).toFloat())
            val radius = r.nextDouble(0.05, 1.2)
            val all = DimensionPlacer.insideOptions(t, radius)
            if (all.isEmpty()) empty++ else found++
            assertTrue(all.size <= 6 && all.all { t.containsPoint(it) }, "seed $seed: $all")
            for (i in all.indices) for (j in 0 until i) assertTrue(all[i].lengthTo(all[j]) >= radius, "seed $seed")
            assertEquals(all.take(3).map { it.x to it.y }, DimensionPlacer.insideOptions(t, radius, limit = 3).map { it.x to it.y }, "seed $seed")
        }
        assertTrue(found > 50 && empty > 30, "入る三角形と入らない三角形の両方を通す: $found / $empty")
    }
}
