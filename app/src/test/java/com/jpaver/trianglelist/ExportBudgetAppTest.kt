package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.ExportWork
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.viewmodel.TitleParamStr
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.management.ManagementFactory
import java.nio.charset.Charset

/**
 * アプリの DXF 保存と同じ組み立てで、実例 case1〜5 の仕事量・割り当て・時間を JVM で測る (エミュレータを使わない)。
 *
 * 読み込みは MainActivity.parseCSV → setEditLists → MyView.setTriangleList と同じ手順、
 * 書き出しは MainActivity.exportDrawing と同じ DrawingSnapshot → DrawingFormat.DXF。
 * 合否は仕事量 (DxfFileWriter.exportWork) と割り当てたバイト数で決め、時間 (ウォームアップ 1 回のあと 3 回の中央値) は記録だけにする。
 * 結果は build/export-budget.txt。
 */
class ExportBudgetAppTest {
    private val ms932 = Charset.forName("MS932")
    private val dir = File("../common/src/desktopTest/resources/route-cases")
    private val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private fun allocated() = threads.getThreadAllocatedBytes(Thread.currentThread().id)

    /** MainActivity の値 (onetohandred × experience)。 */
    private val viewscale = 11.9f * 4f

    private class Run(val work: ExportWork, val allocated: Long, val ms: Long, val snapshotMs: Long, val bytes: Int)

    /** MainActivity.parseCSV と setEditLists、MyView.setAllTextSize・setTriangleList がモデルにすること。 */
    private fun load(csv: String): Pair<TriangleList, Pair<com.jpaver.trianglelist.editmodel.DeductionList, Float>> {
        val doc = CsvCodec.parse(csv)
        val trilist = CsvCodec.build(doc, applyRecoverState = false)
        val dedlist = CsvCodec.buildDeductions(doc, viewscale)
        var textSize = 30f // MyView.textSize の初期値
        CsvCodec.applyListParams(doc, trilist) { ts -> textSize = when { ts <= 5f -> 8f; ts >= 80f -> 80f; else -> ts } }
        trilist.recoverState(com.example.trilib.PointXY(0f, 0f))
        val drawingTextScale = textSize * 0.016f // MyView.drawingTextScale
        trilist.arrangeLabelsForDrawing(drawingTextScale)
        return trilist to (dedlist to drawingTextScale)
    }

    private fun export(trilist: TriangleList, dedlist: com.jpaver.trianglelist.editmodel.DeductionList, textScale: Float): Run {
        val before = allocated()
        val start = System.nanoTime()
        val snapshot = DrawingSnapshot(
            trilist, dedlist, ZumenInfo(), TitleParamStr(), TitleParamStr(),
            "", "", "", "1/1", 1, false, "case", textScale, null, false,
        )
        val snapshotMs = (System.nanoTime() - start) / 1_000_000
        val writer = snapshot.writer(DrawingFormat.DXF)
        val out = ByteArrayOutputStream()
        DrawingFormat.DXF.write(writer, out)
        val ms = (System.nanoTime() - start) / 1_000_000
        return Run((writer as DxfFileWriter).exportWork.copy(), allocated() - before, ms, snapshotMs, out.size())
    }

    @Test
    fun representativeRoutesStayWithinTheirExportBudget() {
        ExportWork.allocatedBytes = ::allocated
        val text = StringBuilder("# ケース\t三角形\t帯\tscene\t図形\t配置の回数\t旗\tサイン\t候補\t近所\t見直し\t相手との費用\t仕事量\t割り当て MB\t複製 ms\t中央値 ms (3 回)\tDXF バイト\n")
        val failures = mutableListOf<String>()
        try {
            // ウォームアップ: いちばん大きい case5 を 1 回書き出して、JIT を済ませる (2026-12-13 の測定で、
            // アプリの組み立てと PC のテスト RouteSimpleExportTest の組み立ては case1〜5 で仕事量が同じだった)
            load(File(dir, "case5.csv").readText(ms932)).let { (t, rest) -> export(t, rest.first, rest.second) }
            for (i in 1..5) {
                val name = "case$i"
                val csv = File(dir, "$name.csv").readText(ms932)
                val (trilist, rest) = load(csv)
                val (dedlist, textScale) = rest
                val runs = (1..3).map { export(trilist, dedlist, textScale) }
                val run = runs[0]
                val w = run.work
                val n = trilist.size()
                val bands = w.sceneBuilds - w.resplits
                val median = runs.map { it.ms }.sorted()[1]
                text.append("$name\t$n\t$bands\t${w.sceneBuilds}\t${w.shapeBuilds}\t${w.labelArrangeRuns}\t${w.flagPlacements}\t" +
                    "${w.signCalls}\t${w.placerCandidates}\t${w.placerNeighbors}\t${w.placerPasses}\t${w.pairCosts}\t${w.total}\t" +
                    "${run.allocated / 1_000_000}\t${run.snapshotMs}\t$median\t${run.bytes}\n")
                text.append("  " + w.phaseNanos.keys.joinToString("、") { phase ->
                    "$phase ${w.phaseNanos.getValue(phase) / 1_000_000} ms/${(w.phaseBytes[phase] ?: 0) / 1_000_000} MB"
                } + "\n")
                // 同じ入力からは同じ仕事量 (決定的)
                if (runs.any { it.work.total != w.total }) failures += "$name 仕事量が回ごとに違う ${runs.map { it.work.total }}"
                // 経路の仕事量は三角形と帯の数の定数倍
                if (w.sceneBuilds > bands + w.resplits) failures += "$name scene ${w.sceneBuilds}"
                if (w.shapeBuilds > n * w.labelArrangeRuns) failures += "$name 図形 ${w.shapeBuilds} > $n × ${w.labelArrangeRuns}"
                if (w.labelArrangeRuns > 5 + w.resplitRounds) failures += "$name 配置 ${w.labelArrangeRuns}"
                if (w.signCalls > 2 * w.sceneBuilds) failures += "$name サイン ${w.signCalls}"
                // 仕事量と割り当ての上限 (歯止め): 2026-12-13 の実測 × 1.25。減らしたら実測に合わせて下げる
                val (workBudget, megabytes) = BUDGETS.getValue(name)
                if (w.total > workBudget) failures += "$name 仕事量 ${w.total} > $workBudget"
                if (run.allocated > megabytes * 1_000_000) failures += "$name 割り当て ${run.allocated / 1_000_000} MB > $megabytes MB"
            }
        } finally {
            ExportWork.allocatedBytes = null
        }
        File("build").mkdirs()
        File("build/export-budget.txt").writeText(text.toString(), Charsets.UTF_8)
        println(text)
        assertTrue(failures.joinToString("\n") + "\n" + text, failures.isEmpty())
    }

    companion object {
        /** ケースごとの (仕事量, 割り当て MB) の上限。2026-12-13 の実測 (仕事量 / MB) × 1.25。 */
        val BUDGETS = mapOf(
            "case1" to (3_840_000L to 805L),   // 3,069,979 / 643
            "case2" to (6_650_000L to 785L),   // 5,321,351 / 628
            "case3" to (3_200_000L to 270L),   // 多段階縮尺 (1/150, 200, 250) 導入後実測 2,526,996 × 1.25
            "case4" to (5_600_000L to 765L),   // 4,476,299 / 612
            "case5" to (64_500_000L to 5_915L), // 51,586,513 / 4,731
        )
    }
}
