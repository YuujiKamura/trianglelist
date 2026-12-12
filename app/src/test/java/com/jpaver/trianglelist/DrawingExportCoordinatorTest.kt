package com.jpaver.trianglelist

import com.jpaver.trianglelist.datamanager.DxfLayoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException

/**
 * 書き出しの段 (snapshot → createWriter → open → write → close) ごとに、
 * どの段で失敗するか × どの段でキャンセルされるか × 削除が失敗するか、の全組み合わせ。
 */
@RunWith(Parameterized::class)
class DrawingExportCoordinatorTest(
    private val failure: Failure,
    private val cancelAt: Stage?,
    private val cleanupFails: Boolean,
) {
    enum class Stage { SNAPSHOT, CREATE_WRITER, OPEN, WRITE, CLOSE }

    enum class Failure(val stage: Stage?) {
        NONE(null),
        SNAPSHOT_OOM(Stage.SNAPSHOT),
        CREATE_LAYOUT(Stage.CREATE_WRITER),
        CREATE_OOM(Stage.CREATE_WRITER),
        OPEN_NULL(Stage.OPEN),
        OPEN_THROWS(Stage.OPEN),
        WRITE_LAYOUT(Stage.WRITE),
        WRITE_OOM(Stage.WRITE),
        WRITE_PARTIAL(Stage.WRITE),
        CLOSE(Stage.CLOSE),
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}, cancelAt={1}, cleanupFails={2}")
        fun cases() = Failure.values().flatMap { failure ->
            (listOf<Stage?>(null) + Stage.values()).flatMap { cancelAt ->
                listOf(false, true).map { arrayOf<Any?>(failure, cancelAt, it) }
            }
        }
    }

    private fun reached(stage: Stage) = failure.stage == null || stage <= failure.stage

    @Test
    fun resultProgressAndCleanup() = runBlocking {
        val caller = Thread.currentThread()
        val events = mutableListOf<String>()
        val source = mutableListOf(1)
        lateinit var job: Job
        fun stage(s: Stage) {
            events += s.name
            if (s == cancelAt) job.cancel()
        }
        val stream = object : ByteArrayOutputStream() {
            override fun close() {
                stage(Stage.CLOSE)
                if (failure == Failure.CLOSE) throw IOException("close")
            }
        }
        var result: ExportResult? = null
        var thrown: Throwable? = null
        job = launch {
            try {
                result = DrawingExportCoordinator().export(
                    snapshot = {
                        assertSame(caller, Thread.currentThread())
                        stage(Stage.SNAPSHOT)
                        if (failure == Failure.SNAPSHOT_OOM) throw OutOfMemoryError()
                        source.toMutableList()
                    },
                    createWriter = { copy ->
                        assertNotSame(caller, Thread.currentThread())
                        stage(Stage.CREATE_WRITER)
                        when (failure) {
                            Failure.CREATE_LAYOUT -> throw DxfLayoutException("create")
                            Failure.CREATE_OOM -> throw OutOfMemoryError()
                            else -> copy.apply { add(2) }
                        }
                    },
                    open = {
                        assertNotSame(caller, Thread.currentThread())
                        stage(Stage.OPEN)
                        when (failure) {
                            Failure.OPEN_NULL -> null
                            Failure.OPEN_THROWS -> throw FileNotFoundException("open")
                            else -> stream
                        }
                    },
                    write = { writer, out ->
                        assertNotSame(caller, Thread.currentThread())
                        stage(Stage.WRITE)
                        assertEquals(listOf(1, 2), writer)
                        when (failure) {
                            Failure.WRITE_LAYOUT -> throw DxfLayoutException("layout")
                            Failure.WRITE_OOM -> throw OutOfMemoryError()
                            else -> out.write(1)
                        }
                        if (failure == Failure.WRITE_PARTIAL) throw IOException("partial")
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
            } catch (e: Throwable) {
                thrown = e
            }
        }
        job.join()

        assertEquals(listOf(1), source)

        // 走る段: snapshot でキャンセルか失敗したらそこで止まる。以降は失敗の段まで。
        // close は open が流れを返したときだけ走る。
        val expected = mutableListOf("start", Stage.SNAPSHOT.name)
        val stopsAtSnapshot = cancelAt == Stage.SNAPSHOT || failure == Failure.SNAPSHOT_OOM
        var opened = false
        if (!stopsAtSnapshot) {
            for (s in listOf(Stage.CREATE_WRITER, Stage.OPEN, Stage.WRITE)) {
                if (!reached(s)) break
                expected += s.name
                if (s == Stage.OPEN && failure.stage != Stage.OPEN) opened = true
            }
            if (opened) expected += Stage.CLOSE.name
        }
        val written = opened && failure.stage == null
        // 開いた保存先だけを、書き終えていないときに消す。上書き前の旧ファイルは開く前の失敗では消さない。
        if (opened && !written) expected += "delete"
        expected += "end"
        assertEquals(expected, events)

        // キャンセルは、その段が走ったときに失敗より先に頼む。
        val cancelled = cancelAt != null && cancelAt.name in expected
        if (cancelled) {
            assertTrue("キャンセルを再送出していない: result=$result thrown=$thrown", thrown is CancellationException)
            assertNull(result)
            return@runBlocking
        }
        assertNull("想定外の例外: $thrown", thrown)
        when (failure) {
            Failure.NONE -> {
                assertSame(ExportResult.Success, result)
                assertEquals(1, stream.size())
            }
            Failure.SNAPSHOT_OOM, Failure.CREATE_OOM, Failure.WRITE_OOM ->
                assertSame(ExportResult.OutOfMemory, result)
            else -> {
                val error = (result as ExportResult.Failed).cause
                when (failure) {
                    Failure.CREATE_LAYOUT, Failure.WRITE_LAYOUT -> assertTrue(error is DxfLayoutException)
                    Failure.OPEN_THROWS -> assertTrue(error is FileNotFoundException)
                    else -> assertTrue(error is IOException)
                }
                if (failure == Failure.WRITE_PARTIAL) assertEquals("partial", error.message)
                if (failure == Failure.CLOSE) assertEquals("close", error.message)
            }
        }
    }
}
