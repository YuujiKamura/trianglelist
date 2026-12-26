package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.ConnCode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.round

enum class SketchIssueSeverity { ERROR, WARNING }

data class SketchIssue(
    val lineNumber: Int,
    val severity: SketchIssueSeverity,
    val message: String,
    val rawLine: String = "",
)

data class SketchParseResult(
    val csvText: String,
    val triangleCount: Int,
    val totalArea: Double,
    val issues: List<SketchIssue>,
    val rectangleCount: Int = 0,
) {
    val errors: List<SketchIssue> get() = issues.filter { it.severity == SketchIssueSeverity.ERROR }
    val warnings: List<SketchIssue> get() = issues.filter { it.severity == SketchIssueSeverity.WARNING }
    val hasErrors: Boolean get() = errors.isNotEmpty()
    val canReplace: Boolean get() = triangleCount + rectangleCount > 0 && !hasErrors
}

/** 複数図を 1 枚にまとめる時の並べ方向。既定は若番が左から並ぶ [LEFT_TO_RIGHT]。 */
enum class CombineDirection {
    LEFT_TO_RIGHT,
    RIGHT_TO_LEFT,
    TOP_TO_BOTTOM,
    BOTTOM_TO_TOP,
}

/**
 * 1 枚の写真に描いてあった、互いにつながっていない図の 1 つ。[no] は答えの中の順番 (1 から)。
 * [routeName] は路線名にする名前。同じ名前の図が並ぶ時は番号が付く。今の路線名のままでよければ空。
 */
class SketchFigure(val no: Int, val name: String, val routeName: String, val result: SketchParseResult)

object SketchText {

    /** 指示文を写真に書き込む時、いちばん上に置く一文。 */
    const val IMAGE_NOTE_JA: String = "この画像に書いてある指示どおりに、下の写真を読み取ってください。"

    const val PROMPT_JA: String =
        "手書きの舗装展開図の写真を読み取り、以下の形式の行だけを1つのコードブロック（```）で出力してください。説明文や挨拶は不要です。\n\n" +
            "注意:\n" +
            "- 写真が横向き・逆向きの場合は、文字が正立する向きに頭の中で回転して読んでください。\n" +
            "- 対角線や面積の計算はしないでください。図に書いてある数字だけを正確に写してください。\n" +
            "- 小数点の抜け（例: `350` → `3.50`）は補ってよいですが、補ったこと・迷う点・読めない数字は推測で確定せず、必ず `不明` 行に書いてください。\n" +
            "- 図ごとに、行の前に `図,<番号>,<名前>` を1行置いてください。図が1つだけでも名前を書くために置きます。つながっていない図が2つ以上ある時は図ごとに分け、三角・四角の番号は図ごとに1から数え直します。同じ路線でも、途中が離れていて線がつながっていなければ別の図です。`<名前>` はその図の路線名や箇所名で、①などの番号は名前ではありません。図に無ければ紙全体の題名にある路線名や箇所名、それも無ければ `-` にします。同じ名前の図が2つ以上ある時は、後ろに図の番号（①なら1、番号が無ければ順番）を付けます。例: `中央橋1`、`中央橋2`。\n\n" +
            "出力形式（1行1要素）:\n" +
            "1. 測点ごとの幅員（起点 No.0 から順に）:\n" +
            "   `幅,<測点>,<手前側の幅>,<先側の幅>`\n" +
            "   - 例: `幅,No.1+10,3.25,3.25`\n" +
            "   - 幅が `a / b` のように2つ書いてある測点は2つとも書く（`a` が手前側、`b` が先側）。1つだけなら同じ値を2回書く。\n\n" +
            "2. 三角形（番号は 1, 2, ... の連番）:\n" +
            "   `三角,<番号>,<辺A>,<辺B>,<辺C>,<親>,<親の辺>,<寄せ>`\n" +
            "   - `<辺A>`: 親に接続する辺の長さ（親がなければ基準辺）。\n" +
            "   - `<辺B>`, `<辺C>`: 残りの2辺。辺A→辺B→辺C が時計回りに並ぶ順。つまり親の辺から外側を見て（親が無ければ図を正立させて下の辺から上を見て）、辺Aの左端から出る辺が `<辺B>`、右端から出る辺が `<辺C>`。逆にすると図が裏返るので必ず確かめる。\n" +
            "   - `<親>`: 接続先の三角形番号、または最後の幅員区間の先側の辺につく場合は `幅`。最初の図形で親が無ければ `-`。\n" +
            "   - `<親の辺>`: 親が三角形なら `B`/`C`、四角形なら `B`(左の辺)/`C`(右の辺)/`D`(向かいの辺) のどれにつくか、親が `幅` または `-` なら `-`。\n" +
            "   - `<寄せ>`: 辺Aの長さが親の接続辺と違う時だけ、親の辺から外側を見て `左`/`中`/`右`、同じ長さなら `-`。親が `幅` の時は、最後の測点の手前側の幅と比べる（`a / b` と2つ書いてあれば長さは違う）。絵の中で2本の端がそろっている側を選ぶ（長い方は反対側へはみ出す。短い方の終わりに目印の線があることもある）。長さが違う時は `-` にせず必ずどれかを選び、迷ったら `不明` 行にも書く。\n\n" +
            "3. 四角形（番号は三角と通しの連番）:\n" +
            "   `四角,<番号>,<辺A>,<奥行>,<向かいの辺>,<親>,<親の辺>,<寄せ>,<道の向き>`\n" +
            "   - `<辺A>`: 親に接続する辺の長さ。親が無ければ、道を横切る側の辺（幅）の長さ。\n" +
            "   - `<奥行>`: 奥行。\n" +
            "   - `<向かいの辺>`: 辺Aの向かい側の辺の長さ。\n" +
            "   - `<親>`, `<親の辺>`, `<寄せ>`: 三角形と同じ規則（親の辺から外側を見て `左`/`中`/`右`）。\n" +
            "   - `<道の向き>`: その四角の中を道がどちらへ進むか。親の辺から離れる向きなら `縦`、親の辺に沿う向き（交差する別の道など）なら `横`、分からなければ `-`。\n\n" +
            "4. 不明・確認事項:\n" +
            "   `不明,<何が読めないか・迷うか>`"

