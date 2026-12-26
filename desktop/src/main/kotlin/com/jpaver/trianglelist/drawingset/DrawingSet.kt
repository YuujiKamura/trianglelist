package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.Cp932Text
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.SketchIssueSeverity
import com.jpaver.trianglelist.datamanager.SketchText
import com.jpaver.trianglelist.datamanager.XlsxWriter
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.isValidLengthes
import com.jpaver.trianglelist.web.WebCsvReader
import com.jpaver.trianglelist.web.WebDrawingExport
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.round

/**
 * 入力 1 本 → DXF / SFC / XLSX / PDF / 確認 PNG をまとめて書く仕事場。
 * 形の計算と割り付けは [WebDrawingExport] と [PaperLayout.compute] を通し、アプリと同じ経路を使う
 * (ADR 0010 の DrawPrim + PaperSheet)。
 */
object DrawingSet {

    enum class InputKind { CSV, SKETCH }

    data class IssueOut(val severity: String, val lineNumber: Int, val message: String)

    data class FigureSummary(
        val no: Int,
        val name: String,
        val baseName: String,
        val triangleCount: Int,
        val rectangleCount: Int,
        val deductionCount: Int,
        val totalAreaM2: Double,
        val workbookAreaM2: Double,
    )

    data class Summary(
        val inputKind: InputKind,
        val outputs: List<File>,
        val triangleCount: Int,
        val rectangleCount: Int,
        val deductionCount: Int,
        val totalAreaM2: Double,
        val workbookAreaM2: Double,
        val issues: List<IssueOut>,
        val figureSummaries: List<FigureSummary> = emptyList(),
    ) {
        val hasErrors: Boolean get() = issues.any { it.severity == "ERROR" }
    }

    private data class PreparedUnit(
        val no: Int,
        val name: String,
        val baseName: String,
        val csvText: String,
        val doc: CsvCodec.CsvDoc,
        val trilist: TriangleList,
        val mixed: MixedShapes,
        val deductions: DeductionList,
        val triangleCount: Int,
    )

    /** 入力 ([input]) を読んで出力 ([outDir]) にまとめて書く。中身で CSV と手書きの答えを見分ける。 */
    fun run(input: File, outDir: File, baseName: String = input.nameWithoutExtension, dpi: Double = 150.0): Summary {
        require(input.exists()) { "入力ファイルがない: ${input.absolutePath}" }
        outDir.mkdirs()
        val raw = readInput(input)
        val issues = mutableListOf<IssueOut>()

        val (kind, rawUnits) = detectAndNormalize(raw, baseName, issues)
        val prepared = rawUnits.map { (no, name, unitBase, csvText) ->
            prepareUnit(no, name, unitBase, csvText, issues)
        }

        if (issues.any { it.severity == "ERROR" }) {
            return Summary(
                inputKind = kind,
                outputs = emptyList(),
                triangleCount = prepared.sumOf { it.triangleCount },
                rectangleCount = prepared.sumOf { it.mixed.rectangles.size },
                deductionCount = prepared.sumOf { it.deductions.size() },
                totalAreaM2 = Double.NaN,
                workbookAreaM2 = Double.NaN,
                issues = issues,
            )
        }

        val allOutputs = mutableListOf<File>()
        val figureSummaries = mutableListOf<FigureSummary>()
        var sumModelArea = 0.0
        var sumWorkbookArea = 0.0

        for (unit in prepared) {
            val (unitOutputs, modelArea, workbookArea) = exportUnit(unit, outDir, dpi, issues)
            allOutputs += unitOutputs
            sumModelArea += modelArea
            sumWorkbookArea += workbookArea
            figureSummaries += FigureSummary(
                no = unit.no,
                name = unit.name,
                baseName = unit.baseName,
                triangleCount = unit.triangleCount,
                rectangleCount = unit.mixed.rectangles.size,
                deductionCount = unit.deductions.size(),
                totalAreaM2 = modelArea,
                workbookAreaM2 = workbookArea,
            )
        }

        val totalModel = round2(sumModelArea)
        val totalWorkbook = round2(sumWorkbookArea)

        return Summary(
            inputKind = kind,
            outputs = allOutputs,
            triangleCount = prepared.sumOf { it.triangleCount },
            rectangleCount = prepared.sumOf { it.mixed.rectangles.size },
            deductionCount = prepared.sumOf { it.deductions.size() },
            totalAreaM2 = totalModel,
            workbookAreaM2 = totalWorkbook,
            issues = issues,
            figureSummaries = figureSummaries,
        )
    }

