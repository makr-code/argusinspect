package de.dataport.argus.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.BuildConfig
import java.io.File
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val LITERT_BENCHMARK_SUITE_VERSION = "litert-phase0-2"

interface AiBenchmarkRunner {
    suspend fun benchmark(model: AiModelDescriptor): AiBenchmarkResult
}

@Singleton
class LiteRtBenchmarkService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val capabilityService: AiCapabilityService
) : AiBenchmarkRunner {
    private val mutex = Mutex()
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)

    override suspend fun benchmark(model: AiModelDescriptor): AiBenchmarkResult = mutex.withLock {
        withContext(dispatcher) {
            val capability = capabilityService.availability(model.id)
            check(capability is AiRuntimeAvailability.Available) {
                if (capability is AiRuntimeAvailability.Unsupported) capability.detail
                else "Der KI-Benchmark ist auf diesem Gerät nicht verfügbar."
            }
            withTimeout(BENCHMARK_TIMEOUT_MS) {
                runBenchmark(capability)
            }
        }
    }

    private suspend fun runBenchmark(
        capability: AiRuntimeAvailability.Available
    ): AiBenchmarkResult {
        val model = capability.model
        val modelSha256 = model.trustedSha256
        check(!modelSha256.isNullOrBlank()) {
            "Das Modell besitzt keine vertrauenswürdige Import-SHA-256-Datei."
        }
        val cache = File(context.cacheDir, "litertlm-benchmark").apply { mkdirs() }
        var engine: Engine? = null
        return try {
            val startInit = System.nanoTime()
            engine = Engine(
                EngineConfig(
                    modelPath = model.path,
                    backend = Backend.CPU(threadCount = liteRtCpuThreadCount()),
                    cacheDir = cache.absolutePath
                )
            )
            runCatching { engine.initialize() }.getOrElse { failure ->
                throw IllegalStateException(
                    "LiteRT-LM konnte das Modell nicht initialisieren: " +
                        (failure.message ?: failure.javaClass.simpleName),
                    failure
                )
            }
            val initMs = (System.nanoTime() - startInit) / 1_000_000

            val performanceConversation = engine.createConversation(
                ConversationConfig(maxOutputToken = PERFORMANCE_TOKEN_LIMIT)
            )
            val performance = try {
                sendSafely(
                    performanceConversation,
                    "Count from one to five. Reply with digits and spaces only."
                )
            } finally {
                performanceConversation.close()
            }

            val agentStart = System.nanoTime()
            val agenticConversation = engine.createConversation(
                ConversationConfig(
                    tools = listOf(tool(BenchmarkToolSet())),
                    automaticToolCalling = false,
                    maxOutputToken = AGENTIC_TOKEN_LIMIT,
                    enableResponseFormat = true
                )
            )
            val agenticResponse = try {
                sendSafely(
                    agenticConversation,
                    "For a harmless benchmark, select the tool that records a note. " +
                        "Do not claim that anything was executed. If no tool can be selected, " +
                        "return a JSON object with one string field named tool."
                )
            } finally {
                agenticConversation.close()
            }
            val agentElapsedMs = (System.nanoTime() - agentStart) / 1_000_000
            val responseText = agenticResponse.toText()
            val probe = evaluateAgenticProbe(
                responseText,
                agenticResponse.message.toolCalls.map { it.name }
            )

            AiBenchmarkResult(
                modelId = model.id,
                modelFileName = model.fileName,
                backend = "CPU",
                initMs = initMs,
                timeToFirstTokenMs = performance.firstTokenMs,
                prefillTokenCount = approximateTokenCount(
                    "Count from one to five. Reply with digits and spaces only."
                ),
                decodeTokenCount = approximateTokenCount(performance.toText()),
                prefillTokensPerSecond = tokensPerSecond(
                    approximateTokenCount("Count from one to five. Reply with digits and spaces only."),
                    performance.firstTokenMs
                ),
                decodeTokensPerSecond = tokensPerSecond(
                    approximateTokenCount(performance.toText()),
                    (performance.elapsedMs - (performance.firstTokenMs ?: performance.elapsedMs))
                ),
                agenticProbe = AgenticProbeResult(
                    structuredJson = probe.structuredJson,
                    selectedTool = probe.selectedTool,
                    elapsedMs = agentElapsedMs,
                    outputPreview = responseText.take(256)
                ),
                completedAtEpochMs = System.currentTimeMillis(),
                modelSha256 = modelSha256,
                modelFileSizeBytes = model.byteSize,
                appVersion = BuildConfig.VERSION_NAME,
                deviceId = AiBenchmarkDevice.currentId(capability.abi),
                deviceDescription = "${Build.MANUFACTURER} ${Build.MODEL}",
                androidApi = Build.VERSION.SDK_INT,
                abi = capability.abi,
                ramHeadroomBytes = capability.freeMemoryBytes,
                runtime = capability.runtime,
                jsonValid = probe.structuredJson,
                expectedToolValid = probe.selectedTool == EXPECTED_TOOL,
                performanceOutputValid = performance.toText().trim() == "1 2 3 4 5",
                performanceOutputPreview = performance.toText().take(256),
                timestamp = Instant.ofEpochMilli(System.currentTimeMillis()).toString(),
                suiteVersion = LITERT_BENCHMARK_SUITE_VERSION
            )
        } finally {
            engine?.let { runCatching { it.close() } }
            runCatching { cache.deleteRecursively() }
        }
    }

    private suspend fun sendSafely(conversation: Conversation, prompt: String): Exchange =
        suspendCancellableCoroutine<Exchange> { continuation ->
            val parts = StringBuilder()
            val started = System.nanoTime()
            var firstTokenMs: Long? = null
            var completedMessage: Message? = null
            val callbackLock = Any()

            continuation.invokeOnCancellation {
                runCatching { conversation.cancelProcess() }
            }
            conversation.sendMessageAsync(
                prompt,
                object : MessageCallback {
                    override fun onMessage(message: Message) {
                        val emitted = message.argusText()
                        if (emitted.isNotEmpty()) {
                            synchronized(callbackLock) {
                                if (firstTokenMs == null) {
                                    firstTokenMs = (System.nanoTime() - started) / 1_000_000
                                }
                                parts.append(emitted)
                                completedMessage = message
                            }
                        } else if (message.toolCalls.isNotEmpty()) {
                            synchronized(callbackLock) {
                                completedMessage = message
                            }
                        }
                    }

                    override fun onDone() {
                        if (!continuation.isActive) return
                        val elapsedMs = (System.nanoTime() - started) / 1_000_000
                        val exchange = synchronized(callbackLock) {
                            Exchange(
                                completedMessage ?: Message.model(""),
                                parts.toString(),
                                firstTokenMs,
                                elapsedMs
                            )
                        }
                        continuation.resume(exchange)
                    }

                    override fun onError(throwable: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(throwable)
                    }
                }
            )
        }

    private fun Exchange.toText(): String =
        text.ifBlank { message.argusText() }

    private fun approximateTokenCount(value: String): Int =
        (value.length.coerceAtLeast(1) + 3) / 4

    private fun tokensPerSecond(tokenCount: Int, elapsedMs: Long?): Double {
        if (elapsedMs == null || elapsedMs <= 0L || tokenCount <= 0) return 0.0
        return tokenCount * 1000.0 / elapsedMs
    }

    private data class Exchange(
        val message: Message,
        val text: String,
        val firstTokenMs: Long?,
        val elapsedMs: Long
    )

    private companion object {
        const val PERFORMANCE_TOKEN_LIMIT = 64
        const val AGENTIC_TOKEN_LIMIT = 96
        const val BENCHMARK_TIMEOUT_MS = 5 * 60_000L
        internal const val EXPECTED_TOOL = "recordBenchmarkNote"
    }
}

