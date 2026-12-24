package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import java.io.File
import java.lang.management.ManagementFactory
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * DXF 書き出しの仕事量とメモリが、三角形の数に比例して伸びることを GUI なしで数秒で確かめる。
 *
 * ミリ秒は機械の負荷で揺れるので合否に使わない。合否は DxfFileWriter.exportWork の数え口と、
 * このスレッドが割り当てたバイト数 (ThreadMXBean) で決める。経過時間は記録だけ。
 * 実例 (route-cases の case1〜5) はアプリと同じ組み立てで :app の ExportBudgetAppTest が測る。
 */
class ExportBudgetTest {
    enum class Kind { STRAIGHT, WINDING }

    private val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

    init {
        ExportWork.allocatedBytes = { threads.getThreadAllocatedBytes(Thread.currentThread().id) }
    }

    internal class Measure(val n: Int, val bands: Int, val work: ExportWork, val allocated: Long, val ms: Long, val sheets: Int)

    /** 中心線に沿って幅 3 m、歩幅 2 m で三角形を敷き、10 個に 1 つ控除を置いた路線の CSV。 */
    fun syntheticCsv(kind: Kind, count: Int): String {
        val step = 2.0
        val width = 3.0
        val segments = (count + 1) / 2
        val centers = (0..segments).map { i ->
            val t = i * step
            when (kind) {
                Kind.STRAIGHT -> PointXY(t, 0.0)
                Kind.WINDING -> PointXY(t, 15 * sin(t / 12))
            }
        }
        val triangles = mutableListOf<List<PointXY>>()
        for (i in 0 until segments) {
            val p = centers[i]
            val q = centers[i + 1]
            val length = p.lengthTo(q)
            val nx = -(q.y - p.y) / length * width / 2
            val ny = (q.x - p.x) / length * width / 2
            val pl = PointXY(p.x - nx, p.y - ny)
            val pr = PointXY(p.x + nx, p.y + ny)
            val ql = PointXY(q.x - nx, q.y - ny)
            val qr = PointXY(q.x + nx, q.y + ny)
            triangles += listOf(pl, ql, pr)
            if (triangles.size < count) triangles += listOf(ql, qr, pr)
        }
        // 向きをそろえ (反時計回り)、親と共有する辺を A 辺 (0→1) に回す
        fun ccw(t: List<PointXY>): List<PointXY> {
            val cross = (t[1].x - t[0].x) * (t[2].y - t[0].y) - (t[1].y - t[0].y) * (t[2].x - t[0].x)
            return if (cross > 0) t else listOf(t[0], t[2], t[1])
        }
        fun same(a: PointXY, b: PointXY) = a.lengthTo(b) < 1e-9
        fun shares(t: List<PointXY>, a: PointXY, b: PointXY) = t.any { same(it, a) } && t.any { same(it, b) }
        val ordered = triangles.take(count).map(::ccw).toMutableList()
        for (i in 1 until ordered.size) {
            val parent = ordered[i - 1]
            var t = ordered[i]
            repeat(3) { if (!shares(parent, t[0], t[1])) t = listOf(t[1], t[2], t[0]) }
            ordered[i] = t
        }
        val rows = StringBuilder("koujiname, \nrosenname, \ngyousyaname, \nzumennum, 1/1\n")
        for ((i, t) in ordered.withIndex()) {
            val a = t[0].lengthTo(t[1])
            val b = t[1].lengthTo(t[2])
            val c = t[2].lengthTo(t[0])
            val (parent, type) = if (i == 0) -1 to -1 else {
                val p = ordered[i - 1]
                // 親の B 辺は 1→2、C 辺は 2→0
                (i) to if (shares(t, p[1], p[2])) 1 else 2
            }
            rows.append("${i + 1}, ${"%.4f".format(a)}, ${"%.4f".format(b)}, ${"%.4f".format(c)}, $parent, $type\n")
        }
        val shapes = CsvCodec.build(CsvCodec.parse(rows.toString()))
        var k = 0
        for (i in 0 until shapes.size() step 10) {
            val v = shapes.trilist[i].vertices()
            val cx = v.sumOf { it.x } / 3
            val cy = v.sumOf { it.y } / 3
            k++
            rows.append("Deduction, $k, D.$k, 0.5, 0.0, ${i + 1}, Circle, 0.0, $cx, $cy, ${cx + 1}, ${cy + 1}, 0.0\n")
        }
        return rows.toString()
    }

