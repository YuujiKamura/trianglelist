package com.jpaver.trianglelist

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 書き込みを待たせられる保存先 (クラウドなど)。 */
class SlowDocuments : ContentProvider() {
    companion object {
        var gate = CountDownLatch(0)
        var entered = CountDownLatch(1)
        val uri: Uri = Uri.parse("content://slow.documents/document/1")
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") { entered.countDown(); gate.await(30, TimeUnit.SECONDS) }
        val truncate = if ('t' in mode) ParcelFileDescriptor.MODE_TRUNCATE else 0
        return ParcelFileDescriptor.open(File(context!!.cacheDir, "slow"), ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or truncate)
    }
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}

/** 画面だけが作り直された時 (暗い表示への切替、分割画面など) に、図面と表題が変わらない。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP")
class RecreateWhileSavingTest {
    private val sjis = charset("windows-31j")
    private val autosave get() = File(ApplicationProvider.getApplicationContext<Context>().filesDir, "privateTrilist.csv")
    private lateinit var act: MainActivity
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun names() = (1..act.trianglelist.size()).map { act.trianglelist.getBy(it).name }
    private fun asked() = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }
    private fun saveTo() {
        val request = generateSequence { shadowOf(act).nextStartedActivityForResult }.first { it.intent.action == Intent.ACTION_CREATE_DOCUMENT }
        act.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, Intent().setData(SlowDocuments.uri))
        idle()
    }
    private fun launch(test: (ActivityScenario<MainActivity>) -> Unit) {
        autosave.writeBytes("koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 2/3\n1, 6.0, 5.0, 4.0, -1, -1, 自分\n2, 5.0, 4.0, 3.0, 1, 1, 子\n".toByteArray(sjis))
        ActivityScenario.launch(MainActivity::class.java).use { s -> s.onActivity { act = it }; idle(); test(s) }
    }

    @Test fun aLaterCsvSaveDoesNotReplaceTheDrawing() = interrupted("CSV")
    @Test fun aLaterDxfSaveDoesNotReplaceTheDrawing() = interrupted("DXF")

    private fun interrupted(format: String) = launch { s ->
        Robolectric.buildContentProvider(SlowDocuments::class.java).create("slow.documents")
        shadowOf(act).clickMenuItem(R.id.action_new); idle()
        asked()!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick(); idle()
        SlowDocuments.gate = CountDownLatch(1); SlowDocuments.entered = CountDownLatch(1)
        saveTo()
        assertTrue(SlowDocuments.entered.await(20, TimeUnit.SECONDS))
        s.recreate(); s.onActivity { act = it }; idle()
        SlowDocuments.gate.countDown()
        // 書けたか分からないので、置き換えずに同じ問いからやり直す
        assertEquals(listOf("自分", "子"), names())
        assertNull(act.pendingReplacement)
        asked()!!.getButton(DialogInterface.BUTTON_NEUTRAL).performClick(); idle()

        // やめて編集を続け、後で普通に保存する
        act.trianglelist.getBy(2).name = "後の編集"
        while (shadowOf(act).nextStartedActivityForResult != null) Unit
        SlowDocuments.entered = CountDownLatch(1)
        act.saveThroughPaperGate(format)
        if (shadowOf(act).peekNextStartedActivityForResult() == null) {
            act.javaClass.getDeclaredMethod("launchCreateDocumentIntent", String::class.java, String::class.java, String::class.java)
                .apply { isAccessible = true }.invoke(act, format, "*/*", ".${format.lowercase()}")
        }
        idle()
        org.robolectric.shadows.ShadowToast.reset()
        saveTo()
        val done = act.getString(R.string.drawing_saved, format)
        val until = System.nanoTime() + 60_000_000_000
        while (org.robolectric.shadows.ShadowToast.getTextOfLatestToast() != done && System.nanoTime() < until) { idle(); Thread.sleep(20) }
        assertEquals(done, org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        idle()
        assertEquals(listOf("自分", "後の編集"), names())
    }

    @Test fun theHeaderSurvives() = launch { s ->
        s.recreate(); s.onActivity { act = it }; idle()
        s.onActivity { it.flushAutosave() }
        assertEquals(listOf("koujiname, 工事", "rosenname, 路線", "gyousyaname, 業者", "zumennum, 2/3"), autosave.readText(sjis).lines().take(4).map { it.trim() })
    }
}
