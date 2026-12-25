package com.jpaver.trianglelist

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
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

private val SJIS = charset("windows-31j")
private const val HEADER = "koujiname, 工事\nrosenname, 路線\ngyousyaname, 業者\nzumennum, 1/1\n"
private const val DRAWING = HEADER + "1, 8.0, 9.0, 10.0, -1, -1\n"
/** 寸法文字が紙に入らず割り付けが失敗する図面。 */
private const val UNPRINTABLE = HEADER + "1, 3.0, 4.0, 3.5, -1, -1\nTextSizeMm, 500.0\n"
private val FORMATS = listOf("CSV", "XLSX", "PDF", "DXF", "SFC")

private val context get() = ApplicationProvider.getApplicationContext<Context>()
private fun privateFile(name: String) = File(context.filesDir, name)

/** 保存先を選ぶ画面の向こう側。端末の実装と同じく、"w" で開いても元の中身を切り詰めない。 */
class FakeDocuments : ContentProvider() {
    companion object {
        const val AUTHORITY = "test.documents"
        val uri: Uri = Uri.parse("content://$AUTHORITY/document/1")
        lateinit var file: File
        /** 書き込みに失敗する回数 (1 回目 = 保存、2 回目 = 書き戻し)。 */
        var failingWrites = 0
        /** エラーを出さずに中身を捨てる提供元 (空き容量やクラウドの不調)。 */
        var dropsWrites = false
        var unreadable = false
        /** 永続的な権限を渡さない提供元。 */
        fun install() {
            file = File(context.cacheDir, "document-1")
            failingWrites = 0
            dropsWrites = false
            unreadable = false
            Robolectric.buildContentProvider(FakeDocuments::class.java).create(AUTHORITY)
        }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode == "r" && unreadable) throw java.io.FileNotFoundException("読めない")
        if (dropsWrites && mode != "r") return ParcelFileDescriptor.open(File(context!!.cacheDir, "dropped"), ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE)
        if (mode == "r") return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        if ('t' in mode) file.writeBytes(ByteArray(0))
        if (failingWrites > 0) {
            failingWrites--
            file.writeText("途中")
            // 読み取り専用なので、書くと IOException になる
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE)
    }
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method == "android:deleteDocument") check(file.delete())
        return Bundle()
    }
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

private fun idle() = shadowOf(Looper.getMainLooper()).idle()

private fun waitUntil(what: String, done: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 60_000
    while (!done()) {
        assertTrue("$what が来ない: ${dialogText()}", System.currentTimeMillis() < deadline)
        idle()
        Thread.sleep(20)
    }
}

private fun dialogText() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
    ?.findViewById<TextView>(android.R.id.message)?.text?.toString()

private fun MainActivity.savedText(format: String) = getString(R.string.drawing_saved, format)
private fun MainActivity.failedText(format: String) = getString(R.string.drawing_export_failed, format, "")

private fun launched(csv: String, check: (MainActivity) -> Unit) {
    privateFile("privateTrilist.csv").writeBytes(csv.toByteArray(SJIS))
    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        idle()
        lateinit var activity: MainActivity
        scenario.onActivity { activity = it }
        check(activity)
    }
}

/** 保存先を選ぶ画面を開き、その要求番号を返す。 */
private fun MainActivity.askDestination(format: String): Int {
    MainActivity::class.java.getDeclaredMethod("launchCreateDocumentIntent", String::class.java, String::class.java, String::class.java)
        .apply { isAccessible = true }.invoke(this, format, "*/*", ".${format.lowercase()}")
    while (true) {
        val next = checkNotNull(shadowOf(this).nextStartedActivityForResult) { "保存先の画面が開かない" }
        if (next.intent.action == Intent.ACTION_CREATE_DOCUMENT) return next.requestCode
    }
}

private fun MainActivity.choose(requestCode: Int) {
    activityResultRegistry.dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(FakeDocuments.uri))
    idle()
}

private fun isComplete(format: String, bytes: ByteArray): Boolean = when (format) {
    "XLSX" -> org.apache.poi.xssf.usermodel.XSSFWorkbook(bytes.inputStream()).use { it.numberOfSheets == 1 }
    "PDF" -> bytes.isNotEmpty()
    "CSV" -> String(bytes, SJIS).let { it.startsWith("koujiname") && "元の中身" !in it }
    "DXF" -> String(bytes, SJIS).trimEnd().endsWith("EOF")
    else -> String(bytes, SJIS).trimEnd().endsWith("END-ISO-10303-21;")
}

