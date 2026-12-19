package com.jpaver.trianglelist

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.max
import kotlin.math.min

/**
 * DxfFileWriter.previewSheet が出力する用紙 mm 座標の DXF テキストを
 * Android Bitmap へ描画する軽量レイアウトプレビューレンダラ。
 */
internal object DxfPreviewRenderer {

    data class PreviewResult(
        val bitmaps: List<Bitmap>,
        val sheetCount: Int,
        val bandCount: Int,
        val scaleLabel: String,
        val entitiesSignature: Int,
        val defaultPageIndex: Int = 0,
    )

    fun renderSheets(
        sheetDxfs: List<String>,
        bandCount: Int,
        scaleLabel: String,
        defaultPageIndex: Int = 0,
        targetWidthPx: Int = 1260,
    ): PreviewResult {
        val bitmaps = ArrayList<Bitmap>(sheetDxfs.size)
        var combinedSig = 17
        for (dxf in sheetDxfs) {
            val (bmp, sig) = renderSingleSheet(dxf, targetWidthPx)
            bitmaps.add(bmp)
            combinedSig = 31 * combinedSig + sig
        }
        return PreviewResult(
            bitmaps = bitmaps,
            sheetCount = sheetDxfs.size,
            bandCount = bandCount,
            scaleLabel = scaleLabel,
            entitiesSignature = combinedSig,
            defaultPageIndex = defaultPageIndex.coerceIn(0, max(0, bitmaps.size - 1)),
        )
    }

    /** 読み取った 1 ページ: 用紙の大きさ (mm) と描画命令。 */
    private class Sheet(
        val paperW: Float,
        val paperH: Float,
        val drawCmds: List<(Canvas, Paint, Float, Float) -> Unit>,
        val signature: Int,
    )

    private fun renderSingleSheet(
        dxfText: String,
        targetWidthPx: Int = 1260,
    ): Pair<Bitmap, Int> {
        val sheet = parseSheet(dxfText)
        val scale = targetWidthPx.toFloat() / max(1f, sheet.paperW)
        val widthPx = targetWidthPx
        val heightPx = max(200, (sheet.paperH * scale).toInt())

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (cmd in sheet.drawCmds) {
            cmd(canvas, paint, scale, heightPx.toFloat())
        }

        // 用紙外枠の軽い縁取り
        paint.style = Paint.Style.STROKE
        paint.color = Color.rgb(210, 214, 220)
        paint.strokeWidth = 2f
        canvas.drawRect(1f, 1f, widthPx - 1f, heightPx - 1f, paint)

        return bitmap to sheet.signature
    }

