package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.dxf.DxfParser
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.viewmodel.TitleParamStr
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

class DxfDimensionSizeTest {
    @Test
    fun paperHeightFollowsEditorUnlessOverridden() {
        val triangles = CsvCodec.build(CsvCodec.parse(
            "koujiname, t\nrosenname, r\ngyousyaname, g\nzumennum, 1\n1, 5.0, 5.0, 5.0, -1, -1\n"
        ))
        // 画面から求めた 11.2 mm は、CAD 製図基準の次の段 14 mm になる
        for ((overrideMm, expected) in listOf(null to 14.0, 3.5f to 3.5)) {
            val snapshot = DrawingSnapshot(triangles, DeductionList(), ZumenInfo(), TitleParamStr(),
                TitleParamStr(), "", "", "", "1", 1, false, "case", 0.56f, overrideMm, false)
            val writer = snapshot.writer(DrawingFormat.DXF)
            var preview = ""
            writer.previewSheet = { page, content -> if (page == 1) preview = content }
            val out = ByteArrayOutputStream()
            DrawingFormat.DXF.write(writer, out)
            val scale = writer.lastLayoutPlan!!.scaleDen
            for ((file, divisor) in listOf(preview to 1.0, out.toString("windows-31j") to scale)) {
                // 三角形の範囲だけを検査 (面積計算表のページにも同じ値がある)。
                val dimensions = DxfParser().parse(file).texts.filter {
                    it.text.trim() == "5.0" && it.x / divisor in 100.0..320.0
                }
                assertEquals(3, dimensions.size)
                dimensions.forEach { assertEquals(expected, it.height / divisor, 0.01) }
            }
        }
    }
}
