package com.jpaver.trianglelist

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoLayoutPassStoreTest {

    private fun prefs(name: String) =
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(name, Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        }

    @Test
    fun freeStartsWithoutPass_andGrant7dOr30dExtendsFromNow() {
        var now = 1_000_000_000L
        val store = AutoLayoutPassStore(prefs("pass_test_1"), isFullEdition = false, nowMs = { now })
        assertFalse(store.hasActivePass())
        assertEquals(0, store.remainingDaysCeil())

        assertTrue(store.grantPass(AutoLayoutPassStore.PRODUCT_7D, "tok_1"))
        assertTrue(store.hasActivePass())
        assertEquals(7, store.remainingDaysCeil())

        // 二重消費トークンは無視する
        assertFalse(store.grantPass(AutoLayoutPassStore.PRODUCT_7D, "tok_1"))
        assertEquals(7, store.remainingDaysCeil())

        // 残期間中に 30日パスを買い増すと 37日になる
        assertTrue(store.grantPass(AutoLayoutPassStore.PRODUCT_30D, "tok_2"))
        assertEquals(37, store.remainingDaysCeil())

        // 37日経過で失効
        now += 37L * AutoLayoutPassStore.DAY_MS + 1L
        assertFalse(store.hasActivePass())
        assertEquals(0, store.remainingDaysCeil())
    }

    @Test
    fun fullEditionIsAlwaysUnlocked() {
        val store = AutoLayoutPassStore(prefs("pass_test_full"), isFullEdition = true, nowMs = { 1000L })
        assertTrue(store.hasActivePass())
    }

    @Test
    fun clockRollbackCannotReenableExpiredPass() {
        var now = 10_000_000_000L
        val store = AutoLayoutPassStore(prefs("pass_test_rollback"), isFullEdition = false, nowMs = { now })
        store.grantPass(AutoLayoutPassStore.PRODUCT_7D, "tok_a")
        now += 8L * AutoLayoutPassStore.DAY_MS
        assertFalse(store.hasActivePass())

        // 時刻を過去に戻しても無効のまま
        now -= 5L * AutoLayoutPassStore.DAY_MS
        assertFalse(store.hasActivePass())
    }

    @Test
    fun syncPlayPassRestoresPurchaseAndPreventsDuplicateNotify() {
        val now = 1_000_000_000L
        val store = AutoLayoutPassStore(prefs("pass_test_sync"), isFullEdition = false, nowMs = { now })
        val expiry = now + 15L * AutoLayoutPassStore.DAY_MS
        assertTrue(store.syncPlayPass(AutoLayoutPassStore.PRODUCT_30D, expiry, "tok_play_1"))
        assertTrue(store.hasActivePass())
        assertEquals(15, store.remainingDaysCeil())
        // 同じトークン・同じ期限での再同期は変更なし (false)
        assertFalse(store.syncPlayPass(AutoLayoutPassStore.PRODUCT_30D, expiry, "tok_play_1"))
    }

    @Test
    fun recoveryCodeVerifiesDeviceIdAndPreventsReuse() {
        val now = 1_797_400_000_000L // 2026-12-16付近
        val store = AutoLayoutPassStore(prefs("pass_test_recovery"), isFullEdition = false, nowMs = { now })
        val code = PassRecoveryCode.issue("A3F9-8B21", 30, "261231")

        // 他端末IDでは拒否される
        assertEquals(null, PassRecoveryCode.verify(code, "FFFF-0000", nowMs = now))

        val verified = PassRecoveryCode.verify(code.lowercase(), "A3F9-8B21", nowMs = now)!!
        assertEquals(30, verified.days)
        assertTrue(store.grantRecoveryPass(verified.days, verified.normalized))
        assertTrue(store.hasActivePass())
        assertEquals(30, store.remainingDaysCeil())

        // 同一コードの再利用は拒否される
        assertFalse(store.grantRecoveryPass(verified.days, verified.normalized))
    }
}
