package de.dataport.argus.ui

import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dataport.argus.BuildConfig
import de.dataport.argus.backup.BackupRepository
import de.dataport.argus.data.local.AnswerDraftEntity
import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.CompletionReview
import de.dataport.argus.data.local.DynamicFindingEntity
import de.dataport.argus.data.local.FollowUpItemEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.local.PendingMediaEntity
import de.dataport.argus.data.local.SectionProgressEntity
import de.dataport.argus.data.repository.ArgusRepository
import de.dataport.argus.data.repository.EncryptedPackagePasswordRequiredException
import de.dataport.argus.data.repository.InspectionExportRepository
import de.dataport.argus.data.repository.MediaRepository
import de.dataport.argus.data.repository.PackageTemplateRepository
import de.dataport.argus.diagnostics.DiagnosticLogger
import de.dataport.argus.diagnostics.DiagnosticEvent
import de.dataport.argus.diagnostics.DiagnosticOperation
import de.dataport.argus.diagnostics.DiagnosticReportRepository
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.FollowUpKind
import de.dataport.argus.ai.FindingProposal
import de.dataport.argus.ai.FollowUpProposal
import de.dataport.argus.domain.model.FollowUpStatus
import de.dataport.argus.domain.model.initialResponses
import de.dataport.argus.security.InspectionEnvelope
import de.dataport.argus.security.AppLockManager
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class InspectionStartData(
    val fileNumber: String,
    val reason: String,
    val person: String,
    val organisation: String,
    val operatingState: String,
    val operatorRepresentative: String,
    val responsiblePerson: String
)

data class SummaryDraft(
    val inspectionId: String,
    val assessment: String,
    val followUp: String,
    val savedAssessment: String,
    val savedFollowUp: String
) {
    val dirty: Boolean get() = assessment != savedAssessment || followUp != savedFollowUp
}

