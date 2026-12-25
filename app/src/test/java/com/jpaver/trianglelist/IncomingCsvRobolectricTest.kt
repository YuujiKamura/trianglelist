package com.jpaver.trianglelist

import android.content.ComponentName
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.io.File

/** ほかのアプリから渡された CSV が開くこと。編集中の図面を、同じ intent の渡し直しで上書きしないこと。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class IncomingCsvRobolectricTest {
    private val sjis = charset("windows-31j")
    private val header = "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n"
    private val mine = header + "1, 6.0, 5.0, 4.0, -1, -1, 自分\n2, 5.0, 4.0, 3.0, 1, 1, 自分2\n"

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val autosave get() = File(context.filesDir, "privateTrilist.csv")
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))

    private fun csv(name: String, file: String = "other.csv"): Uri = Uri.fromFile(
        File(context.cacheDir, file).apply { writeBytes((header + "1, 7.0, 6.0, 5.0, -1, -1, $name\n").toByteArray(sjis)) })

    private fun incoming(action: String, uri: Uri) = Intent(action).setClass(context, MainActivity::class.java).apply {
        if (action == Intent.ACTION_SEND) { type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri) }
        else setDataAndType(uri, "text/csv")
    }

    private fun names(a: MainActivity) = (1..a.trianglelist.size()).map { a.trianglelist.getBy(it).name }

    private fun <T> ActivityScenario<MainActivity>.read(block: (MainActivity) -> T): T {
        idle()
        var result: Result<T>? = null
        onActivity { a -> result = runCatching { block(a) } }
        return result!!.getOrThrow()
    }

    private fun relaunchedNames() = ActivityScenario.launch(MainActivity::class.java).use { it.read(::names) }
    private fun kept() = CsvBackupStore(context.filesDir).backups().map { it.readText(sjis) }

    /** 渡し方 × アプリの状態 × 自動保存のファイルの状態。 */
    @Test
    fun theReceivedFileIsShownAndKept() {
        val saves = mapOf("無い" to null, "ある" to mine, "壊れている" to "kouj")
        val failures = mutableListOf<String>()
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) for (running in listOf(false, true)) for ((label, saved) in saves) {
            context.filesDir.deleteRecursively(); context.filesDir.mkdirs()
            saved?.let { autosave.writeBytes(it.toByteArray(sjis)) }
            val received = incoming(action, csv("甲"))
            runCatching {
                if (running) ActivityScenario.launch(MainActivity::class.java).use { s ->
                    s.read { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, received) }
                    answerReplaceWithoutSaving()
                    assertEquals(listOf("甲"), s.read(::names))
                } else ActivityScenario.launch<MainActivity>(received).use { s ->
                    answerReplaceWithoutSaving()
                    assertEquals(listOf("甲"), s.read(::names))
                }
                assertEquals("次の起動", listOf("甲"), relaunchedNames())
                if (saved == mine) assertTrue("前の図面が控えに無い", kept().any { "自分2" in it })
            }.onFailure { failures += "$action 起動中=$running 自動保存=$label: $it" }
        }
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    /** まだ自動保存されていない直しも、控えに入ってから置き換わる。 */
    @Test
    fun anEditMadeJustBeforeReceivingIsKept() {
        autosave.writeBytes(mine.toByteArray(sjis))
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.read {
                it.trianglelist.getBy(1).name = "直した"
                InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, incoming(Intent.ACTION_VIEW, csv("甲")))
            }
            answerReplaceWithoutSaving()
            assertEquals(listOf("甲"), s.read(::names))
        }
        assertTrue(kept().toString(), kept().any { "直した" in it })
    }

    private fun editAndSave(a: MainActivity) {
        a.trianglelist.getBy(1).name = "直した"
        assertTrue(a.flushAutosave())
    }

    /** 画面だけ作り直し (暗い表示への切り替えなど)。 */
    @Test
    fun recreatingTheScreenKeepsTheEdit() {
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) {
            autosave.writeBytes(mine.toByteArray(sjis))
            ActivityScenario.launch<MainActivity>(incoming(action, csv("甲"))).use { s ->
                answerReplaceWithoutSaving()
                s.read(::editAndSave)
                s.recreate()
                assertEquals(action, listOf("直した"), s.read(::names))
            }
            assertEquals(action, listOf("直した"), relaunchedNames())
        }
    }

    private fun show(c: ActivityController<MainActivity>, state: Bundle?): MainActivity {
        c.create(state).start().postCreate(state).resume().visible()
        idle()
        return c.get()
    }

    /** プロセスごと終わった後の作り直し (状態あり) と、履歴からの開き直し (状態なし、履歴の印つき)。 */
    @Test
    fun comingBackAfterTheProcessEndedKeepsTheEdit() {
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) for (fromHistory in listOf(false, true)) {
            autosave.writeBytes(mine.toByteArray(sjis))
            val received = incoming(action, csv("甲"))
            val first = Robolectric.buildActivity(MainActivity::class.java, received)
            val shown = show(first, null)
            answerReplaceWithoutSaving()
            editAndSave(shown)
            val state = Bundle()
            first.pause().stop().saveInstanceState(state).destroy()

            val again = Intent(received).apply { if (fromHistory) addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) }
            val second = Robolectric.buildActivity(MainActivity::class.java, again)
            assertEquals("$action 履歴=$fromHistory", listOf("直した"), names(show(second, if (fromHistory) null else state)))
            second.pause().stop().destroy()
        }
    }

    /** 終わっていたアプリが作り直され、窓に付く前に次のファイルが届く。 */
    @Test
    fun aFileReceivedBeforeTheWindowIsAttachedIsShown() {
        autosave.writeBytes(mine.toByteArray(sjis))
        val c = Robolectric.buildActivity(MainActivity::class.java, incoming(Intent.ACTION_VIEW, csv("甲")))
        c.create(Bundle()).start().newIntent(incoming(Intent.ACTION_VIEW, csv("乙", "next.csv"))).resume().visible()
        answerReplaceWithoutSaving()
        idle()
        assertEquals(listOf("乙"), names(c.get()))
        c.pause().stop().destroy()
        assertEquals(listOf("乙"), relaunchedNames())
    }

    private fun question() = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    /** ファイルから起動しても、前の図面が画面に戻った上で尋ねる。答える前に画面が作り直されても問いは消えない。 */
    @Test
    fun startingFromAFileAsksOverThePreviousDrawing() {
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) for (recreated in listOf(false, true)) for (open in listOf(false, true)) {
            val case = "$action 作り直し=$recreated 開く=$open"
            ShadowDialog.reset()
            autosave.writeBytes(mine.toByteArray(sjis))
            ActivityScenario.launch<MainActivity>(incoming(action, csv("甲"))).use { s ->
                assertEquals(case, listOf("自分", "自分2"), s.read(::names))
                if (recreated) { ShadowDialog.reset(); s.recreate(); idle() }
                val dialog = checkNotNull(question()) { "$case: 尋ねていない" }
                dialog.getButton(if (open) DialogInterface.BUTTON_NEGATIVE else DialogInterface.BUTTON_NEUTRAL).performClick()
                assertEquals(case, if (open) listOf("甲") else listOf("自分", "自分2"), s.read(::names))
                ShadowDialog.reset(); s.recreate(); idle()
                assertNull("$case: 答えた後にまた尋ねた", question())
            }
        }
    }

    /** 答える前に次のファイルが届いたら、新しい方だけを尋ねる。 */
    @Test
    fun onlyTheNewestFileIsAskedAbout() {
        autosave.writeBytes(mine.toByteArray(sjis))
        ActivityScenario.launch<MainActivity>(incoming(Intent.ACTION_VIEW, csv("甲"))).use { s ->
            idle()
            val old = question()!!
            s.read { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, incoming(Intent.ACTION_VIEW, csv("乙", "next.csv"))) }
            idle()
            assertFalse(old.isShowing)
            s.recreate()
            answerReplaceWithoutSaving()
            assertEquals(listOf("乙"), s.read(::names))
        }
    }

    /** 答えるまでの間に、渡されたファイルが消えた。 */
    @Test
    fun aFileThatVanishedLeavesTheDrawing() {
        autosave.writeBytes(mine.toByteArray(sjis))
        ActivityScenario.launch<MainActivity>(incoming(Intent.ACTION_VIEW, csv("甲"))).use { s ->
            idle()
            File(context.cacheDir, "other.csv").delete()
            answerReplaceWithoutSaving()
            assertEquals(context.getString(R.string.received_file_unreadable), ShadowToast.getTextOfLatestToast())
            assertEquals(listOf("自分", "自分2"), s.read(::names))
        }
    }

    /** 図面が無い・壊れている時の起動は置き換えではない。中身の無い図面を控えに入れない。 */
    @Test
    fun startingWithoutADrawingKeepsNoEmptyBackup() {
        for (saved in listOf(null, "kouj")) {
            context.filesDir.deleteRecursively(); context.filesDir.mkdirs()
            saved?.let { autosave.writeBytes(it.toByteArray(sjis)) }
            assertEquals(1, relaunchedNames().size)
            assertEquals("$saved: ${kept()}", listOf(autosave.readText(sjis)), kept())
        }
    }

    @Test
    fun aFileThatIsNotACsvLeavesTheDrawing() {
        autosave.writeBytes(mine.toByteArray(sjis))
        ActivityScenario.launch<MainActivity>(incoming(Intent.ACTION_VIEW, csv("甲", "memo.txt"))).use { s ->
            assertEquals(listOf("自分", "自分2"), s.read(::names))
        }
    }

    /** 自動保存のファイルは 1 つ。画面が 2 つできると、互いの図面を上書きする。 */
    @Test
    fun onlyOneEditorCanExist() {
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
    }
}