/** Robolectric の JVM 環境では PdfDocument のネイティブ実装が無いので、ページ記録と書き出しだけを模擬する。 */
@Implements(android.graphics.pdf.PdfDocument::class)
class TestPdfDocument {
    private val pages = mutableListOf<android.graphics.pdf.PdfDocument.PageInfo>()
    private var closed = false

    @Implementation
    fun __constructor__() {}

    @Implementation
    fun startPage(pageInfo: android.graphics.pdf.PdfDocument.PageInfo): android.graphics.pdf.PdfDocument.Page {
        check(!closed) { "document is closed!" }
        pages += pageInfo
        val ctor = android.graphics.pdf.PdfDocument.Page::class.java
            .getDeclaredConstructor(android.graphics.Canvas::class.java, android.graphics.pdf.PdfDocument.PageInfo::class.java)
            .apply { isAccessible = true }
        return ctor.newInstance(android.graphics.Canvas(), pageInfo)
    }

    @Implementation
    fun finishPage(page: android.graphics.pdf.PdfDocument.Page) {
        check(!closed) { "document is closed!" }
    }

    @Implementation
    fun writeTo(out: OutputStream) {
        check(!closed) { "document is closed!" }
        out.write("%PDF-1.4\n%pages=${pages.size}\n%%EOF\n".toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    @Implementation
    fun close() {
        closed = true
    }
}

open class PoiSafeRobolectricTestRunner(testClass: Class<*>) : RobolectricTestRunner(testClass) {
    override fun createClassLoaderConfig(method: org.junit.runners.model.FrameworkMethod) =
        org.robolectric.internal.bytecode.InstrumentationConfiguration.Builder(super.createClassLoaderConfig(method))
            .doNotAcquirePackage("org.apache.commons.compress.")
            .doNotAcquirePackage("org.apache.poi.")
            .doNotAcquirePackage("org.apache.xmlbeans.")
            // Robolectric 4.16 は作った環境を使い回す時に「外すパッケージ」の違いを見ない。クラスの違いは見るので印を付ける
            .doNotAcquireClass("poi-safe-sandbox")
            .build()
}

/** Apache POI / commons-compress を Robolectric のバイトコード変換から外すパラメータ化ランナー。 */
class PoiSafeParameterizedRobolectricTestRunner(klass: Class<*>) : org.junit.runners.Suite(klass, buildRunners(klass)) {
    private class OneCaseRunner(klass: Class<*>, private val label: String, private val params: Array<Any>) :
        PoiSafeRobolectricTestRunner(klass) {
        override fun getName(): String = "[$label]"
        override fun testName(method: org.junit.runners.model.FrameworkMethod): String = "${method.name}[$label]"
        override fun validateConstructor(errors: MutableList<Throwable>) = validateOnlyOneConstructor(errors)
        override fun getHelperTestRunner(bootstrappedTestClass: Class<*>): HelperTestRunner =
            object : HelperTestRunner(bootstrappedTestClass) {
                override fun validateConstructor(errors: MutableList<Throwable>) = validateOnlyOneConstructor(errors)
                override fun createTest(): Any {
                    val ctor = testClass.onlyConstructor
                    val converted = ctor.parameterTypes.zip(params).map { (type, value) ->
                        if (type.isEnum && value is Enum<*>) {
                            @Suppress("UNCHECKED_CAST")
                            java.lang.Enum.valueOf(type as Class<out Enum<*>>, value.name)
                        } else value
                    }.toTypedArray()
                    return ctor.newInstance(*converted)
                }
            }
    }

    companion object {
        private fun buildRunners(klass: Class<*>): List<org.junit.runner.Runner> {
            val method = klass.methods.first { it.isAnnotationPresent(ParameterizedRobolectricTestRunner.Parameters::class.java) }
            val pattern = method.getAnnotation(ParameterizedRobolectricTestRunner.Parameters::class.java)!!.name
            val all = method.invoke(null) as Iterable<*>
            return all.mapIndexed { idx, raw ->
                val arr: Array<Any> = when (raw) {
                    is Array<*> -> raw.map { it as Any }.toTypedArray()
                    else -> arrayOf(raw as Any)
                }
                val label = java.text.MessageFormat.format(pattern.replace("{index}", idx.toString()), *arr)
                OneCaseRunner(klass, label, arr)
            }
        }
    }
}

/** 形式 × 保存先 (新規・上書き) × 失敗の段の全組み合わせ。 */
@RunWith(PoiSafeParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "ja-rJP", shadows = [TestPdfDocument::class])
class SaveDestinationRobolectricTest(private val format: String, private val overwrite: Boolean, private val failure: Failure) {
    enum class Failure { NONE, CONTENT, WRITE, WRITE_AND_RESTORE }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} 上書き={1} {2}")
        fun cases() = FORMATS.flatMap { format ->
            listOf(false, true).flatMap { overwrite ->
                Failure.values().filter {
                    // CSV と計算書は紙に割り付けないので、中身を作る段の失敗は起こせない。新規の保存先に書き戻しは無い
                    (it != Failure.CONTENT || format !in listOf("CSV", "XLSX")) && (it != Failure.WRITE_AND_RESTORE || overwrite)
                }.map { arrayOf<Any>(format, overwrite, it) }
            }
        }
    }