data class MediaTarget(
    val inspectionId: String,
    val questionId: String? = null,
    val findingId: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ArgusViewModel @Inject constructor(
    app: Application,
    private val repository: ArgusRepository,
    private val dao: ArgusDao,
    private val mediaRepository: MediaRepository,
    private val exportRepository: InspectionExportRepository,
    private val savedStateHandle: SavedStateHandle,
    private val diagnosticLogger: DiagnosticLogger,
    private val diagnosticReportRepository: DiagnosticReportRepository,
    private val appLockManager: AppLockManager,
    private val backupRepository: BackupRepository,
    private val packageTemplateRepository: PackageTemplateRepository
) : AndroidViewModel(app) {
    val packages = repository.packages.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val inspections = repository.inspections.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    internal val dashboard = combine(repository.packages, repository.inspections) { currentPackages, currentInspections ->
        DashboardUiState.Content(dashboardSnapshot(currentInspections, currentPackages)) as DashboardUiState
    }.catch { error ->
        emit(DashboardUiState.Error(error.message ?: "Dashboard-Daten konnten nicht geladen werden."))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardUiState.Loading)
    private val selectedId = savedStateHandle.getStateFlow<String?>("selectedInspectionId", null)
    val inspection = selectedId.flatMapLatest { it?.let(dao::inspection) ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val responses = selectedId.flatMapLatest { it?.let(dao::responses) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val findings = selectedId.flatMapLatest { it?.let(dao::findings) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val progress = selectedId.flatMapLatest { it?.let(dao::progress) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val followUps = selectedId.flatMapLatest { it?.let(dao::followUpItems) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val media = selectedId.flatMapLatest { it?.let(dao::mediaForInspection) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pendingMedia = dao.pendingMedia()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val mutableMessage = MutableStateFlow<String?>(null)
    val message = mutableMessage.asStateFlow()
    private val actionMutex = Mutex()
    private val mutableAnswerDrafts = MutableStateFlow<Map<AnswerKey, AnswerDraft>>(emptyMap())
    internal val answerDrafts = mutableAnswerDrafts.asStateFlow()
    private val mutableSummaryDraft = MutableStateFlow<SummaryDraft?>(null)
    val summaryDraft = mutableSummaryDraft.asStateFlow()
    private val mutableSummaryBusy = MutableStateFlow(false)
    val summaryBusy = mutableSummaryBusy.asStateFlow()
    private var selectionGeneration = 0
    private var pendingCompletionId: String? = null
    private val mutableDiagnosticEvents = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val diagnosticEvents = mutableDiagnosticEvents.asStateFlow()
    private val mutableDiagnosticsBusy = MutableStateFlow(false)
    val diagnosticsBusy = mutableDiagnosticsBusy.asStateFlow()
    val developmentAppLockEnabled = appLockManager.enabled

    fun setDevelopmentAppLockEnabled(enabled: Boolean) {
        appLockManager.setDevelopmentEnabled(enabled)
    }
    private val mutableBackupBusy = MutableStateFlow(false)
    val backupBusy = mutableBackupBusy.asStateFlow()
    private val mutableRestoreReady = MutableStateFlow(false)
    val restoreReady = mutableRestoreReady.asStateFlow()

    init {
        selectedId.value?.let { loadSelection(it) }
        reconcilePendingMedia()
    }

    fun clearMessage() { mutableMessage.value = null }
    fun exportPackageTemplate(uri: Uri) = runAction {
        packageTemplateRepository.exportTemplate(uri)
        mutableMessage.value = "Leere Paketvorlage wurde als ZIP exportiert."
    }

    fun select(id: String) {
        cancelCompletionReview()
        savedStateHandle["selectedInspectionId"] = id
        loadSelection(id)
    }

    private fun loadSelection(id: String) {
        val generation = ++selectionGeneration
        mutableSummaryDraft.value = null
        runAction {
            val current = dao.getInspection(id) ?: error("Die Kontrolle wurde nicht gefunden.")
            val persistedDrafts = dao.getAnswerDrafts(id)
            if (selectedId.value != id || selectionGeneration != generation) return@runAction

            mutableSummaryDraft.value = SummaryDraft(
                id, current.overallAssessment, current.requiredFollowUp,
                current.overallAssessment, current.requiredFollowUp
            )
            mutableAnswerDrafts.value = mutableAnswerDrafts.value.restoreAnswerDrafts(persistedDrafts)

            if (current.status != "completed") {
                for (persisted in persistedDrafts) {
                    if (selectedId.value != id || selectionGeneration != generation) break
                    val key = AnswerKey(
                        persisted.inspectionId, persisted.questionId, persisted.fieldId
                    )
                    val activeDraft = mutableAnswerDrafts.value[key]
                    if (activeDraft?.revision != persisted.revision ||
                        activeDraft.status != AnswerSaveStatus.RECOVERED
                    ) {
                        continue
                    }
                    commitRecoveredAnswerDraft(persisted)
                }
            }
        }
    }

    private fun loadSummary(id: String) {
        val generation = ++selectionGeneration
        mutableSummaryDraft.value = null
        runAction {
            val current = dao.getInspection(id) ?: error("Die Kontrolle wurde nicht gefunden.")
            if (selectedId.value == id && selectionGeneration == generation) {
                mutableSummaryDraft.value = SummaryDraft(
                    id, current.overallAssessment, current.requiredFollowUp,
                    current.overallAssessment, current.requiredFollowUp
                )
            }
        }
    }

    fun editSummary(assessment: String? = null, followUp: String? = null) {
        if (mutableSummaryBusy.value) return
        val draft = mutableSummaryDraft.value ?: return
        mutableSummaryDraft.value = draft.copy(
            assessment = assessment ?: draft.assessment,
            followUp = followUp ?: draft.followUp
        )
    }

    private suspend fun persistSummary(draft: SummaryDraft) {
        if (!draft.dirty) return
        dao.saveSummaryDraft(
            draft.inspectionId, draft.assessment, draft.followUp, draft.savedAssessment,
            draft.savedFollowUp, Instant.now().toString()
        )
        if (mutableSummaryDraft.value == draft) {
            mutableSummaryDraft.value = draft.copy(
                savedAssessment = draft.assessment, savedFollowUp = draft.followUp
            )
        }
    }

    private fun summaryAction(block: suspend () -> Unit) {
        if (mutableSummaryBusy.value) return
        mutableSummaryBusy.value = true
        runAction {
            try { block() } finally { mutableSummaryBusy.value = false }
        }
    }

    fun saveSummary() {
        val id = selectedId.value ?: return
        val generation = selectionGeneration
        summaryAction {
            val draft = mutableSummaryDraft.value
            check(draft != null && draft.inspectionId == id && selectionGeneration == generation) {
                "Der Entwurf ist nicht mehr ausgewählt."
            }
            persistSummary(draft)
            if (selectedId.value == id && selectionGeneration == generation) {
                mutableMessage.value = "Entwurf gespeichert."
            }
        }
    }

    fun discardSummary() {
        if (!mutableSummaryBusy.value) selectedId.value?.let { loadSummary(it) }
    }
    fun importZip(uri: Uri, onPasswordRequired: () -> Unit = {}) = runAction {
        try {
            repository.importZip(uri)
            mutableMessage.value = "Paket importiert."
        } catch (_: EncryptedPackagePasswordRequiredException) {
            onPasswordRequired()
        }
    }

    fun importZipEncrypted(uri: Uri, password: CharArray) = runAction {
        try {
            repository.importZip(uri, password)
            mutableMessage.value = "Geschütztes Paket importiert."
        } finally {
            password.fill(0.toChar())
        }
    }
    fun importDemo(working: Boolean = false) = runAction {
        repository.importDemo(working)
        mutableMessage.value = "Demo-Paket importiert."
    }

    fun start(pkg: ChecklistPackage, data: InspectionStartData, onStarted: () -> Unit) = runAction {
        val now = Instant.now().toString()
        val id = UUID.randomUUID().toString()
        val device = Settings.Secure.getString(getApplication<Application>().contentResolver, Settings.Secure.ANDROID_ID) ?: "unbekannt"
        val entity = InspectionEntity(
            id, pkg.packageId, pkg.packageVersion, pkg.checklistId, pkg.checklistVersion,
            pkg.facilityId, "draft", now, null, data.person, device, BuildConfig.VERSION_NAME,
            "draft", now, fileNumber = data.fileNumber, reason = data.reason,
            organisation = data.organisation, operatingState = data.operatingState,
            operatorRepresentative = data.operatorRepresentative, responsiblePerson = data.responsiblePerson
        )
        val initialResponses = pkg.initialResponses().map { (sectionId, answer) ->
            InspectionResponseEntity(
                UUID.randomUUID().toString(), id, sectionId, "", answer.questionId, answer.fieldId,
                answer.valueJson, now, now
            )
        }
        dao.startInspection(entity, initialResponses)
        select(id)
        onStarted()
    }

    fun saveInspectionMetadata(
        inspectionId: String,
        data: InspectionStartData,
        expectedLastModifiedAt: String,
        onSaved: () -> Unit
    ) {
        val id = selectedId.value
        val generation = selectionGeneration
        runAction {
            check(inspectionId == id && selectedId.value == inspectionId &&
                selectionGeneration == generation) {
                "Die ausgewählte Kontrolle wurde geändert. Bitte die Kontrolldaten erneut öffnen."
            }
            val current = dao.getInspection(inspectionId)
                ?: error("Die Kontrolle wurde nicht gefunden.")
            check(current.status != "completed") {
                "Die Kontrolldaten einer abgeschlossenen Kontrolle können nicht bearbeitet werden."
            }
            dao.updateInspectionMetadata(
                inspectionId,
                data.fileNumber,
                data.reason,
                data.person,
                data.organisation,
                data.operatingState,
                data.operatorRepresentative,
                data.responsiblePerson,
                expectedLastModifiedAt,
                Instant.now().toString()
            )
            check(selectedId.value == inspectionId && selectionGeneration == generation) {
                "Die Kontrolle wurde inzwischen gewechselt."
            }
            mutableMessage.value = "Kontrolldaten wurden gespeichert."
            onSaved()
        }
    }

    fun saveResponse(sectionId: String, questionId: String, fieldId: String, value: String) =
        saveResponseValue(sectionId, questionId, fieldId, Json.encodeToString(value))

    fun saveResponseValue(sectionId: String, questionId: String, fieldId: String, valueJson: String) {
        val id = selectedId.value ?: return
        try {
            Json.parseToJsonElement(valueJson)
        } catch (_: IllegalArgumentException) {
            mutableMessage.value = "Die Antwort enthält ungültige Daten."
            return
        }
        val key = AnswerKey(id, questionId, fieldId)
        mutableAnswerDrafts.value = mutableAnswerDrafts.value.beginAnswerSave(key, valueJson)
        val revision = mutableAnswerDrafts.value.getValue(key).revision
        runAction {
            var appliedRevision = revision
            try {
                val activeDraft = mutableAnswerDrafts.value[key]
                    ?: error("Die geänderte Antwort wurde nicht gefunden.")
                appliedRevision = maxOf(revision, activeDraft.revision)
                val effectiveValue = activeDraft.valueJson
                val now = Instant.now().toString()
                val journalEntry = AnswerDraftEntity(
                    id, questionId, fieldId, sectionId, effectiveValue, appliedRevision, now
                )
                val response = InspectionResponseEntity(
                    UUID.randomUUID().toString(), id, sectionId, "", questionId, fieldId,
                    effectiveValue, now, now
                )
                diagnosticLogger.track(DiagnosticOperation.ANSWER_SAVE) {
                    dao.saveAnswerDraft(journalEntry)
                    dao.commitAnswerDraft(journalEntry, response)
                }
                mutableAnswerDrafts.value =
                    mutableAnswerDrafts.value.finishAnswerSave(key, appliedRevision, true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableAnswerDrafts.value =
                    mutableAnswerDrafts.value.finishAnswerSave(key, appliedRevision, false)
                throw e
            }
        }
    }

    private suspend fun commitRecoveredAnswerDraft(journalEntry: AnswerDraftEntity) {
        val key = AnswerKey(
            journalEntry.inspectionId, journalEntry.questionId, journalEntry.fieldId
        )
        try {
            val now = Instant.now().toString()
            diagnosticLogger.track(DiagnosticOperation.ANSWER_SAVE) {
                dao.commitAnswerDraft(
                    journalEntry,
                    InspectionResponseEntity(
                        UUID.randomUUID().toString(),
                        journalEntry.inspectionId,
                        journalEntry.sectionId,
                        "",
                        journalEntry.questionId,
                        journalEntry.fieldId,
                        journalEntry.valueJson,
                        now,
                        now
                    )
                )
            }
            mutableAnswerDrafts.value =
                mutableAnswerDrafts.value.finishAnswerSave(key, journalEntry.revision, true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            mutableAnswerDrafts.value =
                mutableAnswerDrafts.value.finishAnswerSave(key, journalEntry.revision, false)
            mutableMessage.value =
                "Wiederhergestellte Antwort konnte nicht gespeichert werden: ${e.message}"
        }
    }

    fun saveFinding(
        sectionId: String,
        category: String,
        location: String,
        text: String,
        operatorStatement: String = "",
        evidence: String = "",
        assessment: String = "",
        actionRequired: String = "",
        responsiblePerson: String = "",
        dueDate: String = "",
        findingId: String? = null
    ) {
        val id = selectedId.value ?: return
        runAction {
            check(selectedId.value == id) { "Die ausgewählte Kontrolle hat sich geändert." }
            val current = dao.getInspection(id) ?: error("Die Kontrolle wurde nicht gefunden.")
            val existing = findingId?.let {
                dao.getFinding(it) ?: error("Die Feststellung wurde nicht gefunden.")
            }
            if (existing != null) {
                check(existing.inspectionId == id) {
                    "Die Feststellung gehört nicht zur ausgewählten Kontrolle."
                }
            }
            val now = Instant.now().toString()
            val finding = existing?.copy(
                sectionId = sectionId,
                category = category,
                locationJson = Json.encodeToString(location),
                findingText = text,
                operatorStatement = operatorStatement,
                evidence = evidence,
                assessment = assessment,
                actionRequiredJson = Json.encodeToString(actionRequired),
                responsiblePerson = responsiblePerson,
                dueDate = dueDate,
                updatedAt = now
            ) ?: DynamicFindingEntity(
                UUID.randomUUID().toString(), id, sectionId, category,
                Json.encodeToString(location), text, operatorStatement, evidence, assessment,
                Json.encodeToString(actionRequired), responsiblePerson, dueDate, now,
                current.createdBy, now
            )
            dao.saveInspectionFinding(finding)
        }
    }

    fun deleteFinding(findingId: String) {
        val inspectionId = selectedId.value ?: return
        runAction {
            check(selectedId.value == inspectionId) { "Die ausgewählte Kontrolle hat sich geändert." }
            dao.deleteInspectionFinding(inspectionId, findingId)
        }
    }

    fun addFollowUp(
        kind: FollowUpKind,
        title: String,
        description: String,
        questionId: String?,
        findingId: String?,
        responsiblePerson: String,
        dueDate: String
    ) {
        val inspectionId = selectedId.value ?: return
        runAction {
            check(selectedId.value == inspectionId) { "Die ausgewählte Kontrolle hat sich geändert." }
            val current = dao.getInspection(inspectionId)
                ?: error("Die Kontrolle wurde nicht gefunden.")
            val now = Instant.now().toString()
            dao.saveFollowUpItem(
                FollowUpItemEntity(
                    UUID.randomUUID().toString(),
                    inspectionId,
                    kind.value,
                    title,
                    description,
                    questionId,
                    findingId,
                    FollowUpStatus.OPEN.value,
                    responsiblePerson,
                    dueDate,
                    "",
                    now,
                    now,
                    current.createdBy
                )
            )
        }
    }

    fun applyAiFindingProposal(proposal: FindingProposal): Boolean {
        if (selectedId.value != proposal.inspectionId) {
            mutableMessage.value = "Der KI-Entwurf gehört zu einer anderen Kontrolle und wurde nicht übernommen."
            return false
        }
        if (!isValidProposalDate(proposal.dueDate)) {
            mutableMessage.value = "Das Fälligkeitsdatum des KI-Entwurfs ist ungültig."
            return false
        }
        saveFinding(
            sectionId = proposal.sectionId,
            category = proposal.category,
            location = proposal.location,
            text = proposal.text,
            operatorStatement = proposal.operatorStatement,
            evidence = proposal.evidence,
            assessment = proposal.assessment,
            actionRequired = proposal.actionRequired,
            responsiblePerson = proposal.responsible,
            dueDate = proposal.dueDate
        )
        return true
    }

    fun applyAiFollowUpProposal(proposal: FollowUpProposal): Boolean {
        if (selectedId.value != proposal.inspectionId) {
            mutableMessage.value = "Der KI-Entwurf gehört zu einer anderen Kontrolle und wurde nicht übernommen."
            return false
        }
        if (!isValidProposalDate(proposal.dueDate)) {
            mutableMessage.value = "Das Fälligkeitsdatum des KI-Entwurfs ist ungültig."
            return false
        }
        addFollowUp(
            kind = runCatching { FollowUpKind.fromValue(proposal.kind) }.getOrElse {
                mutableMessage.value = "Die Art der KI-Nachbearbeitung ist ungültig."
                return false
            },
            title = proposal.title,
            description = proposal.description,
            questionId = proposal.questionId,
            findingId = proposal.findingId,
            responsiblePerson = proposal.responsible,
            dueDate = proposal.dueDate
        )
        return true
    }

    private fun isValidProposalDate(value: String): Boolean =
        value.isBlank() || runCatching { LocalDate.parse(value) }.isSuccess

    fun updateFollowUp(
        item: FollowUpItemEntity,
        title: String,
        description: String,
        status: FollowUpStatus,
        responsiblePerson: String,
        dueDate: String,
        evidence: String
    ) {
        val inspectionId = selectedId.value ?: return
        runAction {
            check(selectedId.value == inspectionId && item.inspectionId == inspectionId) {
                "Die Nachbearbeitung gehört nicht zur ausgewählten Kontrolle."
            }
            dao.saveFollowUpItem(
                item.copy(
                    title = title,
                    description = description,
                    status = status.value,
                    responsiblePerson = responsiblePerson,
                    dueDate = dueDate,
                    evidence = evidence,
                    updatedAt = Instant.now().toString()
                )
            )
        }
    }

    fun deleteFollowUp(id: String) {
        val inspectionId = selectedId.value ?: return
        runAction {
            check(selectedId.value == inspectionId) { "Die ausgewählte Kontrolle hat sich geändert." }
            dao.deleteFollowUpItem(inspectionId, id)
        }
    }

    fun confirmSection(sectionId: String, incomplete: Boolean, expectedWarnings: List<String>) {
        val id = selectedId.value ?: return
        runAction {
            check(!mutableAnswerDrafts.value.hasUnsavedAnswers(id)) {
                "Eingaben werden noch gespeichert oder konnten nicht gespeichert werden. Bitte warten oder erneut speichern."
            }
            dao.confirmInspectionSection(
                SectionProgressEntity(id, sectionId, if (incomplete) "unvollstaendig" else "bearbeitet"),
                Instant.now().toString(),
                expectedWarnings
            )
        }
    }

    fun reserveCaptureFile(
        target: MediaTarget,
        extension: String,
        onReserved: (Pair<File, Uri>) -> Unit,
        onFailed: () -> Unit = {}
    ) = runAction {
        try {
            checkMediaRegistrationAllowed(target)
            val current = dao.validateMediaTarget(target.inspectionId, target.questionId, target.findingId)
            onReserved(
                mediaRepository.reserveCapture(
                    current.inspectionId,
                    extension,
                    target.questionId,
                    target.findingId,
                    current.createdBy,
                    current.deviceId
                )
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            onFailed()
            throw e
        } catch (e: Exception) {
            onFailed()
            throw e
        }
    }

    private fun checkMediaRegistrationAllowed(target: MediaTarget) {
        check(pendingCompletionId != target.inspectionId) {
            "Der Kontrollabschluss wird geprüft. Medien können derzeit nicht gespeichert werden."
        }
    }

    fun importMedia(uri: Uri, target: MediaTarget) {
        runAction {
            checkMediaRegistrationAllowed(target)
            val current = dao.validateMediaTarget(target.inspectionId, target.questionId, target.findingId)
            mediaRepository.importFromUri(
                current.inspectionId, uri, target.questionId, target.findingId, current.createdBy, current.deviceId
            )
        }
    }

    fun registerCapturedMedia(file: File, extension: String, target: MediaTarget) {
        runAction {
            try {
                checkMediaRegistrationAllowed(target)
                val current = dao.validateMediaTarget(target.inspectionId, target.questionId, target.findingId)
                mediaRepository.registerCapturedFile(
                    current.inspectionId, file, extension, target.questionId, target.findingId, current.createdBy, current.deviceId
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error("${e.message}\nDie nicht zugeordnete Aufnahme bleibt im App-Speicher.")
            }
        }
    }

    fun retargetMedia(attachment: MediaAttachmentEntity, target: MediaTarget) {
        val inspectionId = selectedId.value ?: return
        val generation = selectionGeneration
        runAction {
            check(selectedId.value == inspectionId && selectionGeneration == generation) {
                "Die ausgewählte Kontrolle wurde geändert. Bitte die Zuordnung erneut wählen."
            }
            check(attachment.inspectionId == inspectionId && target.inspectionId == inspectionId) {
                "Die Aufnahme gehört nicht zur ausgewählten Kontrolle."
            }
            checkMediaRegistrationAllowed(target)
            diagnosticLogger.track(DiagnosticOperation.MEDIA_RETARGET) {
                dao.retargetInspectionMedia(
                    attachment.mediaId,
                    target.inspectionId,
                    target.questionId,
                    target.findingId,
                    Instant.now().toString()
                )
            }
            if (selectedId.value == inspectionId && selectionGeneration == generation) {
                mutableMessage.value = "Medienzuordnung geändert. Die Datei wurde nicht verändert."
            }
        }
    }

    fun retryPendingMedia(pending: PendingMediaEntity, target: MediaTarget) = runAction {
        check(target.inspectionId == pending.inspectionId) {
            "Die Aufnahme kann nur innerhalb ihrer ursprünglichen Kontrolle zugeordnet werden."
        }
        checkMediaRegistrationAllowed(target)
        val current = dao.validateMediaTarget(
            target.inspectionId, target.questionId, target.findingId
        )
        mediaRepository.registerPendingCapturedFile(
            pending.pendingId,
            current.inspectionId,
            File(pending.localPath),
            pending.extension,
            target.questionId,
            target.findingId,
            current.createdBy,
            current.deviceId
        )
        mutableMessage.value = "Aufnahme zugeordnet."
    }

    fun discardPendingMedia(pendingId: String) = runAction {
        mediaRepository.discardPending(pendingId)
        mutableMessage.value = "Nicht zugeordnete Aufnahme verworfen."
    }

    fun reconcilePendingMedia() = runAction {
        mediaRepository.reconcilePendingMedia()
    }

    fun cancelCompletionReview() { pendingCompletionId = null }

    fun prepareCompletion(onPrepared: (CompletionReview) -> Unit) {
        val id = selectedId.value ?: return
        val generation = selectionGeneration
        summaryAction {
            val draft = mutableSummaryDraft.value
            check(draft != null && draft.inspectionId == id && selectionGeneration == generation) {
                "Der Entwurf ist nicht mehr ausgewählt."
            }
            require(draft.assessment.isNotBlank()) { "Bitte eine Gesamtbewertung auswählen." }
            check(!mutableAnswerDrafts.value.hasUnsavedAnswers(id)) {
                "Eingaben werden noch gespeichert oder konnten nicht gespeichert werden. Bitte warten oder erneut speichern."
            }
            persistSummary(draft)
            val review = dao.reviewCompletion(id, draft.assessment, draft.followUp)
            if (selectedId.value == id && selectionGeneration == generation) {
                pendingCompletionId = id
                onPrepared(review)
            }
        }
    }

    fun completeInspection(review: CompletionReview) {
        if (mutableSummaryBusy.value) {
            cancelCompletionReview()
            mutableMessage.value = "Eine andere Aktion wird noch ausgeführt. Bitte den Abschluss erneut prüfen."
            return
        }
        val id = selectedId.value ?: return
        val generation = selectionGeneration
        summaryAction {
            try {
                val draft = mutableSummaryDraft.value
                check(selectionGeneration == generation && draft != null && draft.inspectionId == id &&
                    !draft.dirty && draft.assessment == review.assessment && draft.followUp == review.followUp) {
                    "Der Entwurf wurde geändert. Bitte den Abschluss erneut prüfen."
                }
                check(!mutableAnswerDrafts.value.hasUnsavedAnswers(id)) {
                    "Eingaben werden noch gespeichert oder konnten nicht gespeichert werden. Bitte warten oder erneut speichern."
                }
                diagnosticLogger.track(DiagnosticOperation.INSPECTION_COMPLETION) {
                    dao.completeInspection(
                        id, draft.assessment, draft.followUp, Instant.now().toString(), review
                    )
                }
            } finally {
                cancelCompletionReview()
            }
        }
    }

    fun exportInspection(uri: Uri) {
        val id = selectedId.value ?: return
        runAction {
            appLockManager.requireUnlocked()
            val current = dao.getInspection(id) ?: error("Die Kontrolle wurde nicht gefunden.")
            check(current.status == "completed") { "Nur abgeschlossene Kontrollen können exportiert werden." }
            val resolver = getApplication<Application>().contentResolver
            withContext(Dispatchers.IO) {
                val directory = File(getApplication<Application>().filesDir, "inspection_exports")
                check(directory.isDirectory || directory.mkdirs()) { "Das Exportverzeichnis kann nicht erstellt werden." }
                val staged = File(directory, "${UUID.randomUUID()}.zip")
                try {
                    staged.outputStream().use { exportRepository.exportInspection(id, it) }
                    currentCoroutineContext().ensureActive()
                    try {
                        val output = resolver.openOutputStream(uri, "wt")
                            ?: error("Die Exportdatei kann nicht geöffnet werden.")
                        output.use { target ->
                            staged.inputStream().use { input ->
                                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    target.write(buffer, 0, count)
                                }
                            }

                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error("Der Export konnte nicht geschrieben werden. Die Zieldatei kann unvollständig sein.")
                    }
                } finally {
                    staged.delete()
                }
            }
            mutableMessage.value = "Kontrolldaten wurden als ZIP exportiert."
        }
    }

    fun exportInspectionProtected(uri: Uri, password: CharArray) {
        val id = selectedId.value ?: run {
            password.fill(0.toChar())
            return
        }
        runAction {
            appLockManager.requireUnlocked()
            try {
                require(password.size >= InspectionEnvelope.PASSWORD_MIN_LENGTH) {
                    "Das Passwort muss mindestens 12 Zeichen lang sein."
                }
                val current = dao.getInspection(id) ?: error("Die Kontrolle wurde nicht gefunden.")
                check(current.status == "completed") {
                    "Nur abgeschlossene Kontrollen können exportiert werden."
                }
                val resolver = getApplication<Application>().contentResolver
                withContext(Dispatchers.IO) {
                    val directory = File(getApplication<Application>().filesDir, "inspection_exports")
                    check(directory.isDirectory || directory.mkdirs()) {
                        "Das Exportverzeichnis kann nicht erstellt werden."
                    }
                    val stagedZip = File(directory, "${UUID.randomUUID()}.zip")
                    val stagedEnvelope = File(directory, "${UUID.randomUUID()}.argus")
                    try {
                        stagedZip.outputStream().use { exportRepository.exportInspection(id, it) }
                        currentCoroutineContext().ensureActive()
                        stagedEnvelope.outputStream().use { encrypted ->
                            stagedZip.inputStream().use { plaintext ->
                                InspectionEnvelope.encode(
                                    plaintext, encrypted, stagedZip.length(), password
                                )
                            }
                        }
                        currentCoroutineContext().ensureActive()
                        try {
                            val output = resolver.openOutputStream(uri, "wt")
                                ?: error("Die Exportdatei kann nicht geöffnet werden.")
                            output.use { target ->
                                stagedEnvelope.inputStream().use { input ->
                                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        target.write(buffer, 0, count)
                                    }
                                }
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error("Der geschützte Export konnte nicht geschrieben werden. Die Zieldatei kann unvollständig sein.")
                        }
                    } finally {
                        stagedZip.delete()
                        stagedEnvelope.delete()
                    }
                }
                mutableMessage.value = "Kontrolldaten wurden geschützt als ARGUS-Datei exportiert."
            } finally {
                password.fill(0.toChar())
            }
        }
    }

    fun refreshDiagnostics() = diagnosticsAction {
        mutableDiagnosticEvents.value = diagnosticLogger.snapshot()
    }

    fun createBackup(uri: Uri, password: CharArray) = backupAction {
        try {
            appLockManager.requireUnlocked()
            backupRepository.createBackup(password, uri)
            mutableMessage.value = "Sicherung wurde geschützt exportiert."
        } finally {
            password.fill(0.toChar())
        }
    }

    fun restoreBackup(uri: Uri, password: CharArray) = backupAction {
        try {
            appLockManager.requireUnlocked()
            backupRepository.restore(uri, password)
            mutableRestoreReady.value = true
        } finally {
            password.fill(0.toChar())
        }
    }

    private fun backupAction(block: suspend () -> Unit) {
        if (mutableBackupBusy.value) return
        mutableBackupBusy.value = true
        viewModelScope.launch {
            try {
                actionMutex.withLock { block() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableMessage.value = e.message ?: "Die Sicherungsaktion ist fehlgeschlagen."
            } finally {
                mutableBackupBusy.value = false
            }
        }
    }

    fun clearDiagnostics() = diagnosticsAction {
        check(diagnosticLogger.clear()) { "Diagnoseereignisse konnten nicht gelöscht werden." }
        mutableDiagnosticEvents.value = emptyList()
        mutableMessage.value = "Diagnoseereignisse wurden gelöscht."
    }

    fun exportDiagnostics(uri: Uri) = diagnosticsAction {
        appLockManager.requireUnlocked()
        val resolver = getApplication<Application>().contentResolver
        withContext(Dispatchers.IO) {
            val staged = diagnosticReportRepository.createStagedReport()
            try {
                val output = resolver.openOutputStream(uri, "wt")
                    ?: error("Die Diagnose-Datei kann nicht geöffnet werden.")
                output.use { target ->
                    staged.inputStream().use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            target.write(buffer, 0, count)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error("Der Diagnosebericht konnte nicht geschrieben werden. Die Zieldatei kann unvollständig sein.")
            } finally {
                staged.delete()
            }
        }
        mutableMessage.value = "Diagnosebericht wurde als ZIP exportiert."
    }

    private fun diagnosticsAction(block: suspend () -> Unit) {
        if (mutableDiagnosticsBusy.value) return
        mutableDiagnosticsBusy.value = true
        viewModelScope.launch {
            try {
                actionMutex.withLock { block() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableMessage.value = e.message ?: "Die Diagnoseaktion ist fehlgeschlagen."
            } finally {
                mutableDiagnosticsBusy.value = false
            }
        }
    }

    private fun runAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { actionMutex.withLock { block() } } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableMessage.value = e.message ?: "Die Aktion ist fehlgeschlagen."
            }
        }
    }
}
