package com.jpaver.trianglelist

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * サーバー不要の購入救済用・署名付きパスコード生成/検証。
 * 形式: <days>-<YYMMDD>-<HMAC8> (例: 30-261231-A1B2C3D4)
 */
internal object PassRecoveryCode {

    // scripts/issue_pass_code.py と一致させる共有鍵
    private const val SECRET = "tl-autolayout-recovery-2026-v1"

    data class VerifiedCode(val days: Int, val expiresYyMmDd: String, val normalized: String)

    @SuppressLint("HardwareIds")
    fun deviceId(context: Context): String {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { "${context.packageName}:${android.os.Build.MODEL}" }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        val hex = digest.take(4).joinToString("") { "%02X".format(it) }
        return "${hex.substring(0, 4)}-${hex.substring(4, 8)}"
    }

    fun issue(deviceId: String, days: Int, expiresYyMmDd: String): String {
        val sig = hmac8(deviceId.uppercase(Locale.US), days, expiresYyMmDd)
        return "$days-$expiresYyMmDd-$sig"
    }

    fun verify(
        rawInput: String,
        deviceId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): VerifiedCode? {
        val normalized = rawInput.trim().uppercase(Locale.US).replace(" ", "")
        val parts = normalized.split("-")
        if (parts.size != 3) return null
        val days = parts[0].toIntOrNull()?.takeIf { it in 1..365 } ?: return null
        val yymmdd = parts[1]
        if (yymmdd.length != 6 || yymmdd.any { !it.isDigit() }) return null
        val givenSig = parts[2]
        if (givenSig.length != 8) return null

        val todayYyMmDd = SimpleDateFormat("yyMMdd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Tokyo")
        }.format(Date(nowMs))
        if (yymmdd < todayYyMmDd) return null

        val expectedSig = hmac8(deviceId.uppercase(Locale.US), days, yymmdd)
        if (!MessageDigest.isEqual(
                givenSig.toByteArray(Charsets.US_ASCII),
                expectedSig.toByteArray(Charsets.US_ASCII)
            )
        ) {
            return null
        }
        return VerifiedCode(days, yymmdd, normalized)
    }

    private fun hmac8(deviceId: String, days: Int, yymmdd: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(SECRET.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val payload = "$deviceId:$days:$yymmdd".toByteArray(Charsets.UTF_8)
        return mac.doFinal(payload).take(4).joinToString("") { "%02X".format(it) }
    }
}
