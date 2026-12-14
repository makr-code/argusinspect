package de.dataport.argus.ui

import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dataport.argus.BuildConfig
import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.DynamicFindingEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.SectionProgressEntity
import de.dataport.argus.data.repository.ArgusRepository
import de.dataport.argus.data.repository.MediaRepository
import de.dataport.argus.domain.model.ChecklistPackage
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class InspectionStartData(
    val fileNumber: String,
    val reason: String,
    val person: String,
    val organisation: String,
    val operatingState: String,
    val operatorRepresentative: String,
    val responsiblePerson: String
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ArgusViewModel @Inject constructor(
    app: Application,
    private val repository: ArgusRepository,
    private val dao: ArgusDao,
    private val mediaRepository: MediaRepository
) : AndroidViewModel(app) {
    val packages = repository.packages.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val inspections = repository.inspections.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val selectedId = MutableStateFlow<String?>(null)
    val inspection = selectedId.flatMapLatest { it?.let(dao::inspection) ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val responses = selectedId.flatMapLatest { it?.let(dao::responses) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val findings = selectedId.flatMapLatest { it?.let(dao::findings) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val progress = selectedId.flatMapLatest { it?.let(dao::progress) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val media = selectedId.flatMapLatest { it?.let(dao::mediaForInspection) ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val mutableMessage = MutableStateFlow<String?>(null)
    val message = mutableMessage.asStateFlow()

    fun clearMessage() { mutableMessage.value = null }
    fun select(id: String) { selectedId.value = id }
    fun importZip(uri: Uri) = runAction { repository.importZip(uri); mutableMessage.value = "Paket importiert." }
    fun importDemo() = runAction { repository.importDemo(); mutableMessage.value = "Demo-Paket importiert." }

    fun start(pkg: ChecklistPackage, data: InspectionStartData, onStarted: () -> Unit) = runAction {
        val now = Instant.now().toString()
        val id = UUID.randomUUID().toString()
        val device = Settings.Secure.getString(getApplication<Application>().contentResolver, Settings.Secure.ANDROID_ID) ?: "unbekannt"
        dao.saveInspection(InspectionEntity(
            id, pkg.packageId, pkg.packageVersion, pkg.checklistId, pkg.checklistVersion,
            pkg.facilityId,             "draft", now, null, data.person, device, BuildConfig.VERSION_NAME,
            "draft", now, fileNumber = data.fileNumber, reason = data.reason,
            organisation = data.organisation, operatingState = data.operatingState,
            operatorRepresentative = data.operatorRepresentative, responsiblePerson = data.responsiblePerson
        ))
        select(id)
        onStarted()
    }

    fun saveResponse(sectionId: String, questionId: String, fieldId: String, value: String) =
        saveResponseValue(sectionId, questionId, fieldId, Json.encodeToString(value))

    fun saveResponseValue(sectionId: String, questionId: String, fieldId: String, valueJson: String) = runAction {
        try {
            Json.parseToJsonElement(valueJson)
        } catch (_: Exception) {
            mutableMessage.value = "Die Antwort enthält ungültige Daten."
            return@runAction
        }
        val id = selectedId.value ?: return@runAction
        val now = Instant.now().toString()
        val previous = responses.value.firstOrNull { it.questionId == questionId && it.fieldId == fieldId }
        dao.saveResponse(InspectionResponseEntity(
            previous?.responseId ?: UUID.randomUUID().toString(), id, sectionId, "", questionId, fieldId,
            valueJson, previous?.createdAt ?: now, now
        ))
        dao.saveProgress(SectionProgressEntity(id, sectionId, "in_bearbeitung"))
        markInProgress(id)
    }

    fun saveFinding(
        category: String,
        location: String,
        text: String,
        operatorStatement: String = "",
        evidence: String = "",
        assessment: String = "",
        actionRequired: String = "",
        responsiblePerson: String = "",
        dueDate: String = "",
        findingId: String = UUID.randomUUID().toString()
    ) = runAction {
        val id = selectedId.value ?: return@runAction
        dao.saveFinding(DynamicFindingEntity(
            findingId, id, null, category, Json.encodeToString(location), text,
            operatorStatement, evidence, assessment, Json.encodeToString(actionRequired), responsiblePerson,
            dueDate, Instant.now().toString(), inspection.value?.createdBy.orEmpty()
        ))
        markInProgress(id)
    }

    fun confirmSection(sectionId: String, incomplete: Boolean) = runAction {
        val id = selectedId.value ?: return@runAction
        dao.saveProgress(SectionProgressEntity(id, sectionId, if (incomplete) "unvollstaendig" else "bearbeitet"))
        markInProgress(id)
    }

    fun createCaptureFile(extension: String): Pair<File, Uri>? {
        val id = selectedId.value ?: return null
        return mediaRepository.createCaptureFile(id, extension)
    }

    fun importMedia(uri: Uri, questionId: String? = null, findingId: String? = null) = runAction {
        val current = inspection.value ?: return@runAction
        mediaRepository.importFromUri(
            current.inspectionId, uri, questionId, findingId, current.createdBy, current.deviceId
        )
        markInProgress(current.inspectionId)
    }

    fun registerCapturedMedia(file: File, extension: String, questionId: String? = null, findingId: String? = null) = runAction {
        val current = inspection.value ?: return@runAction
        mediaRepository.registerCapturedFile(
            current.inspectionId, file, extension, questionId, findingId, current.createdBy, current.deviceId
        )
        markInProgress(current.inspectionId)
    }

    fun completeInspection(assessment: String, requiredFollowUp: String) = runAction {
        val current = inspection.value ?: return@runAction
        dao.saveInspection(current.copy(
            status = "completed",
            completedAt = Instant.now().toString(),
            lastModifiedAt = Instant.now().toString(),
            overallAssessment = assessment,
            requiredFollowUp = requiredFollowUp,
            syncStatus = "sync_pending"
        ))
    }

    private suspend fun markInProgress(id: String) {
        val current = inspection.value ?: return
        if (current.inspectionId != id || current.status == "completed") return
        val now = Instant.now().toString()
        dao.saveInspection(current.copy(status = "in_progress", syncStatus = "sync_pending", lastModifiedAt = now))
    }

    private fun runAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() } catch (e: Exception) {
                mutableMessage.value = e.message ?: "Die Aktion ist fehlgeschlagen."
            }
        }
    }
}