    private val original = "元の中身\n".repeat(20_000).toByteArray(SJIS)

    @Before fun install() = FakeDocuments.install()
    @After fun remove() { FakeDocuments.file.delete() }

    @Test fun theDestinationIsCompleteOrAsItWas() = launched(if (failure == Failure.CONTENT) UNPRINTABLE else DRAWING) { activity ->
        val file = FakeDocuments.file
        file.writeBytes(if (overwrite) original else ByteArray(0))
        FakeDocuments.failingWrites = when (failure) { Failure.WRITE -> 1; Failure.WRITE_AND_RESTORE -> 2; else -> 0 }
        activity.choose(activity.askDestination(format))
        if (failure == Failure.NONE) {
            waitUntil("保存の知らせ") { ShadowToast.getTextOfLatestToast() == activity.savedText(format) }
            assertTrue("$format が途中か、元の中身が後ろに残る (${file.length()} バイト)", isComplete(format, file.readBytes()))
            return@launched
        }
        waitUntil("失敗の知らせ") { dialogText()?.startsWith(activity.failedText(format)) == true }
        val damaged = activity.getString(R.string.drawing_original_damaged)
        assertEquals(failure == Failure.WRITE_AND_RESTORE, damaged in dialogText()!!)
        when {
            failure == Failure.WRITE_AND_RESTORE -> assertTrue("上書き先を消してはいけない", file.exists())
            overwrite -> assertArrayEquals("元の中身が壊れた", original, file.readBytes())
            else -> assertTrue("途中のファイルが ${file.length()} バイトで残る", !file.exists())
        }
    }
}

/** 保存先を選んでいる間に画面が作り直された時。 */
@RunWith(PoiSafeParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "ja-rJP", shadows = [TestPdfDocument::class])
class SaveAfterRecreationRobolectricTest(private val format: String) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun formats() = FORMATS
    }

    @Before fun install() = FakeDocuments.install()
    @After fun remove() { FakeDocuments.file.delete() }

    /** プロセスごと作り直されると、結果は図面を読み戻す前に届く。 */
    @Test fun theDrawingIsSavedInTheChosenFormat() {
        // 測点名は CP932 に無い字 (é)。CSV では符号で残し、図面では書けないことを知らせる
        privateFile("privateTrilist.csv").writeBytes(DRAWING.replace("-1, -1", "-1, -1, &#xE9;").toByteArray(SJIS))
        FakeDocuments.file.writeText("元の中身")
        val state = Bundle()
        val first = Robolectric.buildActivity(MainActivity::class.java).setup()
        val request = first.get().askDestination(format)
        first.pause().stop().saveInstanceState(state).destroy()

        val second = Robolectric.buildActivity(MainActivity::class.java).create(state).start().restoreInstanceState(state)
        val activity = second.get()
        activity.choose(request)
        second.postCreate(state).resume().visible()
        waitUntil("保存の知らせ") { ShadowToast.getTextOfLatestToast() == activity.savedText(format) }
        val bytes = FakeDocuments.file.readBytes()
        assertTrue(isComplete(format, bytes))
        if (format == "CSV") assertTrue(String(bytes, SJIS), "8.0" in String(bytes, SJIS) && "10.0" in String(bytes, SJIS) && "&#xE9;" in String(bytes, SJIS))
        if (format in listOf("DXF", "SFC")) assertEquals(activity.getString(R.string.drawing_unwritable_characters, format, "é"), dialogText())
        second.pause().stop().destroy()
    }
}

