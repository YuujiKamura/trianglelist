import com.jpaver.trianglelist.datamanager.DrawingConventions
import com.jpaver.trianglelist.datamanager.RoutePacking
import com.jpaver.trianglelist.label.ExternalProcessSolver
import com.jpaver.trianglelist.web.WebDrawingExport
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.Charset

/**
 * 常駐ライブモデル＋カートリッジ差し替え Control Plane サーバー。
 *
 * Gradle 再起動なしでモデル (CSV + 手動配置上書き)、縮尺ポリシー、配置カートリッジを
 * メモリ上で即座に差し替え、DXF を <50ms で再出力して AICAD CP (9876) へ同期する。
 *
 * コマンド (1行テキスト):
 *   ping
 *   state
 *   load <csv_path>
 *   set_policy <key=value ...>   (scaleLimit, denseScaleLimit, customScaleDen, textMm, modelSpace, packing, arrange, solverCmd, aicadPort)
 *   set_overrides <json>
 *   clear_overrides
 *   sync [out_dxf]
 *   quit
 */
fun main(args: Array<String>) {
    var port = 18924
    var aicadPort = 9876
    var initialCsv: String? = null
    var outDxf = File(System.getProperty("java.io.tmpdir"), "tl_live_preview.dxf").absolutePath

    for (arg in args) {
        when {
            arg.startsWith("--port=") -> port = arg.substringAfter("=").toInt()
            arg.startsWith("--aicad-port=") -> aicadPort = arg.substringAfter("=").toInt()
            arg.startsWith("--out=") -> outDxf = arg.substringAfter("=")
            !arg.startsWith("-") -> initialCsv = arg
        }
    }

    val state = LiveModelState(outDxfPath = outDxf, aicadPort = aicadPort)
    if (initialCsv != null) {
        state.loadCsv(initialCsv)
        state.syncDxf(null)
    }

    val server = ServerSocket(port, 16, InetAddress.getByName("127.0.0.1"))
    println("LiveModelCP listening on 127.0.0.1:$port (aicadPort=$aicadPort, out=$outDxf)")

    while (true) {
        val client = server.accept()
        client.use { sock ->
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val writer = PrintWriter(sock.getOutputStream(), true, Charsets.UTF_8)
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val cmd = line!!.trim()
                if (cmd.isEmpty()) continue
                val response = try {
                    handleCommand(cmd, state)
                } catch (t: Throwable) {
                    "ERR ${t.javaClass.simpleName}: ${t.message}"
                }
                writer.println(response)
                if (cmd == "quit") {
                    server.close()
                    return
                }
            }
        }
    }
}

