package com.jpaver.trianglelist

import android.os.Looper
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelArrangePolicy
import com.jpaver.trianglelist.viewmodel.DrawingSessionViewModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.fakes.RoboMenuItem

@RunWith(AndroidJUnit4::class)
class LabelPreviewTest {
    private fun drawing() = TriangleList(Triangle(6f, 5f, 4f)).apply {
        get(1).apply {
            pointNumber.flag.isMovedByUser = true
            pointnumber = PointXY(18.0, 21.0)
            dim.flag[1].isMovedByUser = true
            dimHorizontal.b = 3
            dimSlide.b = 1
            dimLift.b = 2
        }
    }

    @Test fun ignoredOfferIsNotShownAgain() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = drawing().apply { add(Triangle(6f, 5f, 4f), true) }
                val prefs = activity.getSharedPreferences("label-preview-offer-test", 0)
                prefs.edit().clear().commit()
                val preview = LabelPreview(
                    activity,
                    activity.findViewById(R.id.my_view),
                    prefs,
                    { model },
                ) { _, _ -> }

                preview.offer()
                assertTrue(preview.isShowing)
                preview.dismiss()
                assertFalse(preview.isShowing)

                preview.offer()
                assertFalse(preview.isShowing)
                prefs.edit().clear().apply()
            }
        }
    }

    @Test fun manualChoicesArePreservedUnlessReleasedAndUndoRestoresThem() {
        val original = drawing()
        val copy = original.clone()
        val enabled = LabelArrangePolicy.enabled
        val kept = arrangePreview(original, 0.5f, true)
        assertEquals(3, kept[1].dimHorizontal.b)
        assertEquals(1, kept[1].dimSlide.b)
        assertEquals(2, kept[1].dimLift.b)
        assertEquals(18.0, kept[1].pointnumber.x, 0.0)
        val released = arrangePreview(original, 0.5f, false)
        assertFalse(released[1].pointNumber.flag.isMovedByUser)
        assertFalse(released[1].dim.flag[1].isMovedByUser)
        assertTrue(original[1].pointNumber.flag.isMovedByUser)
        assertTrue(original[1].dim.flag[1].isMovedByUser)
        assertTrue(changedLabels(copy, original).isEmpty())
        assertEquals(enabled, LabelArrangePolicy.enabled)
        original.copyLabelsFrom(released)
        assertTrue(changedLabels(copy, original).isNotEmpty())
        original.copyLabelsFrom(copy)
        assertTrue(changedLabels(copy, original).isEmpty())
        assertTrue(original[1].pointNumber.flag.isMovedByUser)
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

    @Test fun compareCancelApplyAndUndoKeepTheCamera() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = drawing()
                ViewModelProvider(activity)[DrawingSessionViewModel::class.java].trilist = model
                val view = activity.findViewById<MyView>(R.id.my_view)
                view.setTriangleList(model, view.myScale, false, false)
                val original = view.trianglelist
                view.zoomSize = 2f
                fun click(id: Int) { assertTrue(activity.findViewById<View>(id).performClick()) }
                fun open() {
                    activity.onOptionsItemSelected(RoboMenuItem(R.id.action_label_preview))
                    assertTrue(view.previewActive)
                    val keep = activity.findViewById<android.widget.CompoundButton>(R.id.preview_keep)
                    assertTrue(keep.isChecked)
                    keep.performClick()
                    assertFalse(keep.isChecked)
                    awaitResult(activity)
                }
                open()
                assertTrue(view.previewChanges.isNotEmpty())
                assertTrue(model[1].pointNumber.flag.isMovedByUser)
                click(R.id.preview_before)
                assertSame(original, view.trianglelist)
                assertFalse(activity.findViewById<View>(R.id.preview_apply).isEnabled)
                click(R.id.preview_after)
                click(R.id.preview_cancel)
                assertSame(original, view.trianglelist)
                assertFalse(view.previewActive)
                open()
                click(R.id.preview_apply)
                assertFalse(model[1].pointNumber.flag.isMovedByUser)
                assertTrue(view.previewChanges.isEmpty())
                click(R.id.fab_undo)
                assertTrue(model[1].pointNumber.flag.isMovedByUser)
                assertSame(original, view.trianglelist)
                assertEquals(2f, view.zoomSize, 0f)
            }
        }
    }
}
