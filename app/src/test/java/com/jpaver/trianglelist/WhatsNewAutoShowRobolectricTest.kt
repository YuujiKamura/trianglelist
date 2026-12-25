package com.jpaver.trianglelist

import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File

/** 案内を見ないテスト用。起動より前に呼ぶ。 */
internal fun markWhatsNewSeen() {
    PreferenceManager.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext())
        .edit().putInt(PREF_WHATS_NEW_SHOWN_VERSION, BuildConfig.VERSION_CODE).commit()
}

/** 版が上がった後の最初の起動でだけ、新機能の案内が自動で出る。 */
@RunWith(AndroidJUnit4::class)
class WhatsNewAutoShowRobolectricTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(context)
    private fun shownVersion() = prefs.getInt(PREF_WHATS_NEW_SHOWN_VERSION, 0)

    private fun launch(intent: Intent? = null, block: (MainActivity) -> Unit) {
        val scenario = if (intent == null) ActivityScenario.launch(MainActivity::class.java)
        else ActivityScenario.launch<MainActivity>(intent)
        scenario.use {
            shadowOf(Looper.getMainLooper()).idle()
            it.onActivity(block)
        }
    }

    private fun assertShown(a: MainActivity) = assertTrue(a.whatsNewDialog?.isShowing == true)

    @Test
    fun shownOnFirstLaunchOnly() {
        launch {
            assertShown(it)
            it.whatsNewDialog!!.dismiss()
        }
        assertEquals(BuildConfig.VERSION_CODE, shownVersion())
        launch { assertNull(it.whatsNewDialog) }
    }

    @Test
    fun shownAgainAfterTheVersionGoesUp() {
        prefs.edit().putInt(PREF_WHATS_NEW_SHOWN_VERSION, BuildConfig.VERSION_CODE - 1).commit()
        launch(block = ::assertShown)
        assertEquals(BuildConfig.VERSION_CODE, shownVersion())
    }

    @Test
    fun notShownOverAReceivedCsv() {
        val file = File(context.cacheDir, "other.csv").apply { writeText("1, 6.0, 5.0, 4.0, -1, -1\n") }
        val intent = Intent(Intent.ACTION_VIEW).setClass(context, MainActivity::class.java)
            .setDataAndType(Uri.fromFile(file), "text/csv")
        launch(intent) { assertNull(it.whatsNewDialog) }
        assertEquals("次の通常起動で出す", 0, shownVersion())
        launch(block = ::assertShown)
    }

    @Test
    fun toolbarReopensAfterItWasSeen() {
        prefs.edit().putInt(PREF_WHATS_NEW_SHOWN_VERSION, BuildConfig.VERSION_CODE).commit()
        launch {
            it.findViewById<View>(R.id.toolbar).performClick()
            assertShown(it)
            val first = it.whatsNewDialog
            it.findViewById<View>(R.id.toolbar).performClick()
            assertSame("二重に開かない", first, it.whatsNewDialog)
        }
    }
}
