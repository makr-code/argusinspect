package de.dataport.argus.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBenchmarkPolicyTest {
    @Test
    fun `runtime health is separate from autonomous agent qualification`() {
        val result = validResult().copy(
            jsonValid = false,
            expectedToolValid = false,
            performanceOutputValid = false
        )

        assertTrue(AiBenchmarkPolicy.runtimeIsHealthy(result))
        assertFalse(AiBenchmarkPolicy.score(result).hardGatesPassed)
    }

    @Test
    fun `hard gates reject incomplete or invalid result`() {
        val score = AiBenchmarkPolicy.score(validResult().copy(jsonValid = false))

        assertFalse(score.hardGatesPassed)
        assertEquals(0.0, score.value, 0.0)
        assertFalse(score.gates.single { it.name == "JSON" }.passed)
    }

    @Test
    fun `ranking chooses latest passing run per model on same device and suite`() {
        val slow = validResult(model = "slow.litertlm", sha = "a".repeat(64), tps = 5.0)
        val fastOld = validResult(model = "fast.litertlm", sha = "b".repeat(64), tps = 20.0)
        val fastLatest = validResult(
            model = "fast.litertlm",
            sha = "b".repeat(64),
            tps = 30.0,
            completed = 20
        )
        val otherDevice = validResult(
            model = "other.litertlm",
            sha = "c".repeat(64),
            tps = 1_000.0
        ).copy(deviceId = "other")

        val ranking = AiBenchmarkPolicy.rank(
            listOf(fastOld, slow, otherDevice, fastLatest),
            "device",
            "suite"
        )

        assertEquals(listOf("fast.litertlm", "slow.litertlm"), ranking.rankedRuns.map {
            it.result.modelFileName
        })
        assertEquals(fastLatest, ranking.winner?.result)
    }

    @Test
    fun `no model runs produces no winner`() {
        val ranking = AiBenchmarkPolicy.rank(emptyList(), "device", "suite")

        assertTrue(ranking.rankedRuns.isEmpty())
        assertNull(ranking.winner)
    }

    @Test
    fun `failed latest run stays in matrix and does not become winner`() {
        val failed = validResult().copy(expectedToolValid = false, completedAtEpochMs = 20)
        val ranking = AiBenchmarkPolicy.rank(listOf(validResult(), failed), "device", "suite")

        assertFalse(ranking.winner != null)
        assertEquals(1, ranking.rankedRuns.size)
        assertFalse(ranking.rankedRuns.single().score.hardGatesPassed)
    }

    private fun validResult(
        model: String = "model.litertlm",
        sha: String = "f".repeat(64),
        tps: Double = 10.0,
        completed: Long = 10
    ) = AiBenchmarkResult(
        modelId = model,
        modelFileName = model,
        backend = "CPU",
        initMs = 100,
        timeToFirstTokenMs = 50,
        prefillTokenCount = 10,
        decodeTokenCount = 10,
        prefillTokensPerSecond = 100.0,
        decodeTokensPerSecond = tps,
        agenticProbe = AgenticProbeResult(true, "recordBenchmarkNote", 25, "{}"),
        completedAtEpochMs = completed,
        modelSha256 = sha,
        modelFileSizeBytes = 100,
        deviceId = "device",
        androidApi = 36,
        abi = "arm64-v8a",
        jsonValid = true,
        expectedToolValid = true,
        performanceOutputValid = true,
        suiteVersion = "suite"
    )
}
