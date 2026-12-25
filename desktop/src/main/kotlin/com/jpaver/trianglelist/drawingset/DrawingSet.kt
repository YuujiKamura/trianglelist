package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.Cp932Text
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.PaperLayout
import com.jpaver.trianglelist.datamanager.SketchIssueSeverity
import com.jpaver.trianglelist.datamanager.SketchText
import com.jpaver.trianglelist.datamanager.XlsxWriter
import com.jpaver.trianglelist.editmodel.isValidLengthes
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.web.WebCsvReader
import com.jpaver.trianglelist.web.WebDrawingExport
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * 入力 1 本 → DXF / SFC / XLSX / PDF / 確認 PNG をまとめて書く仕事場。
 * 形の計算と割り付けは [WebDrawingExport] と [PaperLayout.compute] を通し、アプリと同じ経路を使う
 * (ADR 0010 の DrawPrim + PaperSheet)。
 */
object DrawingSet {

    enum class InputKind { CSV, SKETCH }

    data class IssueOut(val severity: String, val lineNumber: Int, val message: String)

    data class Summary(
        val inputKind: InputKind,
        val outputs: List<File>,
        val triangleCount: Int,
        val rectangleCount: Int,
        val deductionCount: Int,
        val totalAreaM2: Double,
        val workbookAreaM2: Double,
        val issues: List<IssueOut>,
    ) {
        val hasErrors: Boolean get() = issues.any { it.severity == "ERROR" }
    }

    /** 入力 ([input]) を読んで出力 ([outDir]) にまとめて書く。中身で CSV と手書きの答えを見分ける。 */
    fun run(input: File, outDir: File, baseName: String = input.nameWithoutExtension, dpi: Double = 150.0): Summary {
        require(input.exists()) { "入力ファイルがない: ${input.absolutePath}" }
        outDir.mkdirs()
        val raw = readInput(input)
        val issues = mutableListOf<IssueOut>()
        val (csvText, kind) = detectAndNormalize(raw, issues)

        // ヘッダ (CsvCodec.extractHeader) と 1 本の CsvDoc を正本にして全形式を書く
        val doc = CsvCodec.parse(csvText)
        val header = CsvCodec.extractHeader(doc)
        val trilist: TriangleList = WebCsvReader.read(csvText).also { it.setChildsToAllParents() }
        val mixed = MixedShapes.of(doc, trilist)
        val deductions = CsvCodec.buildDeductions(doc)

        // 空の図面は失敗。知らせないと後の形式がゼロ件で紛れる
        if (trilist.size() == 0 && mixed.isEmpty) {
            issues += IssueOut("ERROR", 0, "図形が1つもない")
        }

        val metadata = setOf("koujiname", "rosenname", "gyousyaname", "zumennum", "ListAngle", "ListScale", "TextSize", "TextSizeMm")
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
        if (issues.any { it.severity == "ERROR" }) {
            return Summary(kind, emptyList(), trilist.size(), mixed.rectangles.size, deductions.size(), Double.NaN, Double.NaN, issues)
        }

        val layout = WebDrawingExport.paperLayout(csvText)

        val outputs = mutableListOf<File>()
        // DXF
        val dxfFile = File(outDir, "$baseName.dxf")
        dxfFile.writeBytes(Cp932Text.forDrawing(layout.dxf).toByteArray(charset("windows-31j")))
        outputs += dxfFile

        // SFC: 割り付けを再利用
        val sfcFile = File(outDir, "$baseName.sfc")
        val sfcName = header.rosenname.ifBlank { baseName } + ".sfc"
        val created = java.time.LocalDateTime.now()
            .truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
            .format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        sfcFile.writeBytes(layout.sfc(sfcName, created).toByteArray(charset("windows-31j")))
        outputs += sfcFile

        // XLSX
        val xlsxFile = File(outDir, "$baseName.xlsx")
        xlsxFile.outputStream().use { out ->
            XlsxWriter().write(out, trilist, deductions, header.rosenname, mixed)
        }
        outputs += xlsxFile

        // PNG + PDF (画面確認用)
        val pngFiles = mutableListOf<File>()
        val sheetImages = layout.paperSheets.mapIndexed { i, sheet ->
            val img = PaperSheetRenderer.render(sheet, dpi)
            val pngFile = File(outDir, "$baseName-p${i + 1}.png")
            pngFile.outputStream().use { ImageIO.write(img, "PNG", it) }
            pngFiles += pngFile
            img to (sheet.paper.width.toDouble() to sheet.paper.height.toDouble())
        }
        outputs += pngFiles
        if (sheetImages.isNotEmpty()) {
            val pdfFile = File(outDir, "$baseName.pdf")
            pdfFile.outputStream().use { out ->
                RasterPdf.write(sheetImages.map { it.first }, sheetImages.map { it.second }, out)
            }
            outputs += pdfFile
        } else {
            issues += IssueOut("ERROR", 0, "紙面が組めなかった (割り付け失敗)")
        }

        // 面積: モデルの合計と、XLSX 計算書の合計を照合。0.01 m2 を超える食い違いは ERROR (非 0 終了)
        val modelArea = kotlin.math.round((trilist.getArea().toDouble() + mixed.area().toDouble() - deductions.getArea().toDouble()) * 100.0) / 100.0
        val workbookArea = kotlin.math.round(evaluateWorkbookTotal(xlsxFile) * 100.0) / 100.0
        areaMismatchIssue(modelArea, workbookArea)?.let { issues += it }

        return Summary(
            inputKind = kind,
            outputs = outputs,
            triangleCount = triangles.size,
            rectangleCount = mixed.rectangles.size,
            deductionCount = deductions.size(),
            totalAreaM2 = modelArea,
            workbookAreaM2 = workbookArea,
            issues = issues,
        )
    }

    private fun readInput(input: File): String {
        // 試し読み: CP932 でないと化ける現場 CSV と、UTF-8 の手書き答えの両方を通す。
        val bytes = input.readBytes()
        // BOM 付き UTF-8 を先に
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        // 日本語バイトがあって UTF-8 として妥当なら UTF-8、崩れたら CP932
        val tryUtf = runCatching {
            val decoded = String(bytes, Charsets.UTF_8)
            // マルチバイト文字が 1 つでも「?」(=unmappable) に落ちていたら信用しない
            require('\uFFFD' !in decoded)
            decoded
        }.getOrNull()
        return tryUtf ?: String(bytes, charset("windows-31j"))
    }

    private fun detectAndNormalize(raw: String, issues: MutableList<IssueOut>): Pair<String, InputKind> {
        if (SketchText.looksLikeAnswer(raw)) {
            val figures = SketchText.parseFigures(raw)
            if (figures.size != 1) {
                issues += IssueOut("ERROR", 0, "図ごとに入力を分けてください")
            }
            val res = figures.first().result
            for (it in res.issues) {
                val sev = if (it.severity == SketchIssueSeverity.ERROR) "ERROR" else "WARNING"
                issues += IssueOut(sev, it.lineNumber, it.message)
            }
            return res.csvText to InputKind.SKETCH
        }
        return raw to InputKind.CSV
    }

    internal fun areaMismatchIssue(modelArea: Double, workbookArea: Double, label: String = ""): IssueOut? {
        if (!modelArea.isFinite() || !workbookArea.isFinite() || abs(modelArea - workbookArea) > 0.010001) {
            val tag = if (label.isNotEmpty()) " ($label)" else ""
            return IssueOut("ERROR", 0, "面積が食い違う$tag: 図面 $modelArea / 計算書 $workbookArea")
        }
        return null
    }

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
