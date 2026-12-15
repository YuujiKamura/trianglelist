package com.jpaver.trianglelist.label

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 外部プロセス型カートリッジ (stdin = PlacementScene JSON / stdout = PlacementResult JSON)。
 * Desktop/CLI でのリビルドなしロジック差し替え実験用。commonMain / wasmJs には持ち込まない。
 */
class ExternalProcessSolver(
    private val command: String,
    private val workingDir: File? = null,
    private val timeoutMs: Long = 30_000L,
) : PlacementSolver {

    override fun solve(scene: PlacementScene): PlacementResult {
        val isWindows = System.getProperty("os.name").lowercase().contains("windows")
        val pb = if (isWindows) {
            ProcessBuilder("cmd", "/s", "/c", "\"$command\"")
        } else {
            ProcessBuilder("sh", "-c", command)
        }
        workingDir?.let { pb.directory(it) }

        val proc = pb.start()
        val inputBytes = scene.toJson().toByteArray(Charsets.UTF_8)
        proc.outputStream.use { out ->
            out.write(inputBytes)
            out.flush()
        }

        val outBuf = java.io.ByteArrayOutputStream()
        val errBuf = java.io.ByteArrayOutputStream()
        val tOut = Thread { proc.inputStream.copyTo(outBuf) }.apply { start() }
        val tErr = Thread { proc.errorStream.copyTo(errBuf) }.apply { start() }

        val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            proc.destroyForcibly()
            tOut.join(1000)
            tErr.join(1000)
            error("External solver timed out after ${timeoutMs}ms: $command")
        }
        tOut.join(2000)
        tErr.join(2000)

        val exit = proc.exitValue()
        val stdout = outBuf.toString(Charsets.UTF_8.name()).trim()
        val stderr = errBuf.toString(Charsets.UTF_8.name()).trim()
        if (exit != 0) {
            error("External solver failed (exit=$exit): $command${if (stderr.isNotEmpty()) "\n$stderr" else ""}")
        }
        if (stdout.isEmpty()) {
            error("External solver returned empty stdout: $command${if (stderr.isNotEmpty()) "\n$stderr" else ""}")
        }
        return PlacementResult.fromJson(stdout)
    }
}
