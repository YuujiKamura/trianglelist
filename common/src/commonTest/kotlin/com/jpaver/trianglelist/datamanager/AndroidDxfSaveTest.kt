package com.jpaver.trianglelist.datamanager

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Android の DXF 保存 (MainActivity.saveDXF) と同じ組み立てで書き出す。
 * 7.76 では 120 三角形の帯状の路線で PaperLayoutPlanner が IllegalStateException を投げ、
 * 保存処理は IOException と SecurityException しか捕まえないためアプリが落ちた (2026-12-12)。
 * PC の書き出しツール (WebDrawingExport) では同じ CSV が書き出せる。
 */
class AndroidDxfSaveTest {

    private fun routeCsv(count: Int): String = buildString {
        append("koujiname, t\nrosenname, r\ngyousyaname, g\nzumennum, 1\n")
        append("1, 3.0, 4.0, 3.5, -1, -1\n")
        for (n in 2..count) {
            if (n % 2 == 0) append("$n, 4.0, 3.5, 3.0, ${n - 1}, 1\n")
            else append("$n, 3.5, 3.0, 4.0, ${n - 1}, 2\n")
        }
    }

    private fun saveLikeAndroid(csv: String, viewscale: Float): String {
        val doc = CsvCodec.parse(csv)
        val trilist = CsvCodec.build(doc)
        val out = StringBuilder()
        val writer = DxfFileWriter(trilist.clone())
        writer.writer = out
        writer.drawingLength = trilist.measureMostLongLine()
        writer.dedlist_ = CsvCodec.buildDeductions(doc, viewscale).clone()
        writer.setNames("", "", "", "1")
        writer.setStartNumber(1)
        writer.save()
        return out.toString()
    }

    @Test
    fun 帯状の長い路線をAndroidと同じ組み立てで保存できる() {
        for (count in listOf(40, 80, 120, 200)) {
            val text = try {
                saveLikeAndroid(routeCsv(count), 1f)
            } catch (e: Exception) {
                throw AssertionError("$count 三角形で保存が例外: ${e.message}", e)
            }
            assertTrue(text.trimEnd().endsWith("EOF"), "$count 三角形: DXF が途中で終わる")
        }
    }
}
