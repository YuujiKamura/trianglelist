package com.jpaver.trianglelist.datamanager

import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 代表の路線 (実例を伏せた数値 CSV、route-cases/case1..5) を Android と同じ組み立てで DXF にし、
 * 枚数・帯の数・縮尺・寸法文字の紙面の高さを記録と比べる。ユーザーに見える変化 (枚数が増えた、
 * 縮尺が変わった、文字が小さくなった、書き出せなくなった) を、変わった時に必ず目に入れる。
 *
 * 記録 route-cases/record.txt の「7.75」列は前の版 (adbc91c7) で同じ組み立てを回した値。
 * 変化が意図どおりなら build/route-record.txt を見て記録を書き換える。
 */
class RoutePaperRecordTest {
    private val ms932 = Charset.forName("MS932")
    private val dir = File("src/desktopTest/resources/route-cases")

    private fun pairs(dxf: String): List<Pair<String, String>> {
        val lines = dxf.lines().map { it.trim() }
        return (0 until lines.size - 1 step 2).map { lines[it] to lines[it + 1] }
    }

    /** 紙面で見える量だけを DXF の文字から読む (どの版の writer でも同じ読み方)。 */
    fun summarize(dxf: String): String {
        val entities = mutableListOf<MutableMap<String, String>>()
        for ((code, value) in pairs(dxf)) {
            if (code == "0") entities.add(mutableMapOf("0" to value))
            else entities.lastOrNull()?.let { e ->
                e.putIfAbsent(code, value)
                // LAYOUT の名前は最後の 1 番 (先の 1 番はページ設定名で空のことがある)
                if (e["0"] == "LAYOUT" && code == "1") e["name"] = value
            }
        }
        val layouts = entities.filter { it["0"] == "LAYOUT" }.mapNotNull { it["name"] }.filter { it != "Model" }
        val views = entities.filter {
            val paperH = it["41"]?.toDoubleOrNull() ?: 0.0
            val viewH = it["45"]?.toDoubleOrNull() ?: 0.0
            it["0"] == "VIEWPORT" &&
                (it["69"]?.toIntOrNull() ?: 0) > 1 &&
                paperH > 0.0 && (viewH / paperH) > 1.5
        }
        val dens = views.mapNotNull { v ->
            val paperH = v["41"]?.toDoubleOrNull() ?: return@mapNotNull null
            val modelH = v["45"]?.toDoubleOrNull() ?: return@mapNotNull null
            if (paperH > 0) Math.round(modelH / paperH).toInt() else null
        }.distinct().sorted()
        val textH = entities.filter { it["0"] == "TEXT" && it["67"] == null && it["8"]?.startsWith("C-TTL") != true }
            .mapNotNull { it["40"]?.toDoubleOrNull() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val paperMm = if (textH != null && dens.isNotEmpty()) "%.1f".format(textH / dens.first()) else "-"
        return "${layouts.size}枚 帯${views.size} 1/${dens.joinToString("・").ifEmpty { "-" }} 文字${paperMm}mm"
    }

    fun exportLikeAndroid(csv: String, keep: File? = null): String = try {
        val doc = CsvCodec.parse(csv)
        val trilist = CsvCodec.build(doc)
        val out = StringBuilder()
        val writer = DxfFileWriter(trilist.clone())
        writer.writer = out
        writer.drawingLength = trilist.measureMostLongLine()
        writer.dedlist_ = CsvCodec.buildDeductions(doc, writer.viewscale_).clone()
        writer.setNames("", "", "", "1")
        writer.setStartNumber(1)
        writer.save()
        keep?.writeText(out.toString(), ms932)
        summarize(out.toString())
    } catch (e: Exception) {
        "書き出せない (${e::class.simpleName}: ${e.message})"
    } catch (e: OutOfMemoryError) {
        "書き出せない (メモリ不足)"
    }

    @Test
    fun 代表の路線の枚数と縮尺は記録どおり() {
        org.junit.Assume.assumeTrue("Local route fixtures are not distributed",
            File("src/desktopTest/resources/route-cases").isDirectory)
        val record = File(dir, "record.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line -> line.split("\t").let { it[0] to it.drop(1) } }
        File("build").mkdirs()
        val actual = (1..5).associate { i ->
            val name = "case$i"
            val tris = File(dir, "$name.csv").readLines(ms932).count { Regex("^\\s*\\d+\\s*,").containsMatchIn(it) }
            name to "${tris}三角形\t${exportLikeAndroid(File(dir, "$name.csv").readText(ms932), File("build/route-$name.dxf"))}"
        }
        val report = buildString {
            appendLine("# ケース\t三角形\t7.75\t今")
            actual.forEach { (name, now) ->
                val previous = record[name]?.getOrNull(1) ?: "?"
                appendLine("$name\t${now.substringBefore('\t')}\t$previous\t${now.substringAfter('\t')}")
            }
        }
        File("build").mkdirs()
        File("build/route-record.txt").writeText(report, Charsets.UTF_8)
        val expected = actual.keys.associateWith { record[it]?.getOrNull(2) }
        assertEquals(expected, actual.mapValues { it.value.substringAfter('\t') }, "代表の路線の紙面が記録と違う:\n$report")
    }
}
