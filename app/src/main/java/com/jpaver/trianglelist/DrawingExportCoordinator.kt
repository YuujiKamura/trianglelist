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
    class Failed(val cause: Exception, val originalDamaged: Boolean = false) : ExportResult
}

internal class DrawingExportCoordinator {
    suspend fun <S, W> export(
        snapshot: () -> S,
        createWriter: (S) -> W,
        open: () -> OutputStream?,
        write: (W, OutputStream) -> Unit,
        deleteOnFailure: () -> Unit,
        progress: (Boolean) -> Unit,
        readExisting: (() -> ByteArray?)? = null,
        restore: ((ByteArray) -> Unit)? = null,
    ): ExportResult {
        progress(true)
        // 開く前の失敗では上書き先の旧ファイルを消さない。新規の空ファイルだけは削除する。
        var opened = false
        var complete = false
        var cancelled = false
        var existing: ByteArray? = null
        var originalDamaged = false
        var result: ExportResult? = null
        try {
            // 編集中のモデルに触れるのは呼び出し元のスレッドだけ。
            val copy = snapshot()
            withContext(Dispatchers.Default) {
                existing = readExisting?.invoke()?.takeIf { it.isNotEmpty() }
                // 割り付けの失敗で保存先を切り詰めないよう、開く前に作る。
                val writer = createWriter(copy)
                val stream = open() ?: throw IOException("openOutputStream returned null")
                opened = true
                stream.use { write(writer, it) }
                // 呼び出し元に戻る直前にキャンセルされても完成した文書は残す。
                complete = true
            }
            result = ExportResult.Success
        } catch (e: CancellationException) {
            cancelled = true
            throw e
        } catch (_: OutOfMemoryError) {
            // 画面が破棄されていたら失敗を知らせる先がない。キャンセルとして返す。
            currentCoroutineContext().ensureActive()
            result = ExportResult.OutOfMemory
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            result = ExportResult.Failed(e)
        } finally {
            try {
                if (!complete) {
                    if (opened) withContext(NonCancellable + Dispatchers.IO) {
                        val backup = existing
                        if (backup != null && restore != null) {
                            try {
                                restore(backup)
                            } catch (_: Exception) {
                                originalDamaged = true
                            } catch (_: OutOfMemoryError) {
                                originalDamaged = true
                            }
                        } else {
                            // 提供元が削除を拒否しても書き出し本体の失敗を優先する。
                            try {
                                deleteOnFailure()
                            } catch (_: Exception) {
                            } catch (_: OutOfMemoryError) {
                            }
                        }
                    } else if (!cancelled && readExisting != null && existing == null) withContext(NonCancellable + Dispatchers.IO) {
                        try {
                            deleteOnFailure()
                        } catch (_: Exception) {
                        } catch (_: OutOfMemoryError) {
                        }
                    }
                }
            } finally {
                progress(false)
            }
        }
        return when (val r = result!!) {
            is ExportResult.Failed -> if (originalDamaged) ExportResult.Failed(r.cause, originalDamaged = true) else r
            else -> r
        }
    }
}
