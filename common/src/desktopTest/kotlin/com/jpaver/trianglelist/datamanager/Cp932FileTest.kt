package com.jpaver.trianglelist.datamanager

import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 図面と CSV を CP932 のバイト列にして読み直しても、名前が ? にならない。 */
class Cp932FileTest {
    private val cp932 = Charset.forName("windows-31j")
    private fun String.saved() = String(toByteArray(cp932), cp932)

    @Test
    fun everyCharacterCalledWritableIsWrittenAsItself() {
        val writable = cp932Writable()
        val bad = writable.indices.filter { writable[it] && it.toChar().toString().saved() != it.toChar().toString() }
        assertTrue(bad.isEmpty(), bad.joinToString { "U+%04X".format(it) })
        assertTrue(writable.count { it } > 9000)
    }

    @Test
    fun usualNamesSurviveInDxfAndSfc() {
        val names = mapOf("①㎡髙﨑㈱～－" to "①㎡髙﨑㈱～－", "No.1〜No.5" to "No.1～No.5", "a−b—c" to "a－b―c", "10m²" to "10㎡", "5m³" to "5m3", "𠮷田" to "吉田")
        for ((name, expected) in names) {
            val list = CsvCodec.build(CsvCodec.parse("1,3.0,4.0,5.0,-1,-1\n"))
            val layout = PaperLayout.compute("k", DxfFileWriter(list).apply {
                dimensionTextPaperMm = 2.5f
                setNames("工事", "区間${name}線", "業者", "1/1")
            })
            val dxf = Cp932Text.forDrawing(layout.dxf).saved()
            val sfc = layout.sfc("a.sfc", "2026-12-24T10:00:00").saved()
            assertTrue("区間${expected}線" in dxf, "DXF $name")
            assertTrue("区間${expected}線" in sfc, "SFC $name")
            assertEquals(layout.dxf.count { it == '?' }, dxf.count { it == '?' })
            // 文字の枠の長さは、置き換えた後の字の幅で書く
            val textFeature = Regex("""text_string_feature\('[^']*','[^']*','[^']*',\\'(.*)\\','[^']*','[^']*','([^']*)','([^']*)'""")
            val widths = sfc.lines().mapNotNull { textFeature.find(it) }.filter { "区間$expected" in it.groupValues[1] }
            assertTrue(widths.isNotEmpty(), "SFC $name")
            for (m in widths) {
                val body = m.groupValues[1]
                val height = m.groupValues[2].toDouble()
                val width = m.groupValues[3].toDouble()
                assertEquals(sjisByteLength(body) * 0.5, width / height, 1e-4)
            }
        }
    }
}