    private fun prepareUnit(
        no: Int,
        name: String,
        unitBase: String,
        csvText: String,
        issues: MutableList<IssueOut>,
    ): PreparedUnit {
        val doc = CsvCodec.parse(csvText)
        val trilist: TriangleList = WebCsvReader.read(csvText).also { it.setChildsToAllParents() }
        val mixed = MixedShapes.of(doc, trilist)
        val deductions = CsvCodec.buildDeductions(doc)

        if (trilist.size() == 0 && mixed.isEmpty) {
            issues += IssueOut("ERROR", 0, "図形が1つもない")
        }

        val metadata = setOf("koujiname", "rosenname", "gyousyaname", "zumennum", "ListAngle", "ListScale", "TextSize", "TextSizeMm", "GroupTitle")
        csvText.lineSequence().forEachIndexed { index, line ->
            val fields = line.split(",").map { it.trim() }
            val key = fields.first()
            if (line.isBlank()) return@forEachIndexed
            fun positive(column: Int) = fields.getOrNull(column)?.toFloatOrNull()?.let { it > 0 && it.isFinite() } == true
            val valid = when {
                key == "Deduction" -> fields.size >= 12 && positive(3) &&
                    (fields[6] == "Circle" || (fields[6] == "Box" && positive(4)))
                key in metadata -> fields.size >= 2
                key == "Rectangle" -> fields.size >= 5
                key.toIntOrNull() != null -> fields.size >= 4
                else -> false
            }
            if (!valid) issues += IssueOut("ERROR", index + 1, "読めない行")
        }
        val drawn = CsvCodec.drawnRows(doc).toSet()
        for (number in 1..doc.figureRows.size) {
            if (number !in drawn) issues += IssueOut("ERROR", 0, "図形 $number を作図できません")
        }
        val triangles = (1..trilist.size()).map { trilist.getBy(it) } + mixed.triangles
        for (triangle in triangles) {
            if (!triangle.isValidLengthes()) {
                issues += IssueOut("ERROR", 0, "三角形 ${triangle.mynumber} が閉じません")
            }
        }
        if (doc.figureRows.size != trilist.size() + mixed.rectangles.size + mixed.triangles.size ||
            doc.dedRows.size != deductions.size()) {
            issues += IssueOut("ERROR", 0, "作図できない行があります")
        }

        return PreparedUnit(
            no = no,
            name = name,
            baseName = unitBase,
            csvText = csvText,
            doc = doc,
            trilist = trilist,
            mixed = mixed,
            deductions = deductions,
            triangleCount = triangles.size,
        )
    }

