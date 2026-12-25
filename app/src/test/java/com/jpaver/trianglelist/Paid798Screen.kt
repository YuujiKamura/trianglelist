package com.jpaver.trianglelist

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.widget.EditText
import android.widget.Spinner
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import org.junit.Assert.assertEquals
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration

/** Paid798*Test で使う、利用者の操作 (表に打つ・ボタンを押す・触る) と、外から見える結果の読み取り。 */
internal object Paid798Screen {
    val sjis = charset("windows-31j")
    const val HEADER = "koujiname, 市道1号舗装工事\nrosenname, 中央橋\ngyousyaname, 架空建設\nzumennum, 2/3\n"
    val context: Context get() = ApplicationProvider.getApplicationContext()
    val autosave get() = File(context.filesDir, "privateTrilist.csv")

    fun idle(ms: Long = 2000) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** 端末の保存を空にし、body があれば自動保存の図面として置く。 */
    fun start(body: String? = null) {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        body?.let { autosave.writeBytes((HEADER + it).toByteArray(sjis)) }
    }

    fun <T> ActivityScenario<MainActivity>.see(block: (MainActivity) -> T): T {
        idle(800)
        var result: Result<T>? = null
        onActivity { a -> result = runCatching { block(a) } }
        return result!!.getOrThrow()
    }

    fun <T> launched(block: (MainActivity) -> T): T =
        ActivityScenario.launch(MainActivity::class.java).use { it.see(block) }

    fun MainActivity.type(id: Int, text: String) = findViewById<EditText>(id).setText(text)
    fun MainActivity.press(id: Int) { findViewById<android.view.View>(id).performClick(); idle(20) }

    /** 上の行 (追加の行) に三角形を打つ。 */
    fun MainActivity.typeTriangle(a: Number, b: Number, c: Number, parent: Int, connection: Int, name: String = "") {
        type(R.id.editName1, name)
        type(R.id.editLengthA1, "$a"); type(R.id.editLengthB1, "$b"); type(R.id.editLengthC1, "$c")
        type(R.id.editParentNumber1, "$parent")
        findViewById<Spinner>(R.id.editParentConnect1).setSelection(connection)
    }

    fun MainActivity.addTriangle(a: Number, b: Number, c: Number, parent: Int, connection: Int) {
        val before = trianglelist.size()
        typeTriangle(a, b, c, parent, connection)
        press(R.id.fab_replace)
        assertEquals("三角形が足せない (前提)", before + 1, trianglelist.size())
    }

    val MainActivity.viewscale: Float
        get() = MainActivity::class.java.getDeclaredField("viewscale").apply { isAccessible = true }.getFloat(this)

    fun MainActivity.touch(p: PointXY) {
        findViewById<MyView>(R.id.my_view).pressedInModel = PointXY(p.x * viewscale, -p.y * viewscale)
    }

    fun MainActivity.inDeductionMode(block: () -> Unit) {
        press(R.id.fab_deduction)
        block()
        press(R.id.fab_deduction)
    }

    /** 控除の画面で名前と大きさを打ち、図面を触って追加する。b = 0 は円。 */
    fun MainActivity.addDeduction(name: String, a: Number, b: Number, at: PointXY) = inDeductionMode {
        val before = myDeductionList.size()
        type(R.id.editName1, name); type(R.id.editLengthA1, "$a"); type(R.id.editLengthB1, if (b == 0) "" else "$b")
        touch(at)
        press(R.id.fab_replace)
        assertEquals("控除が足せない (前提)", before + 1, myDeductionList.size())
    }

    fun PointXY.fromView(k: Float) = PointXY(x / k, -y / k)
    fun Triangle.corners() = listOf(point[0], pointAB, pointBC)

    /** ほかのアプリかファイル選択から CSV を渡す。 */
    fun MainActivity.receive(bytes: ByteArray, name: String = "received.csv") {
        val f = File(cacheDir, name).apply { writeBytes(bytes) }
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(this, Intent(Intent.ACTION_VIEW, Uri.fromFile(f)))
        idle()
    }
}