    /** 測点の間がこれ以上空いていたら知らせる。測点は 20 m ごとなので、間の測点が 1 つ以上抜けている。 */
    private const val WIDE_GAP_M = 40.0

    private data class WidthRow(
        val lineNo: Int,
        val stationName: String,
        val distance: Double,
        val backWidth: Double,
        val fwdWidth: Double,
    )

    /** CSV の図形の行。番号は行の通し番号。 */
    private class Row(val isRectangle: Boolean, val inList: Boolean, val line: String)

    /**
     * 図形の辺 (指示文の呼び名) が、どの行のどの辺にあたるか。
     * 三角形は 1=B, 2=C。台形は 1=左の脚, 2=上底, 3=右の脚。どれも外側を見て左端から右端へ進む。
     */
    private class ShapeEdge(val row: Int, val side: Int, val length: Double)

    /** つなぎ方。[parent] が null なら独立。[shared] は辺の長さが同じ。[lcr] は外側を見て 0=左 1=中 2=右。 */
    private class Attachment(val parent: ShapeEdge?, val shared: Boolean = false, val lcr: Int = 1)

    private class Rows {
        val all = mutableListOf<Row>()
        val triangles get() = all.count { !it.isRectangle }
        val rectangles get() = all.count { it.isRectangle }

        fun addTriangle(a: Double, b: Double, c: Double, at: Attachment, name: String): Int {
            val no = all.size + 1
            val p = at.parent
            val parentRow = p?.let { all[it.row - 1] }
            // 一覧の三角形につなぐ時だけ、寄せの左右が逆の約束になっている (一覧の外は親の辺の終端が 0)
            val lcr = if (parentRow?.inList == false) 2 - at.lcr else at.lcr
            val conn = when {
                p == null || parentRow == null -> -1
                parentRow.isRectangle -> p.side
                at.shared -> ConnCode.fromParts(p.side, 0, 2)
                else -> ConnCode.fromParts(p.side, 1, lcr)
            }
            // 台形の辺には接続の番号が無いので、寄せは列 17-19 (辺・種類・寄せ) に書く
            val detail = if (p != null && parentRow!!.isRectangle && !at.shared) ",".repeat(11) + "${p.side},1,$lcr" else ""
            all += Row(false, parentRow?.inList != false, "$no,${fmt(a)},${fmt(b)},${fmt(c)},${p?.row ?: -1},$conn,${csvField(name)}$detail")
            return no
        }

        fun addRectangle(height: Double, base: Double, top: Double, at: Attachment, name: String): Int {
            val no = all.size + 1
            val p = at.parent
            val parentKind = if (p != null && all[p.row - 1].isRectangle) 1 else 0
            val type = if (p == null || at.shared) 0 else 1
            // 上底はいつも中央そろえ (列7=1)。親の辺への寄せが中央でない時だけ列19 に書く
            val detail = if (type == 1 && at.lcr != 1) ",".repeat(9) + "${at.lcr}" else ""
            all += Row(true, false, "Rectangle,$no,${fmt(height)},${fmt(base)},${fmt(top)},${p?.row ?: -1},${p?.side ?: 0},1,$parentKind,$type,${csvField(name)}$detail")
            return no
        }
    }

    /** 読める行が 1 つでもあるか。無ければ AI の答えではない文 (指示文そのものなど) を貼っている。 */
    fun looksLikeAnswer(input: String): Boolean = input.lines().any { line ->
        val parts = fields(normalizeLine(line))
        parts.first() in setOf("幅", "三角", "四角") && parts.drop(2).any { it.toDoubleOrNull() != null } ||
            // 読めなかった理由だけの答え。指示文の見本 (不明,<…>) は除く
            parts.first() == "不明" && parts.drop(1).any { it.isNotEmpty() && !it.startsWith("<") }
    }

    fun parseToCsv(
        input: String,
        projectName: String = "",
        routeName: String = "",
        contractor: String = "",
        drawingNumber: String = "1/1",
    ): SketchParseResult {
        val issues = mutableListOf<SketchIssue>()
        return parseLines(extractActiveLines(input, issues), issues, projectName, routeName, contractor, drawingNumber)
    }

