package de.dataport.argus.ai

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AiBenchmarkHistoryRepositoryTest {
    private val root = File("build/ai-benchmark-history-tests").apply {
        deleteRecursively()
        mkdirs()
    }

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun `history persists JSONL and remains bounded`() {
        val store = BenchmarkHistoryJsonlStore(root)
        repeat(BenchmarkHistoryJsonlStore.MAX_ENTRIES + 5) { index ->
            store.append(result(index.toLong()))
        }

        val entries = store.load()

        assertEquals(BenchmarkHistoryJsonlStore.MAX_ENTRIES, entries.size)
        assertEquals(5L, entries.first().completedAtEpochMs)
        assertTrue(store.exportJson().lineSequence().count { it.isNotBlank() } <=
            BenchmarkHistoryJsonlStore.MAX_ENTRIES)
        assertTrue(store.exportJson().toByteArray().size <= BenchmarkHistoryJsonlStore.MAX_BYTES)
    }

    @Test
    fun `clear removes private history`() {
        val store = BenchmarkHistoryJsonlStore(root)
        store.append(result(1))

        store.clear()

        assertTrue(store.load().isEmpty())
    }

    private fun result(timestamp: Long) = AiBenchmarkResult(
        modelId = "model.litertlm",
        modelFileName = "model.litertlm",
        backend = "CPU",
        initMs = 100,
        timeToFirstTokenMs = 50,
        prefillTokenCount = 10,
        decodeTokenCount = 10,
        prefillTokensPerSecond = 100.0,
        decodeTokensPerSecond = 10.0,
        agenticProbe = AgenticProbeResult(true, "recordBenchmarkNote", 25, "{}"),
        completedAtEpochMs = timestamp,
        modelSha256 = "a".repeat(64),
        modelFileSizeBytes = 1,
        deviceId = "device",
        performanceOutputValid = true,
        suiteVersion = "suite"
    )
}
