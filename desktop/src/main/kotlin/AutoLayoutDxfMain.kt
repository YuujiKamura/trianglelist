import com.jpaver.trianglelist.datamanager.RouteLayoutMode
import com.jpaver.trianglelist.datamanager.DrawingConventions
import com.jpaver.trianglelist.label.ExternalProcessSolver
import com.jpaver.trianglelist.web.WebDrawingExport
import java.io.File
import java.nio.charset.Charset

fun main(args: Array<String>) {
    require(args.size in 2..7) {
        "Usage: autoLayoutDxf <in.csv> <out.dxf> [--textmm=<mm>] [--layout=viewport|fillet] [--arrange=off] [--solver-cmd=<cmd>] [--paper-space]"
    }
    val options = args.drop(2)
    val textOptions = options.filter { it.startsWith("--textmm=") }
    val layoutOptions = options.filter { it.startsWith("--layout=") }
    val arrangeOptions = options.filter { it.startsWith("--arrange=") }
    val solverOptions = options.filter { it.startsWith("--solver-cmd=") }
    val paperSpaceOptions = options.filter { it == "--paper-space" }
    require(textOptions.size <= 1 && layoutOptions.size <= 1 && arrangeOptions.size <= 1 && solverOptions.size <= 1 &&
        paperSpaceOptions.size <= 1 &&
        textOptions.size + layoutOptions.size + arrangeOptions.size + solverOptions.size + paperSpaceOptions.size == options.size) { "Invalid or repeated option" }
    val paperMm = textOptions.singleOrNull()?.let { option ->
        requireNotNull(option.substringAfter('=').toFloatOrNull()?.takeIf { it.isFinite() }) {
            "Expected a finite --textmm value"
        }
    }
    val mode = parseRouteLayoutMode(layoutOptions.singleOrNull())
    val arrange = when (arrangeOptions.singleOrNull()) {
        null -> null
        "--arrange=off" -> false
        else -> error("Expected --arrange=off")
    }
    val solverCmd = solverOptions.singleOrNull()?.substringAfter('=')?.takeIf { it.isNotBlank() }
        ?: System.getenv("TRIANGLELIST_SOLVER_CMD")?.takeIf { it.isNotBlank() }
    val solver = solverCmd?.let { ExternalProcessSolver(it) }
    val input = File(args[0])
    val output = File(args[1])
    require(input.canonicalFile != output.canonicalFile) { "Input and output must be different files" }
    val ms932 = Charset.forName("MS932")
    val dxf = WebDrawingExport.buildDxfText(
        com.jpaver.trianglelist.datamanager.Cp932Text.fromCsv(input.readText(ms932)), "", false, paperMm, arrange,
        paperSpaceAutoLayout = true, routeLayoutMode = mode, placementSolver = solver,
        modelSpaceSheets = paperSpaceOptions.isEmpty(),
    )
    output.writeText(com.jpaver.trianglelist.datamanager.Cp932Text.forDrawing(dxf), ms932)
}

internal fun parseRouteLayoutMode(option: String?): RouteLayoutMode = when (option) {
    null -> DrawingConventions.STANDARD.layoutMode
    "--layout=viewport" -> RouteLayoutMode.VIEWPORT
    "--layout=fillet" -> RouteLayoutMode.FILLET
    else -> error("Expected --layout=viewport or --layout=fillet")
}
