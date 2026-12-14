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

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ArgusViewModel @Inject constructor(
    app: Application,
    private val repository: ArgusRepository,
    private val dao: ArgusDao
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
    private val mutableMessage = MutableStateFlow<String?>(null)
    val message = mutableMessage.asStateFlow()

    fun clearMessage() { mutableMessage.value = null }
    fun select(id: String) { selectedId.value = id }
    fun importZip(uri: Uri) = runAction { repository.importZip(uri); mutableMessage.value = "Paket importiert." }
    fun importDemo() = runAction { repository.importDemo(); mutableMessage.value = "Demo-Paket importiert." }

    fun start(pkg: ChecklistPackage, fileNumber: String, person: String, onStarted: () -> Unit) = runAction {
        val now = Instant.now().toString()
        val id = UUID.randomUUID().toString()
        val device = Settings.Secure.getString(getApplication<Application>().contentResolver, Settings.Secure.ANDROID_ID) ?: "unbekannt"
        dao.saveInspection(InspectionEntity(
            id, pkg.packageId, pkg.packageVersion, pkg.checklistId, pkg.checklistVersion,
            pkg.facilityId, "draft", now, null, person, device, BuildConfig.VERSION_NAME,
            "draft", now, fileNumber = fileNumber
        ))
        select(id)
        onStarted()
    }

    fun saveResponse(sectionId: String, questionId: String, fieldId: String, value: String) = runAction {
        val id = selectedId.value ?: return@runAction
        val now = Instant.now().toString()
        val previous = responses.value.firstOrNull { it.questionId == questionId && it.fieldId == fieldId }
        dao.saveResponse(InspectionResponseEntity(
            previous?.responseId ?: UUID.randomUUID().toString(), id, sectionId, "", questionId, fieldId,
            Json.encodeToString(value), previous?.createdAt ?: now, now
        ))
        dao.saveProgress(SectionProgressEntity(id, sectionId, "in_bearbeitung"))
    }

    fun saveFinding(category: String, location: String, text: String) = runAction {
        val id = selectedId.value ?: return@runAction
        dao.saveFinding(DynamicFindingEntity(
            UUID.randomUUID().toString(), id, null, category, Json.encodeToString(location), text,
            "", "", "", "", "", "", Instant.now().toString(), inspection.value?.createdBy.orEmpty()
        ))
    }

    fun confirmSection(sectionId: String, incomplete: Boolean) = runAction {
        val id = selectedId.value ?: return@runAction
        dao.saveProgress(SectionProgressEntity(id, sectionId, if (incomplete) "unvollstaendig" else "bearbeitet"))
    }

    private fun runAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() } catch (e: Exception) {
                mutableMessage.value = e.message ?: "Die Aktion ist fehlgeschlagen."
            }
        }
    }
}
