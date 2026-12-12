package com.jpaver.trianglelist

import android.os.Looper
import android.view.View
import androidx.core.view.drawToBitmap
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.viewmodel.DrawingSessionViewModel
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class LabelScreenshotGoldenTest {

    private fun drawing() = TriangleList(Triangle(5f, 5f, 5f)).apply {
        get(1).apply {
            pointNumber.flag.isMovedByUser = true
            pointnumber = PointXY(1.0, 1.0)
            dim.flag[1].isMovedByUser = true
            dimHorizontal.b = 3
            dimSlide.b = 1
            dimLift.b = 2
        }
    }

    private fun awaitResult(activity: MainActivity) {
        val after = activity.findViewById<View>(R.id.preview_after)
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!after.isEnabled && System.nanoTime() < deadline) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue("preview did not finish", after.isEnabled)
    }

    @Test fun textSizeDialog() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.onOptionsItemSelected(RoboMenuItem(R.id.action_text_size_mm))
                val dialog = requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
                assertTrue(dialog.isShowing)
                shadowOf(Looper.getMainLooper()).idle()
                requireNotNull(dialog.window).decorView.drawToBitmap().captureRoboImage("src/test/golden-img/text-size-dialog.png")
            }
        }
    }

    @Test fun previewBefore() = preview("before", R.id.preview_before)
    @Test fun previewAfter() = preview("after", R.id.preview_after)

    private fun preview(name: String, id: Int) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = drawing()
                ViewModelProvider(activity)[DrawingSessionViewModel::class.java].trilist = model
                val view = activity.findViewById<MyView>(R.id.my_view)
                view.setTriangleList(model, view.myScale, false, false)
                activity.onOptionsItemSelected(RoboMenuItem(R.id.action_label_preview))
                val keep = activity.findViewById<android.widget.CompoundButton>(R.id.preview_keep)
                keep.performClick()
                assertFalse(keep.isChecked)
                keep.jumpDrawablesToCurrentState()
                awaitResult(activity)
                assertTrue(view.previewChanges.isNotEmpty())
                activity.findViewById<View>(id).performClick()
                assertEquals(id == R.id.preview_after, activity.findViewById<View>(R.id.preview_apply).isEnabled)
            }
            onView(isRoot()).captureRoboImage(filePath = "src/test/golden-img/label-preview-$name.png")
        }
    }
}
