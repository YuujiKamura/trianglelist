package com.jpaver.trianglelist

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
        // 開く前の失敗では消さない。上書き先の旧ファイルは無傷のまま残す。
        var opened = false
        var complete = false
        try {
            // 編集中のモデルに触れるのは呼び出し元のスレッドだけ。
            val copy = snapshot()
            withContext(Dispatchers.Default) {
                // 割り付けの失敗で保存先を切り詰めないよう、開く前に作る。
                val writer = createWriter(copy)
                val stream = open() ?: throw IOException("openOutputStream returned null")
                opened = true
                stream.use { write(writer, it) }
                // 呼び出し元に戻る直前にキャンセルされても完成した文書は残す。
                complete = true
            }
            return ExportResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            // 画面が破棄されていたら失敗を知らせる先がない。キャンセルとして返す。
            currentCoroutineContext().ensureActive()
            return ExportResult.OutOfMemory
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            return ExportResult.Failed(e)
        } finally {
            try {
                if (opened && !complete) withContext(NonCancellable + Dispatchers.IO) {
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