    /**
     * 答えを、つながっていない図ごとに分けて読む。`図` の行で区切り、区切りの中でも親の無い図形が
     * 2 つ目に出てきたら別の図にする (1 つの図面に入れると同じ場所に重なる)。
     */
    fun parseFigures(
        input: String,
        projectName: String = "",
        routeName: String = "",
        contractor: String = "",
        drawingNumber: String = "1/1",
    ): List<SketchFigure> {
        val outside = mutableListOf<SketchIssue>()
        val sections = mutableListOf("" to mutableListOf<Pair<Int, String>>())
        val lines = extractActiveLines(input, outside)
        // 答えの最後にまとめて書いた不明は、どの図のことか決まっていないので全部の図に出す
        val notes = lines.takeLastWhile { (_, s) -> s.isBlank() || s.trim() == "```" || fields(normalizeLine(s)).first() == "不明" }
        for (line in lines.dropLast(notes.size)) {
            val parts = fields(normalizeLine(line.second))
            if (parts.first() == "図") {
                sections += figureName(line.second) to mutableListOf()
            } else sections.last().second += line
        }
        val parts = sections.flatMap { (name, lines) -> splitByRoot(lines).map { name to it } }
            .filter { (_, lines) -> lines.any { it.second.isNotBlank() } }
            .ifEmpty { listOf("" to emptyList()) }
        val routes = numberedRoutes(parts.map { it.first }, routeName)
        return parts.mapIndexed { i, (name, lines) ->
            val issues = if (i == 0) outside.toMutableList() else mutableListOf()
            SketchFigure(i + 1, name, routes[i], parseLines(lines + notes, issues, projectName, routes[i].ifEmpty { routeName }, contractor, drawingNumber))
        }
    }