    private fun exportUnit(
        unit: PreparedUnit,
        outDir: File,
        dpi: Double,
        issues: MutableList<IssueOut>,
    ): Triple<List<File>, Double, Double> {
        val header = CsvCodec.extractHeader(unit.doc)
        val layout = WebDrawingExport.paperLayout(unit.csvText)
        val outputs = mutableListOf<File>()

        // DXF
        val dxfFile = File(outDir, "${unit.baseName}.dxf")
        dxfFile.writeBytes(Cp932Text.forDrawing(layout.dxf).toByteArray(charset("windows-31j")))
        outputs += dxfFile

        // SFC: 割り付けを再利用
        val sfcFile = File(outDir, "${unit.baseName}.sfc")
        val sfcName = header.rosenname.ifBlank { unit.baseName } + ".sfc"
        val created = java.time.LocalDateTime.now()
            .truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
            .format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        sfcFile.writeBytes(layout.sfc(sfcName, created).toByteArray(charset("windows-31j")))
        outputs += sfcFile

        // XLSX
        val xlsxFile = File(outDir, "${unit.baseName}.xlsx")
        xlsxFile.outputStream().use { out ->
            XlsxWriter().write(out, unit.trilist, unit.deductions, header.rosenname, unit.mixed)
        }
        outputs += xlsxFile

        // PNG + ベクトル PDF
        val pngFiles = mutableListOf<File>()
        layout.paperSheets.forEachIndexed { i, sheet ->
            val img = PaperSheetRenderer.render(sheet, dpi)
            val pngFile = File(outDir, "${unit.baseName}-p${i + 1}.png")
            pngFile.outputStream().use { ImageIO.write(img, "PNG", it) }
            pngFiles += pngFile
        }
        outputs += pngFiles
        if (layout.paperSheets.isNotEmpty()) {
            val pdfFile = File(outDir, "${unit.baseName}.pdf")
            try {
                pdfFile.outputStream().use { out ->
                    VectorPdf.write(layout.paperSheets, out)
                }
                outputs += pdfFile
            } catch (e: IllegalStateException) {
                pdfFile.delete()
                issues += IssueOut("ERROR", 0, e.message ?: "PDF 出力に失敗しました")
            }
        } else {
            issues += IssueOut("ERROR", 0, "紙面が組めなかった (割り付け失敗)")
        }

        // 面積: モデルの合計と、XLSX 計算書の合計を照合。0.01 m2 を超える食い違いは ERROR とする
        val modelArea = round2(unit.trilist.getArea().toDouble() + unit.mixed.area().toDouble() - unit.deductions.getArea().toDouble())
        val workbookArea = round2(evaluateWorkbookTotal(xlsxFile))
        areaMismatchIssue(modelArea, workbookArea, unit.baseName)?.let { issues += it }

        return Triple(outputs, modelArea, workbookArea)
    }

    internal fun areaMismatchIssue(modelArea: Double, workbookArea: Double, label: String = ""): IssueOut? {
        if (!modelArea.isFinite() || !workbookArea.isFinite() || abs(modelArea - workbookArea) > 0.010001) {
            val tag = if (label.isNotEmpty()) " ($label)" else ""
            return IssueOut("ERROR", 0, "面積が食い違う$tag: 図面 $modelArea / 計算書 $workbookArea")
        }
        return null
    }

    private fun readInput(input: File): String {
        // 試し読み: CP932 でないと化ける現場 CSV と、UTF-8 の手書き答えの両方を通す。
        val bytes = input.readBytes()
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        val tryUtf = runCatching {
            val decoded = String(bytes, Charsets.UTF_8)
            require('\uFFFD' !in decoded)
            decoded
        }.getOrNull()
        return tryUtf ?: String(bytes, charset("windows-31j"))
    }

    private data class RawUnit(val no: Int, val name: String, val baseName: String, val csvText: String)

    private fun detectAndNormalize(
        raw: String,
        baseName: String,
        issues: MutableList<IssueOut>,
    ): Pair<InputKind, List<RawUnit>> {
        if (SketchText.looksLikeAnswer(raw)) {
            validateSketchStructure(raw, issues)
            val figures = SketchText.parseFigures(raw)
            val multiple = figures.size > 1
            val units = figures.map { fig ->
                val prefix = if (multiple) "図${fig.no}: " else ""
                for (it in fig.result.issues) {
                    val droppedWarning = it.message.startsWith("幅が 1 行だけ") || it.message.startsWith("囲みの外にあるので使っていない行")
                    val sev = if (it.severity == SketchIssueSeverity.ERROR || droppedWarning) "ERROR" else "WARNING"
                    issues += IssueOut(sev, it.lineNumber, prefix + it.message)
                }
                val unitBase = if (multiple) "$baseName-${fig.no}" else baseName
                RawUnit(fig.no, fig.routeName.ifBlank { fig.name }, unitBase, fig.result.csvText)
            }
            return InputKind.SKETCH to units
        }
        return InputKind.CSV to listOf(RawUnit(1, "", baseName, raw))
    }

