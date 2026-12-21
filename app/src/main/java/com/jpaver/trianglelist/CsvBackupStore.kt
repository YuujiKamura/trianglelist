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

    /** 直近世代と内容が異なる場合のみ 1..maxGenerations をローテーション保存する。 */
    fun recordGeneration(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val first = slotFile(1)
        if (first.exists() && first.readBytes().contentEquals(bytes)) return

        for (i in maxGenerations downTo 2) {
            val prev = slotFile(i - 1)
            val dest = slotFile(i)
            if (prev.exists()) {
                writeAtomic(dest, prev.readBytes())
            }
        }
        writeAtomic(first, bytes)
    }

    /** メインCSVを上書き・新規リセットする前に、現在の有効ファイルを世代退避する。 */
    fun snapshotExisting(mainFile: File) {
        if (mainFile.exists() && mainFile.length() > 0L) {
            runCatching { recordGeneration(mainFile.readBytes()) }
        }
    }

    /** 新しい順に並んだ既存バックアップ一覧。 */
    fun backups(): List<File> =
        (1..maxGenerations).map { slotFile(it) }.filter { it.exists() && it.length() > 0L }

    private fun slotFile(index: Int): File = File(historyDir, "autosave_$index.csv")
}
