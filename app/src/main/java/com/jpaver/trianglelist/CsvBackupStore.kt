package com.jpaver.trianglelist

import java.io.File
import java.io.FileOutputStream

/**
 * 現場データの単一ファイル上書きによる消失を防ぐための
 * アトミック書込＋直近5世代自動バックアップ管理。
 */
internal class CsvBackupStore(
    private val filesDir: File,
    private val maxGenerations: Int = 5,
    private val rotationIntervalMs: Long = 10L * 60_000L,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val historyDir: File
        get() = File(filesDir, "autosave_history").apply { mkdirs() }

    /** 一時ファイルへ書き切ってから置換し、途中クラッシュによるファイル破損を防ぐ。 */
    fun writeAtomic(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(bytes)
            fos.fd.sync()
        }
        if (target.exists() && !tmp.renameTo(target)) {
            target.delete()
            check(tmp.renameTo(target)) { "Failed to replace ${target.name}" }
        } else if (!target.exists()) {
            check(tmp.renameTo(target)) { "Failed to commit ${target.name}" }
        }
    }

    /**
     * 直近世代と内容が異なる場合のみ 1..maxGenerations を記録する。
     * 1 番は常に最新を保ち、2 番以降への押し出しは一定間隔ごとにして
     * 連続編集で古い世代や退避済み図面が押し出されるのを防ぐ。
     */
    fun recordGeneration(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val first = slotFile(1)
        if (first.exists() && first.readBytes().contentEquals(bytes)) return

        val timestamp = now()
        if (first.exists() && maxGenerations >= 2 && shouldRotate(timestamp)) {
            shiftFrom(1, timestamp)
        }
        writeAtomic(first, bytes)
        first.setLastModified(timestamp)
    }

    /** メインCSVを上書き・新規リセットする前に、現在の有効ファイルを 2 番以降へ確実に退避する。 */
    fun snapshotExisting(mainFile: File) {
        if (!mainFile.exists() || mainFile.length() == 0L) return
        runCatching {
            val bytes = mainFile.readBytes()
            if (bytes.isEmpty()) return@runCatching
            val timestamp = now()
            if (maxGenerations < 2) {
                writeAtomic(slotFile(1), bytes)
                slotFile(1).setLastModified(timestamp)
                return@runCatching
            }
            val second = slotFile(2)
            if (!second.exists() || !second.readBytes().contentEquals(bytes)) {
                shiftFrom(2, timestamp)
                writeAtomic(second, bytes)
            }
            second.setLastModified(timestamp)
            slotFile(1).delete()
        }
    }

    private fun shouldRotate(timestamp: Long): Boolean {
        val second = slotFile(2)
        if (!second.exists()) return true
        val elapsed = timestamp - second.lastModified()
        return elapsed < 0L || elapsed >= rotationIntervalMs
    }

    private fun shiftFrom(startSlot: Int, timestamp: Long) {
        for (i in maxGenerations downTo startSlot + 1) {
            val prev = slotFile(i - 1)
            val dest = slotFile(i)
            if (prev.exists()) {
                writeAtomic(dest, prev.readBytes())
                if (i == 2) dest.setLastModified(timestamp)
            }
        }
    }

    /** 新しい順に並んだ既存バックアップ一覧。 */
    fun backups(): List<File> =
        (1..maxGenerations).map { slotFile(it) }.filter { it.exists() && it.length() > 0L }

    private fun slotFile(index: Int): File = File(historyDir, "autosave_$index.csv")
}
