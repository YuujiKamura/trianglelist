package com.jpaver.trianglelist.drawingset

import java.io.File

/**
 * CLI: `drawingSet <入力> <出力フォルダ> [--dpi=150] [--base=名前]`
 * 1 回で DXF/SFC/XLSX/PDF/PNG をまとめて書く。終了コードは問題があれば非 0。
 */
fun main(args: Array<String>) {
    if (args.size < 2) {
        System.err.println("使い方: drawingSet <入力ファイル> <出力フォルダ> [--dpi=150] [--base=名前]")
        kotlin.system.exitProcess(2)
    }
    val input = File(args[0])
    val outDir = File(args[1])
    var dpi = 150.0
    var base: String? = null
    for (opt in args.drop(2)) when {
        opt.startsWith("--dpi=") -> dpi = opt.substringAfter('=').toDoubleOrNull() ?: dpi
        opt.startsWith("--base=") -> base = opt.substringAfter('=').takeIf { it.isNotBlank() }
        else -> {
            System.err.println("わからない引数: $opt")
            kotlin.system.exitProcess(2)
        }
    }
    val summary = DrawingSet.run(
        input = input,
        outDir = outDir,
        baseName = base ?: input.nameWithoutExtension,
        dpi = dpi,
    )
    println("入力: ${summary.inputKind}")
    if (summary.figureSummaries.size > 1) {
        for (f in summary.figureSummaries) {
            val label = if (f.name.isNotBlank()) "図${f.no} (${f.name})" else "図${f.no}"
            println("  $label: ${"%.2f".format(f.totalAreaM2)} m2 (計算書 ${"%.2f".format(f.workbookAreaM2)} m2)")
        }
    }
    println("面積合計: ${"%.2f".format(summary.totalAreaM2)} m2 (計算書 ${"%.2f".format(summary.workbookAreaM2)} m2)")
    println("三角形: ${summary.triangleCount} / 台形: ${summary.rectangleCount} / 控除: ${summary.deductionCount}")
    println("書いたファイル:")
    for (f in summary.outputs) println("  " + f.absolutePath)
    if (summary.issues.isEmpty()) println("問題なし")
    else {
        println("問題:")
        for (p in summary.issues) println("  [${p.severity}] 行${p.lineNumber}: ${p.message}")
    }
    if (summary.hasErrors) kotlin.system.exitProcess(1)
}