    /**
     * 複数の独立した図を重ならないように整列配置し、1 つの図面 CSV にまとめる。
     * [direction] で全体の並べ方向（既定: 若番が左から並ぶ [CombineDirection.LEFT_TO_RIGHT]）、
     * [rotations] で各図 ([SketchFigure.no] -> 回転角・度) の個別向きを指定できる。
     * 混在時は採番順（三角形一覧→台形）に合わせて並べるため、若番が先頭側に揃う。
     */
    fun combineFigures(
        figures: List<SketchFigure>,
        projectName: String = "",
        routeName: String = "",
        contractor: String = "",
        drawingNumber: String = "1/1",
        direction: CombineDirection = CombineDirection.LEFT_TO_RIGHT,
        rotations: Map<Int, Int> = emptyMap(),
    ): SketchParseResult {
        val usable = figures.filter { it.result.canReplace }
        if (usable.isEmpty()) {
            return SketchParseResult("", 0, 0.0, figures.flatMap { it.result.issues }.distinctBy { it.severity to it.message })
        }
        if (usable.size == 1) {
            val single = usable.first()
            val turn = normalizeTurn(rotations[single.no] ?: 0)
            if (turn == 0) return single.result
            val doc = applyFigureRotation(CsvCodec.parse(single.result.csvText), turn)
            return single.result.copy(csvText = CsvCodec.serialize(doc))
        }

        data class MeasuredFigure(
            val figure: SketchFigure,
            val doc: CsvCodec.CsvDoc,
            val startsWithTriangle: Boolean,
            val minX: Double,
            val maxX: Double,
            val minY: Double,
            val maxY: Double,
        ) {
            val width: Double get() = (maxX - minX).coerceAtLeast(0.5)
            val height: Double get() = (maxY - minY).coerceAtLeast(0.5)
        }

        val measuredRaw = usable.mapNotNull { fig ->
            val turn = normalizeTurn(rotations[fig.no] ?: 0)
            val doc = applyFigureRotation(CsvCodec.parse(fig.result.csvText), turn)
            val list = CsvCodec.build(doc)
            val shapes = (1..list.size()).map { list.getBy(it) } + MixedShapes.of(doc, list).all
            val pts = shapes.flatMap { it.vertices() }
            val startsWithTriangle = doc.figureRows.firstOrNull()?.chunks?.firstOrNull() != "Rectangle"
            if (pts.isEmpty()) null
            else MeasuredFigure(
                figure = fig,
                doc = doc,
                startsWithTriangle = startsWithTriangle,
                minX = pts.minOf { it.x.toDouble() },
                maxX = pts.maxOf { it.x.toDouble() },
                minY = pts.minOf { it.y.toDouble() },
                maxY = pts.maxOf { it.y.toDouble() },
            )
        }
        if (measuredRaw.isEmpty()) {
            return SketchParseResult("", 0, 0.0, usable.flatMap { it.result.issues }.distinctBy { it.severity to it.message })
        }
        if (measuredRaw.size == 1) return measuredRaw.first().figure.result

        // 採番順 (TriangleList 先行 -> MixedShapes 後続) に合わせて並べることで、常に若番が先頭に来る
        val measured = measuredRaw.sortedBy { if (it.startsWithTriangle) 0 else 1 }

        val spans = measured.map { maxOf(it.width, it.height) }.sorted()
        val medianSpan = spans[spans.size / 2]
        val gap = (medianSpan * 0.25).coerceIn(2.0, 6.0)

        val horizontal = direction == CombineDirection.LEFT_TO_RIGHT || direction == CombineDirection.RIGHT_TO_LEFT
        val totalPrimary = measured.sumOf { if (horizontal) it.width else it.height } + gap * (measured.size - 1)
        val avgSecondary = measured.sumOf { if (horizontal) it.height else it.width } / measured.size
        // 横長・縦長になりすぎる時だけ複数段・複数列に折り返す
        val maxLineSpan = if (measured.size >= 4 && totalPrimary > avgSecondary * 3.5) {
            val lines = kotlin.math.ceil(kotlin.math.sqrt(measured.size.toDouble())).toInt().coerceAtLeast(2)
            val maxItem = measured.maxOf { if (horizontal) it.width else it.height }
            (totalPrimary / lines * 1.35).coerceAtLeast(maxItem)
        } else {
            Double.POSITIVE_INFINITY
        }

        val combinedRows = mutableListOf<CsvCodec.CsvRow>()
        val groupTitles = linkedMapOf<Int, String>()
        var rowOffset = 0
        val first = measured.first()
        var cursorX = when (direction) {
            CombineDirection.LEFT_TO_RIGHT -> first.minX
            CombineDirection.RIGHT_TO_LEFT -> first.maxX
            else -> first.minX
        }
        var cursorY = when (direction) {
            CombineDirection.TOP_TO_BOTTOM -> first.maxY
            CombineDirection.BOTTOM_TO_TOP -> first.minY
            else -> first.maxY
        }
        var lineSecondaryMax = 0.0
        var countInLine = 0

        for ((index, m) in measured.withIndex()) {
            val dx: Double
            val dy: Double
            if (index == 0) {
                dx = 0.0
                dy = 0.0
                when (direction) {
                    CombineDirection.LEFT_TO_RIGHT -> {
                        cursorX = m.maxX + gap
                        lineSecondaryMax = m.height
                    }
                    CombineDirection.RIGHT_TO_LEFT -> {
                        cursorX = m.minX - gap
                        lineSecondaryMax = m.height
                    }
                    CombineDirection.TOP_TO_BOTTOM -> {
                        cursorY = m.minY - gap
                        lineSecondaryMax = m.width
                    }
                    CombineDirection.BOTTOM_TO_TOP -> {
                        cursorY = m.maxY + gap
                        lineSecondaryMax = m.width
                    }
                }
                countInLine = 1
            } else {
                when (direction) {
                    CombineDirection.LEFT_TO_RIGHT -> {
                        if (countInLine > 0 && (cursorX - first.minX + m.width) > maxLineSpan) {
                            cursorX = first.minX
                            cursorY -= lineSecondaryMax + gap
                            lineSecondaryMax = 0.0
                            countInLine = 0
                        }
                        dx = cursorX - m.minX
                        dy = cursorY - m.maxY
                        cursorX += m.width + gap
                        lineSecondaryMax = maxOf(lineSecondaryMax, m.height)
                    }
                    CombineDirection.RIGHT_TO_LEFT -> {
                        if (countInLine > 0 && (first.maxX - cursorX + m.width) > maxLineSpan) {
                            cursorX = first.maxX
                            cursorY -= lineSecondaryMax + gap
                            lineSecondaryMax = 0.0
                            countInLine = 0
                        }
                        dx = cursorX - m.maxX
                        dy = cursorY - m.maxY
                        cursorX -= m.width + gap
                        lineSecondaryMax = maxOf(lineSecondaryMax, m.height)
                    }
                    CombineDirection.TOP_TO_BOTTOM -> {
                        if (countInLine > 0 && (first.maxY - cursorY + m.height) > maxLineSpan) {
                            cursorY = first.maxY
                            cursorX += lineSecondaryMax + gap
                            lineSecondaryMax = 0.0
                            countInLine = 0
                        }
                        dx = cursorX - m.minX
                        dy = cursorY - m.maxY
                        cursorY -= m.height + gap
                        lineSecondaryMax = maxOf(lineSecondaryMax, m.width)
                    }
                    CombineDirection.BOTTOM_TO_TOP -> {
                        if (countInLine > 0 && (cursorY - first.minY + m.height) > maxLineSpan) {
                            cursorY = first.minY
                            cursorX += lineSecondaryMax + gap
                            lineSecondaryMax = 0.0
                            countInLine = 0
                        }
                        dx = cursorX - m.minX
                        dy = cursorY - m.minY
                        cursorY += m.height + gap
                        lineSecondaryMax = maxOf(lineSecondaryMax, m.width)
                    }
                }
                countInLine++
            }

            var recordedTitle = false
            val figLabel = m.figure.name.ifEmpty { m.figure.routeName }.ifEmpty { "図${index + 1}" }
            for ((localIdx, row) in m.doc.figureRows.withIndex()) {
                val chunks = row.chunks.toMutableList()
                val isRect = chunks.firstOrNull() == "Rectangle"
                val numCol = if (isRect) 1 else 0
                val parentCol = if (isRect) 5 else 4

                chunks.getOrNull(numCol)?.toIntOrNull()?.let { n ->
                    chunks[numCol] = "${n + rowOffset}"
                }
                val parentNum = chunks.getOrNull(parentCol)?.toIntOrNull() ?: -1
                if (parentNum >= 1) {
                    chunks[parentCol] = "${parentNum + rowOffset}"
                } else {
                    if (!recordedTitle && figLabel.isNotEmpty()) {
                        groupTitles[rowOffset + localIdx + 1] = figLabel
                        recordedTitle = true
                    }
                    if (abs(dx) > 1e-4 || abs(dy) > 1e-4) {
                        while (chunks.size <= 24) chunks.add("")
                        val origX = chunks[23].toDoubleOrNull() ?: 0.0
                        val origY = chunks[24].toDoubleOrNull() ?: 0.0
                        chunks[23] = fmt(origX + dx)
                        chunks[24] = fmt(origY + dy)
                    }
                }
                combinedRows += CsvCodec.CsvRow(chunks)
            }
            rowOffset += m.doc.figureRows.size
        }

        val effectiveRoute = routeName.ifEmpty {
            usable.mapNotNull { it.routeName.ifEmpty { it.name }.ifEmpty { null } }.distinct().firstOrNull().orEmpty()
        }
        val header = listOf(
            "koujiname, ${csvField(projectName)}",
            "rosenname, ${csvField(effectiveRoute)}",
            "gyousyaname, ${csvField(contractor)}",
            "zumennum, ${csvField(drawingNumber)}",
        )
        val combinedDoc = CsvCodec.CsvDoc(
            preLines = header,
            listAngle = null,
            postLines = emptyList(),
            figureRows = combinedRows,
            groupTitles = groupTitles,
        )
        val csv = CsvCodec.serialize(combinedDoc)
        val allIssues = usable.flatMap { it.result.issues }.distinctBy { it.severity to it.message }
        return SketchParseResult(
            csvText = csv,
            triangleCount = usable.sumOf { it.result.triangleCount },
            totalArea = usable.sumOf { it.result.totalArea },
            issues = allIssues,
            rectangleCount = usable.sumOf { it.result.rectangleCount },
        )
    }