    /**
     * AI の文章に抜け・矛盾 (番号の抜け、図番号の抜け、cm/mm 単位の混入) があれば黙って通さず ERROR にする。
     */
    private fun validateSketchStructure(raw: String, issues: MutableList<IssueOut>) {
        val activeLines = extractActiveSketchLines(raw)
        val figureHeaders = mutableListOf<Pair<Int, Int>>() // (lineNo, figNum)
        val sections = mutableListOf(mutableListOf<Pair<Int, List<String>>>())

        for ((lineNo, rawLine) in activeLines) {
            val norm = normalizeSketchLine(rawLine)
            if (norm.isEmpty()) continue
            val parts = splitSketchFields(norm)
            val head = parts.firstOrNull() ?: continue
            when (head) {
                "図" -> {
                    val numToken = parts.getOrNull(1).orEmpty()
                    val num = numToken.toIntOrNull()
                    if (num == null || num < 1) {
                        issues += IssueOut("ERROR", lineNo, "図の番号が不正です: $rawLine")
                    } else {
                        figureHeaders += lineNo to num
                    }
                    sections.add(mutableListOf())
                }
                "幅" -> {
                    checkUnitRange(lineNo, parts.getOrNull(2), 100.0, "幅員", rawLine, issues)
                    checkUnitRange(lineNo, parts.getOrNull(3), 100.0, "幅員", rawLine, issues)
                }
                "三角" -> {
                    sections.last() += lineNo to parts
                    for (col in 2..4) checkUnitRange(lineNo, parts.getOrNull(col), 200.0, "辺長", rawLine, issues)
                }
                "四角" -> {
                    sections.last() += lineNo to parts
                    checkUnitRange(lineNo, parts.getOrNull(2), 100.0, "幅", rawLine, issues)
                    checkUnitRange(lineNo, parts.getOrNull(3), 500.0, "奥行", rawLine, issues)
                    checkUnitRange(lineNo, parts.getOrNull(4), 100.0, "向かいの辺", rawLine, issues)
                }
            }
        }

        // 図番号の重複・抜けチェック
        if (figureHeaders.isNotEmpty()) {
            val seenFig = mutableSetOf<Int>()
            for ((lineNo, num) in figureHeaders) {
                if (!seenFig.add(num)) {
                    issues += IssueOut("ERROR", lineNo, "図の番号 $num が重なっています")
                }
            }
            val expected = (1..figureHeaders.size).toSet()
            val missing = (expected - seenFig).sorted()
            if (missing.isNotEmpty()) {
                issues += IssueOut("ERROR", figureHeaders.first().first, "図の番号が抜けています: ${missing.joinToString(", ")}")
            }
        }

        // 図ごとの図形番号の連番チェック (行の欠けを検出)
        for (section in sections) {
            if (section.isEmpty()) continue
            val groups = splitSectionByRoot(section)
            var expectedStart = 1
            for (group in groups) {
                if (group.isEmpty()) continue
                val ids = mutableListOf<Int>()
                var invalidId = false
                for ((lineNo, parts) in group) {
                    val token = parts.getOrNull(1).orEmpty()
                    val id = token.toIntOrNull()
                    if (id == null || id < 1) {
                        issues += IssueOut("ERROR", lineNo, "図形番号が不正です: $token")
                        invalidId = true
                    } else {
                        ids += id
                    }
                }
                if (invalidId || ids.isEmpty()) continue
                val idSet = ids.toSet()
                val start = if (1 in idSet) 1 else expectedStart
                val maxId = ids.max()
                val missing = (start..maxId).filter { it !in idSet }
                if (missing.isNotEmpty()) {
                    issues += IssueOut(
                        "ERROR",
                        group.first().first,
                        "図形番号が連番になっていません (抜け: ${missing.joinToString(", ")})",
                    )
                }
                expectedStart = maxId + 1
            }
        }
    }

    private fun checkUnitRange(
        lineNo: Int,
        token: String?,
        limit: Double,
        label: String,
        rawLine: String,
        issues: MutableList<IssueOut>,
    ) {
        if (token.isNullOrBlank()) return
        val v = token.toDoubleOrNull() ?: return // 非数値 (例: "350cm", "3250mm") は SketchText 側で ERROR になる
        if (v.isFinite() && v >= limit) {
            issues += IssueOut("ERROR", lineNo, "$label ($token) が大きすぎます。単位が m ではない可能性があります (cm/mm 混入?): $rawLine")
        }
    }

