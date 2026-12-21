package com.jpaver.trianglelist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CsvBackupStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun rotatesUpToFiveDistinctGenerationsAndDeduplicatesRepeats() {
        val store = CsvBackupStore(tmp.root, maxGenerations = 5)
        for (i in 1..7) {
            store.recordGeneration("v$i".toByteArray())
            store.recordGeneration("v$i".toByteArray()) // 重複は積まない
        }
        val backups = store.backups()
        assertEquals(5, backups.size)
        assertEquals(listOf("v7", "v6", "v5", "v4", "v3"), backups.map { it.readText() })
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
