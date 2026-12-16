package de.dataport.argus.ui

import de.dataport.argus.ai.AgenticProbeResult
import de.dataport.argus.ai.AiBenchmarkResult
import de.dataport.argus.ai.AiBenchmarkRunner
import de.dataport.argus.ai.AiModelDescriptor
import de.dataport.argus.ai.AiRuntimeAvailability
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBenchmarkStateTest {
    @Test
    fun `benchmark state completes from fake runner result`() = runBlocking {
        val result = benchmarkResult()
        val runner = FakeBenchmarkRunner(result)
        val model = resultModel()

        val started = AiBenchmarkUiState().reduce(AiBenchmarkEvent.BenchmarkStarted(true))
        val completed = started.reduce(
            AiBenchmarkEvent.BenchmarkCompleted(runner.benchmark(model))
        )

        assertFalse(completed.running)
        assertEquals(result, completed.result)
        assertEquals(model.id, runner.receivedModelId)
    }

    @Test
    fun `no model availability is represented as unsupported state`() {
        val unsupported = AiRuntimeAvailability.Unsupported(
            de.dataport.argus.ai.AiUnsupportedReason.MODEL_NOT_INSTALLED,
            "no local model"
        )

        val state = AiBenchmarkUiState().reduce(
            AiBenchmarkEvent.AvailabilityUpdated(unsupported)
        )

        assertEquals(unsupported, state.availability)
        assertTrue(state.models.isEmpty())
    }

    @Test
    fun `failure clears transient operations and preserves error`() {
        val state = AiBenchmarkUiState(importing = true, running = true).reduce(
            AiBenchmarkEvent.Failed("failed")
        )

        assertFalse(state.importing)
        assertFalse(state.running)
        assertEquals("failed", state.error)
    }

    private class FakeBenchmarkRunner(
        private val result: AiBenchmarkResult
    ) : AiBenchmarkRunner {
        var receivedModelId: String? = null

        override suspend fun benchmark(model: AiModelDescriptor): AiBenchmarkResult {
            receivedModelId = model.id
            return result
        }
    }

    private fun resultModel() = AiModelDescriptor(
        id = "test.litertlm",
        displayName = "test",
        path = "private/test.litertlm",
        fileName = "test.litertlm",
        byteSize = 42,
        source = "test"
    )

    private fun benchmarkResult() = AiBenchmarkResult(
        modelId = "test.litertlm",
        modelFileName = "test.litertlm",
        backend = "CPU",
        initMs = 10,
        timeToFirstTokenMs = 20,
        prefillTokenCount = 10,
        decodeTokenCount = 8,
        prefillTokensPerSecond = 500.0,
        decodeTokensPerSecond = 200.0,
        agenticProbe = AgenticProbeResult(
            structuredJson = true,
            selectedTool = "recordBenchmarkNote",
            elapsedMs = 50,
            outputPreview = "{\"tool\":\"recordBenchmarkNote\"}"
        ),
        completedAtEpochMs = 123
    )
}

