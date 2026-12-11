import com.jpaver.trianglelist.datamanager.RouteLayoutMode
import com.jpaver.trianglelist.datamanager.DrawingConventions
import com.jpaver.trianglelist.web.WebDrawingExport
import java.io.File
import java.nio.charset.Charset

fun main(args: Array<String>) {
    require(args.size in 2..4) {
        "Usage: autoLayoutDxf <in.csv> <out.dxf> [--textmm=<mm>] [--layout=viewport|fillet]"
    }
    val options = args.drop(2)
    val textOptions = options.filter { it.startsWith("--textmm=") }
    val layoutOptions = options.filter { it.startsWith("--layout=") }
    require(textOptions.size <= 1 && layoutOptions.size <= 1 &&
        textOptions.size + layoutOptions.size == options.size) { "Invalid or repeated option" }
    val paperMm = textOptions.singleOrNull()?.let { option ->
        requireNotNull(option.substringAfter('=').toFloatOrNull()?.takeIf { it.isFinite() }) {
            "Expected a finite --textmm value"
        }
    }
    val mode = parseRouteLayoutMode(layoutOptions.singleOrNull())
    val input = File(args[0])
    val output = File(args[1])
    require(input.canonicalFile != output.canonicalFile) { "Input and output must be different files" }
    val ms932 = Charset.forName("MS932")
    val dxf = WebDrawingExport.buildDxfText(
        input.readText(ms932), "", false, paperMm, null,
        paperSpaceAutoLayout = true, routeLayoutMode = mode,
    )
    output.writeText(dxf, ms932)
}

internal fun parseRouteLayoutMode(option: String?): RouteLayoutMode = when (option) {
    null -> DrawingConventions.STANDARD.layoutMode
    "--layout=viewport" -> RouteLayoutMode.VIEWPORT
    "--layout=fillet" -> RouteLayoutMode.FILLET
    else -> error("Expected --layout=viewport or --layout=fillet")
}
