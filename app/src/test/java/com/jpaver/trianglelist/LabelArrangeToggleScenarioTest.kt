package com.jpaver.trianglelist

import androidx.lifecycle.ViewModelProvider
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelArrangePolicy
import com.jpaver.trianglelist.label.LabelArrangeReset
import com.jpaver.trianglelist.viewmodel.DrawingSessionViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.fakes.RoboMenuItem

/**
 * 利用者: 細い三角形が続く図面で寸法の自動配置を試し、合わなければ元に戻したい。
 *
 * シナリオ:
 * 1. 利用者は標準配置の図面を開く。
 * 2. 「寸法の自動配置」を ON にすると、番号や寸法の位置が自動で変わる。
 * 3. OFF にすると、自動で動いた表示が図面を開いた時の標準位置に戻る。
 */
@RunWith(AndroidJUnit4::class)
class LabelArrangeToggleScenarioTest {

    private val newline = 10.toChar().toString()

    @After
    fun restoreAutomaticArrangePreference() {
        PreferenceManager.getDefaultSharedPreferences(
            ApplicationProvider.getApplicationContext(),
        ).edit().remove("auto_arrange_labels").commit()
        LabelArrangePolicy.enabled = false
    }

    private fun crowdedDrawing(): TriangleList = CsvCodec.build(
        CsvCodec.parse(
            buildString {
                append("1,4.0,3.0,3.5,-1,-1").append(newline)
                for (number in 2..8) {
                    append("$number,3.0,2.8,3.2,${number - 1},${if (number % 2 == 0) 1 else 2}")
                        .append(newline)
                }
            },
        ),
    )

    private fun labels(list: TriangleList): List<String> = buildList {
        list.forEachItem { shape ->
            val triangle = shape as Triangle
            add(
                "${triangle.dimHorizontal.a},${triangle.dimHorizontal.b},${triangle.dimHorizontal.c}," +
                    "${triangle.dimLift.a},${triangle.dimLift.b},${triangle.dimLift.c}," +
                    "${triangle.dimSlide.a},${triangle.dimSlide.b},${triangle.dimSlide.c}," +
                    "%.4f,%.4f".format(triangle.pointnumber.x, triangle.pointnumber.y),
            )
        }
    }

    @Test
    fun `利用者が自動配置を切ると開いた時の標準位置に戻る`() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(
            ApplicationProvider.getApplicationContext(),
        )
        preferences.edit().putBoolean("auto_arrange_labels", false).commit()
        LabelArrangePolicy.enabled = false

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = crowdedDrawing()
                ViewModelProvider(activity)[DrawingSessionViewModel::class.java].trilist = model
                val modelBefore = labels(model)
                val view = activity.findViewById<MyView>(R.id.my_view)
                view.setTriangleList(model, view.myScale, moveCenter = false, isArrange = false)
                val standard = labels(view.trianglelist)

                assertTrue(activity.onOptionsItemSelected(RoboMenuItem(R.id.action_auto_arrange)))
                assertTrue(LabelArrangePolicy.enabled)
                assertNotEquals("ON で自動配置が変化しない", standard, labels(view.trianglelist))
                assertNotEquals("ON で図面モデルの配置が変化しない", modelBefore, labels(model))
                val resetModel = model.clone().also {
                    LabelArrangeReset.reset(it)
                    LabelArrangeReset.applyLegacyHorizontal(it)
                }

                assertTrue(activity.onOptionsItemSelected(RoboMenuItem(R.id.action_auto_arrange)))
                assertFalse(LabelArrangePolicy.enabled)
                assertEquals("OFF 後も自動配置が画面に残っている", standard, labels(view.trianglelist))
                assertEquals("OFF 後も図面モデルに自動配置が残っている", labels(resetModel), labels(model))
            }
        }
    }
}
