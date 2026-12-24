package com.jpaver.trianglelist.datamanager

/** ブラウザの shift_jis (= CP932) が読める字を全部つないだ文字列。外字 (U+E000〜) は encoding-japanese が書けないので除く。 */
private fun jsCp932Characters(): String = js(
    """(() => {
        const bytes = [];
        for (let b = 0xA1; b <= 0xDF; b++) bytes.push(b);
        for (let lead = 0x81; lead <= 0xFC; lead++) {
            if (lead >= 0xA0 && lead <= 0xDF) continue;
            for (let trail = 0x40; trail <= 0xFC; trail++) if (trail !== 0x7F) bytes.push(lead, trail);
        }
        return new TextDecoder('shift_jis').decode(Uint8Array.from(bytes)).replace(/[\uE000-\uF8FF\uFFFD]/g, '');
    })()"""
)

internal actual fun cp932Writable(): BooleanArray {
    val writable = BooleanArray(0x10000)
    for (c in jsCp932Characters()) writable[c.code] = true
    return writable
}
