package com.jpaver.trianglelist.datamanager

import java.io.File
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * スマホは largeHeap なしだと 1 アプリ 192〜256 MB 程度しかヒープを使えない。
 * 7.76 は 343 三角形の路線 (case5) の DXF 書き出しで 512 MB の JVM が OutOfMemoryError になった (2026-12-12)。
 * ヒープの山 (回収前のごみを含む) ではなく、上限 192 MB の別の JVM で実際に書き出せるかを確かめる。
 * 日々の desktopTest からは外してある。リリース前に -PreleaseChecks を付けて回す (common/build.gradle.kts)。
 */
class DxfExportMemoryTest {
    private val heapMb = 192

    @Test
    fun 長い路線の書き出しがスマホのヒープで終わる() {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(
            java, "-Xmx${heapMb}m", "-cp", System.getProperty("java.class.path"),
            DxfExportLowHeapMain::class.java.name, File("src/desktopTest/resources/route-cases/case5.csv").absolutePath,
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertTrue(process.waitFor(5, TimeUnit.MINUTES), "5 分で終わらない")
        val result = output.lines().lastOrNull { it.startsWith("RESULT ") }
        println("case5 at -Xmx${heapMb}m: $result")
        assertEquals(0, process.exitValue(), "ヒープ ${heapMb} MB で書き出せない: ${result ?: output.takeLast(500)}")
    }
}

/** 別の JVM で case5 を Android と同じ組み立てで書き出す。 */
object DxfExportLowHeapMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val csv = File(args[0]).readText(Charset.forName("MS932"))
        val start = System.nanoTime()
        val summary = RoutePaperRecordTest().exportLikeAndroid(csv)
        println("RESULT $summary ${(System.nanoTime() - start) / 1_000_000} ms")
        System.exit(if (summary.startsWith("書き出せない")) 1 else 0)
    }
}
