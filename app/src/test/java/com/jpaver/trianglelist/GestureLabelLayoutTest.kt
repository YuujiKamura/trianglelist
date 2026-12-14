package com.jpaver.trianglelist

import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelArrangePolicy
import com.jpaver.trianglelist.viewmodel.DrawingSessionViewModel
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GestureLabelLayoutTest {
    @Test
    fun releasingPinchKeepsTheLabelsAlreadyShownOnScreen() {
        val previousPolicy = LabelArrangePolicy.enabled
        LabelArrangePolicy.enabled = true
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val view = activity.findViewById<MyView>(R.id.my_view)
                    val model = TriangleList(Triangle(5f, 5f, 5f)).apply {
                        get(1).apply {
                            pointNumber.flag.isMovedByUser = true
                            pointnumber = PointXY(1.0, 1.0)
                        }
                        add(Triangle(6f, 5f, 4f), true)
                    }
                    ViewModelProvider(activity)[DrawingSessionViewModel::class.java].trilist = model
                    view.setTriangleList(model, view.myScale, moveCenter = false, isArrange = false)

                    val pointerProperties = Array(2) { index ->
                        MotionEvent.PointerProperties().apply {
                            id = index
                            toolType = MotionEvent.TOOL_TYPE_FINGER
                        }
                    }
                    val pointerCoords = Array(2) { index ->
                        MotionEvent.PointerCoords().apply {
                            x = 100f + index * 100f
                            y = 100f
                            pressure = 1f
                            size = 1f
                        }
                    }
                    val downTime = android.os.SystemClock.uptimeMillis()
                    val pointerDown = MotionEvent.obtain(
                        downTime,
                        downTime,
                        MotionEvent.ACTION_POINTER_DOWN or
                            (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        2,
                        pointerProperties,
                        pointerCoords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_TOUCHSCREEN,
                        0,
                    )
                    try {
                        assertTrue(view.onTouchEvent(pointerDown))
                    } finally {
                        pointerDown.recycle()
                    }

                    val visibleList = view.trianglelist
                    val visibleNumber = visibleList[1].pointnumber.clone()
                    val upTime = android.os.SystemClock.uptimeMillis()
                    val up = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, 100f, 100f, 0)
                    try {
                        assertTrue(view.onTouchEvent(up))
                    } finally {
                        up.recycle()
                    }

                    assertSame("Releasing a view gesture must not replace the visible drawing", visibleList, view.trianglelist)
                    assertEquals(visibleNumber.x, view.trianglelist[1].pointnumber.x, 0.0)
                    assertEquals(visibleNumber.y, view.trianglelist[1].pointnumber.y, 0.0)
                }
            }
        } finally {
            LabelArrangePolicy.enabled = previousPolicy
        }
    }
}