    /**
     * 紙面のページ (用紙 mm の DXF) を、そのまま 1 ページずつ PDF に描く。
     * 画面のコピーではなく保持した紙面から作るので、DXF と同じ割り付け・配置になる。
     */
    fun writePdf(sheetDxfs: List<String>, out: java.io.OutputStream) {
        val pointsPerMm = 72f / 25.4f
        val doc = android.graphics.pdf.PdfDocument()
        try {
            for ((i, dxf) in sheetDxfs.withIndex()) {
                val sheet = parseSheet(dxf, minStroke = 0.5f)
                val w = (sheet.paperW * pointsPerMm).toInt()
                val h = (sheet.paperH * pointsPerMm).toInt()
                val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (cmd in sheet.drawCmds) cmd(page.canvas, paint, pointsPerMm, h.toFloat())
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    /** [minStroke] は線の最小の太さ。画面のプレビューは 1.2 px、PDF は 0.5 pt (約 0.18 mm)。 */
    private fun parseSheet(dxfText: String, minStroke: Float = 1.2f): Sheet {
        val lines = dxfText.lineSequence().iterator()
        var paperW = 420f
        var paperH = 297f

        var inHeader = false
        var headerVar = ""
        var inEntities = false

        var currentType = ""
        var colorIndex = 7
        var x1 = 0f; var y1 = 0f
        var x2 = 0f; var y2 = 0f
        var x3 = 0f; var y3 = 0f
        var x4 = 0f; var y4 = 0f
        var radius = 0f
        var textHeight = 3.5f
        var textAngle = 0f
        var textHAlign = 0
        var textVAlign = 0
        var hasAlignPoint = false
        var textValue = ""
        var polyClosed = false
        val polyX = ArrayList<Float>()
        val polyY = ArrayList<Float>()

        val drawCmds = ArrayList<(Canvas, Paint, Float, Float) -> Unit>()
        var sigHash = 17

        fun dxfColor(aci: Int): Int = when (aci) {
            1 -> Color.rgb(210, 45, 45)    // Red
            2 -> Color.rgb(180, 130, 0)    // Yellow/Amber (白紙上で見やすく暗め)
            3 -> Color.rgb(30, 145, 65)    // Green
            4 -> Color.rgb(0, 145, 165)    // Cyan
            5 -> Color.rgb(26, 115, 232)   // Blue
            6 -> Color.rgb(160, 40, 160)   // Magenta
            8, 9 -> Color.rgb(120, 125, 130)
            else -> Color.rgb(25, 28, 32)  // White/Black -> Ink Black on white paper
        }

        fun flushEntity() {
            val c = dxfColor(colorIndex)
            when (currentType) {
                "LINE" -> {
                    val ax = x1; val ay = y1; val bx = x2; val by = y2
                    drawCmds.add { canvas, paint, scale, h ->
                        paint.style = Paint.Style.STROKE
                        paint.color = c
                        paint.strokeWidth = max(minStroke, scale * 0.18f)
                        canvas.drawLine(ax * scale, h - ay * scale, bx * scale, h - by * scale, paint)
                    }
                }
                "CIRCLE" -> {
                    val cx = x1; val cy = y1; val r = radius
                    if (r > 0f) {
                        drawCmds.add { canvas, paint, scale, h ->
                            paint.style = Paint.Style.STROKE
                            paint.color = c
                            paint.strokeWidth = max(minStroke, scale * 0.18f)
                            canvas.drawCircle(cx * scale, h - cy * scale, r * scale, paint)
                        }
                    }
                }
                "LWPOLYLINE" -> {
                    if (polyX.size >= 2) {
                        val xs = polyX.toFloatArray()
                        val ys = polyY.toFloatArray()
                        val closed = polyClosed
                        drawCmds.add { canvas, paint, scale, h ->
                            paint.style = Paint.Style.STROKE
                            paint.color = c
                            paint.strokeWidth = max(minStroke, scale * 0.18f)
                            val path = Path()
                            path.moveTo(xs[0] * scale, h - ys[0] * scale)
                            for (i in 1 until xs.size) {
                                path.lineTo(xs[i] * scale, h - ys[i] * scale)
                            }
                            if (closed) path.close()
                            canvas.drawPath(path, paint)
                        }
                    }
                }
                "SOLID" -> {
                    val pts = floatArrayOf(x1, y1, x2, y2, x4, y4, x3, y3)
                    drawCmds.add { canvas, paint, scale, h ->
                        paint.style = Paint.Style.FILL
                        paint.color = Color.argb(28, Color.red(c), Color.green(c), Color.blue(c))
                        val path = Path()
                        path.moveTo(pts[0] * scale, h - pts[1] * scale)
                        path.lineTo(pts[2] * scale, h - pts[3] * scale)
                        path.lineTo(pts[4] * scale, h - pts[5] * scale)
                        path.lineTo(pts[6] * scale, h - pts[7] * scale)
                        path.close()
                        canvas.drawPath(path, paint)
                    }
                }
                "TEXT", "MTEXT" -> {
                    val txt = textValue
                    if (txt.isNotEmpty()) {
                        val tx = if (hasAlignPoint && (textHAlign != 0 || textVAlign != 0)) x2 else x1
                        val ty = if (hasAlignPoint && (textHAlign != 0 || textVAlign != 0)) y2 else y1
                        val th = textHeight
                        val ang = textAngle
                        val ha = textHAlign
                        val va = textVAlign
                        drawCmds.add { canvas, paint, scale, h ->
                            paint.style = Paint.Style.FILL
                            paint.color = c
                            paint.textSize = drawingTextPaintSize(th, scale)
                            paint.textAlign = when (ha) {
                                1, 4 -> Paint.Align.CENTER
                                2 -> Paint.Align.RIGHT
                                else -> Paint.Align.LEFT
                            }
                            val fm = paint.fontMetrics
                            val dy = when (va) {
                                3 -> -fm.ascent
                                2 -> -(fm.ascent + fm.descent) / 2f
                                else -> 0f
                            }
                            canvas.save()
                            canvas.translate(tx * scale, h - ty * scale)
                            if (ang != 0f) canvas.rotate(-ang)
                            canvas.drawText(txt, 0f, dy, paint)
                            canvas.restore()
                        }
                    }
                }
            }
            currentType = ""
            colorIndex = 7
            x1 = 0f; y1 = 0f; x2 = 0f; y2 = 0f; x3 = 0f; y3 = 0f; x4 = 0f; y4 = 0f
            radius = 0f
            textHeight = 3.5f
            textAngle = 0f
            textHAlign = 0
            textVAlign = 0
            hasAlignPoint = false
            textValue = ""
            polyClosed = false
            polyX.clear()
            polyY.clear()
        }

        while (lines.hasNext()) {
            val codeStr = lines.next().trim()
            if (!lines.hasNext()) break
            val valStr = lines.next()
            val code = codeStr.toIntOrNull() ?: continue
            val trimmed = valStr.trim()

            if (!inEntities) {
                if (code == 0 && trimmed == "SECTION") {
                    if (!lines.hasNext()) break
                    val nextCode = lines.next().trim().toIntOrNull()
                    val secName = if (lines.hasNext()) lines.next().trim() else ""
                    if (nextCode == 2) {
                        inHeader = secName == "HEADER"
                        inEntities = secName == "ENTITIES"
                    }
                    continue
                }
                if (inHeader) {
                    if (code == 0 && trimmed == "ENDSEC") {
                        inHeader = false
                    } else if (code == 9) {
                        headerVar = trimmed
                    } else if (headerVar == "\$LIMMAX") {
                        if (code == 10) paperW = trimmed.toFloatOrNull()?.takeIf { it > 10f } ?: paperW
                        if (code == 20) paperH = trimmed.toFloatOrNull()?.takeIf { it > 10f } ?: paperH
                    }
                }
                continue
            }

            if (code == 0) {
                if (currentType.isNotEmpty()) flushEntity()
                if (trimmed == "ENDSEC") break
                currentType = trimmed
                sigHash = 31 * sigHash + trimmed.hashCode()
                continue
            }
            if (code != 5 && code != 330) {
                sigHash = 31 * sigHash + code
                sigHash = 31 * sigHash + trimmed.hashCode()
            }

            when (code) {
                1 -> textValue = trimmed
                40 -> {
                    val v = trimmed.toFloatOrNull() ?: 0f
                    if (currentType == "CIRCLE") radius = v else textHeight = v
                }
                50 -> textAngle = trimmed.toFloatOrNull() ?: 0f
                62 -> colorIndex = trimmed.toIntOrNull() ?: 7
                70 -> polyClosed = ((trimmed.toIntOrNull() ?: 0) and 1) != 0
                72 -> textHAlign = trimmed.toIntOrNull() ?: 0
                73 -> textVAlign = trimmed.toIntOrNull() ?: 0
                10 -> {
                    val v = trimmed.toFloatOrNull() ?: 0f
                    if (currentType == "LWPOLYLINE") polyX.add(v) else x1 = v
                }
                20 -> {
                    val v = trimmed.toFloatOrNull() ?: 0f
                    if (currentType == "LWPOLYLINE") polyY.add(v) else y1 = v
                }
                11 -> {
                    x2 = trimmed.toFloatOrNull() ?: 0f
                    hasAlignPoint = true
                }
                21 -> {
                    y2 = trimmed.toFloatOrNull() ?: 0f
                    hasAlignPoint = true
                }
                12 -> x3 = trimmed.toFloatOrNull() ?: 0f
                22 -> y3 = trimmed.toFloatOrNull() ?: 0f
                13 -> x4 = trimmed.toFloatOrNull() ?: 0f
                23 -> y4 = trimmed.toFloatOrNull() ?: 0f
            }
        }
        if (currentType.isNotEmpty()) flushEntity()
        return Sheet(paperW, paperH, drawCmds, sigHash)
    }
}