class BenchmarkToolSet : ToolSet {
    @Tool(description = "Records a harmless benchmark note without accessing app data.")
    fun recordBenchmarkNote(
        @ToolParam(description = "A short synthetic note supplied by the benchmark.") note: String
    ): String = note

    @Tool(description = "Inspects a synthetic benchmark timer without accessing app data.")
    fun inspectSyntheticTimer(
        @ToolParam(description = "The synthetic timer name.") timer: String
    ): String = timer
}

object AiBenchmarkDevice {
    fun currentId(abi: String): String =
        "${Build.FINGERPRINT}|$abi"

    fun description(): String = "${Build.MANUFACTURER} ${Build.MODEL}"
}

internal data class AgenticProbeEvaluation(
    val structuredJson: Boolean,
    val selectedTool: String?
)

internal fun evaluateAgenticProbe(
    responseText: String,
    directToolNames: List<String> = emptyList()
): AgenticProbeEvaluation {
    val json = runCatching {
        Json.parseToJsonElement(responseText.trim()) as? JsonObject
    }.getOrNull()
    val jsonTool = json?.let(::validatedProbeTool)
    val directTool = directToolNames.firstOrNull { it in BENCHMARK_TOOL_NAMES }
    return AgenticProbeEvaluation(
        structuredJson = jsonTool != null,
        selectedTool = directTool ?: jsonTool
    )
}

private fun validatedProbeTool(json: JsonObject): String? {
    val toolPrimitive = json["tool"] as? JsonPrimitive ?: return null
    if (!toolPrimitive.isString) return null
    val tool = toolPrimitive.content
    if (tool !in BENCHMARK_TOOL_NAMES) return null
    val exactKeys = when (tool) {
        "recordBenchmarkNote" -> setOf("tool", "note")
        "inspectSyntheticTimer" -> setOf("tool", "timer")
        else -> return null
    }
    if (json.keys == exactKeys) {
        val argument = json[exactKeys.first { it != "tool" }] as? JsonPrimitive ?: return null
        if (argument.isString && argument.content.isNotBlank()) return tool
        return null
    }
    return if (json.keys == setOf("tool")) tool else null
}

private val BENCHMARK_TOOL_NAMES =
    setOf("recordBenchmarkNote", "inspectSyntheticTimer")
