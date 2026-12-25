package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.DrawPrim
import com.jpaver.trianglelist.datamanager.PaperPart
import com.jpaver.trianglelist.datamanager.PaperSheet
import org.apache.fontbox.ttf.TTFParser
import org.apache.fontbox.ttf.TrueTypeCollection
import org.apache.fontbox.ttf.TrueTypeFont
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import org.apache.pdfbox.util.Matrix
import java.awt.Color
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import kotlin.math.max

/**
 * [PaperSheet] をベクトル PDF (線・円・矩形・塗り・埋め込み日本語フォントの文字) として書き出す。
 * 座標系は [PaperPart] と同じ用紙左下原点。1 mm = 72 / 25.4 pt で実寸比例を保つ。
 */
object VectorPdf {

    private const val PT_PER_MM = 72.0 / 25.4
    private const val CIRCLE_KAPPA = 0.5522847498

    /** 埋め込み可能な日本語フォントの検索候補 (OS 付属 / SIL OFL 優先)。 */
    internal val fontCandidates: List<String> = listOf(
        // Windows: BIZ UD Gothic (SIL OFL 1.1, fsType=0x0004 Preview & Print) を最優先
        "C:/Windows/Fonts/BIZ-UDGothicR.ttc",
        // Windows 標準 (fsType=0x0008 Editable Embedding, サブセット埋め込み可)
        "C:/Windows/Fonts/YuGothR.ttc",
        "C:/Windows/Fonts/YuGothM.ttc",
        "C:/Windows/Fonts/meiryo.ttc",
        "C:/Windows/Fonts/msgothic.ttc",
        "C:/Windows/Fonts/yumin.ttf",
        // macOS / Linux フォールバック
        "/System/Library/Fonts/ヒラギノ角ゴシック W3.ttc",
        "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
        "/usr/share/fonts/truetype/noto/NotoSansJP-Regular.ttf",
        "/usr/share/fonts/truetype/fonts-japanese-gothic.ttf",
    )

    data class FontSource(
        val file: File,
        val fontName: String,
        val fsType: Int,
        internal val ttf: TrueTypeFont,
        private val closer: Closeable,
    ) : Closeable {
        override fun close() = closer.close()
    }

    /**
     * PC にインストールされている埋め込み可能な日本語 TrueType フォントを探す。
     * OS/2 テーブルの fsType を確認し、Restricted License (0x0002) や No Subsetting (0x0100) は除外する。
     */
    fun findJapaneseFont(candidates: List<String> = fontCandidates): FontSource {
        val checked = mutableListOf<String>()
        for (path in candidates) {
            val file = File(path)
            if (!file.isFile) continue
            checked += file.name
            val loaded = loadEmbeddableFont(file)
            if (loaded != null) return loaded
        }
        error(
            "PDF に埋め込める日本語フォントが見つかりません (確認済み: ${checked.ifEmpty { listOf("なし") }.joinToString(", ")})。" +
                "BIZ-UDGothicR.ttc / YuGothR.ttc / meiryo.ttc 等をインストールしてください。"
        )
    }

