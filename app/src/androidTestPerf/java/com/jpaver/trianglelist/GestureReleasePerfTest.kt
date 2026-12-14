package com.jpaver.trianglelist

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelArrangePolicy
import com.jpaver.trianglelist.viewmodel.DrawingSessionViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.ceil

@LargeTest
@RunWith(AndroidJUnit4::class)
class GestureReleasePerfTest {
    @Test
    fun recordsPinchReleaseLatencyForTwentyFourTriangles() {
        val previousPolicy = LabelArrangePolicy.enabled
        LabelArrangePolicy.enabled = true
        val samplesMs = mutableListOf<Double>()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val session = ViewModelProvider(activity)[DrawingSessionViewModel::class.java]
                    session.protectOriginalCsv = true
                    val drawing = TriangleList(Triangle(5f, 5f, 5f)).apply {
                        repeat(23) { add(Triangle(6f, 5f, 4f), true) }
                    }
                    session.trilist = drawing
                    val view = activity.findViewById<MyView>(R.id.my_view)
                    view.setTriangleList(drawing, view.myScale, moveCenter = false, isArrange = false)

                    repeat(20) {
                        val eventTime = SystemClock.uptimeMillis()
                        val pointerDown = twoFingerDown(eventTime)
                        try {
                            assertTrue(view.onTouchEvent(pointerDown))
                        } finally {
                            pointerDown.recycle()
                        }

                        val upTime = SystemClock.uptimeMillis()
                        val up = MotionEvent.obtain(
                            eventTime,
                            upTime,
                            MotionEvent.ACTION_UP,
                            100f,
                            100f,
                            0,
                        )
                        try {
                            val started = SystemClock.elapsedRealtimeNanos()
                            assertTrue(view.onTouchEvent(up))
                            samplesMs += (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
                        } finally {
                            up.recycle()
                        }
                    }
                }
            }
        } finally {
            LabelArrangePolicy.enabled = previousPolicy
        }

        assertEquals(20, samplesMs.size)
        val sorted = samplesMs.sorted()
        val p50 = sorted[sorted.lastIndex / 2]
        val p95 = sorted[(ceil(sorted.size * 0.95).toInt() - 1).coerceIn(0, sorted.lastIndex)]
        Log.i(
            "GesturePerf",
            "triangles=24 release_ms p50=$p50 p95=$p95 max=${sorted.last()} samples=${sorted.size}",
        )
        assertTrue("Unexpectedly slow gesture release: p95=${p95}ms", p95 < 1_000.0)
    }

    private fun twoFingerDown(eventTime: Long): MotionEvent {
        val properties = Array(2) { index ->
            MotionEvent.PointerProperties().apply {
                id = index
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coordinates = Array(2) { index ->
            MotionEvent.PointerCoords().apply {
                x = 100f + index * 100f
                y = 100f
                pressure = 1f
                size = 1f
            }
        }
        return MotionEvent.obtain(
            eventTime,
            eventTime,
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            2,
            properties,
            coordinates,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0,
        )
    }
}
