package com.jpaver.trianglelist

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h832dp-notround-night-450dpi")
class MainActivityDesktopJourneyTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private data class PngSnapshot(val ver: Long, val width: Int, val height: Int, val pixels: ByteArray)

    private sealed interface WindowAction {
        data class Tap(val x: Int, val y: Int) : WindowAction
        data class Pointer(val kind: Int, val x: Int, val y: Int) : WindowAction
        data class Drag(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : WindowAction
        data class Pinch(val cx: Int, val cy: Int, val scale: Float) : WindowAction
        data class Text(val value: String) : WindowAction
        data class Score(val script: String) : WindowAction
        data object Enter : WindowAction
        data object Reset : WindowAction
        data object Compare : WindowAction
        data object Back : WindowAction
        data object Close : WindowAction
    }

    private data class QueuedAction(
        val action: WindowAction,
        val receivedAtNs: Long = System.nanoTime(),
        val done: CountDownLatch = CountDownLatch(1),
    )

    @Test
    @Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-night-450dpi")
    fun interactiveAndroidWindow() {
        assumeTrue(System.getenv("TRIANGLELIST_LIVE_ACTIVITY") == "1")
        java.util.Locale.setDefault(java.util.Locale.JAPAN)
        RuntimeEnvironment.setFontScale(0.85f)
        runCatching {
            android.animation.ValueAnimator::class.java
                .getMethod("setDurationScale", Float::class.javaPrimitiveType)
                .invoke(null, 1.0f)
        }
        val probeBmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        probeBmp.eraseColor(android.graphics.Color.argb(0xFF, 0x11, 0x22, 0x33))
        val probeBuf = java.nio.ByteBuffer.allocate(4)
        probeBmp.copyPixelsToBuffer(probeBuf)
        probeBmp.recycle()
        // frame.rgba pixel format is fixed to BGRA (B, G, R, A) for DXGI_FORMAT_B8G8R8A8_UNORM.
        val isBitmapBgra = (probeBuf.get(0).toInt() and 0xFF) == 0x33
        val actions = LinkedBlockingQueue<QueuedAction>()
        val frame = AtomicReference<ByteArray?>(null)
        val latestSnapshot = AtomicReference<PngSnapshot?>(null)
        val stateJson = AtomicReference("{}")
        val primitivesJson = AtomicReference("{}")
        val perfJson = AtomicReference("{}")
        val frameVersion = AtomicLong(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val requestedPath = exchange.requestURI.path
            var status = 200
            val body = when {
                requestedPath == "/frame" && exchange.requestMethod == "GET" -> {
                    val ver = frameVersion.get().toString()
                    val ifNoneMatch = exchange.requestHeaders.getFirst("If-None-Match")
                    if (ifNoneMatch == ver && ver != "0") {
                        status = 304
                        null
                    } else {
                        var pngBytes = frame.get()
                        if (pngBytes == null) {
                            val snap = latestSnapshot.get()
                            if (snap != null) {
                                val bmp = Bitmap.createBitmap(snap.width, snap.height, Bitmap.Config.ARGB_8888)
                                try {
                                    bmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(snap.pixels))
                                    val png = ByteArrayOutputStream()
                                    check(bmp.compress(Bitmap.CompressFormat.PNG, 100, png))
                                    pngBytes = png.toByteArray()
                                    if (frameVersion.get() == snap.ver) {
                                        frame.set(pngBytes)
                                    }
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                        exchange.responseHeaders.set("Content-Type", "image/png")
                        exchange.responseHeaders.set("Cache-Control", "no-store")
                        exchange.responseHeaders.set("ETag", ver)
                        pngBytes
                    }
                }
                requestedPath == "/state" && exchange.requestMethod == "GET" -> {
                    exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
                    exchange.responseHeaders.set("Cache-Control", "no-store")
                    stateJson.get().toByteArray()
                }
                requestedPath == "/primitives" && exchange.requestMethod == "GET" -> {
                    exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
                    exchange.responseHeaders.set("Cache-Control", "no-store")
                    primitivesJson.get().toByteArray()
                }
                requestedPath == "/perf" && exchange.requestMethod == "GET" -> {
                    exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
                    exchange.responseHeaders.set("Cache-Control", "no-store")
                    perfJson.get().toByteArray()
                }
                requestedPath == "/" && exchange.requestMethod == "GET" -> {
                    exchange.responseHeaders.set("Content-Type", "text/html; charset=utf-8")
                    livePage.toByteArray()
                }
                requestedPath == "/score" && exchange.requestMethod == "POST" &&
                    exchange.requestHeaders.getFirst("X-TriangleList-Live") == "1" -> {
                    val script = exchange.requestBody.readAllBytes().decodeToString()
                    val item = QueuedAction(WindowAction.Score(script))
                    actions.offer(item)
                    item.done.await(20, TimeUnit.SECONDS)
                    exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
                    stateJson.get().toByteArray()
                }
                requestedPath == "/action" && exchange.requestMethod == "POST" &&
                    exchange.requestHeaders.getFirst("X-TriangleList-Live") == "1" -> {
                    val command = exchange.requestBody.readNBytes(80).decodeToString().split(" ")
                    val action = when (command.first()) {
                        "compare" -> WindowAction.Compare
                        "back" -> WindowAction.Back
                        "close" -> WindowAction.Close
                        "enter" -> WindowAction.Enter
                        "reset" -> WindowAction.Reset
                        "text" -> WindowAction.Text(command.drop(1).joinToString(" "))
                        "tap" -> {
                            val x = command.getOrNull(1)?.toIntOrNull()
                            val y = command.getOrNull(2)?.toIntOrNull()
                            if (x != null && y != null) WindowAction.Tap(x, y) else null
                        }
                        "down" -> {
                            val x = command.getOrNull(1)?.toIntOrNull()
                            val y = command.getOrNull(2)?.toIntOrNull()
                            if (x != null && y != null) WindowAction.Pointer(MotionEvent.ACTION_DOWN, x, y) else null
                        }
                        "move" -> {
                            val x = command.getOrNull(1)?.toIntOrNull()
                            val y = command.getOrNull(2)?.toIntOrNull()
                            if (x != null && y != null) WindowAction.Pointer(MotionEvent.ACTION_MOVE, x, y) else null
                        }
                        "up" -> {
                            val x = command.getOrNull(1)?.toIntOrNull()
                            val y = command.getOrNull(2)?.toIntOrNull()
                            if (x != null && y != null) WindowAction.Pointer(MotionEvent.ACTION_UP, x, y) else null
                        }
                        "cancel" -> {
                            val x = command.getOrNull(1)?.toIntOrNull()
                            val y = command.getOrNull(2)?.toIntOrNull()
                            if (x != null && y != null) WindowAction.Pointer(MotionEvent.ACTION_CANCEL, x, y) else null
                        }
                        "drag" -> {
                            val x1 = command.getOrNull(1)?.toIntOrNull()
                            val y1 = command.getOrNull(2)?.toIntOrNull()
                            val x2 = command.getOrNull(3)?.toIntOrNull()
                            val y2 = command.getOrNull(4)?.toIntOrNull()
                            if (x1 != null && y1 != null && x2 != null && y2 != null) WindowAction.Drag(x1, y1, x2, y2) else null
                        }
                        "pinch" -> {
                            val cx = command.getOrNull(1)?.toIntOrNull()
                            val cy = command.getOrNull(2)?.toIntOrNull()
                            val scale = command.getOrNull(3)?.toFloatOrNull()
                            if (cx != null && cy != null && scale != null) WindowAction.Pinch(cx, cy, scale) else null
                        }
                        else -> null
                    }
                    action?.let {
                        val item = QueuedAction(it)
                        actions.offer(item)
                        item.done.await(5, TimeUnit.SECONDS)
                        exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
                        stateJson.get().toByteArray()
                    }
                }
                else -> null
            }
            if (status == 304) {
                exchange.sendResponseHeaders(304, -1)
                exchange.responseBody.close()
            } else {
                exchange.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                exchange.responseBody.use { response -> body?.let(response::write) }
            }
        }
        server.start()
        println("LIVE_ACTIVITY_URL=http://127.0.0.1:${server.address.port}/")
        val addressFile = File("build/mobile-activity-journey/live-url.txt")
        addressFile.parentFile.mkdirs()
        addressFile.writeText("http://127.0.0.1:${server.address.port}/")
        val rawFrameFile = File("build/mobile-activity-journey/frame.rgba")
        var rawRaf: java.io.RandomAccessFile? = null
        var rawMap: java.nio.MappedByteBuffer? = null
        var rawCapacity = 0
        var cachedBitmap: Bitmap? = null
        var prevPixels: ByteArray? = null
        var diffScratchBuf: java.nio.ByteBuffer? = null
        var rawBgraScratch: ByteArray? = null
        var snapScratchA: ByteArray? = null
        var snapScratchB: ByteArray? = null
        var useSnapA = true
        var lastToastCount = ShadowToast.shownToastCount()
        var lastToastObj: android.widget.Toast? = ShadowToast.getLatestToast()
        var activeToastText: String? = null
        var toastStartNs = 0L
        var toastUntilNs = 0L
        val toastBgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(235, 48, 48, 48)
        }
        val toastTextPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = android.graphics.Paint.Align.LEFT
        }
        val statusBarBgPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(245, 245, 245)
        }
        val statusBarTextPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(32, 32, 32)
            textSize = 36f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val navBarBgPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(245, 245, 245)
        }
        val navPillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(95, 99, 104)
        }
        val dimPaint = android.graphics.Paint()
        val animHandlerClass = runCatching { Class.forName("android.animation.AnimationHandler") }.getOrNull()
        val animGetInstance = runCatching { animHandlerClass?.getDeclaredMethod("getInstance")?.apply { isAccessible = true } }.getOrNull()
        val animDoFrame = runCatching {
            animHandlerClass?.getDeclaredMethod("doAnimationFrame", Long::class.javaPrimitiveType)?.apply { isAccessible = true }
        }.getOrNull()
        val animCount = runCatching {
            animHandlerClass?.getDeclaredMethod("getAnimationCount")?.apply { isAccessible = true }
        }.getOrNull()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val looper = shadowOf(Looper.getMainLooper())
                lateinit var liveActivity: MainActivity
                fun applySysInsets(act: MainActivity) {
                    val sysInsets = android.view.WindowInsets.Builder()
                        .setInsets(android.view.WindowInsets.Type.statusBars(), android.graphics.Insets.of(0, 89, 0, 0))
                        .setInsets(android.view.WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, 135))
                        .build()
                    act.window.decorView.setOnApplyWindowInsetsListener { v, _ ->
                        v.onApplyWindowInsets(sysInsets)
                    }
                    act.window.decorView.dispatchApplyWindowInsets(sysInsets)
                    act.window.decorView.requestLayout()
                }
                scenario.onActivity { act ->
                    liveActivity = act
                    applySysInsets(act)
                }
                looper.idleFor(50, TimeUnit.MILLISECONDS)
                val appIconDrawable = runCatching { liveActivity.applicationInfo.loadIcon(liveActivity.packageManager) }.getOrNull()
                val imm = liveActivity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                val shadowImm = shadowOf(imm)
                val kbBgPaint = android.graphics.Paint().apply { color = android.graphics.Color.rgb(27, 28, 30) }
                val kbKeyPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(64, 66, 70) }
                val kbActPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(50, 72, 110) }
                val kbTextPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textSize = 54f
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                val kbLabels = arrayOf(
                    arrayOf("1", "2", "3", "-"),
                    arrayOf("4", "5", "6", "␣"),
                    arrayOf("7", "8", "9", "⌫"),
                    arrayOf(",", "0", ".", "→|"),
                )
                var kbForcedByTap = false
                fun focusedNumericEdit(dialog: android.app.Dialog?): android.widget.EditText? {
                    val v = (dialog?.currentFocus ?: liveActivity.currentFocus ?: (dialog?.window?.decorView ?: liveActivity.window.decorView).findFocus()) as? android.widget.EditText ?: return null
                    val cls = v.inputType and android.text.InputType.TYPE_MASK_CLASS
                    return if (cls == android.text.InputType.TYPE_CLASS_NUMBER || cls == android.text.InputType.TYPE_CLASS_PHONE) v else null
                }
                fun isNumericKbVisible(dialog: android.app.Dialog?): Boolean {
                    val et = focusedNumericEdit(dialog)
                    if (et == null) {
                        kbForcedByTap = false
                        return false
                    }
                    return shadowImm.isSoftInputVisible || kbForcedByTap
                }
                fun syncKbAfterTap(sx: Int, sy: Int, dialog: android.app.Dialog?) {
                    val et = focusedNumericEdit(dialog)
                    if (et != null) {
                        val loc = IntArray(2)
                        et.getLocationOnScreen(loc)
                        if (sx in loc[0] until (loc[0] + et.width) && sy in loc[1] until (loc[1] + et.height)) {
                            kbForcedByTap = true
                        }
                    } else {
                        kbForcedByTap = false
                    }
                }
                val statusIconPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.rgb(32, 32, 32)
                    style = android.graphics.Paint.Style.FILL
                }
                val statusStrokePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.rgb(32, 32, 32)
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 3.5f
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
                val navBtnPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.rgb(95, 99, 104)
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 5f
                    strokeCap = android.graphics.Paint.Cap.ROUND
                    strokeJoin = android.graphics.Paint.Join.ROUND
                }
                val kbBarPaint = android.graphics.Paint().apply { color = android.graphics.Color.rgb(30, 32, 34) }
                val kbIconPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.rgb(190, 195, 202)
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 3.5f
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
                val timeFmt = java.time.format.DateTimeFormatter.ofPattern("H:mm")
                fun performBack(dialog: android.app.Dialog?) {
                    val popups = activePopupViews(liveActivity.window.decorView, dialog?.window?.decorView ?: liveActivity.window.decorView)
                    val kbEt = if (isNumericKbVisible(dialog)) focusedNumericEdit(dialog) else null
                    if (popups.isNotEmpty()) {
                        val popup = popups.last()
                        popup.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK))
                        popup.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK))
                    } else if (kbEt != null) {
                        kbForcedByTap = false
                        imm.hideSoftInputFromWindow(kbEt.windowToken, 0)
                    } else if (dialog != null) {
                        dialog.onBackPressed()
                    } else {
                        liveActivity.onBackPressedDispatcher.onBackPressed()
                    }
                }
                fun handleKbTap(x: Int, y: Int, dialog: android.app.Dialog?): Boolean {
                    val et = focusedNumericEdit(dialog) ?: return false
                    if (!isNumericKbVisible(dialog) || y !in 1423 until 2205) return false
                    if (y >= 2113) {
                        if (x < 220) {
                            kbForcedByTap = false
                            imm.hideSoftInputFromWindow(et.windowToken, 0)
                        }
                        return true
                    }
                    if (y < 1513) return true
                    val col = (x * 4 / 1080).coerceIn(0, 3)
                    val row = ((y - 1513) * 4 / 600).coerceIn(0, 3)
                    val key = kbLabels[row][col]
                    when (key) {
                        "⌫" -> {
                            et.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DEL))
                            et.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DEL))
                        }
                        "→|" -> {
                            val next = et.focusSearch(android.view.View.FOCUS_FORWARD)
                            et.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT)
                            if (next != null && next !== et) next.requestFocus()
                        }
                        else -> {
                            val ch = if (key == "␣") " " else key
                            val s = et.selectionStart.coerceAtLeast(0)
                            val e = et.selectionEnd.coerceAtLeast(s)
                            et.editableText?.replace(minOf(s, e), maxOf(s, e), ch)
                        }
                    }
                    return true
                }
                org.robolectric.shadows.ShadowChoreographer.setPaused(true)
                val animHandler = runCatching { animGetInstance?.invoke(null) }.getOrNull()
                var lastDrawNs = 0L
                var lastDiffNs = 0L
                var lastCopyNs = 0L
                var lastMapNs = 0L
                fun render(): Boolean {
                    var rendered = false
                    run {
                        val activity = liveActivity
                        if (animHandler != null) {
                            val cnt = runCatching { (animCount?.invoke(animHandler) as? Int) ?: 0 }.getOrDefault(0)
                            if (cnt > 0) {
                                runCatching { animDoFrame?.invoke(animHandler, SystemClock.uptimeMillis()) }
                            }
                        }
                        val tDraw0 = System.nanoTime()
                        val dialog = ShadowAlertDialog.getLatestDialog()?.takeIf { it.isShowing }
                        val actDecor = activity.window.decorView
                        if (actDecor.width < 2 || actDecor.height < 2) return@run
                        val width = actDecor.width / 2
                        val height = actDecor.height / 2
                        val bitmap = cachedBitmap?.takeIf { it.width == width && it.height == height } ?: run {
                            cachedBitmap?.recycle()
                            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { cachedBitmap = it }
                        }
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(android.graphics.Color.WHITE)
                        canvas.scale(0.5f, 0.5f)
                        actDecor.draw(canvas)
                        val actLoc = IntArray(2)
                        actDecor.getLocationOnScreen(actLoc)
                        // Status bar (top 89px) & 3-button navigation bar (bottom 135px)
                        canvas.drawRect(0f, 0f, actDecor.width.toFloat(), 89f, statusBarBgPaint)
                        canvas.drawText(java.time.LocalTime.now().format(timeFmt), 42f, 58f, statusBarTextPaint)
                        // Signal bars, Wi-Fi, Battery on right side of status bar
                        val sigX = 890f
                        for (b in 0..3) {
                            val bh = 8f + b * 6f
                            canvas.drawRect(sigX + b * 9f, 58f - bh, sigX + b * 9f + 6f, 58f, statusIconPaint)
                        }
                        val wifiCx = 954f
                        val wifiCy = 56f
                        canvas.drawCircle(wifiCx, wifiCy, 3f, statusIconPaint)
                        canvas.drawArc(android.graphics.RectF(wifiCx - 10f, wifiCy - 10f, wifiCx + 10f, wifiCy + 10f), -135f, 90f, false, statusStrokePaint)
                        canvas.drawArc(android.graphics.RectF(wifiCx - 18f, wifiCy - 18f, wifiCx + 18f, wifiCy + 18f), -135f, 90f, false, statusStrokePaint)
                        canvas.drawRect(994f, 34f, 1020f, 58f, statusStrokePaint)
                        canvas.drawRect(1002f, 30f, 1012f, 34f, statusIconPaint)
                        canvas.drawRect(996f, 40f, 1018f, 56f, statusIconPaint)

                        val navTop = (actDecor.height - 135).toFloat()
                        canvas.drawRect(0f, navTop, actDecor.width.toFloat(), actDecor.height.toFloat(), navBarBgPaint)
                        val navCy = navTop + 67.5f
                        // Left: Recents (3 vertical lines)
                        for (dx in listOf(-14f, 0f, 14f)) {
                            canvas.drawLine(240f + dx, navCy - 18f, 240f + dx, navCy + 18f, navBtnPaint)
                        }
                        // Center: Home (rounded square)
                        canvas.drawRoundRect(android.graphics.RectF(520f, navCy - 20f, 560f, navCy + 20f), 10f, 10f, navBtnPaint)
                        // Right: Back (<)
                        canvas.drawLine(850f, navCy - 18f, 830f, navCy, navBtnPaint)
                        canvas.drawLine(830f, navCy, 850f, navCy + 18f, navBtnPaint)

                        if (dialog != null) {
                            val dlgDecor = dialog.window?.decorView
                            val dimAmt = (dialog.window?.attributes?.dimAmount ?: 0.6f).coerceIn(0f, 1f)
                            dimPaint.color = android.graphics.Color.argb((dimAmt * 255).toInt(), 0, 0, 0)
                            canvas.drawRect(0f, 0f, actDecor.width.toFloat(), actDecor.height.toFloat(), dimPaint)
                            if (dlgDecor != null && dlgDecor.width > 0 && dlgDecor.height > 0) {
                                val dlgLoc = IntArray(2)
                                dlgDecor.getLocationOnScreen(dlgLoc)
                                canvas.save()
                                canvas.translate((dlgLoc[0] - actLoc[0]).toFloat(), (dlgLoc[1] - actLoc[1]).toFloat())
                                dlgDecor.draw(canvas)
                                canvas.restore()
                            }
                        }
                        for (popup in activePopupViews(actDecor, dialog?.window?.decorView ?: actDecor)) {
                            val popLoc = IntArray(2)
                            popup.getLocationOnScreen(popLoc)
                            canvas.save()
                            canvas.translate((popLoc[0] - actLoc[0]).toFloat(), (popLoc[1] - actLoc[1]).toFloat())
                            popup.draw(canvas)
                            canvas.restore()
                        }
                        val curToastCount = ShadowToast.shownToastCount()
                        val curToastObj = ShadowToast.getLatestToast()
                        val nowToastNs = System.nanoTime()
                        if (curToastCount != lastToastCount || curToastObj !== lastToastObj) {
                            lastToastCount = curToastCount
                            lastToastObj = curToastObj
                            activeToastText = ShadowToast.getTextOfLatestToast()?.takeIf { it.isNotBlank() }
                            if (activeToastText != null) {
                                toastStartNs = nowToastNs
                                toastUntilNs = nowToastNs + 2_000_000_000L
                            } else {
                                toastUntilNs = 0L
                            }
                        }
                        if (activeToastText != null && nowToastNs >= toastUntilNs) {
                            activeToastText = null
                        }
                        activeToastText?.let { msg ->
                            val fadeIn = ((nowToastNs - toastStartNs) / 150_000_000f).coerceIn(0f, 1f)
                            val fadeOut = ((toastUntilNs - nowToastNs) / 300_000_000f).coerceIn(0f, 1f)
                            val alphaFactor = minOf(fadeIn, fadeOut)
                            val density = activity.resources.displayMetrics.density
                            toastTextPaint.textSize = 14f * density
                            val iconSize = (22f * density).toInt()
                            val iconGap = if (appIconDrawable != null) 10f * density else 0f
                            val textW = toastTextPaint.measureText(msg)
                            val padX = 18f * density
                            val padY = 12f * density
                            val fm = toastTextPaint.fontMetrics
                            val contentW = (if (appIconDrawable != null) iconSize + iconGap else 0f) + textW
                            val boxW = (contentW + padX * 2f).coerceAtMost(actDecor.width * 0.88f)
                            val boxH = maxOf((fm.descent - fm.ascent), iconSize.toFloat()) + padY * 2f
                            val cx = actDecor.width / 2f
                            val cy = actDecor.height * 0.887f
                            val rect = android.graphics.RectF(cx - boxW / 2f, cy - boxH / 2f, cx + boxW / 2f, cy + boxH / 2f)
                            toastBgPaint.alpha = (235 * alphaFactor).toInt()
                            toastTextPaint.alpha = (255 * alphaFactor).toInt()
                            canvas.drawRoundRect(rect, boxH / 2f, boxH / 2f, toastBgPaint)
                            var curX = rect.left + padX
                            if (appIconDrawable != null) {
                                val iy = (cy - iconSize / 2f).toInt()
                                appIconDrawable.setBounds(curX.toInt(), iy, curX.toInt() + iconSize, iy + iconSize)
                                appIconDrawable.alpha = (255 * alphaFactor).toInt()
                                appIconDrawable.draw(canvas)
                                curX += iconSize + iconGap
                            }
                            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
                            canvas.drawText(msg, curX, baseline, toastTextPaint)
                        }
                        if (isNumericKbVisible(dialog)) {
                            canvas.drawRect(0f, 1423f, actDecor.width.toFloat(), 2205f, kbBgPaint)
                            canvas.drawRect(0f, 1423f, actDecor.width.toFloat(), 1513f, kbBarPaint)
                            // Top Gboard-style icon strip: 4 rounded squares, clipboard, translate, gear, mic with slash
                            val topCy = 1468f
                            for (r in 0..1) {
                                for (c in 0..1) {
                                    val rx = 74f + c * 18f
                                    val ry = topCy - 16f + r * 18f
                                    canvas.drawRoundRect(android.graphics.RectF(rx, ry, rx + 13f, ry + 13f), 3.5f, 3.5f, kbIconPaint)
                                }
                            }
                            // Clipboard
                            canvas.drawRoundRect(android.graphics.RectF(286f, topCy - 14f, 316f, topCy + 18f), 4f, 4f, kbIconPaint)
                            canvas.drawRoundRect(android.graphics.RectF(295f, topCy - 19f, 307f, topCy - 11f), 2f, 2f, kbIconPaint)
                            // Translate (two overlapping rounded squares)
                            canvas.drawRoundRect(android.graphics.RectF(492f, topCy - 16f, 514f, topCy + 6f), 4f, 4f, kbIconPaint)
                            canvas.drawRoundRect(android.graphics.RectF(508f, topCy - 4f, 530f, topCy + 18f), 4f, 4f, kbIconPaint)
                            // Gear (circle + 8 radial teeth)
                            val gearCx = 720f
                            canvas.drawCircle(gearCx, topCy, 9f, kbIconPaint)
                            for (i in 0 until 8) {
                                val ang = i * Math.PI / 4.0
                                val cos = kotlin.math.cos(ang).toFloat()
                                val sin = kotlin.math.sin(ang).toFloat()
                                canvas.drawLine(gearCx + cos * 11f, topCy + sin * 11f, gearCx + cos * 16f, topCy + sin * 16f, kbIconPaint)
                            }
                            // Mic with diagonal slash
                            val micCx = 990f
                            canvas.drawRoundRect(android.graphics.RectF(micCx - 7f, topCy - 18f, micCx + 7f, topCy + 2f), 7f, 7f, kbIconPaint)
                            canvas.drawArc(android.graphics.RectF(micCx - 13f, topCy - 6f, micCx + 13f, topCy + 10f), 0f, 180f, false, kbIconPaint)
                            canvas.drawLine(micCx, topCy + 10f, micCx, topCy + 18f, kbIconPaint)
                            canvas.drawLine(micCx - 16f, topCy - 16f, micCx + 16f, topCy + 16f, kbIconPaint)

                            val padX = 14f
                            val padY = 12f
                            val cellW = actDecor.width / 4f
                            val cellH = 600f / 4f
                            val fmKb = kbTextPaint.fontMetrics
                            for (r in 0..3) {
                                for (c in 0..3) {
                                    val l = c * cellW + padX
                                    val t = 1513f + r * cellH + padY
                                    val ri = (c + 1) * cellW - padX
                                    val b = 1513f + (r + 1) * cellH - padY
                                    val paint = if (c == 3) kbActPaint else kbKeyPaint
                                    canvas.drawRoundRect(android.graphics.RectF(l, t, ri, b), 44f, 44f, paint)
                                    val by = (t + b) / 2f - (fmKb.ascent + fmKb.descent) / 2f
                                    canvas.drawText(kbLabels[r][c], (l + ri) / 2f, by, kbTextPaint)
                                }
                            }
                            canvas.drawText("⌄", 110f, 2170f, kbTextPaint)
                            // Bottom-right small keyboard icon
                            val kbIx = 954f
                            val kbIy = 2144f
                            canvas.drawRoundRect(android.graphics.RectF(kbIx, kbIy, kbIx + 46f, kbIy + 32f), 5f, 5f, kbIconPaint)
                            for (kr in 0..1) {
                                for (kc in 0..3) {
                                    val kx = kbIx + 7f + kc * 9f
                                    val ky = kbIy + 7f + kr * 8f
                                    canvas.drawRect(kx, ky, kx + 5f, ky + 4f, kbIconPaint)
                                }
                            }
                            canvas.drawLine(kbIx + 11f, kbIy + 25f, kbIx + 35f, kbIy + 25f, kbIconPaint)
                        }
                        val tDiff0 = System.nanoTime()
                        lastDrawNs = tDiff0 - tDraw0
                        val byteCount = width * height * 4
                        val curPixels = prevPixels?.takeIf { it.size == byteCount } ?: ByteArray(byteCount)
                        val changed = prevPixels?.size != byteCount || run {
                            val tmp = diffScratchBuf?.takeIf { it.capacity() == byteCount } ?: java.nio.ByteBuffer.allocate(byteCount).also { diffScratchBuf = it }
                            tmp.clear()
                            bitmap.copyPixelsToBuffer(tmp)
                            val arr = tmp.array()
                            val diff = !java.util.Arrays.equals(curPixels, arr)
                            if (diff) System.arraycopy(arr, 0, curPixels, 0, byteCount)
                            diff
                        }
                        if (prevPixels == null || prevPixels!!.size != byteCount) {
                            bitmap.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(curPixels))
                            prevPixels = curPixels
                        }
                        val tCopy0 = System.nanoTime()
                        lastDiffNs = tCopy0 - tDiff0
                        if (!changed && frameVersion.get() > 0) return@run

                        val ver = frameVersion.incrementAndGet()
                        val totalBytes = 16 + byteCount
                        if (rawMap == null || rawCapacity < totalBytes) {
                            rawRaf?.close()
                            val raf = java.io.RandomAccessFile(rawFrameFile, "rw")
                            raf.setLength(totalBytes.toLong())
                            val mapped = raf.channel.map(java.nio.channels.FileChannel.MapMode.READ_WRITE, 0, totalBytes.toLong())
                            mapped.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                            rawRaf = raf
                            rawMap = mapped
                            rawCapacity = totalBytes
                        }
                        val tMap0 = System.nanoTime()
                        rawMap?.let { buf ->
                            val outBytes = if (isBitmapBgra) {
                                curPixels
                            } else {
                                val scratch = rawBgraScratch?.takeIf { it.size == byteCount } ?: ByteArray(byteCount).also { rawBgraScratch = it }
                                var i = 0
                                while (i < byteCount) {
                                    scratch[i] = curPixels[i + 2]
                                    scratch[i + 1] = curPixels[i + 1]
                                    scratch[i + 2] = curPixels[i]
                                    scratch[i + 3] = curPixels[i + 3]
                                    i += 4
                                }
                                scratch
                            }
                            buf.position(0)
                            buf.putInt(0x544C4458) // "TLDX"
                            buf.putInt(width)
                            buf.putInt(height)
                            buf.putInt(0) // commit guard: 0 while writing
                            buf.put(outBytes)
                            buf.putInt(12, ver.toInt()) // publish version last
                        }
                        lastMapNs = System.nanoTime() - tMap0
                        val snapBuf = if (useSnapA) {
                            (snapScratchA?.takeIf { it.size == byteCount } ?: ByteArray(byteCount).also { snapScratchA = it })
                        } else {
                            (snapScratchB?.takeIf { it.size == byteCount } ?: ByteArray(byteCount).also { snapScratchB = it })
                        }
                        useSnapA = !useSnapA
                        System.arraycopy(curPixels, 0, snapBuf, 0, byteCount)
                        latestSnapshot.set(PngSnapshot(ver, width, height, snapBuf))
                        frame.set(null)
                        lastCopyNs = System.nanoTime() - tCopy0 - lastMapNs
                        val focusedId = (dialog?.currentFocus ?: activity.currentFocus)?.id
                            ?.takeIf { it > 0 }
                            ?.let { runCatching { activity.resources.getResourceEntryName(it) }.getOrNull() }
                        val area = String.format(java.util.Locale.US, "%.2f", activity.trianglelist.getArea())
                        val pagesCount = activity.paperOutputState?.pages?.size ?: -1
                        stateJson.set(
                            """{"ver":$ver,"triCount":${activity.trianglelist.size()},"area":$area,"dialog":${dialog != null},"pages":$pagesCount,"focus":${focusedId?.let { "\"$it\"" } ?: "null"}}""",
                        )
                        rendered = true
                    }
                    return rendered
                }

                looper.idleFor(100, TimeUnit.MILLISECONDS)
                render()
                var shouldClose = false
                var lastTickNs = System.nanoTime()
                var activeUntilNs = 0L
                var lastFrameChangeNs = 0L
                var pointerDownTime = 0L
                var pointerTargetView: android.view.View? = null
                while (!shouldClose) {
                    val nowBeforePollNs = System.nanoTime()
                    val pollMs = if (nowBeforePollNs < activeUntilNs) 16L else 100L
                    val first = actions.poll(pollMs, TimeUnit.MILLISECONDS)
                    val batch = mutableListOf<QueuedAction>()
                    if (first != null) {
                        batch.add(first)
                        actions.drainTo(batch)
                    }
                    var loopIdleNs = 0L
                    var loopComposeNs = 0L
                    var loopDispatchNs = 0L
                    val hasDialogNow = ShadowAlertDialog.getLatestDialog()?.isShowing == true
                    for (item in batch) {
                        val stepMs = ((item.receivedAtNs - lastTickNs) / 1_000_000L).coerceIn(0L, 250L)
                        if (stepMs > 0L) {
                            val t0 = System.nanoTime()
                            looper.idleFor(stepMs, TimeUnit.MILLISECONDS)
                            val t1 = System.nanoTime()
                            if (hasDialogNow) compose.mainClock.advanceTimeBy(stepMs)
                            val t2 = System.nanoTime()
                            loopIdleNs += (t1 - t0)
                            loopComposeNs += (t2 - t1)
                            lastTickNs += stepMs * 1_000_000L
                        }
                        val td0 = System.nanoTime()
                        val action = item.action
                        if (action == WindowAction.Close) {
                            shouldClose = true
                            item.done.countDown()
                            continue
                        }
                        val activity = liveActivity
                        run {
                            val dialog = ShadowAlertDialog.getLatestDialog()?.takeIf { it.isShowing }
                            when (action) {
                                WindowAction.Compare -> if (dialog == null) {
                                    activity.onOptionsItemSelected(RoboMenuItem(R.id.action_paper_output))
                                }
                                WindowAction.Back -> performBack(dialog)
                                WindowAction.Reset -> {
                                    kbForcedByTap = false
                                    dialog?.dismiss()
                                    imm.hideSoftInputFromWindow((dialog?.window?.decorView ?: activity.window.decorView).windowToken, 0)
                                    activity.window.decorView.clearFocus()
                                    if (activity.deductionMode) {
                                        activity.fab_deduction.performClick()
                                    }
                                    val mv = activity.findViewById<MyView>(R.id.my_view)
                                    if (mv != null && mv.isDebug_) {
                                        activity.findViewById<android.view.View>(R.id.fab_debug)?.performClick()
                                    }
                                    activity.replaceDrawing(MainActivity.REPLACE_WITH_NEW)
                                    activity.fab_undo.backgroundTintList = activity.getColorStateList(R.color.colorAccent)
                                    activity.findViewById<android.widget.Spinner>(R.id.editParentConnect2)?.setSelection(0)
                                    activity.findViewById<android.widget.Spinner>(R.id.editParentConnect1)?.setSelection(0)
                                    looper.idleFor(50, TimeUnit.MILLISECONDS)
                                }
                                WindowAction.Enter -> {
                                    val focused = (dialog?.currentFocus ?: activity.currentFocus)
                                    if (focused != null) {
                                        focused.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER))
                                        focused.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ENTER))
                                    }
                                }
                                is WindowAction.Text -> {
                                    val focused = (dialog?.currentFocus ?: activity.currentFocus) as? android.widget.EditText
                                    focused?.setText(action.value)
                                    focused?.setSelection(action.value.length)
                                }
                                is WindowAction.Score -> {
                                    UiOperationScore.play(activity, UiOperationScore.parse(action.script)) {}
                                }
                                is WindowAction.Pointer -> {
                                    if (action.kind == MotionEvent.ACTION_DOWN && action.y >= 2205) {
                                        if (action.x >= 720) performBack(dialog)
                                        pointerDownTime = 0L
                                        pointerTargetView = null
                                        return@run
                                    }
                                    if (action.kind != MotionEvent.ACTION_DOWN && pointerDownTime == 0L && action.y >= 2205) {
                                        return@run
                                    }
                                    if (action.kind == MotionEvent.ACTION_DOWN && handleKbTap(action.x, action.y, dialog)) {
                                        pointerDownTime = 0L
                                        pointerTargetView = null
                                        return@run
                                    }
                                    if (action.kind != MotionEvent.ACTION_DOWN && pointerDownTime == 0L && isNumericKbVisible(dialog) && action.y in 1423 until 2205) {
                                        return@run
                                    }
                                    val window = dialog?.window ?: activity.window
                                    val baseView = window.decorView
                                    val sx = action.x
                                    val sy = action.y
                                    val targetView = if (action.kind == MotionEvent.ACTION_DOWN || pointerDownTime == 0L) {
                                        val popups = activePopupViews(baseView, activity.window.decorView)
                                        val hitPopup = popups.lastOrNull { p ->
                                            val pl = IntArray(2)
                                            p.getLocationOnScreen(pl)
                                            sx in pl[0] until (pl[0] + p.width) && sy in pl[1] until (pl[1] + p.height)
                                        }
                                        (hitPopup ?: popups.lastOrNull() ?: baseView).also {
                                            pointerDownTime = SystemClock.uptimeMillis()
                                            pointerTargetView = it
                                        }
                                    } else {
                                        pointerTargetView?.takeIf { it.isAttachedToWindow } ?: baseView
                                    }
                                    val targetLoc = IntArray(2)
                                    targetView.getLocationOnScreen(targetLoc)
                                    val tx = (sx - targetLoc[0]).toFloat()
                                    val ty = (sy - targetLoc[1]).toFloat()
                                    val evTime = if (action.kind == MotionEvent.ACTION_DOWN) pointerDownTime else SystemClock.uptimeMillis()
                                    val event = MotionEvent.obtain(pointerDownTime, evTime, action.kind, tx, ty, 0)
                                    try {
                                        targetView.dispatchTouchEvent(event)
                                    } finally {
                                        event.recycle()
                                    }
                                    if (action.kind == MotionEvent.ACTION_UP) {
                                        syncKbAfterTap(sx, sy, dialog)
                                    }
                                    if (action.kind == MotionEvent.ACTION_UP || action.kind == MotionEvent.ACTION_CANCEL) {
                                        pointerDownTime = 0L
                                        pointerTargetView = null
                                    }
                                }
                                is WindowAction.Tap -> {
                                    if (action.y >= 2205) {
                                        if (action.x >= 720) performBack(dialog)
                                        return@run
                                    }
                                    if (handleKbTap(action.x, action.y, dialog)) return@run
                                    val window = dialog?.window ?: activity.window
                                    val baseView = window.decorView
                                    val sx = action.x
                                    val sy = action.y
                                    val popups = activePopupViews(baseView, activity.window.decorView)
                                    val hitPopup = popups.lastOrNull { p ->
                                        val pl = IntArray(2)
                                        p.getLocationOnScreen(pl)
                                        sx in pl[0] until (pl[0] + p.width) && sy in pl[1] until (pl[1] + p.height)
                                    }
                                    val targetView = hitPopup ?: popups.lastOrNull() ?: baseView
                                    val targetLoc = IntArray(2)
                                    targetView.getLocationOnScreen(targetLoc)
                                    val tx = (sx - targetLoc[0]).toFloat()
                                    val ty = (sy - targetLoc[1]).toFloat()
                                    val time = SystemClock.uptimeMillis()
                                    for (kind in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                                        val event = MotionEvent.obtain(time, time, kind, tx, ty, 0)
                                        try {
                                            targetView.dispatchTouchEvent(event)
                                        } finally {
                                            event.recycle()
                                        }
                                    }
                                    syncKbAfterTap(sx, sy, dialog)
                                }
                                is WindowAction.Drag -> {
                                    val window = dialog?.window ?: activity.window
                                    UiOperationScore.dispatchDrag(window.decorView, action.x1.toFloat(), action.y1.toFloat(), action.x2.toFloat(), action.y2.toFloat())
                                }
                                is WindowAction.Pinch -> {
                                    val window = dialog?.window ?: activity.window
                                    UiOperationScore.dispatchPinch(window.decorView, action.cx.toFloat(), action.cy.toFloat(), action.scale)
                                }
                                WindowAction.Close -> Unit
                            }
                        }
                        loopDispatchNs += (System.nanoTime() - td0)
                    }
                    val nowNs = System.nanoTime()
                    val elapsedMs = ((nowNs - lastTickNs) / 1_000_000L).coerceIn(if (batch.isEmpty()) 1L else 0L, 250L)
                    lastTickNs = nowNs
                    if (elapsedMs > 0L) {
                        val t0 = System.nanoTime()
                        looper.idleFor(elapsedMs, TimeUnit.MILLISECONDS)
                        val t1 = System.nanoTime()
                        if (hasDialogNow || ShadowAlertDialog.getLatestDialog()?.isShowing == true) {
                            compose.mainClock.advanceTimeBy(elapsedMs)
                        }
                        val t2 = System.nanoTime()
                        loopIdleNs += (t1 - t0)
                        loopComposeNs += (t2 - t1)
                    }
                    batch.forEach { it.done.countDown() }
                    val skipRenderForQueuedMove = batch.size == 1 &&
                        (batch[0].action as? WindowAction.Pointer)?.kind == MotionEvent.ACTION_DOWN &&
                        actions.isNotEmpty()
                    val changed = if (skipRenderForQueuedMove) false else render()
                    if (batch.isNotEmpty()) {
                        perfJson.set(
                            """{"idleMs":${"%.2f".format(loopIdleNs / 1e6)},"composeMs":${"%.2f".format(loopComposeNs / 1e6)},"dispatchMs":${"%.2f".format(loopDispatchNs / 1e6)},"drawMs":${"%.2f".format(lastDrawNs / 1e6)},"diffMs":${"%.2f".format(lastDiffNs / 1e6)},"copyMs":${"%.2f".format(lastCopyNs / 1e6)},"mapMs":${"%.2f".format(lastMapNs / 1e6)}}"""
                        )
                    }
                    if (batch.isNotEmpty()) {
                        activeUntilNs = nowNs + 500_000_000L
                    } else if (changed) {
                        if (nowNs - lastFrameChangeNs < 250_000_000L) {
                            activeUntilNs = nowNs + 300_000_000L
                        }
                        lastFrameChangeNs = nowNs
                    }
                }
            }
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            rawRaf?.close()
            server.stop(0)
        }
    }

    private val livePage = """
        <!doctype html><html lang="ja"><meta charset="utf-8"><title>TriangleList Android ライブ操作</title>
        <style>body{font:16px system-ui;background:#181a1d;color:white;margin:16px}
        button{margin:0 8px 8px 0;padding:8px}img{display:block;height:auto;max-width:100%;cursor:pointer}</style>
        <button onclick="send('compare')">DXF出力比較</button>
        <button onclick="send('reset')">新規</button>
        <button onclick="send('back')">戻る</button>
        <button onclick="send('close')">終了</button>
        <span id="meta" style="font-size:12px;color:#9aa0a6;margin-left:4px"></span><br>
        <input id="txt" placeholder="数値" style="width:72px;padding:6px" onkeydown="if(event.key==='Enter'){sendText().then(()=>send('enter'))}">
        <button onclick="sendText()">入力</button>
        <button onclick="send('enter')">確定</button>
        <img id="screen" alt="Androidアプリの画面">
        <script>
        const screenImage = document.getElementById("screen");
        const metaEl = document.getElementById("meta");
        let lastEtag = "";
        let inFlight = false;
        async function send(command) {
          const r = await fetch("/action", {method:"POST",headers:{"X-TriangleList-Live":"1"},body:command});
          if (r.ok) { try { const s = await r.json(); metaEl.textContent = s.triCount + "個 / " + s.area + "m²"; } catch {} }
          await refresh();
        }
        async function sendText() {
          const el = document.getElementById("txt");
          const val = el.value;
          el.value = "";
          await send("text " + val);
        }
        async function refresh() {
          if (inFlight) return;
          inFlight = true;
          try {
            const headers = lastEtag ? {"If-None-Match": lastEtag} : {};
            const response = await fetch("/frame", {headers});
            if (response.status === 200) {
              const etag = response.headers.get("ETag");
              if (etag) lastEtag = etag;
              const previous = screenImage.src;
              screenImage.src = URL.createObjectURL(await response.blob());
              if (previous.startsWith("blob:")) URL.revokeObjectURL(previous);
            }
          } finally {
            inFlight = false;
          }
        }
        let dragStart = null;
        function toDev(event) {
          const box = screenImage.getBoundingClientRect();
          return [
            Math.floor((event.clientX - box.left) * screenImage.naturalWidth * 2 / box.width),
            Math.floor((event.clientY - box.top) * screenImage.naturalHeight * 2 / box.height)
          ];
        }
        screenImage.onmousedown = event => { dragStart = toDev(event); };
        screenImage.onmouseup = event => {
          if (!dragStart) return;
          const [x1, y1] = dragStart;
          const [x2, y2] = toDev(event);
          dragStart = null;
          if (Math.hypot(x2 - x1, y2 - y1) > 12) send("drag " + x1 + " " + y1 + " " + x2 + " " + y2);
          else send("tap " + x2 + " " + y2);
        };
        screenImage.onwheel = event => {
          event.preventDefault();
          const [cx, cy] = toDev(event);
          send("pinch " + cx + " " + cy + " " + (event.deltaY < 0 ? 1.35 : 0.74));
        };
        refresh();
        setInterval(refresh, 250);
        </script></html>
    """.trimIndent()

    @Test
    fun blinkFabAnimatesAlphaOverOneSecond() {
        RuntimeEnvironment.setFontScale(0.85f)
        runCatching {
            android.animation.ValueAnimator::class.java
                .getMethod("setDurationScale", Float::class.javaPrimitiveType)
                .invoke(null, 1.0f)
        }
        val animHandlerClass = Class.forName("android.animation.AnimationHandler")
        val animGetInstance = animHandlerClass.getDeclaredMethod("getInstance").apply { isAccessible = true }
        val animDoFrame = animHandlerClass.getDeclaredMethod("doAnimationFrame", Long::class.javaPrimitiveType).apply { isAccessible = true }
        val animCount = animHandlerClass.getDeclaredMethod("getAnimationCount").apply { isAccessible = true }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val looper = shadowOf(Looper.getMainLooper())
                lateinit var act: MainActivity
                scenario.onActivity { act = it }
                org.robolectric.shadows.ShadowChoreographer.setPaused(true)
                looper.idleFor(100, TimeUnit.MILLISECONDS)
                val alphas = mutableListOf<Float>()
                val fab = act.findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.fab_down)
                act.blinkFAB(fab, 1)
                alphas.add(fab.alpha)
                val handler = animGetInstance.invoke(null)
                animDoFrame.invoke(handler, SystemClock.uptimeMillis())
                repeat(10) { idx ->
                    looper.idleFor(50, TimeUnit.MILLISECONDS)
                    animDoFrame.invoke(handler, SystemClock.uptimeMillis())
                    alphas.add(fab.alpha)
                    println("STEP_$idx cnt=${animCount.invoke(handler)} alpha=${fab.alpha} uptime=${SystemClock.uptimeMillis()}")
                }
                println("BLINK_ALPHAS=$alphas durationScale=${android.animation.ValueAnimator.getDurationScale()}")
                assertTrue("blinkFAB should change alpha during 1s: $alphas", alphas.distinct().size >= 3)
            }
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        }
    }

    @Test
    fun opensDrawingAndSavesFromAndroidExportPreview() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val csv = File(app.cacheDir, "preview-journey.csv")
        File("src/test/resources/route-case2.csv").copyTo(csv, overwrite = true)
        val artifacts = File("build/mobile-activity-journey")
        artifacts.mkdirs()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setAutoArrangeEnabled(true)
                activity.onOptionsItemSelected(RoboMenuItem(R.id.action_load_csv))
                answerReplaceWithoutSaving()
                val shadow = shadowOf(activity)
                val picker = generateSequence { shadow.nextStartedActivityForResult }
                    .first { it.intent.action == Intent.ACTION_OPEN_DOCUMENT }
                // Androidのファイル選択画面が返す結果を渡す。CSVを読むのはアプリ本体。
                shadow.receiveResult(picker.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(csv)))
            }
            val looper = shadowOf(Looper.getMainLooper())
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            var loaded = false
            while (!loaded && System.nanoTime() < deadline) {
                looper.idleFor(32, TimeUnit.MILLISECONDS)
                scenario.onActivity { loaded = it.trianglelist.size() > 1 }
                if (!loaded) Thread.sleep(20)
            }
            assertTrue("The activity did not open the drawing", loaded)
            var triangleCount = 0
            scenario.onActivity { triangleCount = it.trianglelist.size() }
            onView(isRoot()).captureRoboImage(File(artifacts, "01-drawing.png").path)

            // 図面出力ダイアログを開き、紙面プレビューから保存先の選択へ進む。
            // ネイティブ描画の Robolectric では入力欄 (OutlinedTextField) のある画面で Compose が落ち着かない
            // (2026-12-18 確認、単体の OutlinedTextField だけでも同じ)。このダイアログは Compose の待ち合わせを使わずに操作する。
            lateinit var saveLabel: String
            scenario.onActivity { activity ->
                activity.onOptionsItemSelected(RoboMenuItem(R.id.action_paper_output))
                saveLabel = activity.getString(R.string.paper_output_save)
            }
            val pagesDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            var pagesReady = false
            while (!pagesReady && System.nanoTime() < pagesDeadline) {
                looper.idleFor(32, TimeUnit.MILLISECONDS)
                scenario.onActivity { pagesReady = it.paperOutputState?.pages?.isNotEmpty() == true }
                if (!pagesReady) Thread.sleep(20)
            }
            assertTrue("図面出力ダイアログの紙面のページができない", pagesReady)
            looper.idleFor(32, TimeUnit.MILLISECONDS)
            scenario.onActivity { activity ->
                val form = checkNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
                val root = checkNotNull(form.window).decorView
                root.captureRoboImage(File(artifacts, "02a-output-form.png").path)
                check(clickComposeButton(root, saveLabel)) { "保存ボタンが押せない" }
            }
            val saveDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            var saveOpened = false
            while (!saveOpened && System.nanoTime() < saveDeadline) {
                looper.idleFor(32, TimeUnit.MILLISECONDS)
                scenario.onActivity { activity ->
                    saveOpened = generateSequence { shadowOf(activity).nextStartedActivityForResult }
                        .any { it.intent.action == Intent.ACTION_CREATE_DOCUMENT }
                }
                if (!saveOpened) Thread.sleep(20)
            }
            assertTrue("図面出力から保存先の選択が開かない", saveOpened)

            scenario.recreate()
            scenario.onActivity { activity ->
                assertTrue("The recreated view was not attached", activity.isViewAttached)
                assertEquals("The recreated canvas lost triangles", triangleCount,
                    activity.findViewById<MyView>(R.id.my_view).trianglelist.size())
            }
            onView(isRoot()).captureRoboImage(File(artifacts, "05-recreated.png").path)
        }
    }

    @Test
    @Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-night-450dpi")
    fun resetRestoresInitialStateAndButtonsRemainResponsive() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val looper = shadowOf(Looper.getMainLooper())
            lateinit var act: MainActivity
            scenario.onActivity {
                act = it
                val sysInsets = android.view.WindowInsets.Builder()
                    .setInsets(android.view.WindowInsets.Type.statusBars(), android.graphics.Insets.of(0, 89, 0, 0))
                    .setInsets(android.view.WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, 135))
                    .build()
                act.window.decorView.dispatchApplyWindowInsets(sysInsets)
                act.window.decorView.requestLayout()
            }
            looper.idleFor(50, TimeUnit.MILLISECONDS)

            // Dirty state: add triangle, rotate, enable debug, toggle deduction
            UiOperationScore.play(act, UiOperationScore.parse("add 1 B 6.0 6.0")) {}
            act.fab_rot_l.performClick()
            act.findViewById<android.view.View>(R.id.fab_debug).performClick()
            act.fab_deduction.performClick()
            looper.idleFor(50, TimeUnit.MILLISECONDS)

            // Reset to clean state without scenario.recreate()
            val mv = act.findViewById<MyView>(R.id.my_view)
            if (act.deductionMode) act.fab_deduction.performClick()
            if (mv != null && mv.isDebug_) act.findViewById<android.view.View>(R.id.fab_debug).performClick()
            act.replaceDrawing(MainActivity.REPLACE_WITH_NEW)
            act.fab_undo.backgroundTintList = act.getColorStateList(R.color.colorAccent)
            act.findViewById<android.widget.Spinner>(R.id.editParentConnect2)?.setSelection(0)
            act.findViewById<android.widget.Spinner>(R.id.editParentConnect1)?.setSelection(0)
            looper.idleFor(50, TimeUnit.MILLISECONDS)

            assertEquals(1, act.trianglelist.size())
            assertEquals(0, act.findViewById<android.widget.Spinner>(R.id.editParentConnect2).selectedItemPosition)
            assertEquals(act.getColorStateList(R.color.colorAccent), act.fab_undo.backgroundTintList)

            // Verify buttons still respond after reset
            val angleBefore = act.trianglelist.getBy(1).angle
            act.fab_rot_l.performClick()
            assertTrue("rot_l should work after reset", act.trianglelist.getBy(1).angle != angleBefore)
            act.findViewById<android.view.View>(R.id.fab_debug).performClick()
            assertTrue("debug should toggle on after reset", mv.isDebug_)
            act.fab_deduction.performClick()
            assertTrue("deduction should toggle on after reset", act.deductionMode)
            act.findViewById<android.view.View>(R.id.fab_output).performClick()
            looper.idleFor(50, TimeUnit.MILLISECONDS)
            assertTrue("output dialog should open after reset", ShadowAlertDialog.getLatestDialog()?.isShowing == true)
            ShadowAlertDialog.getLatestDialog()?.dismiss()
        }
    }

    private val wmgInstanceAndField: Pair<Any, java.lang.reflect.Field>? by lazy {
        runCatching {
            val wmgClass = Class.forName("android.view.WindowManagerGlobal")
            val wmg = wmgClass.getMethod("getInstance").invoke(null) ?: return@runCatching null
            val field = wmgClass.getDeclaredField("mViews").apply { isAccessible = true }
            wmg to field
        }.getOrNull()
    }

    private fun activePopupViews(exclude1: android.view.View, exclude2: android.view.View): List<android.view.View> {
        val (wmg, mViewsField) = wmgInstanceAndField ?: return emptyList()
        return runCatching {
            @Suppress("UNCHECKED_CAST")
            val views = (mViewsField.get(wmg) as? List<android.view.View>).orEmpty()
            if (views.size <= 1) return emptyList()
            views.filter { v ->
                v !== exclude1 && v !== exclude2 && v.isShown && v.width > 0 && v.height > 0
            }
        }.getOrDefault(emptyList())
    }

    private fun clickComposeButton(root: android.view.View, label: String): Boolean {
        fun find(v: android.view.View): androidx.compose.ui.platform.ViewRootForTest? = when {
            v is androidx.compose.ui.platform.ViewRootForTest -> v
            v is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        val owner = find(root)?.semanticsOwner ?: return false
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode): Sequence<androidx.compose.ui.semantics.SemanticsNode> =
            sequenceOf(n) + n.children.asSequence().flatMap { walk(it) }
        val ok = walk(owner.rootSemanticsNode).firstOrNull { node ->
            val text = androidx.compose.ui.semantics.SemanticsProperties.Text
            (text in node.config && node.config[text].any { it.text == label }) &&
                androidx.compose.ui.semantics.SemanticsActions.OnClick in node.config
        } ?: return false
        return ok.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke() == true
    }
}
