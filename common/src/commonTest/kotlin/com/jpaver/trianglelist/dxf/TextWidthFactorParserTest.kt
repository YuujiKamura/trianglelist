package com.jpaver.trianglelist.dxf

import com.jpaver.trianglelist.datamanager.sjisByteLength
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class TextWidthFactorParserTest {

    private val dxfParser = DxfParser()
    private val sfcParser = SfcParser()

    private fun dxfWithWidthFactor(code41Line: String?): String = buildString {
        appendLine("0")
        appendLine("SECTION")
        appendLine("2")
        appendLine("ENTITIES")
        appendLine("0")
        appendLine("TEXT")
        appendLine("10")
        appendLine("100.0")
        appendLine("20")
        appendLine("200.0")
        appendLine("40")
        appendLine("50.0")
        if (code41Line != null) {
            appendLine("41")
            appendLine(code41Line)
        }
        appendLine("1")
        appendLine("No.1")
        appendLine("0")
        appendLine("ENDSEC")
        appendLine("0")
        appendLine("EOF")
    }

    @Test
    fun dxf_omitted_code41_defaults_to_1() {
        val text = dxfParser.parse(dxfWithWidthFactor(null)).texts.firstOrNull()
        assertNotNull(text)
        assertEquals(1.0, text.widthFactor, 1e-6)
    }

    @Test
    fun dxf_positive_code41_is_parsed() {
        val compressed = dxfParser.parse(dxfWithWidthFactor("0.7")).texts.firstOrNull()
        val stretched = dxfParser.parse(dxfWithWidthFactor("1.5")).texts.firstOrNull()
        assertNotNull(compressed)
        assertNotNull(stretched)
        assertEquals(0.7, compressed.widthFactor, 1e-6)
        assertEquals(1.5, stretched.widthFactor, 1e-6)
    }

    @Test
    fun dxf_non_positive_or_invalid_code41_falls_back_to_1() {
        val zero = dxfParser.parse(dxfWithWidthFactor("0.0")).texts.firstOrNull()
        val negative = dxfParser.parse(dxfWithWidthFactor("-0.5")).texts.firstOrNull()
        val invalid = dxfParser.parse(dxfWithWidthFactor("NaN_TEXT")).texts.firstOrNull()
        assertNotNull(zero)
        assertNotNull(negative)
        assertNotNull(invalid)
        assertEquals(1.0, zero.widthFactor, 1e-6)
        assertEquals(1.0, negative.widthFactor, 1e-6)
        assertEquals(1.0, invalid.widthFactor, 1e-6)
    }

    @Test
    fun sfc_standard_width_yields_widthFactor_1() {
        val textContent = "10.50"
        val height = 100.0
        val standardWidth = sjisByteLength(textContent) * height * 0.5
        val sfc = "#10 = text_string_feature('1','1','1','$textContent','10.0','20.0','$height','$standardWidth','0.00','0.0','0.00','5','1')"
        val parsed = sfcParser.parse(sfc).texts.firstOrNull()
        assertNotNull(parsed)
        assertEquals(1.0, parsed.widthFactor, 1e-6)
    }

    @Test
    fun sfc_compressed_and_stretched_width_yield_expected_widthFactor() {
        val textContent = "工事名"
        val height = 100.0
        val nominal = sjisByteLength(textContent) * height * 0.5 // 6 * 100 * 0.5 = 300.0
        val sfc = """
            #10 = text_string_feature('1','1','1','$textContent','10.0','20.0','$height','${nominal * 0.75}','0.00','0.0','0.00','5','1')
            #20 = text_string_feature('1','1','1','$textContent','10.0','20.0','$height','${nominal * 1.25}','0.00','0.0','0.00','5','1')
            #30 = text_string_feature('1','1','1','$textContent','10.0','20.0','$height','0.0','0.00','0.0','0.00','5','1')
        """.trimIndent()
        val texts = sfcParser.parse(sfc).texts
        assertEquals(3, texts.size)
        assertEquals(0.75, texts[0].widthFactor, 1e-6)
        assertEquals(1.25, texts[1].widthFactor, 1e-6)
        assertEquals(1.0, texts[2].widthFactor, 1e-6)
    }
}
