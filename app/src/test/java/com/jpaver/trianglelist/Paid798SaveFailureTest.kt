package com.jpaver.trianglelist

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import com.jpaver.trianglelist.Paid798Screen.HEADER
import com.jpaver.trianglelist.Paid798Screen.autosave
import com.jpaver.trianglelist.Paid798Screen.context
import com.jpaver.trianglelist.Paid798Screen.receive
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.sjis
import com.jpaver.trianglelist.Paid798Screen.start
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.OutputStream

/** 保存先 (端末のフォルダやクラウド)。Android 10 以降と同じく、"w" で開いても元の中身を切り詰めない。 */
class Paid798Documents : ContentProvider() {
    companion object {
        val uri: Uri = Uri.parse("content://paid798.documents/document/1")
        var full = false
        lateinit var file: File
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode == "r") return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        if ('t' in mode) file.writeBytes(ByteArray(0))
        // 読み取り専用で返すと、書いた時に IOException になる (空き容量なし・通信の失敗と同じ)
        return ParcelFileDescriptor.open(file, if (full) ParcelFileDescriptor.MODE_READ_ONLY else ParcelFileDescriptor.MODE_READ_WRITE)
    }
    override fun onCreate() = true
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

/** Robolectric には PdfDocument の実装が無いので、書き出しだけを真似る。 */
@Implements(android.graphics.pdf.PdfDocument::class)
class Paid798PdfDocument {
    @Implementation fun __constructor__() {}
    @Implementation fun startPage(info: android.graphics.pdf.PdfDocument.PageInfo): android.graphics.pdf.PdfDocument.Page =
        android.graphics.pdf.PdfDocument.Page::class.java
            .getDeclaredConstructor(android.graphics.Canvas::class.java, android.graphics.pdf.PdfDocument.PageInfo::class.java)
            .apply { isAccessible = true }.newInstance(android.graphics.Canvas(), info)
    @Implementation fun finishPage(page: android.graphics.pdf.PdfDocument.Page) {}
    @Implementation fun writeTo(out: OutputStream) { out.write("%PDF-1.4\n%%EOF\n".toByteArray()); out.flush() }
    @Implementation fun close() {}
}

/** Apache POI を Robolectric の書き換えから外す。 */
class Paid798PoiRunner(testClass: Class<*>) : RobolectricTestRunner(testClass) {
    override fun createClassLoaderConfig(method: org.junit.runners.model.FrameworkMethod) =
        org.robolectric.internal.bytecode.InstrumentationConfiguration.Builder(super.createClassLoaderConfig(method))
            .doNotAcquirePackage("org.apache.commons.compress.").doNotAcquirePackage("org.apache.poi.").doNotAcquirePackage("org.apache.xmlbeans.")
            .doNotAcquireClass("paid798-poi-sandbox").build()
}

/** 保存先を選んで保存する。失敗したら知らせ、上書きしたら前の中身を残さない。 */
@RunWith(Paid798PoiRunner::class)
@Config(qualifiers = "ja-rJP", shadows = [Paid798PdfDocument::class])
class Paid798SaveFailureTest {
    private val drawing = "1, 6.0, 5.0, 4.0, -1, -1, 甲\n2, 5.0, 4.0, 3.0, 1, 1, 乙\n"

    private fun saveTo(act: MainActivity, format: String) {
        MainActivity::class.java.getDeclaredMethod("launchCreateDocumentIntent", String::class.java, String::class.java, String::class.java)
            .apply { isAccessible = true }.invoke(act, format, "*/*", ".${format.lowercase()}")
        val request = generateSequence { shadowOf(act).nextStartedActivityForResult }.first { it.intent.action == Intent.ACTION_CREATE_DOCUMENT }
        ShadowToast.reset(); ShadowDialog.reset()
        act.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, Intent().setData(Paid798Documents.uri))
    }

    private fun message(): String? {
        val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.findViewById<TextView>(android.R.id.message)?.text?.toString()
        return dialog?.takeIf { "ません" in it } ?: ShadowToast.getTextOfLatestToast() // 「書き出しています」の窓は除く
    }

    private fun until(seconds: Int = 30, done: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!done() && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
    }

    private fun prepare(before: ByteArray, full: Boolean) {
        Paid798Documents.file = File(context.cacheDir, "saved").apply { writeBytes(before) }
        Paid798Documents.full = full
        Robolectric.buildContentProvider(Paid798Documents::class.java).create("paid798.documents")
    }

    private fun failing(format: String) {
        start(drawing); prepare(ByteArray(0), full = true)
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.see { act -> saveTo(act, format) }
            var said: String? = null
            s.onActivity { until(if (format in listOf("DXF", "SFC")) 30 else 6) { message().also { m -> said = m } != null } }
            assertEquals("$format が書けなかったのに何も知らせない (${Paid798Documents.file.length()} バイト)", true, !said.isNullOrEmpty())
        }
    }
    @Test fun aFailedCsvIsReported() = failing("CSV")
    @Test fun aFailedXlsxIsReported() = failing("XLSX")
    @Test fun aFailedPdfIsReported() = failing("PDF")
    @Test fun aFailedDxfIsReported() = failing("DXF")
    @Test fun aFailedSfcIsReported() = failing("SFC")

    /** 前に保存した大きい図面のファイルへ上書きし、開き直すと今の図面になる。 */
    @Test fun overwritingALargerCsvLeavesOnlyTheNewDrawing() {
        val old = HEADER + "1, 9.0, 9.0, 9.0, -1, -1, 旧\n" + (2..60).joinToString("") { "$it, 9.0, 9.0, 9.0, ${it - 1}, ${1 + it % 2}, 旧, 0.0, 0.0, false, 4\n" }
        start(drawing); prepare(old.toByteArray(sjis), full = false)
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.see { act -> saveTo(act, "CSV") }
            s.see { act -> until { Paid798Documents.file.readBytes().let { String(it.copyOf(minOf(it.size, 4000)), sjis) }.contains("甲") } }
            assertEquals("前の図面の行が後ろに残る", false, "旧" in Paid798Documents.file.readText(sjis))
            val names = s.see { act ->
                act.receive(Paid798Documents.file.readBytes())
                (1..act.trianglelist.size()).map { act.trianglelist.getBy(it).name }
            }
            assertEquals("保存したファイルを開いた図面", listOf("甲", "乙"), names)
        }
    }

    /** 自動保存ができない時 (空き容量なし) に、利用者へ知らせる。 */
    @Test fun aFailedAutosaveIsReported() {
        start(drawing)
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.see { act ->
                act.flushAutosave()
                for (name in listOf(autosave.name, "${autosave.name}.tmp")) File(context.filesDir, name).apply { delete(); mkdirs(); File(this, "x").writeText("") }
                ShadowToast.reset(); ShadowDialog.reset()
                act.fabRotate(10f, false)
                assertEquals("書けない状態にできていない (前提)", false, act.flushAutosave())
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals("自動保存できないのに何も知らせない", true, message() != null)
            }
            listOf(autosave, File(context.filesDir, "${autosave.name}.tmp")).forEach { it.deleteRecursively() }
        }
    }
}