    private fun normalizeTurn(deg: Int): Int = ((deg % 360) + 360) % 360

    /** 単一図の独立ルート行に個別回転角 (列 25) を適用する。 */
    fun applyFigureRotation(doc: CsvCodec.CsvDoc, turnDegrees: Int): CsvCodec.CsvDoc {
        val turn = normalizeTurn(turnDegrees)
        if (turn == 0) return doc
        val listAngle = (doc.listAngle ?: 0f).toDouble()
        val updatedRows = doc.figureRows.map { row ->
            val chunks = row.chunks.toMutableList()
            val isRect = chunks.firstOrNull() == "Rectangle"
            val parentCol = if (isRect) 5 else 4
            val parentNum = chunks.getOrNull(parentCol)?.toIntOrNull() ?: -1
            if (parentNum >= 1) return@map row
            while (chunks.size <= 25) chunks.add("")
            val baseVal = chunks[25].toDoubleOrNull() ?: if (isRect) 0.0 else (listAngle - 180.0)
            chunks[25] = fmt(baseVal + turn)
            CsvCodec.CsvRow(chunks)
        }
        return doc.copy(figureRows = updatedRows)
    }

    /** `図,<番号>,<名前>` の名前。書いてあるままにする (数字用の置き換えを掛けると「センター」の「ー」が「-」になる)。 */
    private fun figureName(line: String): String =
        line.split(',', '，', '、', limit = 3).getOrElse(2) { "" }.trim { it.isWhitespace() || it in "`,，、" }
            .takeIf { normalizeLine(it) !in setOf("-", "なし", "無し") }.orEmpty()

    /** NaN や Infinity も数字として読めてしまうので、長さには使わない。 */
    private fun length(field: String): Double? = field.toDoubleOrNull()?.takeIf { it.isFinite() }

    /** 同じ路線名になる図には、図に書いてある番号 (揃っていなければ順番) を後ろに付けて区別する。 */
    private fun numberedRoutes(names: List<String>, current: String): List<String> {
        val bases = names.map { routeNameOf(it).ifEmpty { current } }
        val used = bases.toMutableSet() // 「中央1」と「中央」2 つが並んでも、番号を付けた名前がぶつからないようにする
        return names.indices.map { i ->
            val same = names.indices.filter { bases[it] == bases[i] }
            if (same.size == 1 || bases[i].isEmpty()) return@map routeNameOf(names[i])
            val written = same.map { figureNumber(names[it]) }
            val number = if (null !in written && written.distinct().size == same.size) written[same.indexOf(i)]!! else same.indexOf(i) + 1
            // 「5号線」は 5号線1、「市道5」は 市道5-1 (市道51 と読ませない)
            val base = bases[i] + (if (bases[i].last().isDigit()) "-" else "")
            generateSequence(number) { it + 1 }.map { base + it }.first(used::add)
        }
    }

    /** ① や No.2 のような、番号だけの名前の番号。 */
    private fun figureNumber(name: String): Int? =
        if (routeNameOf(name).isNotEmpty()) null
        else name.firstOrNull { it in '①'..'⑳' }?.let { it - '①' + 1 } ?: Regex("[0-9]+").find(normalizeLine(name))?.value?.toIntOrNull()

    internal fun routeNameOf(name: String): String =
        if (normalizeLine(name).replace(Regex("(?i)no|図"), "").any { it.isLetter() }) name else ""

    private fun splitByRoot(lines: List<Pair<Int, String>>): List<List<Pair<Int, String>>> {
        val rows = lines.map { it to fields(normalizeLine(it.second)) }
        val figures = mutableListOf(mutableListOf<Pair<Int, String>>())
        val figureOf = mutableMapOf<String, Int>() // 図形の番号 → 何番目の図か
        // 幅の行は 2 つ揃って初めて図になる
        var started = rows.count { (_, p) -> p.first() == "幅" } >= 2
        var current = 0
        for ((line, p) in rows) {
            when (p.first()) {
                "幅" -> current = 0
                "三角", "四角" -> {
                    val parent = p.getOrElse(5) { "" }
                    current = when {
                        parent == "幅" -> 0
                        parent != "-" -> figureOf[parent] ?: current
                        started -> figures.apply { add(mutableListOf()) }.lastIndex
                        else -> 0
                    }
                    started = true
                    figureOf[p.getOrElse(1) { "" }] = current
                }
            }
            figures[current] += line
        }
        return figures
    }

