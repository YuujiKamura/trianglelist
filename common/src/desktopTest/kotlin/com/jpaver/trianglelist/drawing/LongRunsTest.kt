package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.datamanager.CsvCodec
import java.io.File
import java.nio.charset.Charset
import java.util.Collections
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 前の版のファイルの形。 */
internal object OldFiles {
    private const val HEAD = "koujiname, 市道1号\nrosenname, 中央橋\ngyousyaname, 架空建設\nzumennum, 1/1\n"
    val texts = mapOf(
        "短い行" to "1,6.0,5.0,4.0,-1,-1\n2,5.0,4.0,4.0,1,1\n3,4.0,3.5,3.0,1,2\n",
        "二重断面と離した図形" to "1,6,5,4,-1,-1\n2,3,4,4,1,3\n3,3,3,3,1,10\n4,2,3,3,2,7\n",
        "使えない行" to "1,6,5,4,-1,-1,A\n2,5,x,4,1,1,B\n3,4,4,4,2,2,C\n4,4,3,3,1,2,D\n5,1,2,9,4,1,E\nListAngle, 30\n",
        "親の無い行" to "1,6,5,4,-1,-1,A\n2,5,5,5,9,1,迷子\n3,4,4,4,1,2,C\n",
        "台形" to "Rectangle,1,10.0,6.0,5.0,-1,-1\n2,5.0,6.0,6.0,1,2\nRectangle,3,4,3,3,1,1,0,1,1,No.1\n",
        "親が後ろの台形" to "Rectangle,1,5,4,4,3,1,1,0,1,B\n2,6,6,6,-1,-1,T1\n3,6,6,6,2,1,T2\n4,6,6,6,3,1,T3\n",
        "読まない行と列" to "memo, x\n1,6,5,4,-1,-1,A,0,0,false,4,0,0,0,1,1,1,0,0,2,false,false,0,0,0,-180,0,false,余り,9\nなぞの行, 1\nListAngle, 12.5\nTextSizeMm, 3.5\nDeduction,1,桝,0.5,0.8,1,Box,0,-1,-1,2,2,15,余り\n",
        "同じ辺に 2 つ" to "1,6,5,4,-1,-1\n2,5,4,4,1,1\n3,5,3,3,1,1\n4,4,4,4,2,1\n",
        "外れた控除" to "1,6,5,4,-1,-1\nDeduction,1,桝,0.5,0.8,1,Box,0,30,30,31,31,0\nDeduction,2,人孔,0.6,0,99,Circle,0,-2,-1,1,1,0\n",
    )

    fun text(name: String) = HEAD + texts.getValue(name)
    fun open(name: String) = DrawingFile.read(CsvCodec.parse(text(name)))
    fun drawings(): List<Pair<String, Drawing>> = texts.keys.map { it to open(it) }
}

/** 開いた図面 [d] が、同じファイル [doc] を今の読み方で開いた時と同じ図・同じ控除か。 */
internal fun openedWrong(doc: CsvCodec.CsvDoc, d: Drawing): List<String> = buildList {
    val look = Look(d)
    // 並べ替えて開く古い形もあるので、図形は順を問わずに比べる
    val today = CsvCodec.buildMixed(doc, CsvCodec.build(doc)).let { m -> (1..m.size()).map { m.get(it).corners } }
    val now = look.corners.values.toList()
    if (today.size != now.size) add("図形 ${today.size} → ${now.size}")
    for (a in today) if (now.none { b -> a.size == b.size && a.zip(b).all { (p, q) -> near(p, q, 0.01) } }) add("図形が動いた $a")
    val deductions = CsvCodec.buildDeductions(doc)
    if (deductions.size() != d.deductions.size) add("控除 ${deductions.size()} → ${d.deductions.size}")
    else d.deductions.forEachIndexed { i, x ->
        val was = deductions.get(i + 1)
        val p = look.deductions.getValue(x.id)
        if (!near(Point(was.point.x, -was.point.y), p.at) || !near(Point(was.pointFlag.x, -was.pointFlag.y), p.flag, 0.003) || was.name != x.name ||
            p.turn != null && !turnNear(p.turn, -was.shapeAngle)) add("控除 ${i + 1} ${was.point} ${was.pointFlag} ${was.shapeAngle} → $p")
    }
}

