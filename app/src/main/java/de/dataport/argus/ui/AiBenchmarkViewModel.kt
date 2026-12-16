package de.dataport.argus.ui

import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dataport.argus.ai.AiBenchmarkResult
import de.dataport.argus.ai.AiBenchmarkDevice
import de.dataport.argus.ai.AiBenchmarkHistoryRepository
import de.dataport.argus.ai.AiBenchmarkPolicy
import de.dataport.argus.ai.AiBenchmarkRanking
import de.dataport.argus.ai.AiBenchmarkRunner
import de.dataport.argus.ai.AiCapabilityService
import de.dataport.argus.ai.AiModelCatalog
import de.dataport.argus.ai.AiModelDescriptor
import de.dataport.argus.ai.AiRuntimeAvailability
import de.dataport.argus.ai.LITERT_BENCHMARK_SUITE_VERSION
import de.dataport.argus.ai.ModelImportRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AiBenchmarkUiState(
    val models: List<AiModelDescriptor> = emptyList(),
    val selectedModelId: String? = null,
    val availability: AiRuntimeAvailability? = null,
    val importing: Boolean = false,
    val importedBytes: Long = 0,
    val expectedBytes: Long = 0,
    val expectedSha256: String = "",
    val running: Boolean = false,
    val result: AiBenchmarkResult? = null,
    val history: List<AiBenchmarkResult> = emptyList(),
    val ranking: AiBenchmarkRanking? = null,
    val error: String? = null
)

internal sealed interface AiBenchmarkEvent {
    data class ModelsLoaded(
        val models: List<AiModelDescriptor>,
        val selectedModelId: String?
    ) : AiBenchmarkEvent

    data class AvailabilityUpdated(val availability: AiRuntimeAvailability) : AiBenchmarkEvent
    data class ImportProgress(val copied: Long, val expected: Long) : AiBenchmarkEvent
    data class BenchmarkStarted(val running: Boolean) : AiBenchmarkEvent
    data class BenchmarkCompleted(val result: AiBenchmarkResult) : AiBenchmarkEvent
    data class HistoryLoaded(
        val history: List<AiBenchmarkResult>,
        val ranking: AiBenchmarkRanking
    ) : AiBenchmarkEvent
    data class Failed(val message: String?) : AiBenchmarkEvent
}

internal fun AiBenchmarkUiState.reduce(event: AiBenchmarkEvent): AiBenchmarkUiState =
    when (event) {
        is AiBenchmarkEvent.ModelsLoaded -> copy(
            models = event.models,
            selectedModelId = event.selectedModelId,
            result = null,
            error = null
        )
        is AiBenchmarkEvent.AvailabilityUpdated -> copy(availability = event.availability)
        is AiBenchmarkEvent.ImportProgress -> copy(
            importing = true,
            importedBytes = event.copied,
            expectedBytes = event.expected
        )
        is AiBenchmarkEvent.BenchmarkStarted -> copy(
            running = event.running,
            result = if (event.running) null else result,
            error = null
        )
        is AiBenchmarkEvent.BenchmarkCompleted -> copy(running = false, result = event.result)
        is AiBenchmarkEvent.HistoryLoaded -> copy(
            history = event.history,
            ranking = event.ranking
        )
        is AiBenchmarkEvent.Failed -> copy(
            importing = false,
            running = false,
            error = event.message
        )
    }