    internal fun export(csv: String, packing: RoutePacking, arrange: Boolean = false): Measure {
        val doc = CsvCodec.parse(csv)
        val trilist = CsvCodec.build(doc)
        val writer = DxfFileWriter(trilist.clone(), conventions = DrawingConventions(routePacking = packing))
        writer.writer = Discard
        writer.arrangeLabels = arrange
        writer.drawingLength = trilist.measureMostLongLine()
        writer.dedlist_ = CsvCodec.buildDeductions(doc, writer.viewscale_).clone()
        writer.setNames("", "", "", "1")
        writer.setStartNumber(1)
        val thread = Thread.currentThread().id
        val before = threads.getThreadAllocatedBytes(thread)
        val start = System.nanoTime()
        writer.save()
        val ms = (System.nanoTime() - start) / 1_000_000
        val allocated = threads.getThreadAllocatedBytes(thread) - before
        val bands = writer.lastLayoutPlan!!.sheets.sumOf { it.bands.size }
        return Measure(trilist.size(), bands, writer.exportWork.copy(), allocated, ms, writer.lastLayoutPlan!!.sheets.count { it.bands.isNotEmpty() })
    }

    /** 書いた文字を捨てる。StringBuilder だと、ためる側の配列の倍々の拡張まで書き出しの割り当てに数えてしまう。 */
    private object Discard : Appendable {
        override fun append(csq: CharSequence?) = this
        override fun append(csq: CharSequence?, start: Int, end: Int) = this
        override fun append(c: Char) = this
    }

    private fun row(kind: Kind, packing: RoutePacking, m: Measure) =
        "$kind\t$packing\t${m.n}\t${m.bands}\t${m.work.sceneBuilds}\t${m.work.shapeBuilds}\t${m.work.labelArrangeRuns}\t" +
            "${m.work.labelArrangeShapes}\t${m.work.flagPlacements}\t${m.work.signCalls}\t" +
            "${m.work.placerCandidates}\t${m.work.placerNeighbors}\t${m.work.placerPasses}\t${m.work.pairCosts}\t${m.work.numberEscapeScans}\t${m.work.total}\t" +
            "${m.allocated / 1_000_000}\t${m.ms}\n" + phases(m.work)

    /** 区間ごとの時間 (ms) と割り当て (MB)。入れ子は ExportWork のコメントのとおり。 */
    internal fun phases(work: ExportWork) = "  " + work.phaseNanos.keys.joinToString("、") { phase ->
        "$phase ${work.phaseNanos.getValue(phase) / 1_000_000} ms/${(work.phaseBytes[phase] ?: 0) / 1_000_000} MB"
    } + "\n"

    private val header = "# 路線\t割り付け\t三角形\t帯\tscene\t図形\t配置の回数\t配置した図形\t旗\tサイン\t候補\t近所\t見直し\t相手との費用\t番号丸の走査\t仕事量\t割り当て MB\tms\n"

    private fun report(name: String, text: String) {
        File("build").mkdirs()
        File("build/$name").writeText(text, Charsets.UTF_8)
        println(text)
    }

    /** 仕事量 (2n) / 仕事量 (n) と、割り当て (2n) / 割り当て (n) のうち大きい方の最大。 */
    private fun worstGrowth(measures: List<Measure>): Pair<Double, Double> {
        val work = measures.zipWithNext { a, b -> b.work.total.toDouble() / a.work.total }.max()
        val memory = measures.zipWithNext { a, b -> b.allocated.toDouble() / a.allocated }.max()
        return work to memory
    }

    /**
     * 割り付け (SIMPLE) の仕事量: 寸法・番号丸の配置 (LabelArrange) を止めて、縮尺 → 切れ目 → 帯ごとの scene →
     * 境目サイン → 書き込みだけを測る。配置の伸びは numberCircleEscape... と ExportBudgetAppTest が測る。
     */
    @Test
    fun simpleRouteWorkIsBoundedByTrianglesAndBandsAndGrowsLinearly() {
        export(syntheticCsv(Kind.STRAIGHT, 50), RoutePacking.SIMPLE) // クラスの読み込みと JIT を済ませる
        val text = StringBuilder(header)
        val failures = mutableListOf<String>()
        for (kind in Kind.values()) {
            val measures = SIZES.map { export(syntheticCsv(kind, it), RoutePacking.SIMPLE) }
            measures.forEach { text.append(row(kind, RoutePacking.SIMPLE, it)) }
            for (m in measures) {
                val w = m.work
                val name = "$kind n=${m.n}"
                // 配置 (scene) は帯ごとに 1 回、切り直した帯 + 単枠試行(最大2回)の分だけ増える
                if (w.sceneBuilds > m.bands + w.resplits + 2) failures += "$name scene ${w.sceneBuilds} > 帯 ${m.bands} + 切り直し ${w.resplits} + 2"
                // 三角形の図形は、帯を決め直すたび (最初 + 切り直し + 単枠試行) に 1 回まで
                if (w.shapeBuilds > m.n * (3 + w.resplitRounds)) failures += "$name 図形 ${w.shapeBuilds} > ${m.n} × ${3 + w.resplitRounds}"
                // 旗は控除ごとに、その控除を持つ帯の scene で 1 回 (単枠試行分を含む)
                val deductions = (m.n + 9) / 10
                if (w.flagPlacements > deductions * (3 + w.resplitRounds)) failures += "$name 旗 ${w.flagPlacements} > $deductions"
                // サインは帯ごとに 測る 1 回 + 書く 1 回 (単枠試行分を含む)
                if (w.signCalls > 2 * (m.bands + w.resplits + 2)) failures += "$name サイン ${w.signCalls} > 2 × ${m.bands + w.resplits + 2}"
            }
            val (work, memory) = worstGrowth(measures)
            text.append("$kind SIMPLE 伸び: 仕事量 ${"%.2f".format(work)} 倍、割り当て ${"%.2f".format(memory)} 倍 (n を 2 倍にしたとき)\n")
            if (work > LINEAR_GROWTH) failures += "$kind 仕事量が ${"%.2f".format(work)} 倍"
            measures.zipWithNext { a, b ->
                val growth = b.allocated.toDouble() / a.allocated
                // 1 枚から複数枚になる所だけ、複数枚で初めて描く位置図の分が 1 回加わる
                val budget = if (a.sheets == 1 && b.sheets > 1) FIRST_EXTRA_SHEET_GROWTH else LINEAR_GROWTH
                if (growth > budget) failures += "$kind n=${a.n}→${b.n} 割り当てが ${"%.2f".format(growth)} 倍 (上限 $budget)"
            }
        }
        report("export-budget-simple.txt", text.toString())
        assertTrue(failures.isEmpty(), failures.joinToString("\n") + "\n" + text)
    }