private class LiveModelState(
    var outDxfPath: String,
    var aicadPort: Int = 9876,
) {
    val ms932: Charset = Charset.forName("MS932")
    var csvPath: String? = null
    var csvText: String = ""
    var overridesJson: String = ""
    var conventions: DrawingConventions = DrawingConventions.STANDARD
    var customScaleDen: Double? = null
    var dimTextPaperMm: Float? = null
    var modelSpaceSheets: Boolean = false
    var arrangeLabels: Boolean = true
    var solverCmd: String? = null
    var lastElapsedMs: Long = 0
    var lastAicadStatus: String = "none"

    fun loadCsv(path: String) {
        val f = File(path)
        require(f.isFile) { "CSV not found: $path" }
        csvPath = f.absolutePath
        csvText = com.jpaver.trianglelist.datamanager.Cp932Text.fromCsv(f.readText(ms932))
    }

    fun applyPolicy(tokens: List<String>) {
        for (tok in tokens) {
            val k = tok.substringBefore("=")
            val v = tok.substringAfter("=", "")
            when (k) {
                "scaleLimit" -> conventions = conventions.copy(routeScaleLimit = v.toDouble())
                "denseScaleLimit" -> conventions = conventions.copy(denseRouteScaleLimit = v.toDouble())
                "customScaleDen" -> customScaleDen = if (v == "auto" || v.isEmpty()) null else v.toDouble()
                "textMm" -> dimTextPaperMm = if (v == "auto" || v.isEmpty()) null else v.toFloat()
                "modelSpace" -> modelSpaceSheets = v.toBoolean()
                "packing" -> conventions = conventions.copy(
                    routePacking = if (v.equals("packed", ignoreCase = true)) RoutePacking.PACKED else RoutePacking.SIMPLE
                )
                "arrange" -> arrangeLabels = v.toBoolean()
                "solverCmd" -> solverCmd = if (v == "builtin" || v.isEmpty()) null else v
                "profile" -> com.jpaver.trianglelist.label.SolverProfilePolicy.active =
                    if (v == "default" || v.isEmpty()) com.jpaver.trianglelist.label.SolverProfile()
                    else com.jpaver.trianglelist.label.SolverProfile.fromJson(File(v).readText(Charsets.UTF_8))
                "bandGapMm" -> conventions = conventions.copy(bandGapMm = v.toDouble())
                "inkMarginFactor" -> conventions = conventions.copy(routeInkMarginFactor = v.toDouble())
                "seamTextMm" -> conventions = conventions.copy(seamTextMm = v.toDouble())
                "seamPaddingMm" -> conventions = conventions.copy(seamPaddingMm = v.toDouble())
                "seamExtensionMm" -> conventions = conventions.copy(seamExtensionMm = v.toDouble())
                "repeatSeamDimension" -> conventions = conventions.copy(repeatSeamDimension = v.toBoolean())
                "flagGapFactor" -> com.jpaver.trianglelist.label.DimensionLayout.flagGapFactor = v.toDouble()
                "flagPadFactor" -> com.jpaver.trianglelist.label.DimensionLayout.flagPadFactor = v.toDouble()
                "flagFallbackFactor" -> com.jpaver.trianglelist.label.DimensionLayout.flagFallbackFactor = v.toDouble()
                "inwardShiftRatio" -> com.jpaver.trianglelist.label.DimensionLayout.inwardShiftRatio = v.toDouble()
                "aicadPort" -> aicadPort = v.toInt()
                else -> error("Unknown policy key: $k")
            }
        }
    }

    fun syncDxf(explicitOut: String?): String {
        require(csvText.isNotEmpty()) { "No CSV loaded. Run: load <csv_path>" }
        if (!explicitOut.isNullOrBlank()) outDxfPath = explicitOut
        val t0 = System.nanoTime()
        com.jpaver.trianglelist.label.LabelArrangePolicy.enabled = arrangeLabels
        val solver = solverCmd?.let { ExternalProcessSolver(it) }
        val dxf = WebDrawingExport.buildDxfText(
            csv = csvText,
            overridesJson = overridesJson,
            numReverse = false,
            dimTextPaperMm = dimTextPaperMm,
            escapeNumbers = arrangeLabels,
            paperSpaceAutoLayout = true,
            routeLayoutMode = conventions.layoutMode,
            conventions = conventions,
            placementSolver = solver,
            modelSpaceSheets = modelSpaceSheets,
            customScaleDen = customScaleDen,
        )
        val outFile = File(outDxfPath)
        outFile.parentFile?.mkdirs()
        outFile.writeText(com.jpaver.trianglelist.datamanager.Cp932Text.forDrawing(dxf), ms932)
        lastElapsedMs = (System.nanoTime() - t0) / 1_000_000
        lastAicadStatus = sendToAicad(outFile, aicadPort, selectLayout = !modelSpaceSheets)
        return "OK elapsedMs=$lastElapsedMs out=${outFile.absolutePath} aicad=$lastAicadStatus"
    }

    fun statusJson(): String {
        val esc = { s: String? -> s?.replace("\\", "\\\\")?.replace("\"", "\\\"") ?: "" }
        return buildString {
            append("{")
            append("\"csv\":\"${esc(csvPath)}\",")
            append("\"out\":\"${esc(outDxfPath)}\",")
            append("\"scaleLimit\":${conventions.routeScaleLimit},")
            append("\"denseScaleLimit\":${conventions.denseRouteScaleLimit},")
            append("\"customScaleDen\":${customScaleDen?.toString() ?: "null"},")
            append("\"textMm\":${dimTextPaperMm?.toString() ?: "null"},")
            append("\"modelSpace\":$modelSpaceSheets,")
            append("\"packing\":\"${conventions.routePacking}\",")
            append("\"arrange\":$arrangeLabels,")
            append("\"solverCmd\":\"${esc(solverCmd ?: "builtin")}\",")
            append("\"profile\":\"${esc(com.jpaver.trianglelist.label.SolverProfilePolicy.active.name)}\",")
            append("\"lastElapsedMs\":$lastElapsedMs,")
            append("\"aicad\":\"${esc(lastAicadStatus)}\"")
            append("}")
        }
    }
}

private fun handleCommand(cmd: String, state: LiveModelState): String {
    val parts = cmd.split(Regex("\\s+"), limit = 2)
    val op = parts[0]
    val arg = parts.getOrElse(1) { "" }.trim()
    return when (op) {
        "ping" -> "pong"
        "state" -> state.statusJson()
        "load" -> {
            state.loadCsv(arg)
            state.syncDxf(null)
        }
        "set_policy" -> {
            state.applyPolicy(arg.split(Regex("\\s+")).filter { it.contains("=") })
            state.syncDxf(null)
        }
        "set_overrides" -> {
            state.overridesJson = arg
            state.syncDxf(null)
        }
        "clear_overrides" -> {
            state.overridesJson = ""
            state.syncDxf(null)
        }
        "set_profile" -> {
            com.jpaver.trianglelist.label.SolverProfilePolicy.active =
                if (arg.isEmpty() || arg == "default") com.jpaver.trianglelist.label.SolverProfile()
                else com.jpaver.trianglelist.label.SolverProfile.fromJson(arg)
            state.syncDxf(null)
        }
        "sync" -> state.syncDxf(arg.takeIf { it.isNotEmpty() })
        "quit" -> "bye"
        else -> "ERR unknown command: $op"
    }
}

private fun sendToAicad(dxfFile: File, port: Int, selectLayout: Boolean): String {
    fun sendCmd(cmd: String): String {
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 1500
            s.getOutputStream().write("$cmd\n".toByteArray(Charsets.UTF_8))
            s.getOutputStream().flush()
            val buf = ByteArray(256)
            val n = s.getInputStream().read(buf)
            return if (n > 0) String(buf, 0, n, Charsets.UTF_8).trim() else "sent"
        }
    }
    return try {
        val posix = dxfFile.absolutePath.replace('\\', '/')
        val openRes = sendCmd("open $posix")
        if (selectLayout && openRes == "ok") {
            sendCmd("layout Layout1")
            sendCmd("fit")
        }
        openRes
    } catch (t: Throwable) {
        "offline(${t.javaClass.simpleName})"
    }
}