    private fun splitSectionByRoot(section: List<Pair<Int, List<String>>>): List<List<Pair<Int, List<String>>>> {
        val groups = mutableListOf(mutableListOf<Pair<Int, List<String>>>())
        val groupOf = mutableMapOf<String, Int>()
        var started = false
        for (entry in section) {
            val parts = entry.second
            val parent = parts.getOrElse(5) { "" }
            val idx = when {
                parent == "幅" -> 0
                parent != "-" && parent.isNotEmpty() -> groupOf[parent] ?: groups.lastIndex
                started -> groups.apply { add(mutableListOf()) }.lastIndex
                else -> 0
            }
            started = true
            groupOf[parts.getOrElse(1) { "" }] = idx
            groups[idx] += entry
        }
        return groups
    }

    private val FENCE_HEAD = Regex("^`{3,}\\s*[A-Za-z]*")
    private val LIST_MARK = Regex("^(?:[-*・•]|\\d+[.)])\\s*(?=(?:図|幅|三角|四角|不明)\\s*,)")

    private fun extractActiveSketchLines(input: String): List<Pair<Int, String>> {
        val all = input.lines().mapIndexed { idx, s -> (idx + 1) to s }
        if (all.none { (_, s) -> s.trim().startsWith("```") }) return all
        var inside = false
        val active = mutableListOf<Pair<Int, String>>()
        for ((no, s) in all) {
            val fence = s.trim().startsWith("```")
            val isRow = splitSketchFields(normalizeSketchLine(s)).let {
                it.size > 1 && it.first() in setOf("図", "幅", "三角", "四角", "不明")
            }
            if (fence) inside = !inside || isRow
            when {
                fence && !isRow -> Unit
                inside -> {
                    active += no to s
                    if (s.trim().endsWith("```")) inside = false
                }
            }
        }
        return active
    }

    private fun normalizeSketchLine(line: String): String {
        val sb = StringBuilder(line.length)
        for (ch in line) {
            sb.append(
                when (ch) {
                    in '０'..'９' -> ('0'.code + (ch.code - '０'.code)).toChar()
                    in 'Ａ'..'Ｚ' -> ('A'.code + (ch.code - 'Ａ'.code)).toChar()
                    in 'ａ'..'ｚ' -> ('a'.code + (ch.code - 'ａ'.code)).toChar()
                    '．' -> '.'
                    '，', '、' -> ','
                    '＋' -> '+'
                    '－', 'ー', '−', '―', '–', '—', '‐', '‑' -> '-'
                    '　' -> ' '
                    else -> ch
                },
            )
        }
        return sb.toString().trim()
    }

    private fun splitSketchFields(norm: String): List<String> {
        val parts = norm.replace(FENCE_HEAD, "").trim('`', ' ').replace(LIST_MARK, "").trim('`', ' ').split(",").map { it.trim() }
        if (parts.firstOrNull() != "三角" && parts.firstOrNull() != "四角") return parts
        return parts.map { if (it == "なし" || it == "無し") "-" else it }.let { if (it.size == 7) it + "-" else it }
    }

    private fun round2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else Double.NaN

    /** XLSX の数式を評価して合計行の値を返す。StableDrawingTest と同じ流儀で、最後の「合計…」行の末尾セルを拾う。 */
    private fun evaluateWorkbookTotal(xlsx: File): Double {
        return org.apache.poi.xssf.usermodel.XSSFWorkbook(xlsx.inputStream()).use { wb ->
            wb.creationHelper.createFormulaEvaluator().evaluateAll()
            val sheet = wb.getSheetAt(0)
            val rows = sheet.map { r ->
                r.map { c ->
                    if (c.cellType == org.apache.poi.ss.usermodel.CellType.STRING) c.stringCellValue
                    else c.numericCellValue
                }
            }
            val target = rows.lastOrNull { row ->
                val head = row.firstOrNull()
                head is String && (head.startsWith("合計") || head.startsWith("小計"))
            }
            (target?.last() as? Double) ?: Double.NaN
        }
    }
}
