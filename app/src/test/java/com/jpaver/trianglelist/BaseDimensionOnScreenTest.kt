package com.jpaver.trianglelist

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.datamanager.CsvCodec
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** 画面に書く付け根 (A 辺) の寸法は図面と同じ: 親の無い三角形と、親の辺と長さの違う三角形だけ。 */
@RunWith(AndroidJUnit4::class)
class BaseDimensionOnScreenTest {
    private val figures = mapOf(
        "chain" to ("1,3.0,4.0,5.0,-1,-1\n2,5.0,4.2,4.4,1,2\n" to listOf(3, 2)),
        "two-roots" to ("1,3.0,4.0,5.0,-1,-1\n2,5.5,4.2,4.4,-1,-1\n" to listOf(3, 3)),
        "step" to ("1,6.0,7.0,8.0,-1,-1\n2,5.5,4.1,4.3,1,3\n" to listOf(3, 3)),
        "step-in-columns" to ("1,6.0,7.0,8.0,-1,-1\n2,5.5,4.1,4.3,1,1,,,,,,,,,,,,1,1,0\n" to listOf(3, 3)),
    )

    private class Recorder : Canvas() {
        val text = StringBuilder()
        override fun drawTextOnPath(text: String, path: Path, hOffset: Float, vOffset: Float, paint: Paint) { this.text.append(text) }
    }

    @Test
    fun rootsAndStepsShowTheirBase() {
        val view = MyView(ApplicationProvider.getApplicationContext(), null)
        for ((name, figure) in figures) {
            val list = CsvCodec.build(CsvCodec.parse(figure.first))
            val dimensions = (1..list.size()).map { n ->
                val canvas = Recorder()
                view.drawTriangle(canvas, list.getBy(n), Paint(), Paint(), Paint(), Paint(), list)
                canvas.text.count { it == '.' }
            }
            assertEquals(name, figure.second, dimensions)
        }
    }

    /** 自動配置の下見で「動いた」と色を付けるのは、画面に出る寸法だけ。 */
    @Test
    fun onlyVisibleBasesAreMarkedAsMoved() {
        for ((name, figure) in figures) {
            val before = CsvCodec.build(CsvCodec.parse(figure.first))
            val after = before.clone()
            for (n in 1..after.size()) after.getBy(n).dimHorizontal.a += 1
            val marked = changedLabels(before, after)
            assertEquals(name, figure.second.map { it == 3 }, (1..after.size()).map { 0 in marked[it].orEmpty() })
        }
    }
}
