package de.dataport.argus.ai

data class AiBenchmarkGate(
    val name: String,
    val passed: Boolean,
    val detail: String
)

data class AiBenchmarkScore(
    val value: Double,
    val hardGatesPassed: Boolean,
    val gates: List<AiBenchmarkGate>
)

data class AiBenchmarkRankedResult(
    val result: AiBenchmarkResult,
    val score: AiBenchmarkScore
)

data class AiBenchmarkRanking(
    val deviceId: String,
    val suiteVersion: String,
    val rankedRuns: List<AiBenchmarkRankedResult>,
    val winner: AiBenchmarkRankedResult?
)

object AiBenchmarkPolicy {
    fun runtimeIsHealthy(result: AiBenchmarkResult): Boolean =
        ModelImportRepository.isValidSha256(result.modelSha256) &&
            result.modelFileSizeBytes > 0 &&
            result.initMs > 0 &&
            (result.timeToFirstTokenMs ?: -1) > 0 &&
            result.decodeTokensPerSecond > 0.0 &&
            result.decodeTokenCount > 0

    fun score(result: AiBenchmarkResult): AiBenchmarkScore {
        val gates = listOf(
            AiBenchmarkGate(
                "Modellprüfsumme",
                ModelImportRepository.isValidSha256(result.modelSha256),
                "Ein vertrauenswürdiger SHA-256-Wert ist erforderlich."
            ),
            AiBenchmarkGate(
                "Modellgröße",
                result.modelFileSizeBytes > 0,
                "Die Größe des importierten Modells muss bekannt sein."
            ),
            AiBenchmarkGate(
                "Initialisierung",
                result.initMs > 0,
                "Die Initialisierung muss abgeschlossen sein."
            ),
            AiBenchmarkGate(
                "TTFT",
                (result.timeToFirstTokenMs ?: -1) > 0,
                "Ein erstes Token muss gemessen worden sein."
            ),
            AiBenchmarkGate(
                "Decode",
                result.decodeTokensPerSecond > 0.0 && result.decodeTokenCount > 0,
                "Der Decode-Durchsatz muss positiv sein."
            ),
            AiBenchmarkGate(
                "Leistungsausgabe",
                result.performanceOutputValid,
                "Die feste Leistungsantwort muss exakt 1 2 3 4 5 lauten."
            ),
            AiBenchmarkGate(
                "JSON",
                result.jsonValid,
                "Der Tool-Test muss gültiges, erwartetes JSON liefern."
            ),
            AiBenchmarkGate(
                "Tool",
                result.expectedToolValid,
                "Das erwartete Tool recordBenchmarkNote muss gültig ausgewählt werden."
            )
        )
        val passed = gates.all { it.passed }
        val ttft = result.timeToFirstTokenMs
        val value = if (!passed || ttft == null) {
            0.0
        } else {
            val decode = 50.0 * result.decodeTokensPerSecond / (result.decodeTokensPerSecond + 10.0)
            val initialization = 20.0 * 1_000.0 / (result.initMs + 1_000.0)
            val latency = 30.0 * 1_000.0 / (ttft + 1_000.0)
            (decode + initialization + latency).coerceIn(0.0, 100.0)
        }
        return AiBenchmarkScore(value, passed, gates)
    }

    fun rank(
        history: List<AiBenchmarkResult>,
        currentDeviceId: String,
        suiteVersion: String
    ): AiBenchmarkRanking {
        if (currentDeviceId.isBlank() || suiteVersion.isBlank()) {
            return AiBenchmarkRanking(currentDeviceId, suiteVersion, emptyList(), null)
        }
        val latestByModel = history
            .asSequence()
            .filter { it.deviceId == currentDeviceId && it.suiteVersion == suiteVersion }
            .sortedByDescending { it.completedAtEpochMs }
            .distinctBy { it.modelSha256.ifBlank { it.modelFileName } }
            .map { AiBenchmarkRankedResult(it, score(it)) }
            .toList()
            .sortedWith(
                compareByDescending<AiBenchmarkRankedResult> { it.score.hardGatesPassed }
                    .thenByDescending { it.score.value }
                    .thenBy { it.result.modelFileName }
            )
        val passing = latestByModel.filter { it.score.hardGatesPassed }
        val winner = passing.firstOrNull()?.takeIf { first ->
            passing.drop(1).none { it.score.value == first.score.value }
        }
        return AiBenchmarkRanking(
            deviceId = currentDeviceId,
            suiteVersion = suiteVersion,
            rankedRuns = latestByModel,
            winner = winner
        )
    }
}
