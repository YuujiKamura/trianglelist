package com.jpaver.trianglelist

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream

internal sealed interface ExportResult {
    object Success : ExportResult
    object OutOfMemory : ExportResult
    class Failed(val cause: Exception) : ExportResult
}

internal class DrawingExportCoordinator {
    suspend fun <S, W> export(
        snapshot: () -> S,
        createWriter: (S) -> W,
        open: () -> OutputStream?,
        write: (W, OutputStream) -> Unit,
        deleteOnFailure: () -> Unit,
        progress: (Boolean) -> Unit,
    ): ExportResult {
        progress(true)
        var complete = false
        try {
            // 編集中のモデルに触れるのは呼び出し元のスレッドだけ。
            val copy = snapshot()
            withContext(Dispatchers.Default) {
                val stream = open() ?: throw IOException("openOutputStream returned null")
                stream.use { write(createWriter(copy), it) }
                // 呼び出し元に戻る直前にキャンセルされても完成した文書は残す。
                complete = true
            }
            return ExportResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            return ExportResult.OutOfMemory
        } catch (e: Exception) {
            return ExportResult.Failed(e)
        } finally {
            try {
                if (!complete) withContext(NonCancellable + Dispatchers.IO) {
                    // 提供元が削除を拒否しても書き出し本体の失敗を優先する。
                    try {
                        deleteOnFailure()
                    } catch (_: Exception) {
                    } catch (_: OutOfMemoryError) {
                    }
                }
            } finally {
                progress(false)
            }
        }
    }
}
