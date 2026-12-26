package com.jpaver.trianglelist

import android.os.Looper
import android.view.View
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** 既存テスト互換用。 */
internal fun markWhatsNewSeen() {
    PreferenceManager.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext())
        .edit().putInt(PREF_WHATS_NEW_SHOWN_VERSION, BuildConfig.VERSION_CODE).commit()
}

/** 起動時には新機能案内を自動で出さず、ツールバータップ時のみ開く。 */
@RunWith(AndroidJUnit4::class)
class WhatsNewAutoShowRobolectricTest {
    private fun launch(block: (MainActivity) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            shadowOf(Looper.getMainLooper()).idle()
            it.onActivity(block)
        }
    }

    @Test
    fun notShownAutomaticallyOnLaunch() {
        launch { assertNull(it.whatsNewDialog) }
    }

    @Test
    fun toolbarOpensWithoutDuplicate() {
        launch {
            it.findViewById<View>(R.id.toolbar).performClick()
            assertTrue(it.whatsNewDialog?.isShowing == true)
            val first = it.whatsNewDialog
            it.findViewById<View>(R.id.toolbar).performClick()
            assertSame("二重に開かない", first, it.whatsNewDialog)
        }
    }
}
