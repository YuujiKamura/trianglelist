package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.DrawPrim
import com.jpaver.trianglelist.datamanager.PaperPart
import com.jpaver.trianglelist.datamanager.PaperSheet
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * [PaperSheet] (ADR 0010 の DrawPrim を紙面まで広げたもの) を実寸比例の BufferedImage へ描く。
 * app の DxfPreviewRenderer は android.graphics に縛られていて PC では使えない。こちらは Java2D のみ。
 * 座標の取り決めは [PaperPart] どおり: prims は用紙の左下を原点とし、[PaperPart.mmPerUnit] を掛けると紙面の mm。
 */
object PaperSheetRenderer {

    /** 紙面 1 枚を BufferedImage に描く。[dpi] は画素密度、既定 150。 */
    fun render(sheet: PaperSheet, dpi: Double = 150.0): BufferedImage {
        val pxPerMm = dpi / 25.4
        val wPx = max(1, (sheet.paper.width * pxPerMm).roundToInt())
        val hPx = max(1, (sheet.paper.height * pxPerMm).roundToInt())
        val img = BufferedImage(wPx, hPx, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.color = Color.WHITE
            g.fillRect(0, 0, wPx, hPx)
            // 用紙の縁
            g.color = Color(210, 214, 220)
            g.stroke = BasicStroke(1f)
            g.drawRect(0, 0, wPx - 1, hPx - 1)
            for (part in sheet.parts) {
                if (part.kind == PaperPart.Kind.MODEL) continue
                drawPart(g, part, pxPerMm, hPx)
            }
        } finally {
            g.dispose()
        }
        return img
    }

    private fun drawPart(g: java.awt.Graphics2D, part: PaperPart, pxPerMm: Double, hPx: Int) {
        // prims を「用紙左下 mm」に直してから「画素」に直す
        val unitToMm = part.mmPerUnit
        val toPxX: (Double) -> Double = { x -> x * unitToMm * pxPerMm }
        val toPxY: (Double) -> Double = { y -> hPx - y * unitToMm * pxPerMm }
        // 線の最小太さ: DXF は 0.18 mm 想定、ここは 0.25 mm 下限 (紙面の視認)
        val minStrokePx = (0.25 * pxPerMm).toFloat()
        for (prim in part.prims) when (prim) {
            is DrawPrim.Line -> {
                val c = dxfColor(prim.color)
                g.color = c
                g.stroke = BasicStroke(max(minStrokePx, (0.18 * pxPerMm).toFloat() * prim.scale))
                g.drawLine(
                    toPxX(prim.p1.x).roundToInt(), toPxY(prim.p1.y).roundToInt(),
                    toPxX(prim.p2.x).roundToInt(), toPxY(prim.p2.y).roundToInt(),
                )
            }
            is DrawPrim.Circle -> {
                g.color = dxfColor(prim.color)
                g.stroke = BasicStroke(max(minStrokePx, (0.18 * pxPerMm).toFloat() * prim.scale))
                val r = prim.size * unitToMm * pxPerMm
                val cx = toPxX(prim.center.x)
                val cy = toPxY(prim.center.y)
                g.draw(Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2))
            }
            is DrawPrim.Rect -> {
                g.color = dxfColor(prim.color)
                g.stroke = BasicStroke(max(minStrokePx, (0.18 * pxPerMm).toFloat() * prim.scale))
                val w = prim.sizeX * unitToMm * pxPerMm
                val h = prim.sizeY * unitToMm * pxPerMm
                val cx = toPxX(prim.center.x.toDouble())
                val cy = toPxY(prim.center.y.toDouble())
                g.drawRect((cx - w / 2).roundToInt(), (cy - h / 2).roundToInt(), w.roundToInt(), h.roundToInt())
            }
            is DrawPrim.Hatch -> {
                if (prim.points.size < 3) continue
                val path = Path2D.Double()
                path.moveTo(toPxX(prim.points[0].x), toPxY(prim.points[0].y))
                for (i in 1 until prim.points.size) path.lineTo(toPxX(prim.points[i].x), toPxY(prim.points[i].y))
                path.closePath()
                val c = dxfColor(prim.color)
                val saved = g.composite
                g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.12f)
                g.color = c
                g.fill(path)
                g.composite = saved
            }
            is DrawPrim.Text -> drawText(g, prim, unitToMm, pxPerMm, hPx, minStrokePx)
        }
    }

    private fun drawText(
        g: java.awt.Graphics2D,
        prim: DrawPrim.Text,
        unitToMm: Double,
        pxPerMm: Double,
        hPx: Int,
        minStrokePx: Float,
    ) {
        if (prim.text.isEmpty()) return
        g.color = dxfColor(prim.color)
        val sizeMm = prim.size * unitToMm
        val sizePx = (sizeMm * pxPerMm).toFloat()
        if (sizePx < 1f) return
        g.font = font(sizePx)
        val fm = g.fontMetrics
        val textW = fm.stringWidth(prim.text).toDouble()
        val ascent = fm.ascent.toDouble()
        val descent = fm.descent.toDouble()
        val height = ascent + descent
        // DXF alignH: 0=left,1=center,2=right,4=middle (use center)
        val dx = when (prim.alignH) {
            1, 4 -> -textW / 2
            2 -> -textW
            else -> 0.0
        }
        // DXF alignV: 0=baseline,1=bottom,2=middle,3=top
        val dy = when (prim.alignV) {
            1 -> -descent
            2 -> height / 2 - descent
            3 -> ascent
            else -> 0.0
        }
        val px = prim.pos.x * unitToMm * pxPerMm
        val py = hPx - prim.pos.y * unitToMm * pxPerMm
        val saved = g.transform
        val t = AffineTransform()
        t.translate(px, py)
        if (prim.angle != 0.0) t.rotate(-Math.toRadians(prim.angle))
        g.transform = AffineTransform().apply { concatenate(saved); concatenate(t) }
        g.drawString(prim.text, dx.toFloat(), dy.toFloat())
        g.transform = saved
    }

    private var cachedFont: Font? = null
    private var cachedSize: Float = 0f

    private fun font(sizePx: Float): Font {
        val cached = cachedFont
        if (cached != null && kotlin.math.abs(cachedSize - sizePx) < 0.5f) return cached
        // Windows は Yu Gothic / Meiryo / MS Gothic のいずれかが入っている。Dialog を保険に。
        val name = listOf("Yu Gothic UI", "Meiryo", "MS Gothic", Font.DIALOG).first { family ->
            Font(family, Font.PLAIN, 12).family != Font.DIALOG || family == Font.DIALOG
        }
        val f = Font(name, Font.PLAIN, sizePx.roundToInt().coerceAtLeast(6))
        cachedFont = f
        cachedSize = sizePx
        return f
    }

    private fun dxfColor(aci: Int): Color = when (aci) {
        1 -> Color(210, 45, 45)
        2 -> Color(180, 130, 0)
        3 -> Color(30, 145, 65)
        4 -> Color(0, 145, 165)
        5 -> Color(26, 115, 232)
        6 -> Color(160, 40, 160)
        8, 9 -> Color(120, 125, 130)
        else -> Color(25, 28, 32)
    }
}
