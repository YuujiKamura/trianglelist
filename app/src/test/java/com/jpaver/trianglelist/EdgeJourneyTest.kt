package com.jpaver.trianglelist

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class EdgeJourneyTest {
    @Test
    fun shadowPreviewUsesTheTappedBCBaseAfterRealDoubleTap() {
        for (side in 1..2) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val view = activity.findViewById<MyView>(R.id.my_view)
                    val parent = view.trianglelist.get(1)
                    parent.setDimPoint()
                    val tapPoint = if (side == 1) parent.dimpoint.b else parent.dimpoint.c

                    fun tapModelPoint(p: com.example.trilib.PointXY) {
                        val x = (view.baseInView.x + (p.x - view.centerInModel.x) * view.zoomSize).toFloat()
                        val y = (view.baseInView.y - (p.y - view.centerInModel.y) * view.zoomSize).toFloat()
                        val now = SystemClock.uptimeMillis()
                        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                            val event = MotionEvent.obtain(now, now, action, x, y, 0)
                            try {
                                assertTrue(view.dispatchTouchEvent(event))
                            } finally {
                                event.recycle()
                            }
                        }
                    }

                    // Actual canvas taps: the first selects B/C, the second requests its shadow.
                    tapModelPoint(tapPoint)
                    tapModelPoint(tapPoint)
                    shadowOf(Looper.getMainLooper()).idle()
                    assertEquals(1, view.trianglelist.lastTapNumber)
                    assertEquals(side, view.trianglelist.lastTapSide)
                    assertTrue(view.trianglelist.isDoubleTap)

                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(bitmap)) // drawShadowTriangle constructs shadowTri_ here
                    val shadow = view.shadowTri_
                    val edge = when (side) {
                        1 -> parent.pointAB to parent.pointBC
                        else -> parent.pointBC to parent.pointCA
                    }
                    fun distance(a: com.example.trilib.PointXY, b: com.example.trilib.PointXY) = a.lengthTo(b)
                    val forwardError = distance(shadow.point[0], edge.first) + distance(shadow.pointAB, edge.second)
                    val reverseError = distance(shadow.point[0], edge.second) + distance(shadow.pointAB, edge.first)
                    assertTrue(
                        "Shadow base must coincide with tapped side $side; errors=$forwardError/$reverseError",
                        minOf(forwardError, reverseError) < 0.01,
                    )

                    val parentOpposite = if (side == 1) parent.pointCA else parent.pointAB
                    fun cross(a: com.example.trilib.PointXY, b: com.example.trilib.PointXY, p: com.example.trilib.PointXY) =
                        (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
                    val parentSide = cross(edge.first, edge.second, parentOpposite)
                    val shadowSide = cross(edge.first, edge.second, shadow.pointBC)
                    assertTrue("Shadow must extend outside the parent across side $side", parentSide * shadowSide < 0.0)
                }
            }
        }
    }

    @Test
    fun selectAddAndEdit() {
        val output = File("build/reports/edge-journey").apply { mkdirs() }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val view = activity.findViewById<MyView>(R.id.my_view)
                val root = activity.window.decorView
                val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                val sheet = Bitmap.createBitmap(1200, 1410, Bitmap.Config.ARGB_8888)
                val preview = Canvas(sheet)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = -1; textSize = 22f }
                fun save(image: Bitmap, name: String) {
                    output.resolve("$name.png").outputStream().buffered().use {
                        check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                }

                fun capture(name: String) {
                    shadowOf(Looper.getMainLooper()).idle()
                    bitmap.eraseColor(0)
                    root.draw(Canvas(bitmap))
                    save(bitmap, name)
                    val index = name.take(2).toInt() - 1
                    val left = index % 3 * 400
                    val top = index / 3 * 470
                    val location = IntArray(2)
                    view.getLocationInWindow(location)
                    val y = location[1].coerceAtMost(bitmap.height - bitmap.width)
                    val src = Rect(0, y, bitmap.width, y + bitmap.width)
                    preview.drawText(name, left + 12f, top + 32f, paint)
                    preview.drawBitmap(bitmap, src, Rect(left, top + 45, left + 400, top + 445), paint)
                }

                fun tap(x: Float, y: Float) {
                    check(x in 0f..view.width.toFloat() && y in 0f..view.height.toFloat())
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(now, now, action, x, y, 0)
                        try {
                            assertTrue(view.dispatchTouchEvent(event))
                        } finally {
                            event.recycle()
                        }
                    }
                }

                fun tapEdge(side: Int, number: Int = 1) {
                    val triangle = view.trianglelist.get(number)
                    triangle.setDimPoint()
                    val p = if (side == 1) triangle.dimpoint.b else triangle.dimpoint.c
                    tap(
                        (view.baseInView.x + (p.x - view.centerInModel.x) * view.zoomSize).toFloat(),
                        (view.baseInView.y - (p.y - view.centerInModel.y) * view.zoomSize).toFloat()
                    )
                    assertEquals(number, view.trianglelist.lastTapNumber)
                    assertEquals(side, view.trianglelist.lastTapSide)
                }

                capture("01-launch")
                assertEquals(1, view.trianglelist.size())
                // 寸法の中心から離れた、B 辺の端から 1/8 の位置。
                val tri = view.trianglelist.get(1)
                val x = (7 * tri.pointAB.x + tri.pointBC.x) / 8
                val y = (7 * tri.pointAB.y + tri.pointBC.y) / 8
                tap(
                    (view.baseInView.x + (x - view.centerInModel.x) * view.zoomSize).toFloat(),
                    (view.baseInView.y - (y - view.centerInModel.y) * view.zoomSize).toFloat()
                )
                assertEquals(1, view.trianglelist.lastTapSide)
                capture("02-select-B")
                tapEdge(2)
                capture("03-select-C")
                assertEquals(null, view.trianglelist.get(1).nodeB)
                assertEquals(null, view.trianglelist.get(1).nodeC)
                activity.findViewById<EditText>(R.id.editLengthB1).setText("6")
                activity.findViewById<EditText>(R.id.editLengthC1).setText("6")
                assertTrue(activity.findViewById<View>(R.id.fab_replace).performClick())
                capture("04-add")
                assertEquals(2, view.trianglelist.size())
                tapEdge(1)
                capture("05-parent-B")
                tapEdge(1)
                capture("06-edit-B")
                assertTrue(activity.editorline2_lengthB.hasFocus())
                tapEdge(1, number = 2)
                capture("07-child-B")
                tap(view.width * 0.5f, view.height * 0.1f)
                capture("08-empty")
                val selection = view.trianglelist.run { lastTapNumber to lastTapSide }
                assertEquals(2 to 1, selection)
                view.onZoomChange(0.2f, view.width / 2f, view.height / 2f)
                activity.onGestureEnd()
                shadowOf(Looper.getMainLooper()).idle()
                root.draw(Canvas(bitmap))
                save(bitmap, "08b-zoom")
                assertEquals("Zoom must not restore a stale edge", selection,
                    view.trianglelist.run { lastTapNumber to lastTapSide })
                tapEdge(1, number = 2)
                assertTrue("A miss breaks the double tap", activity.editorline1_lengthB.hasFocus())
                tapEdge(2, number = 2)
                capture("09-child-C")
                save(sheet, "overview")
            }
        }
    }
}
