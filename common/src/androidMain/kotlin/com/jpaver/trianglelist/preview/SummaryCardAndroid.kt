package com.jpaver.trianglelist.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.compose.ui.platform.ComposeView
import kotlin.math.max
import kotlin.math.min

fun createSummaryCardView(
    context: Context,
    state: SummaryCardState,
    onShareImage: (anonymize: Boolean) -> Unit,
    onShareLink: (anonymize: Boolean) -> Unit,
    onClose: () -> Unit,
): View = ComposeView(context).apply {
    setContent {
        SummaryCardScreen(
            state = state,
            onShareImage = onShareImage,
            onShareLink = onShareLink,
            onClose = onClose,
        )
    }
}

/** LINE / SNS 共有用の 1080x1350 PNG カードを描画する。 */
fun renderSummaryCardBitmap(spec: SummaryCardSpec, anonymize: Boolean): Bitmap {
    val w = 1080
    val h = 1350
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(0xFFF7F9FC.toInt())

    val headerH = 310f
    val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, w.toFloat(), headerH,
            intArrayOf(0xFF0D47A1.toInt(), 0xFF1565C0.toInt(), 0xFF00838F.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
    }
    c.drawRect(0f, 0f, w.toFloat(), headerH, headerPaint)

    val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        textSize = 32f
    }
    c.drawText(spec.date, 56f, 70f, datePaint)

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 44f
        typeface = Typeface.DEFAULT_BOLD
    }
    val displayTitle = if (anonymize || spec.title.isBlank()) "舗装・現場計測サマリー" else spec.title
    c.drawText(displayTitle.take(24), 56f, 132f, titlePaint)

    val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 112f
        typeface = Typeface.DEFAULT_BOLD
    }
    c.drawText("%.1f ㎡".format(spec.areaSqm), 56f, 265f, areaPaint)

    val badgeText = "${spec.count} 区画"
    val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 36f
        typeface = Typeface.DEFAULT_BOLD
    }
    val bw = badgePaint.measureText(badgeText) + 56f
    val badgeRect = RectF(w - 56f - bw, 196f, w - 56f, 264f)
    c.drawRoundRect(badgeRect, 34f, 34f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF })
    c.drawText(badgeText, badgeRect.left + 28f, 243f, badgePaint)

    // 展開図シルエット領域
    val drawTop = headerH + 40f
    val drawBottom = h - 130f
    val drawLeft = 56f
    val drawRight = w - 56f
    val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    c.drawRoundRect(RectF(drawLeft, drawTop, drawRight, drawBottom), 28f, 28f, cardPaint)

    val allPts = spec.tris.flatMap { it.pts }
    if (allPts.isNotEmpty()) {
        val minX = allPts.minOf { it.first }
        val maxX = allPts.maxOf { it.first }
        val minY = allPts.minOf { it.second }
        val maxY = allPts.maxOf { it.second }
        val spanX = max(1e-6, maxX - minX)
        val spanY = max(1e-6, maxY - minY)
        val pad = 56f
        val availW = (drawRight - drawLeft - pad * 2).coerceAtLeast(1f)
        val availH = (drawBottom - drawTop - pad * 2).coerceAtLeast(1f)
        val scale = min(availW / spanX.toFloat(), availH / spanY.toFloat())
        val ox = drawLeft + (drawRight - drawLeft - spanX.toFloat() * scale) / 2f
        val oy = drawTop + (drawBottom - drawTop - spanY.toFloat() * scale) / 2f

        val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFDCEBFF.toInt()
            style = Paint.Style.FILL
        }
        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0B57D0.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        for (tri in spec.tris) {
            if (tri.pts.size < 3) continue
            val path = Path()
            tri.pts.take(3).forEachIndexed { i, pt ->
                val sx = ox + (pt.first - minX).toFloat() * scale
                val sy = drawBottom - (oy - drawTop) - (pt.second - minY).toFloat() * scale
                if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            }
            path.close()
            c.drawPath(path, fillP)
            c.drawPath(path, strokeP)
        }
    }

    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF334155.toInt()
        textSize = 32f
        typeface = Typeface.DEFAULT_BOLD
    }
    c.drawText("TriangleList で計測", 56f, h - 50f, footerPaint)
    val modePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF64748B.toInt()
        textSize = 28f
        textAlign = Paint.Align.RIGHT
    }
    c.drawText(if (anonymize) "匿名共有モード" else "現場名表示", w - 56f, h - 50f, modePaint)
    return bmp
}
