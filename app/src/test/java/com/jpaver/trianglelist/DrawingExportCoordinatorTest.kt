package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.DxfLayoutException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.ByteArrayOutputStream
import java.io.IOException

@RunWith(Parameterized::class)
class DrawingExportCoordinatorTest(private val failure: Failure, private val cleanupFails: Boolean) {
    enum class Failure { NONE, SNAPSHOT_OOM, LAYOUT, OOM, NULL_STREAM, PARTIAL, CLOSE }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}, cleanupFails={1}")
        fun cases() = Failure.values().flatMap { failure ->
            listOf(false, true).map { arrayOf<Any>(failure, it) }
        }
    }

    @Test
    fun resultProgressAndCleanup() = runBlocking {
        val caller = Thread.currentThread()
        val events = mutableListOf<String>()
        val source = mutableListOf(1)
        val stream = object : ByteArrayOutputStream() {
            override fun close() {
                events += "close"
                if (failure == Failure.CLOSE) throw IOException("close")
            }
        }
        val result = DrawingExportCoordinator().export(
            snapshot = {
                assertSame(caller, Thread.currentThread())
                if (failure == Failure.SNAPSHOT_OOM) throw OutOfMemoryError()
                source.toMutableList()
            },
            createWriter = { copy ->
                assertNotSame(caller, Thread.currentThread())
                copy.apply { add(2) }
            },
            open = {
                assertNotSame(caller, Thread.currentThread())
                if (failure == Failure.NULL_STREAM) null else stream
            },
            write = { writer, out ->
                assertNotSame(caller, Thread.currentThread())
                assertEquals(listOf(1, 2), writer)
                when (failure) {
                    Failure.LAYOUT -> throw DxfLayoutException("layout")
                    Failure.OOM -> throw OutOfMemoryError()
                    else -> out.write(1)
                }
                if (failure == Failure.PARTIAL) throw IOException("partial")
            },
            deleteOnFailure = {
                assertNotSame(caller, Thread.currentThread())
                events += "delete"
                if (cleanupFails) throw SecurityException("cleanup")
            },
            progress = {
                assertSame(caller, Thread.currentThread())
                events += if (it) "start" else "end"
            },
        )
        assertEquals(listOf(1), source)
        val expected = mutableListOf("start")
        if (failure !in listOf(Failure.SNAPSHOT_OOM, Failure.NULL_STREAM)) expected += "close"
        if (failure != Failure.NONE) expected += "delete"
        expected += "end"
        assertEquals(expected, events)
        when (failure) {
            Failure.NONE -> {
                assertSame(ExportResult.Success, result)
                assertEquals(1, stream.size())
            }
            Failure.OOM, Failure.SNAPSHOT_OOM -> assertSame(ExportResult.OutOfMemory, result)
            else -> {
                val error = (result as ExportResult.Failed).cause
                if (failure == Failure.LAYOUT) assertTrue(error is DxfLayoutException)
                else assertTrue(error is IOException)
                if (failure == Failure.PARTIAL) assertEquals("partial", error.message)
                if (failure == Failure.CLOSE) assertEquals("close", error.message)
            }
        }
    }
}