    /**
     * 7.76 の詰める割り付け (PACKED) は、帯の候補ごとに scene を作るので掛け算になる。
     * 既知の超過として、比例の予算を超えることを期待値に置く。PACKED を直して比例に収まったら、
     * このテストが落ちるので SIMPLE と同じ予算に移す。
     */
    @Test
    fun packedRouteWorkIsTheKnownSuperlinearOverrun() {
        val text = StringBuilder(header)
        val growth = Kind.values().map { kind ->
            val measures = PACKED_SIZES.map { export(syntheticCsv(kind, it), RoutePacking.PACKED) }
            measures.forEach { text.append(row(kind, RoutePacking.PACKED, it)) }
            val (work, memory) = worstGrowth(measures)
            text.append("$kind PACKED 伸び: 仕事量 ${"%.2f".format(work)} 倍、割り当て ${"%.2f".format(memory)} 倍\n")
            work
        }
        report("export-budget-packed.txt", text.toString())
        assertTrue(growth.any { it > LINEAR_GROWTH }, "PACKED が比例の予算に収まった。SIMPLE と同じ予算に移す\n$text")
    }

    /**
     * 番号丸の退避 (NumberCircleEscape) は、候補 1 つを確かめるたびに全図形・全文字・全丸を見るので、
     * 三角形の数の二乗で伸びる (2026-12-13 実測)。「縮尺:」の行より前の時間の大きな部分。
     * 既知の超過として二乗を期待値に置く。近くだけを見るように直して比例に収まったら、このテストが落ちる。
     */
    @Test
    fun numberCircleEscapeIsTheKnownQuadraticOverrun() {
        val text = StringBuilder("# 路線\t三角形\t番号丸の走査\t割り当て MB\tms\n")
        val scans = ESCAPE_SIZES.map { n ->
            val list = CsvCodec.build(CsvCodec.parse(syntheticCsv(Kind.WINDING, n)))
            val work = ExportWork()
            ExportWork.active = work
            val thread = Thread.currentThread().id
            val before = threads.getThreadAllocatedBytes(thread)
            val start = System.nanoTime()
            try {
                // 書き出しが 1/250・寸法文字 2.5 mm で使うモデルの文字高 (0.625 m)
                com.jpaver.trianglelist.label.NumberCircleEscape.solve(list, ESCAPE_TEXT)
            } finally {
                ExportWork.active = null
            }
            text.append("WINDING\t$n\t${work.numberEscapeScans}\t${(threads.getThreadAllocatedBytes(thread) - before) / 1_000_000}\t" +
                "${(System.nanoTime() - start) / 1_000_000}\n")
            work.numberEscapeScans
        }
        val growth = scans.zipWithNext { a, b -> b.toDouble() / a }.max()
        text.append("番号丸の退避 伸び: 走査 ${"%.2f".format(growth)} 倍 (n を 2 倍にしたとき)\n")
        report("export-budget-escape.txt", text.toString())
        assertTrue(growth > LINEAR_GROWTH, "番号丸の退避が比例の予算に収まった。SIMPLE と同じ予算に移す\n$text")
    }

    companion object {
        /** n を 2 倍にしたときに許す仕事量と割り当ての伸び。比例なら 2、帯の端数のぶれを 0.3 だけ許す。 */
        const val LINEAR_GROWTH = 2.3
        const val FIRST_EXTRA_SHEET_GROWTH = 2.4
        val SIZES = listOf(50, 100, 200, 400, 800)
        /** PACKED は遅い (n=200 で約 20 秒) ので 100 まで。50→100 で既に 8 倍を超える。 */
        val PACKED_SIZES = listOf(50, 100)
        val ESCAPE_SIZES = listOf(100, 200, 400)
        const val ESCAPE_TEXT = 0.625f
    }
}