@RunWith(PoiSafeRobolectricTestRunner::class)
@Config(qualifiers = "ja-rJP", shadows = [DxfExportResponsivenessTest.TestFileProvider::class, TestPdfDocument::class])
class PrivateFileFailureRobolectricTest {
    private fun startedChooser(activity: MainActivity) =
        generateSequence { shadowOf(activity).nextStartedActivity }.any { it.action == Intent.ACTION_CHOOSER }

    private fun call(activity: MainActivity, name: String) {
        MainActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity)
        idle()
    }

    /** 書けない名前 (同名のフォルダ) へ共有ファイルを作る。古い物も途中の物も渡さない。 */
    @Test fun aFailedFileIsNotShared() = launched(DRAWING) { activity ->
        for (format in FORMATS) {
            val name = "blocked.${format.lowercase()}"
            File(privateFile(name), "x").apply { mkdirs() }
            activity.shareUris.clear()
            activity.makeShareUrisForTest(listOf(name))
            waitUntil("$format の失敗の知らせ") { dialogText()?.startsWith(activity.failedText(format)) == true }
            assertTrue("$format が共有に渡る", activity.shareUris.isEmpty())
            ShadowDialog.getLatestDialog().dismiss()
        }
    }

    @Test fun anUnprintablePdfIsNeitherSharedNorLeftBehind() = launched(UNPRINTABLE) { activity ->
        privateFile("old.pdf").writeText("前に共有した図")
        activity.makeShareUrisForTest(listOf("old.pdf"))
        waitUntil("失敗の知らせ") { dialogText()?.startsWith(activity.failedText("PDF")) == true }
        assertTrue(activity.shareUris.isEmpty())
        assertTrue("古い PDF が残る", !privateFile("old.pdf").exists())
    }

    @Test fun aFailedFileIsNotOpened() {
        for ((format, view, name) in listOf(Triple("PDF", "viewPdf", "privateTrilist.pdf"), Triple("XLSX", "viewXlsx", "privateTrilist.xlsx"))) {
            launched(DRAWING) { activity ->
                File(privateFile(name), "x").mkdirs()
                call(activity, view)
                waitUntil("$format の失敗の知らせ") { dialogText()?.startsWith(activity.failedText(format)) == true }
                assertTrue("$format を開いた", !startedChooser(activity))
                privateFile(name).deleteRecursively()
                ShadowDialog.getLatestDialog().dismiss()
            }
        }
    }

    @Test fun aPreparedFileIsOpened() = launched(DRAWING) { activity ->
        for (view in listOf("viewPdf", "viewXlsx")) {
            call(activity, view)
            waitUntil("$view の選択画面") { startedChooser(activity) }
            assertNull(dialogText())
        }
    }

    /** 自動保存は書き切ってから置き換え、できなければ元の図面を残して知らせる。 */
    @Test fun aFailedAutosaveKeepsTheLastDrawingAndTellsTheUser() = launched(DRAWING) { activity ->
        val main = privateFile("privateTrilist.csv")
        val before = main.readBytes()
        File(privateFile("privateTrilist.csv.tmp"), "x").mkdirs()
        activity.fabRotate(45f, false, false)
        assertEquals(false, activity.flushAutosave())
        assertArrayEquals(before, main.readBytes())
        assertTrue("${ShadowToast.getTextOfLatestToast()}", ShadowToast.getTextOfLatestToast()?.startsWith(activity.failedText("CSV")) == true)
        privateFile("privateTrilist.csv.tmp").deleteRecursively()
        assertEquals(true, activity.flushAutosave())
        assertTrue(!before.contentEquals(main.readBytes()))
    }
}
