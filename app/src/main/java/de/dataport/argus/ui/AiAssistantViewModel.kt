package de.dataport.argus.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dataport.argus.ai.AiAnswer
import de.dataport.argus.ai.AiAssistantRequest
import de.dataport.argus.ai.AiAssistantRunner
import de.dataport.argus.ai.AiCapabilityService
import de.dataport.argus.ai.AiModelCatalog
import de.dataport.argus.ai.AiModelDescriptor
import de.dataport.argus.ai.AiRuntimeAvailability
import de.dataport.argus.ai.retrieval.ActiveQuestionContext
import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.ai.SkillPolicy
import de.dataport.argus.ai.GlobalSkillRepository
import de.dataport.argus.ai.AiAssistantModelPreference
import de.dataport.argus.ai.selectAssistantModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AiAssistantUiState(
    val packageId: String? = null,
    val packageTitle: String? = null,
    val models: List<AiModelDescriptor> = emptyList(),
    val selectedModelId: String? = null,
    val availability: AiRuntimeAvailability? = null,
    val query: String = "",
    val selectedSkill: SkillDefinition = SkillPolicy.READ_ONLY_FALLBACK,
    val running: Boolean = false,
    val answer: AiAnswer? = null,
    val error: String? = null,
    val messages: List<AiAssistantChatMessage> = emptyList()
)

data class AiAssistantChatMessage(
    val id: String = java.util.UUID.randomUUID().toString(),
    val query: String? = null,
    val answer: AiAnswer? = null
)

@HiltViewModel
class AiAssistantViewModel @Inject constructor(
    private val modelCatalog: AiModelCatalog,
    private val capabilityService: AiCapabilityService,
    private val assistant: AiAssistantRunner,
    private val globalSkills: GlobalSkillRepository,
    private val modelPreference: AiAssistantModelPreference
) : ViewModel() {
    private val mutableState = MutableStateFlow(AiAssistantUiState())
    val state = mutableState.asStateFlow()
    private var packageData: ChecklistPackage? = null
    private var inspectionContext: AiInspectionContext? = null
    private var activeQuestion: ActiveQuestionContext? = null
    private var answerJob: Job? = null
    private var scopeGeneration = 0L

    init {
        refreshModels()
    }

    fun setScope(
        packageData: ChecklistPackage?,
        inspectionContext: AiInspectionContext?,
        activeQuestion: ActiveQuestionContext? = null
    ) {
        if (this.packageData == packageData &&
            this.inspectionContext == inspectionContext &&
            this.activeQuestion == activeQuestion
        ) {
            return
        }
        val scopeChanged = this.packageData?.packageId != packageData?.packageId ||
            this.packageData?.packageVersion != packageData?.packageVersion ||
            this.inspectionContext?.inspectionId != inspectionContext?.inspectionId
        this.packageData = packageData
        this.inspectionContext = inspectionContext
        this.activeQuestion = activeQuestion
        if (!scopeChanged) return
        scopeGeneration++
        answerJob?.cancel()
        answerJob = null
        mutableState.update {
            it.copy(
                packageId = packageData?.packageId,
                packageTitle = packageData?.title,
                selectedSkill = selectSkill(packageData?.skills.orEmpty(), it.query),
                answer = null,
                error = null,
                messages = emptyList(),
                running = false
            )
        }
    }

    fun refreshModels() {
        viewModelScope.launch {
            val models = withContext(Dispatchers.IO) { modelCatalog.listModels() }
            val preferred = modelPreference.preferredModelId()
                ?.takeIf { id -> models.any { it.id == id } }
            val selected = selectAssistantModel(
                mutableState.value.selectedModelId,
                preferred,
                models
            )
            mutableState.update {
                it.copy(models = models, selectedModelId = selected, answer = null, error = null)
            }
            updateAvailabilityAsync(selected)
        }
    }

    fun selectModel(id: String) {
        if (mutableState.value.running) return
        mutableState.update { it.copy(selectedModelId = id, answer = null, error = null) }
        updateAvailabilityAsync(id)
    }

    fun updateQuery(query: String) {
        mutableState.update {
            it.copy(
                query = query,
                selectedSkill = selectSkill(packageData?.skills.orEmpty(), query),
                error = null
            )
        }
    }

    fun ask() {
        val current = mutableState.value
        if (current.running || current.query.trim().isEmpty()) return
        val model = current.models.firstOrNull { it.id == current.selectedModelId }
        val pkg = packageData
        val context = inspectionContext
        if (current.selectedSkill.id == SkillPolicy.READ_ONLY_FALLBACK.id) {
            mutableState.update {
                it.copy(error = "Globale Skill-Regeln konnten nicht geladen werden. Keine KI-Antwort erzeugt.")
            }
            return
        }
        if (model == null || pkg == null || context == null) {
            mutableState.update {
                it.copy(
                    error = if (model == null) {
                        "Kein lokales Modell vorhanden. Es wird keine KI-Antwort erzeugt."
                    } else {
                        "Bitte zuerst eine Kontrolle und deren Paket auswählen."
                    }
                )
            }
            return
        }
        val generation = ++scopeGeneration
        answerJob = viewModelScope.launch {
            mutableState.update {
                it.copy(
                    running = true,
                    answer = null,
                    error = null,
                    messages = it.messages + AiAssistantChatMessage(query = current.query.trim())
                )
            }
            runCatching {
                assistant.answer(
                    AiAssistantRequest(
                        current.query.trim(),
                        pkg,
                        context,
                        activeQuestion,
                        model,
                        selectSkill(pkg.skills, current.query)
                    )
                )
            }.onSuccess { answer ->
                if (generation == scopeGeneration) {
                    if (!answer.abstained) modelPreference.recordGroundedAnswer(model)
                    mutableState.update {
                        it.copy(
                            running = false,
                            answer = answer,
                            messages = it.messages + AiAssistantChatMessage(answer = answer)
                        )
                    }
                }
            }.onFailure { failure ->
                if (generation != scopeGeneration) return@onFailure
                if (failure !is CancellationException) {
                    mutableState.update {
                        it.copy(running = false, error = failure.message ?: "Assistent fehlgeschlagen.")
                    }
                } else {
                    mutableState.update { it.copy(running = false) }
                }
            }
        }
    }

    fun cancel() {
        answerJob?.cancel()
    }

    fun dismissProposal(proposalId: String) {
        mutableState.update { state ->
            state.copy(answer = state.answer?.copy(
                proposals = state.answer.proposals.filterNot { it.proposalId == proposalId }
            ),
                messages = state.messages.map { message ->
                    val answer = message.answer ?: return@map message
                    message.copy(
                        answer = answer.copy(
                            proposals = answer.proposals.filterNot { it.proposalId == proposalId }
                        )
                    )
                }
            )
        }
    }

    private fun updateAvailabilityAsync(modelId: String?) {
        viewModelScope.launch {
            val availability = withContext(Dispatchers.IO) {
                capabilityService.availability(modelId)
            }
            mutableState.update {
                it.copy(availability = availability)
            }
        }
    }

    private fun selectSkill(packageSkills: List<SkillDefinition>, query: String): SkillDefinition =
        runCatching {
            val globalPackage = globalSkills.discover()
            SkillPolicy.select(globalPackage, globalSkills::load, packageSkills, query)
        }.getOrElse {
            SkillPolicy.READ_ONLY_FALLBACK
        }
}