@HiltViewModel
class AiBenchmarkViewModel @Inject constructor(
    private val modelCatalog: AiModelCatalog,
    private val capabilityService: AiCapabilityService,
    private val importRepository: ModelImportRepository,
    private val benchmarkRunner: AiBenchmarkRunner,
    private val historyRepository: AiBenchmarkHistoryRepository
) : ViewModel() {
    private val mutableState = MutableStateFlow(AiBenchmarkUiState())
    val state = mutableState.asStateFlow()
    private var benchmarkJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val models = modelCatalog.listModels()
            val selected = mutableState.value.selectedModelId
                ?.takeIf { id -> models.any { it.id == id } }
                ?: models.firstOrNull()?.id
            send(AiBenchmarkEvent.ModelsLoaded(models, selected))
            val availability = capabilityService.availability(selected)
            send(AiBenchmarkEvent.AvailabilityUpdated(availability))
            loadHistory()
        }
    }

    fun selectModel(modelId: String) {
        if (mutableState.value.running || mutableState.value.importing) return
        mutableState.update { it.copy(selectedModelId = modelId, result = null, error = null) }
        send(AiBenchmarkEvent.AvailabilityUpdated(capabilityService.availability(modelId)))
    }

    fun importModel(uri: Uri) {
        if (mutableState.value.importing || mutableState.value.running) return
        val expectedSha256 = mutableState.value.expectedSha256
        if (!ModelImportRepository.isValidSha256(expectedSha256)) {
            send(AiBenchmarkEvent.Failed(
                "Die erwartete SHA-256-Prüfsumme muss aus 64 Hexadezimalzeichen bestehen."
            ))
            return
        }
        viewModelScope.launch {
            send(AiBenchmarkEvent.ImportProgress(0, 0))
            runCatching {
                importRepository.importModel(uri, expectedSha256) { copied, expected ->
                    send(AiBenchmarkEvent.ImportProgress(copied, expected))
                }
            }.onSuccess { imported ->
                mutableState.update { it.copy(importing = false) }
                selectModel(imported.descriptor.id)
                refresh()
            }.onFailure { failure ->
                send(AiBenchmarkEvent.Failed(failure.message ?: "Modellimport fehlgeschlagen."))
            }
        }
    }

    fun updateExpectedSha256(value: String) {
        mutableState.update { it.copy(expectedSha256 = value, error = null) }
    }

    fun runBenchmark() {
        if (mutableState.value.running || mutableState.value.importing) return
        val model = mutableState.value.models.firstOrNull {
            it.id == mutableState.value.selectedModelId
        } ?: return
        benchmarkJob = viewModelScope.launch {
            send(AiBenchmarkEvent.BenchmarkStarted(true))
            runCatching { benchmarkRunner.benchmark(model) }
                .onSuccess { result ->
                    val historyFailure = runCatching { historyRepository.append(result) }.exceptionOrNull()
                    send(AiBenchmarkEvent.BenchmarkCompleted(result))
                    loadHistory()
                    if (historyFailure != null) {
                        send(AiBenchmarkEvent.Failed(
                            "Das Benchmark-Ergebnis konnte nicht gespeichert werden: " +
                                (historyFailure.message ?: "Unbekannter Fehler.")
                        ))
                    }
                }
                .onFailure { failure ->
                    if (failure !is CancellationException) {
                        send(AiBenchmarkEvent.Failed(failure.message ?: "Benchmark fehlgeschlagen."))
                    } else {
                        send(AiBenchmarkEvent.BenchmarkStarted(false))
                    }
                }
        }
    }

    fun cancelBenchmark() {
        benchmarkJob?.cancel()
    }

    fun deleteSelectedModel() {
        val modelId = mutableState.value.selectedModelId ?: return
        if (mutableState.value.running || mutableState.value.importing) return
        viewModelScope.launch {
            runCatching { importRepository.deleteModel(modelId) }
                .onSuccess {
                    mutableState.update { it.copy(selectedModelId = null) }
                    refresh()
                }
                .onFailure { send(AiBenchmarkEvent.Failed(it.message ?: "Löschen fehlgeschlagen.")) }
        }
    }

    fun clearHistory() {
        if (mutableState.value.running) return
        viewModelScope.launch {
            runCatching { historyRepository.clear() }
                .onSuccess { loadHistory() }
                .onFailure { send(AiBenchmarkEvent.Failed(it.message ?: "Verlauf löschen fehlgeschlagen.")) }
        }
    }

    fun exportHistory(uri: Uri) {
        viewModelScope.launch {
            runCatching { historyRepository.export(uri) }
                .onFailure { send(AiBenchmarkEvent.Failed(it.message ?: "Export fehlgeschlagen.")) }
        }
    }

    private suspend fun loadHistory() {
        val history = historyRepository.load()
        val availability = mutableState.value.availability
        val abi = (availability as? AiRuntimeAvailability.Available)?.abi
            ?: Build.SUPPORTED_ABIS.firstOrNull { it in AiCapabilityService.SUPPORTED_ABIS }
            .orEmpty()
        val ranking = AiBenchmarkPolicy.rank(
            history,
            AiBenchmarkDevice.currentId(abi),
            LITERT_BENCHMARK_SUITE_VERSION
        )
        send(AiBenchmarkEvent.HistoryLoaded(history, ranking))
    }

    private fun send(event: AiBenchmarkEvent) {
        mutableState.update { it.reduce(event) }
    }
}
