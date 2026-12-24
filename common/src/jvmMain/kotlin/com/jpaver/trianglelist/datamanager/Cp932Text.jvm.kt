package com.jpaver.trianglelist.datamanager

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * CP932 のバイト列を全部読んで出てきた字。書き出し側の canEncode は使わない:
 * ¥ (U+00A5) を \ にするような、読み直すと別の字になるものまで「書ける」と答える。
 */
internal actual fun cp932Writable(): BooleanArray {
    val bytes = ByteArrayOutputStream()
    for (b in 0xA1..0xDF) bytes.write(b)
    for (lead in (0x81..0x9F) + (0xE0..0xFC)) for (trail in (0x40..0x7E) + (0x80..0xFC)) {
        bytes.write(lead)
        bytes.write(trail)
        bytes.write('\n'.code) // 読めない組の後ろの字がずれないように区切る
    }
    val writable = BooleanArray(0x10000)
    for (c in String(bytes.toByteArray(), Charset.forName("windows-31j"))) writable[c.code] = c != '\uFFFD'
    return writable
}
