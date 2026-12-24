package com.jpaver.trianglelist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CsvBackupStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val minute = 60_000L
    private var clock = 1_800_000_000_000L
    private fun store() = CsvBackupStore(tmp.root, now = { clock })
    private fun CsvBackupStore.texts() = backups().map { it.readText() }

    @Test
    fun rotatesUpToFiveDistinctGenerationsAndDeduplicatesRepeats() {
        val store = store()
        for (i in 1..7) {
            store.recordGeneration("v$i".toByteArray())
            store.recordGeneration("v$i".toByteArray()) // 重複は積まない
            clock += 10 * minute
        }
        assertEquals(listOf("v7", "v6", "v5", "v4", "v3"), store.texts())
    }

    /** 保存の間隔 × 続けた時間 × 起動し直しの総当たり。1 番は最新、5 番は十分に古い。 */
    @Test
    fun steadyEditingKeepsGenerationsSpreadOut() {
        for ((everySeconds, hours) in listOf(5 to 1, 60 to 1, 60 to 3, 240 to 1, 240 to 3)) for (restart in listOf(false, true)) {
            tmp.root.listFiles()?.forEach { it.deleteRecursively() }
            var store = store()
            var last = 0L
            repeat(hours * 3600 / everySeconds) {
                clock += everySeconds * 1000L
                last = clock
                if (restart) store = store()
                store.recordGeneration("$clock".toByteArray())
            }
            val label = "$everySeconds 秒ごと・$hours 時間・起動し直し $restart"
            val ages = store.texts().map { (last - it.toLong()) / minute }
            assertEquals(label, 5, ages.size)
            assertEquals(label, 0L, ages[0])
            assertTrue("$label: $ages", ages[4] in 30..55)
            assertTrue("$label: $ages", ages.drop(1).zipWithNext().all { (a, b) -> b - a >= 9 })
        }
    }

    @Test
    fun aReplacedDrawingIsKeptHoweverSoonTheNextSaveComes() {
        val store = store()
        val main = File(tmp.root, "privateTrilist.csv")
        for (i in 1..3) {
            main.writeText("図面$i")
            store.recordGeneration("図面$i".toByteArray())
            store.snapshotExisting(main)
            repeat(10) { clock += 1000; store.recordGeneration("図面${i + 1} の途中$it".toByteArray()) }
        }
        assertEquals(listOf("図面4 の途中9", "図面3", "図面2", "図面1"), store.texts())
    }

    @Test
    fun aClockSetBackDoesNotStopTheRotation() {
        val store = store()
        for (i in 1..2) { store.recordGeneration("v$i".toByteArray()) }
        clock -= 24 * 60 * minute
        store.recordGeneration("v3".toByteArray())
        assertEquals(listOf("v3", "v2", "v1"), store.texts())
    }

    @Test
    fun writeAtomicLeavesNoTmpAndReplacesExistingFile() {
        val store = CsvBackupStore(tmp.root)
        val target = File(tmp.root, "privateTrilist.csv")
        store.writeAtomic(target, "first".toByteArray())
        store.writeAtomic(target, "second".toByteArray())
        assertEquals("second", target.readText())
        assertFalse(File(tmp.root, "privateTrilist.csv.tmp").exists())
    }
}
