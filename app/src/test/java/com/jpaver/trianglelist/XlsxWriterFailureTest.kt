package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.XlsxWriter
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.OutputStream

/** 面積計算書 (XLSX) の書き込み失敗が握りつぶされず IOException として呼び出し元へ届くことを検証する。 */
class XlsxWriterFailureTest {
    private val csv = "1,8.0,9.0,10.0,-1,-1\nDeduction,1,桝,0.5,0.8,1,Box,0,1.0,-1.0,1.5,-1.5,0\n"

    @Test
    fun aFailedWriteReachesTheCallerAsAnIoError() {
        val doc = CsvCodec.parse(csv)
        fun save(limit: Int, onClose: Boolean): Throwable? {
            val full = object : OutputStream() {
                var n = 0
                override fun write(b: Int) {
                    if (++n > limit) throw IOException("空き容量なし")
                }

                override fun close() {
                    if (onClose) throw IOException("空き容量なし")
                }
            }
            return runCatching {
                val list = CsvCodec.build(doc)
                XlsxWriter().write(full, list, CsvCodec.buildDeductions(doc), "路線", MixedShapes.of(doc, list))
            }.exceptionOrNull()
        }

        val fullBytes = java.io.ByteArrayOutputStream().also { out ->
            val list = CsvCodec.build(doc)
            XlsxWriter().write(out, list, CsvCodec.buildDeductions(doc), "路線", MixedShapes.of(doc, list))
        }.toByteArray()
        assertTrue("XLSX 出力が空", fullBytes.isNotEmpty())

        val results = listOf(0, 100, 1000, 3000, fullBytes.size - 1).associate { "$it バイトで満杯" to save(it, false) } +
            ("閉じる時" to save(Int.MAX_VALUE, true))
        assertTrue(
            results.map { (k, e) -> "$k: ${e?.javaClass?.simpleName ?: "何も起きない"}" }.joinToString(),
            results.values.all { it is IOException },
        )
    }
}