/** 長い手順を乱数で作り、1 手ごとに ADR 0013 の「いつも成り立つこと」を確かめる。落ちたら、種と、一番短い手順を出す。 */
class LongRunsTest {
    private val sjis = Charset.forName("windows-31j")
    private val resources = File("src/desktopTest/resources")

    private fun open(file: File) = DrawingFile.read(CsvCodec.parse(file.readText(sjis)))

    /** [starts] ごとに [runs] 本、1 本 [length] 手。 */
    private fun run(starts: List<Pair<String, Drawing>>, runs: Int, length: Int, every: Int = 1, paper: Boolean = false) {
        val failures = Collections.synchronizedList(mutableListOf<Pair<String, List<String>>>())
        val all = starts.flatMap { s -> (1..runs).map { s to it } }
        all.parallelStream().forEach { (start, seed) ->
            val seeds = Random(seed).let { r -> List(length) { r.nextInt() } }
            // 重い確かめは間を空ける。落ちた所は次の確かめで必ず見つかる
            fun each(): (Drawing) -> List<String> { var n = 0; return { d -> if (n++ % every == 0) drawingWrong(d) else emptyList() } }
            val last: (Drawing) -> List<String> = { d -> drawingWrong(d, times = 10, paper = paper) }
            if (play(start.second, seeds, each(), last) != null) {
                val f = if (every == 1) shortest(start.second, seeds, each(), last) else shortest(start.second, seeds, { drawingWrong(it) }, last)
                failures += report("${start.first} 種 $seed", f) to f.wrong
            }
        }
        println("${all.size} 本 × $length 手、失敗 ${failures.size}")
        assertTrue(failures.isEmpty(), summary(failures.toList(), all.size))
    }

    @Test
    fun fromAnEmptyDrawing() = run(listOf("空" to Drawing()), runs = 600, length = 60)

    @Test
    fun fromOldFiles() = run(OldFiles.drawings(), runs = 60, length = 40)

    @Test
    fun totalsOnPaperAfterLongRuns() = run(listOf("空" to Drawing()), runs = 150, length = 30, every = 10, paper = true)

    /** 同じ種なら、同じ手順と同じ結果。 */
    @Test
    fun theSameSeedMakesTheSameRun() {
        fun result(seed: Int): List<Edit> {
            val edits = mutableListOf<Edit>()
            var d = Drawing()
            Random(seed).let { r -> repeat(40) { moveOn(d, r.nextInt()).let { e -> edits += e; d = step(d, e).first } } }
            return edits
        }
        for (seed in 1..20) assertEquals("${result(seed)}", "${result(seed)}")
    }

    // ---- 実際の図面 ----

    private val real by lazy { (resources.resolve("route-cases").listFiles()!! + resources.resolve("mixed-cases").listFiles()!!).filter { it.extension == "csv" }.sorted() }

    /** 開いた図面が今の読み方と同じ図・同じ控除で、10 回開き直しても、紙面の合計も同じ。 */
    @Test
    fun realDrawingsOpenAsTheyDoToday() {
        assertEquals(6, real.size)
        val failures = mutableListOf<Pair<String, List<String>>>()
        val split = mutableMapOf<String, List<String>>()
        for (file in real) {
            val doc = CsvCodec.parse(file.readText(sjis))
            val d = DrawingFile.read(doc)
            val look = Look(d)
            val wrong = drawingWrong(d, times = 10, paper = true) + openedWrong(doc, d)
            println("${file.name}: 図形 ${d.figures.size} 控除 ${d.deductions.size} (図形に付いた ${d.deductions.count { it.seat.on != null }}) 合計 ${look.solved.area} 計算書 ${workbookTotal(d)} 紙面 ${paperTotals(look.solved)} 長さは全部 0.01 単位 ${written(d)}")
            splitRows(d, look.solved).let { if (it.isNotEmpty()) split[file.name] = it }
            if (wrong.isNotEmpty()) failures += file.name to wrong
        }
        assertTrue(failures.isEmpty(), summary(failures, real.size))
        // 1 つずつの面積が図面と計算書で違うのは、ADR 0013 に書いた 1 か所だけ
        assertEquals(mapOf("case5.csv" to 1), split.mapValues { it.value.size }, "$split")
    }

    @Test
    fun realDrawingsKeepTheRulesThroughLongRuns() = run(real.map { it.name to open(it) }, runs = 12, length = 40, every = 8)
}
