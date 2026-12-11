import com.jpaver.trianglelist.web.WebDrawingExport
import java.io.File
import java.nio.charset.Charset

fun main(args: Array<String>) {
    require(args.size in 2..3) { "Usage: autoLayoutDxf <in.csv> <out.dxf> [--textmm=<mm>]" }
    val paperMm = args.getOrNull(2)?.let { option ->
        require(option.startsWith("--textmm=")) { "Expected --textmm=<mm>" }
        requireNotNull(option.substringAfter('=').toFloatOrNull()?.takeIf { it.isFinite() }) {
            "Expected a finite --textmm value"
        }
    }
    val input = File(args[0])
    val output = File(args[1])
    require(input.canonicalFile != output.canonicalFile) { "Input and output must be different files" }
    val ms932 = Charset.forName("MS932")
    val dxf = WebDrawingExport.buildDxfText(input.readText(ms932), "", false, paperMm)
    output.writeText(dxf, ms932)
}
