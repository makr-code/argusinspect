package de.dataport.argus.ai

data class AiModelDescriptor(
    val id: String,
    val displayName: String,
    val path: String,
    val fileName: String,
    val byteSize: Long,
    val runtime: String = "litertlm",
    val source: String
)

enum class AiUnsupportedReason {
    ABI_NOT_SUPPORTED,
    MODEL_NOT_INSTALLED,
    MODEL_TOO_LARGE,
    MODEL_NOT_READABLE
}

sealed interface AiRuntimeAvailability {
    data class Available(
        val deviceTier: String,
        val runtime: String,
        val abi: String,
        val model: AiModelDescriptor,
        val freeMemoryBytes: Long,
        val warnings: List<String>
    ) : AiRuntimeAvailability

    data class Unsupported(
        val reason: AiUnsupportedReason,
        val detail: String
    ) : AiRuntimeAvailability
}

data class AgenticProbeResult(
    val structuredJson: Boolean,
    val selectedTool: String?,
    val elapsedMs: Long,
    val outputPreview: String
)

data class AiBenchmarkResult(
    val modelId: String,
    val modelFileName: String,
    val backend: String,
    val initMs: Long,
    val timeToFirstTokenMs: Long?,
    val prefillTokenCount: Int,
    val decodeTokenCount: Int,
    val prefillTokensPerSecond: Double,
    val decodeTokensPerSecond: Double,
    val agenticProbe: AgenticProbeResult,
    val completedAtEpochMs: Long
)

