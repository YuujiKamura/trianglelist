package com.jpaver.trianglelist.share

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShareCardPayloadTest {
    @Test
    fun emptyTrianglesRoundTrip() {
        val payload = sample()
        assertEquals(payload, ShareCardPayload.fromJson(payload.toJson()))
        assertEquals(payload, decodeFragment(encodeFragment(payload)))
    }

    @Test
    fun moreThanFiftyTrianglesArePreserved() {
        val tris = (1..63).map(::triangle)
        val payload = sample().copy(area = 94.5, count = tris.size, tris = tris)
        val fragment = encodeFragment(payload)
        assertTrue(fragment.matches(Regex("[A-Za-z0-9_-]+")))
        assertEquals(payload, decodeFragment(fragment))
    }

    @Test
    fun japaneseAndEscapedCharactersRoundTrip() {
        val payload = sample(title = "現場🛠️ \"A\" \\\n\r\t\b\u000c\u0001").copy(date = "令和8年12月20日")
        val json = payload.toJson()
        assertTrue(json.contains("\\u0001"))
        assertFalse(json.contains('\u0001'))
        assertEquals(payload, ShareCardPayload.fromJson(json))
        assertEquals(payload, decodeFragment(encodeFragment(payload)))
    }

    @Test
    fun anonymousTitlesAreRemovedAtBothBoundaries() {
        val raw = sample(title = "非公開").copy(anon = true)
        assertEquals("", raw.sanitized().title)
        assertFalse(raw.toJson().contains("非公開"))
        assertEquals(raw.sanitized(), decodeFragment(encodeFragment(raw)))
        val incoming = sample(title = "非公開").toJson().replace("\"anon\":false", "\"anon\":true")
        assertEquals("", ShareCardPayload.fromJson(incoming)?.title)
    }

    @Test
    fun rejectsMalformedFragmentsAndUnsupportedPayloads() {
        assertNull(decodeFragment("!!!"))
        assertNull(decodeFragment("eyJ9="))
        assertNull(decodeFragment("_w"))
        assertNull(ShareCardPayload.fromJson(sample().toJson() + "{}"))
        assertNull(ShareCardPayload.fromJson(sample().toJson().replace("\"v\":1", "\"v\":2")))
        assertNull(ShareCardPayload.fromJson(sample().toJson().replace("\"area\":0.0", "\"area\":1e999")))
        val one = sample().copy(count = 1, tris = listOf(triangle(1)))
        assertTrue(one.toJson().contains("\"pts\":[[-1.0,0.0],[2.0,0.0],[0.0,1.0]]"))
        assertNull(ShareCardPayload.fromJson(one.toJson().replace(",[0.0,1.0]", "")))
    }

    private fun sample(title: String = "") =
        ShareCardPayload(anon = false, title = title, date = "2026-12-20", area = 0.0, count = 0, tris = emptyList())

    private fun triangle(no: Int) = ShareCardTriangle(
        no, 3.0, 2.2, 1.4, 1.5,
        listOf(listOf(-1.0, 0.0), listOf(2.0, 0.0), listOf(0.0, 1.0)),
    )
}