    private fun loadEmbeddableFont(file: File): FontSource? {
        return try {
            if (file.extension.equals("ttc", ignoreCase = true)) {
                val ttc = TrueTypeCollection(file)
                var chosen: TrueTypeFont? = null
                ttc.processAllFonts { ttf ->
                    if (chosen == null && isEmbeddable(ttf)) chosen = ttf
                }
                val ttf = chosen
                if (ttf == null) {
                    ttc.close()
                    null
                } else {
                    FontSource(file, ttf.name ?: file.nameWithoutExtension, ttf.oS2Windows?.fsType?.toInt() ?: 0, ttf, ttc)
                }
            } else {
                val ttf = TTFParser().parse(file)
                if (!isEmbeddable(ttf)) {
                    ttf.close()
                    null
                } else {
                    FontSource(file, ttf.name ?: file.nameWithoutExtension, ttf.oS2Windows?.fsType?.toInt() ?: 0, ttf, ttf)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isEmbeddable(ttf: TrueTypeFont): Boolean {
        val fsType = ttf.oS2Windows?.fsType?.toInt() ?: 0
        // 0x0002 = Restricted License embedding (埋め込み禁止)
        // 0x0100 = No subsetting (サブセット禁止)
        // 0x0200 = Bitmap embedding only
        val permBits = fsType and 0x000F
        if (permBits == 0x0002) return false
        if ((fsType and 0x0100) != 0) return false
        if ((fsType and 0x0200) != 0) return false
        return true
    }

    /** [sheets] を 1 ページずつベクトル PDF として [out] に書き出す。 */
    fun write(sheets: List<PaperSheet>, out: OutputStream, fontCandidates: List<String> = this.fontCandidates) {
        require(sheets.isNotEmpty()) { "ページが無い" }
        findJapaneseFont(fontCandidates).use { fontSource ->
            PDDocument().use { doc ->
                val font = PDType0Font.load(doc, fontSource.ttf, true)
                val hatchAlpha = PDExtendedGraphicsState().apply {
                    nonStrokingAlphaConstant = 0.12f
                }
                val opaqueState = PDExtendedGraphicsState().apply {
                    nonStrokingAlphaConstant = 1.0f
                }
                for (sheet in sheets) {
                    val wPt = (sheet.paper.width * PT_PER_MM).toFloat()
                    val hPt = (sheet.paper.height * PT_PER_MM).toFloat()
                    val page = PDPage(PDRectangle(wPt, hPt))
                    doc.addPage(page)
                    PDPageContentStream(doc, page).use { cs ->
                        for (part in sheet.parts) {
                            if (part.kind == PaperPart.Kind.MODEL) continue
                            drawPart(cs, part, font, hatchAlpha, opaqueState)
                        }
                    }
                }
                doc.save(out)
                out.flush()
            }
        }
    }

    private fun drawPart(
        cs: PDPageContentStream,
        part: PaperPart,
        font: PDType0Font,
        hatchAlpha: PDExtendedGraphicsState,
        opaqueState: PDExtendedGraphicsState,
    ) {
        val unitToPt = part.mmPerUnit * PT_PER_MM
        val baseLineWidthPt = (0.18 * PT_PER_MM).toFloat()
        val minLineWidthPt = (0.15 * PT_PER_MM).toFloat()
        for (prim in part.prims) when (prim) {
            is DrawPrim.Line -> {
                cs.setStrokingColor(dxfColor(prim.color))
                cs.setLineWidth(max(minLineWidthPt, baseLineWidthPt * prim.scale))
                cs.moveTo((prim.p1.x * unitToPt).toFloat(), (prim.p1.y * unitToPt).toFloat())
                cs.lineTo((prim.p2.x * unitToPt).toFloat(), (prim.p2.y * unitToPt).toFloat())
                cs.stroke()
            }
            is DrawPrim.Circle -> {
                val r = prim.size * unitToPt
                if (r <= 0.0) continue
                val cx = prim.center.x * unitToPt
                val cy = prim.center.y * unitToPt
                val k = r * CIRCLE_KAPPA
                cs.setStrokingColor(dxfColor(prim.color))
                cs.setLineWidth(max(minLineWidthPt, baseLineWidthPt * prim.scale))
                cs.moveTo((cx + r).toFloat(), cy.toFloat())
                cs.curveTo(
                    (cx + r).toFloat(), (cy + k).toFloat(),
                    (cx + k).toFloat(), (cy + r).toFloat(),
                    cx.toFloat(), (cy + r).toFloat(),
                )
                cs.curveTo(
                    (cx - k).toFloat(), (cy + r).toFloat(),
                    (cx - r).toFloat(), (cy + k).toFloat(),
                    (cx - r).toFloat(), cy.toFloat(),
                )
                cs.curveTo(
                    (cx - r).toFloat(), (cy - k).toFloat(),
                    (cx - k).toFloat(), (cy - r).toFloat(),
                    cx.toFloat(), (cy - r).toFloat(),
                )
                cs.curveTo(
                    (cx + k).toFloat(), (cy - r).toFloat(),
                    (cx + r).toFloat(), (cy - k).toFloat(),
                    (cx + r).toFloat(), cy.toFloat(),
                )
                cs.closeAndStroke()
            }
            is DrawPrim.Rect -> {
                val w = prim.sizeX * unitToPt
                val h = prim.sizeY * unitToPt
                val cx = prim.center.x * unitToPt
                val cy = prim.center.y * unitToPt
                cs.setStrokingColor(dxfColor(prim.color))
                cs.setLineWidth(max(minLineWidthPt, baseLineWidthPt * prim.scale))
                cs.addRect((cx - w / 2.0).toFloat(), (cy - h / 2.0).toFloat(), w.toFloat(), h.toFloat())
                cs.stroke()
            }
            is DrawPrim.Hatch -> {
                if (prim.points.size < 3) continue
                cs.saveGraphicsState()
                cs.setGraphicsStateParameters(hatchAlpha)
                cs.setNonStrokingColor(dxfColor(prim.color))
                cs.moveTo((prim.points[0].x * unitToPt).toFloat(), (prim.points[0].y * unitToPt).toFloat())
                for (i in 1 until prim.points.size) {
                    cs.lineTo((prim.points[i].x * unitToPt).toFloat(), (prim.points[i].y * unitToPt).toFloat())
                }
                cs.closePath()
                cs.fill()
                cs.setGraphicsStateParameters(opaqueState)
                cs.restoreGraphicsState()
            }
            is DrawPrim.Text -> drawText(cs, prim, unitToPt, font)
        }
    }

    private fun drawText(
        cs: PDPageContentStream,
        prim: DrawPrim.Text,
        unitToPt: Double,
        font: PDType0Font,
    ) {
        if (prim.text.isEmpty()) return
        val sizePt = (prim.size * unitToPt).toFloat()
        if (sizePt < 0.5f) return
        val text = sanitizeForFont(prim.text, font)
        if (text.isEmpty()) return
        val textW = font.getStringWidth(text) / 1000f * sizePt
        val fd = font.fontDescriptor
        val ascent = (fd?.ascent ?: 800f) / 1000f * sizePt
        val descent = -(fd?.descent ?: -200f) / 1000f * sizePt
        // DXF alignH: 0=left, 1=center, 2=right, 4=middle
        val dx = when (prim.alignH) {
            1, 4 -> -textW / 2f
            2 -> -textW
            else -> 0f
        }
        // DXF alignV (PDF は Y 上向き): 0=baseline, 1=bottom, 2=middle, 3=top
        val dy = when (prim.alignV) {
            1 -> descent
            2 -> -(ascent - descent) / 2f
            3 -> -ascent
            else -> 0f
        }
        val px = (prim.pos.x * unitToPt).toFloat()
        val py = (prim.pos.y * unitToPt).toFloat()
        val m = Matrix.getTranslateInstance(px, py)
        if (prim.angle != 0.0) {
            m.concatenate(Matrix.getRotateInstance(Math.toRadians(prim.angle), 0f, 0f))
        }
        m.concatenate(Matrix.getTranslateInstance(dx, dy))
        cs.setNonStrokingColor(dxfColor(prim.color))
        cs.beginText()
        cs.setFont(font, sizePt)
        cs.setTextMatrix(m)
        cs.showText(text)
        cs.endText()
    }

    private fun sanitizeForFont(text: String, font: PDType0Font): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (ch == '\r' || ch == '\n') continue
            val s = ch.toString()
            val ok = try {
                font.encode(s)
                true
            } catch (_: Exception) {
                false
            }
            if (ok) {
                sb.append(ch)
            } else if (ch == '㎡') {
                sb.append("m2")
            } else {
                sb.append('?')
            }
        }
        return sb.toString()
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