    private fun parseLines(
        lines: List<Pair<Int, String>>,
        issues: MutableList<SketchIssue>,
        projectName: String,
        routeName: String,
        contractor: String,
        drawingNumber: String,
    ): SketchParseResult {
        // 幅の行は図形の後に書いてあっても先に読む (図形は幅の区間の先につながる)
        val activeLines = lines.partition { (_, s) -> fields(normalizeLine(s)).first() == "幅" }
            .let { (widthLines, others) -> widthLines + others }

        val widths = mutableListOf<WidthRow>()
        val rows = Rows()
        val shapeMap = mutableMapOf<String, Map<String, ShapeEdge>>()
        val seenIds = mutableSetOf<String>()
        val roadway = mutableMapOf<Int, String>() // 四角の行 → 道の向き
        // 先の図形が付いている (親の番号, 辺)
        val usedEdges = activeLines.map { (_, s) -> fields(normalizeLine(s)) }.filter { it.first() == "三角" || it.first() == "四角" }
            .map { it.getOrElse(5) { "" } to it.getOrElse(6) { "" }.uppercase() }.toSet()

        var lastWidthFwd = Double.NaN
        var lastWidth: ShapeEdge? = null
        var lastStationNameUsed = false
        var lastStationName = ""

        fun flushWidthsIfNeeded() {
            if (widths.size < 2 || rows.all.isNotEmpty()) return
            for ((w0, w1) in widths.zipWithNext()) {
                val at = Attachment(lastWidth, shared = lastWidth?.let { abs(it.length - w0.fwdWidth) <= 0.001 } ?: false)
                val no = rows.addRectangle(w1.distance - w0.distance, w0.fwdWidth, w1.backWidth, at, w0.stationName)
                lastWidth = ShapeEdge(no, 2, w1.backWidth)
            }
            lastWidthFwd = widths.last().fwdWidth
            lastStationName = widths.last().stationName
        }

        for ((lineNo, raw) in activeLines) {
            val norm = normalizeLine(raw)
            if (norm.isEmpty()) continue
            val parts = fields(norm)
            // 桁区切りのカンマなどで欄がずれた行は、別の数字に読めてしまうので使わない
            val columns = mapOf("幅" to 4, "三角" to 8, "四角" to 9)[parts.first()]
            if (columns != null && parts.drop(columns).any { it.isNotEmpty() }) {
                issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "欄が多すぎます (数字の桁区切りのカンマ?): $raw", raw))
                continue
            }
            if (parts.first() == "三角" || parts.first() == "四角") {
                if (!seenIds.add(parts.getOrElse(1) { "" })) {
                    issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "番号が重なっています: $raw", raw))
                    continue
                }
            }
            when (parts.firstOrNull()) {
                "幅" -> {
                    if (parts.size < 4) {
                        issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "幅の列数が不足しています", raw))
                        continue
                    }
                    val stName = parts[1]
                    val dist = parseStationDistance(stName)
                    val wBack = length(parts[2])
                    val wFwd = length(parts[3])
                    if (dist == null) {
                        issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "測点 '$stName' を解釈できません", raw))
                        continue
                    }
                    if (wBack == null || wFwd == null || wBack <= 0.0 || wFwd <= 0.0) {
                        issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "幅員の数値が不正です", raw))
                        continue
                    }
                    if (widths.isNotEmpty() && dist <= widths.last().distance) {
                        issues.add(
                            SketchIssue(
                                lineNo,
                                SketchIssueSeverity.ERROR,
                                "測点 '$stName' が前の測点 (${widths.last().stationName}) より増えていません",
                                raw,
                            ),
                        )
                        continue
                    }
                    widths.lastOrNull()?.takeIf { dist - it.distance >= WIDE_GAP_M }?.let {
                        issues.add(SketchIssue(lineNo, SketchIssueSeverity.WARNING,
                            "${it.stationName} から $stName までの ${fmt(dist - it.distance)} m をつないでいます。離れた別の図なら、図を分けて書くよう AI に頼んでください", raw))
                    }
                    widths.add(WidthRow(lineNo, stName, dist, wBack, wFwd))
                }

                "三角" -> {
                    flushWidthsIfNeeded()
                    if (parts.size < 8) {
                        issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "三角の列数が不足しています", raw))
                        continue
                    }
                    val id = parts[1]
                    val a = length(parts[2])
                    val b = length(parts[3])
                    val c = length(parts[4])
                    val parentToken = parts[5].ifEmpty { if (rows.all.isEmpty()) "-" else "" }
                    val parentEdge = parts[6].uppercase()
                    val align = parts[7].ifEmpty { "-" }
                    if (a == null || b == null || c == null || a <= 0.0 || b <= 0.0 || c <= 0.0) {
                        issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "三角$id の辺の長さが不正です", raw))
                        continue
                    }
                    if (a + b <= c || b + c <= a || c + a <= b) {
                        issues.add(
                            SketchIssue(
                                lineNo,
                                SketchIssueSeverity.ERROR,
                                "三角$id は三角形が成り立ちません (${fmt(a)}, ${fmt(b)}, ${fmt(c)})",
                                raw,
                            ),
                        )
                        continue
                    }
                    val resolved = resolveConnection(
                        lineNo = lineNo,
                        raw = raw,
                        shapeLabel = "三角$id",
                        lenA = a,
                        parentToken = parentToken,
                        parentEdge = parentEdge,
                        align = align,
                        lastWidth = lastWidth,
                        lastWidthFwd = lastWidthFwd,
                        shapeMap = shapeMap,
                        issues = issues,
                    ) ?: continue

                    val name = if (parentToken == "幅" && !lastStationNameUsed) {
                        lastStationNameUsed = true
                        lastStationName
                    } else ""

                    val no = rows.addTriangle(a, b, c, resolved, name)
                    shapeMap[id] = mapOf("B" to ShapeEdge(no, 1, b), "C" to ShapeEdge(no, 2, c))
                }

                "四角" -> {
                    flushWidthsIfNeeded()
                    if (parts.size < 8) {
                        issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "四角の列数が不足しています", raw))
                        continue
                    }
                    val id = parts[1]
                    val a = length(parts[2])
                    val depth = length(parts[3])
                    val opp = length(parts[4])
                    val parentToken = parts[5].ifEmpty { if (rows.all.isEmpty()) "-" else "" }
                    val parentEdge = parts[6].uppercase()
                    val align = parts[7].ifEmpty { "-" }
                    if (a == null || depth == null || opp == null || a <= 0.0 || depth <= 0.0 || opp <= 0.0) {
                        issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "四角$id の数値が不正です", raw))
                        continue
                    }
                    val resolved = resolveConnection(
                        lineNo = lineNo,
                        raw = raw,
                        shapeLabel = "四角$id",
                        lenA = a,
                        parentToken = parentToken,
                        parentEdge = parentEdge,
                        align = align,
                        lastWidth = lastWidth,
                        lastWidthFwd = lastWidthFwd,
                        shapeMap = shapeMap,
                        issues = issues,
                    ) ?: continue

                    val name = if (parentToken == "幅" && !lastStationNameUsed) {
                        lastStationNameUsed = true
                        lastStationName
                    } else ""

                    val way = parts.getOrElse(8) { "-" }
                    val used = setOf("B", "C").filter { id to it in usedEdges }
                    if (resolved.parent == null && way == "横" && a == opp && used.size < 2) {
                        // 親が無い四角が横へ進む: 幅と延長が逆に書いてある。先の図形が付いていない側の端を起点にする
                        val no = rows.addRectangle(a, depth, depth, resolved, name)
                        shapeMap[id] = if ("B" in used) mapOf("B" to ShapeEdge(no, 2, depth), "D" to ShapeEdge(no, 3, a))
                        else mapOf("C" to ShapeEdge(no, 2, depth), "D" to ShapeEdge(no, 1, a))
                        continue
                    }
                    roadway[rows.all.size + 1] = way
                    val leg = hypot((a - opp) / 2.0, depth)
                    val no = rows.addRectangle(depth, a, opp, resolved, name)
                    shapeMap[id] = mapOf("B" to ShapeEdge(no, 1, leg), "C" to ShapeEdge(no, 3, leg), "D" to ShapeEdge(no, 2, opp))
                }

                "不明" -> {
                    val msg = raw.trim().trimEnd('`').split(',', '，', '、', limit = 2).getOrElse(1) { "" }.trim().ifEmpty { "不明な項目" }
                    issues.add(SketchIssue(lineNo, SketchIssueSeverity.WARNING, msg, raw))
                }

                else -> {
                    issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "解釈できない行です: $raw", raw))
                }
            }
        }

        flushWidthsIfNeeded()
        if (widths.size == 1) {
            issues.add(SketchIssue(widths[0].lineNo, SketchIssueSeverity.WARNING, "幅が 1 行だけなので、延長が分からず使っていません (${widths[0].stationName})"))
        }

        val header = listOf(
            "koujiname, ${csvField(projectName)}",
            "rosenname, ${csvField(routeName)}",
            "gyousyaname, ${csvField(contractor)}",
            "zumennum, ${csvField(drawingNumber)}",
        )
        val csvText = turnCrossings((header + rows.all.map { it.line }).joinToString("\n"), roadway)
        val totalArea = if (rows.all.isNotEmpty()) {
            val doc = CsvCodec.parse(csvText)
            val list = CsvCodec.build(doc)
            list.getArea().toDouble() + MixedShapes.of(doc, list).area()
        } else 0.0

        return SketchParseResult(
            csvText = csvText,
            triangleCount = rows.triangles,
            totalArea = totalArea,
            issues = issues,
            rectangleCount = rows.rectangles,
        )
    }

    /** 親の辺に沿って進む道 (交差する別の路線) の四角は、幅と延長を入れ替える。向きが書いてなければ形から推測する。 */
    private fun turnCrossings(csv: String, roadway: Map<Int, String>): String {
        if (roadway.isEmpty()) return csv
        var doc = CsvCodec.parse(csv)
        val list = CsvCodec.build(doc)
        var turned = false
        for ((row, way) in roadway) {
            val listed = CsvCodec.figures(doc).take(row).count { it.drawn && it.listNumber == null }
            val number = list.size() + listed
            val shape = MixedShapes.of(doc, list).numbered(number) ?: continue
            if (way == "縦" || (way != "横" && !MixedEdit.looksTurned(shape))) continue
            doc = MixedEdit.turn(doc, list, number).doc ?: continue
            turned = true
        }
        return if (turned) CsvCodec.serialize(doc) else csv
    }

    private fun resolveConnection(
        lineNo: Int,
        raw: String,
        shapeLabel: String,
        lenA: Double,
        parentToken: String,
        parentEdge: String,
        align: String,
        lastWidth: ShapeEdge?,
        lastWidthFwd: Double,
        shapeMap: Map<String, Map<String, ShapeEdge>>,
        issues: MutableList<SketchIssue>,
    ): Attachment? {
        val lcr = when (align) {
            "左" -> 0
            "右" -> 2
            "中", "-" -> 1
            else -> {
                issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "$shapeLabel の寄せ指定が不正です ($align)", raw))
                return null
            }
        }
        return when (parentToken) {
            "-" -> Attachment(null)
            "幅" -> {
                if (lastWidth == null) {
                    issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "$shapeLabel の接続先の幅員区間がありません", raw))
                    return null
                }
                if (align == "-" && abs(lenA - lastWidthFwd) > 0.015 && abs(lenA - lastWidth.length) > 0.015) {
                    issues.add(
                        SketchIssue(
                            lineNo,
                            SketchIssueSeverity.ERROR,
                            "$shapeLabel の辺A (${fmt(lenA)}) が幅員 (${fmt(lastWidthFwd)}) と長さが合いません",
                            raw,
                        ),
                    )
                    return null
                }
                val shared = abs(lenA - lastWidth.length) <= 0.001
                if (!shared && align == "-") {
                    issues.add(
                        SketchIssue(
                            lineNo,
                            SketchIssueSeverity.WARNING,
                            "$shapeLabel の寄せが分からないため、幅員 ${fmt(lastWidth.length)} と ${fmt(lenA)} を中央でそろえました",
                            raw,
                        ),
                    )
                }
                Attachment(lastWidth, shared, lcr)
            }
            "" -> {
                issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "$shapeLabel の親が書いてありません", raw))
                null
            }
            else -> {
                val p = shapeMap[parentToken]
                if (p == null) {
                    issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "$shapeLabel の親 '$parentToken' が見つかりません", raw))
                    return null
                }
                val edge = p[parentEdge]
                if (edge == null) {
                    issues.add(SketchIssue(lineNo, SketchIssueSeverity.ERROR, "$shapeLabel の親の辺 '$parentEdge' が不正です (${p.keys.joinToString()} のどれか)", raw))
                    return null
                }
                val targetLen = edge.length
                if (align == "-" && abs(lenA - targetLen) > 0.015) {
                    issues.add(
                        SketchIssue(
                            lineNo,
                            SketchIssueSeverity.ERROR,
                            "$shapeLabel の辺A (${fmt(lenA)}) が親$parentToken の辺$parentEdge (${fmt(targetLen)}) と長さが合いません",
                            raw,
                        ),
                    )
                    return null
                }
                Attachment(edge, abs(lenA - targetLen) <= 0.001, lcr)
            }
        }
    }

    /**
     * 囲み (```) があれば中の行だけを、いくつあっても全部読む。閉じ忘れは最後まで中とみなす。
     * 印と同じ行に答えが書いてあれば、その行も読む (印は [fields] が外す)。
     */
    private fun extractActiveLines(input: String, issues: MutableList<SketchIssue>): List<Pair<Int, String>> {
        val all = input.lines().mapIndexed { idx, s -> (idx + 1) to s }
        if (all.none { (_, s) -> s.trim().startsWith("```") }) return all
        var inside = false
        val active = mutableListOf<Pair<Int, String>>()
        for ((no, s) in all) {
            val fence = s.trim().startsWith("```")
            // 閉じる印の後ろに答えは来ないので、答えが続く印はいつも始まり
            if (fence) inside = !inside || isAnswerRow(s)
            when {
                fence && !isAnswerRow(s) -> Unit
                inside -> {
                    active += no to s
                    if (s.trim().endsWith("```")) inside = false
                }
                looksLikeAnswer(s) -> issues.add(SketchIssue(no, SketchIssueSeverity.WARNING, "囲みの外にあるので使っていない行: ${s.trim()}", s))
            }
        }
        return active
    }

    private fun isAnswerRow(line: String): Boolean =
        fields(normalizeLine(line)).let { it.size > 1 && it.first() in setOf("図", "幅", "三角", "四角", "不明") }

    /** 囲みの始まりの印と、それに付く言語名 (```csv など)。 */
    private val FENCE_HEAD = Regex("^`{3,}\\s*[A-Za-z]*")

    private val LIST_MARK = Regex("^(?:[-*・•]|\\d+[.)])\\s*(?=(?:図|幅|三角|四角|不明)\\s*,)")

    /** 1 行を欄に分ける。箇条書きの印や `…` で囲む癖を外し、省いた末尾の欄は「-」で補う。 */
    private fun fields(norm: String): List<String> {
        val parts = norm.replace(FENCE_HEAD, "").trim('`', ' ').replace(LIST_MARK, "").trim('`', ' ').split(",").map { it.trim() }
        if (parts.first() != "三角" && parts.first() != "四角") return parts
        return parts.map { if (it == "なし" || it == "無し") "-" else it }.let { if (it.size == 7) it + "-" else it }
    }

    private fun normalizeLine(line: String): String {
        val sb = StringBuilder(line.length)
        for (ch in line) {
            val mapped = when (ch) {
                in '０'..'９' -> ('0'.code + (ch.code - '０'.code)).toChar()
                in 'Ａ'..'Ｚ' -> ('A'.code + (ch.code - 'Ａ'.code)).toChar()
                in 'ａ'..'ｚ' -> ('a'.code + (ch.code - 'ａ'.code)).toChar()
                '．' -> '.'
                '，', '、' -> ','
                '＋' -> '+'
                '－', 'ー', '−', '―', '–', '—', '‐', '‑' -> '-'
                '　' -> ' '
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString().trim()
    }

    internal fun parseStationDistance(station: String): Double? {
        val s = normalizeLine(station).replace(" ", "")
        val m = Regex("^No\\.(\\d+)(?:\\+(\\d+(?:\\.\\d+)?))?$", RegexOption.IGNORE_CASE).matchEntire(s)
            ?: return null
        val no = m.groupValues[1].toDoubleOrNull() ?: return null
        val plus = if (m.groupValues[2].isEmpty()) 0.0 else m.groupValues[2].toDoubleOrNull() ?: return null
        return no * 20.0 + plus
    }

    private fun fmt(v: Double): String {
        val r = round(v * 1000.0) / 1000.0
        val s = r.toString()
        return if (s.endsWith(".0")) s else s
    }
}
