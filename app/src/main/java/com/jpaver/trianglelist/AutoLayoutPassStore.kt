package com.jpaver.trianglelist

import android.content.SharedPreferences

/**
 * オートレイアウト作成権限の期間パス管理 (free 版向け)。
 * full 版 (com.paver.myapplication) は常に無制限。
 *
 * - 30日間パス (autolayout_pass_30d): 30 * 24h
 * - 7日間パス (autolayout_pass_7d): 7 * 24h
 */
class AutoLayoutPassStore(
    private val prefs: SharedPreferences,
    private val isFullEdition: Boolean = BuildConfig.FLAVOR == "full" || BuildConfig.FLAVOR == "dev",
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    fun hasActivePass(): Boolean {
        if (isFullEdition) return true
        val now = nowMs()
        val lastSeen = prefs.getLong(KEY_LAST_SEEN_MS, 0L)
        if (now > lastSeen) {
            prefs.edit().putLong(KEY_LAST_SEEN_MS, now).apply()
        }
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        return expiresAt > maxOf(now, lastSeen)
    }

    fun expiresAtMs(): Long = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)

    fun remainingDaysCeil(): Int {
        if (isFullEdition) return Int.MAX_VALUE
        val rem = expiresAtMs() - nowMs()
        if (rem <= 0L) return 0
        return ((rem + DAY_MS - 1) / DAY_MS).toInt()
    }

    /** 購入消費成功後に有効期限を付与・延長する。すでに処理済みの purchaseToken は二重付与しない。 */
    fun grantPass(productId: String, purchaseToken: String? = null): Boolean {
        val duration = durationMsFor(productId) ?: return false
        if (!purchaseToken.isNullOrEmpty()) {
            val consumed = prefs.getStringSet(KEY_CONSUMED_TOKENS, emptySet()) ?: emptySet()
            if (purchaseToken in consumed) return false
            prefs.edit().putStringSet(KEY_CONSUMED_TOKENS, consumed + purchaseToken).apply()
        }
        val now = nowMs()
        val currentExpiry = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        val base = maxOf(now, currentExpiry)
        val nextExpiry = base + duration
        saveExpiry(now, nextExpiry)
        return true
    }

    /**
     * Google Play 上の購入情報 (purchaseTime + 期間) と同期する。
     * 再インストール・機種変更後の復元にも使用し、新規反映時のみ true を返す。
     */
    fun syncPlayPass(productId: String, expiresAtMs: Long, purchaseToken: String? = null): Boolean {
        if (durationMsFor(productId) == null) return false
        val now = nowMs()
        if (expiresAtMs <= now) return false
        val synced = prefs.getStringSet(KEY_CONSUMED_TOKENS, emptySet()) ?: emptySet()
        val alreadySynced = !purchaseToken.isNullOrEmpty() && purchaseToken in synced
        val currentExpiry = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        if (alreadySynced && currentExpiry >= expiresAtMs) return false
        if (!purchaseToken.isNullOrEmpty() && !alreadySynced) {
            prefs.edit().putStringSet(KEY_CONSUMED_TOKENS, synced + purchaseToken).apply()
        }
        saveExpiry(now, maxOf(currentExpiry, expiresAtMs))
        return true
    }

    /** 開発者発行の救済パスコードによる手動付与。同一コードの再利用は拒否する。 */
    fun grantRecoveryPass(days: Int, normalizedCode: String): Boolean {
        if (days <= 0) return false
        val redeemed = prefs.getStringSet(KEY_REDEEMED_CODES, emptySet()) ?: emptySet()
        if (normalizedCode in redeemed) return false
        val now = nowMs()
        val currentExpiry = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        val nextExpiry = maxOf(now, currentExpiry) + days * DAY_MS
        prefs.edit().putStringSet(KEY_REDEEMED_CODES, redeemed + normalizedCode).apply()
        saveExpiry(now, nextExpiry)
        return true
    }

    private fun saveExpiry(now: Long, nextExpiry: Long) {
        prefs.edit()
            .putLong(KEY_EXPIRES_AT_MS, nextExpiry)
            .putLong(KEY_LAST_SEEN_MS, maxOf(now, prefs.getLong(KEY_LAST_SEEN_MS, 0L)))
            .apply()
    }

    companion object {
        const val PRODUCT_7D = "autolayout_pass_7d"
        const val PRODUCT_30D = "autolayout_pass_30d"
        const val DAY_MS = 24L * 60L * 60L * 1000L
        const val PASS_7D_MS = 7L * DAY_MS
        const val PASS_30D_MS = 30L * DAY_MS

        private const val KEY_EXPIRES_AT_MS = "autolayout_pass_expires_at_ms"
        private const val KEY_LAST_SEEN_MS = "autolayout_pass_last_seen_ms"
        private const val KEY_CONSUMED_TOKENS = "autolayout_pass_consumed_tokens"
        private const val KEY_REDEEMED_CODES = "autolayout_pass_redeemed_codes"

        fun durationMsFor(productId: String): Long? = when (productId) {
            PRODUCT_7D -> PASS_7D_MS
            PRODUCT_30D -> PASS_30D_MS
            else -> null
        }
    }
}
