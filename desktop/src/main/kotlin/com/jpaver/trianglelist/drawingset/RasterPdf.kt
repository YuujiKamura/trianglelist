package com.jpaver.trianglelist.drawingset

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

/**
 * 画像を 1 ページに 1 枚ずつ並べた PDF 1.4 を書く。JPEG を DCTDecode で XObject として埋める最小実装。
 * 目的は確認用の PDF — ベクトル線より画像でよい (Japanese 文字の CMap を避ける)。
 */
object RasterPdf {

    /** 用紙は [sizesMm] (幅 mm, 高 mm) で、画像は [images] の順に並べる。長さは同じでないといけない。 */
    fun write(images: List<BufferedImage>, sizesMm: List<Pair<Double, Double>>, out: OutputStream, jpegQuality: Float = 0.85f) {
        require(images.size == sizesMm.size) { "images/sizes の数が違う" }
        require(images.isNotEmpty()) { "ページが無い" }
        val objs = mutableListOf<ByteArray>() // index 0 は未使用、1 から番号
        objs += ByteArray(0)
        val catalogId = objs.size.also { objs += ByteArray(0) }       // Catalog
        val pagesId = objs.size.also { objs += ByteArray(0) }         // Pages
        val pageIds = mutableListOf<Int>()
        val contentIds = mutableListOf<Int>()
        val imageIds = mutableListOf<Int>()
        for (i in images.indices) {
            pageIds += objs.size.also { objs += ByteArray(0) }
            contentIds += objs.size.also { objs += ByteArray(0) }
            imageIds += objs.size.also { objs += ByteArray(0) }
        }
        // Catalog
        objs[catalogId] = "<< /Type /Catalog /Pages $pagesId 0 R >>".toByteArray(Charsets.US_ASCII)
        // Pages
        val kids = pageIds.joinToString(" ") { "$it 0 R" }
        objs[pagesId] = "<< /Type /Pages /Kids [$kids] /Count ${images.size} >>".toByteArray(Charsets.US_ASCII)
        // Each page + content + image
        for (i in images.indices) {
            val (wMm, hMm) = sizesMm[i]
            val wPt = wMm * 72.0 / 25.4
            val hPt = hMm * 72.0 / 25.4
            val img = images[i]
            val jpegBytes = encodeJpeg(img, jpegQuality)
            val imageObj = buildString {
                append("<< /Type /XObject /Subtype /Image /Width ${img.width} /Height ${img.height} ")
                append("/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpegBytes.size} >>")
            }
            objs[imageIds[i]] = buildStreamObj(imageObj.toByteArray(Charsets.US_ASCII), jpegBytes)
            // Content: 画像を用紙いっぱいに引き伸ばす
            val content = "q ${fmt(wPt)} 0 0 ${fmt(hPt)} 0 0 cm /Im0 Do Q"
            val contentBytes = content.toByteArray(Charsets.US_ASCII)
            val contentDict = "<< /Length ${contentBytes.size} >>".toByteArray(Charsets.US_ASCII)
            objs[contentIds[i]] = buildStreamObj(contentDict, contentBytes)
            // Page
            val page = buildString {
                append("<< /Type /Page /Parent $pagesId 0 R ")
                append("/MediaBox [0 0 ${fmt(wPt)} ${fmt(hPt)}] ")
                append("/Resources << /XObject << /Im0 ${imageIds[i]} 0 R >> >> ")
                append("/Contents ${contentIds[i]} 0 R >>")
            }
            objs[pageIds[i]] = page.toByteArray(Charsets.US_ASCII)
        }
        // Write file
        val header = "%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n".toByteArray(Charsets.ISO_8859_1)
        val buffer = ByteArrayOutputStream()
        buffer.write(header)
        val offsets = LongArray(objs.size)
        for (i in 1 until objs.size) {
            offsets[i] = buffer.size().toLong()
            val head = "$i 0 obj\n".toByteArray(Charsets.US_ASCII)
            buffer.write(head)
            buffer.write(objs[i])
            buffer.write("\nendobj\n".toByteArray(Charsets.US_ASCII))
        }
        val xrefStart = buffer.size().toLong()
        buffer.write(("xref\n0 ${objs.size}\n").toByteArray(Charsets.US_ASCII))
        buffer.write("0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
        for (i in 1 until objs.size) {
            val entry = String.format("%010d 00000 n \n", offsets[i])
            buffer.write(entry.toByteArray(Charsets.US_ASCII))
        }
        buffer.write("trailer\n<< /Size ${objs.size} /Root $catalogId 0 R >>\nstartxref\n$xrefStart\n%%EOF".toByteArray(Charsets.US_ASCII))
        out.write(buffer.toByteArray())
        out.flush()
    }

    private fun buildStreamObj(dict: ByteArray, stream: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(dict)
        out.write("\nstream\n".toByteArray(Charsets.US_ASCII))
        out.write(stream)
        out.write("\nendstream".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    private fun encodeJpeg(image: BufferedImage, quality: Float): ByteArray {
        val rgb = if (image.type == BufferedImage.TYPE_INT_RGB) image else BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB).also {
            val g = it.createGraphics()
            try { g.drawImage(image, 0, 0, null) } finally { g.dispose() }
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val params = writer.defaultWriteParam.apply {
            compressionMode = ImageWriteParam.MODE_EXPLICIT
            compressionQuality = quality
        }
        val baos = ByteArrayOutputStream()
        MemoryCacheImageOutputStream(baos).use { ios ->
            writer.output = ios
            writer.write(null, IIOImage(rgb, null, null), params)
        }
        writer.dispose()
        return baos.toByteArray()
    }

    private fun fmt(v: Double): String {
        // PDF の数は固定小数が安全。小数点以下 3 桁で十分。
        return "%.3f".format(v)
    }
}
