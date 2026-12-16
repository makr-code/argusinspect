package de.dataport.argus.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dataport.argus.update.AppUpdateInstaller
import de.dataport.argus.update.AppUpdatePlan
import de.dataport.argus.update.AppUpdateRepository
import de.dataport.argus.update.PreparedAppUpdate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppUpdateUiState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val installing: Boolean = false,
    val plan: AppUpdatePlan? = null,
    val downloaded: Long = 0,
    val total: Long = 0,
    val prepared: PreparedAppUpdate? = null,
    val error: String? = null
)

@HiltViewModel
class AppUpdateViewModel @Inject constructor(
    private val repository: AppUpdateRepository,
    private val installer: AppUpdateInstaller
) : ViewModel() {
    private val mutableState = MutableStateFlow(AppUpdateUiState())
    val state = mutableState.asStateFlow()

    fun check() {
        if (mutableState.value.checking || mutableState.value.downloading) return
        viewModelScope.launch {
            mutableState.update { it.copy(checking = true, error = null) }
            val plan = repository.check()
            mutableState.update {
                it.copy(checking = false, plan = plan, error = null)
            }
        }
    }

    fun download() {
        val asset = (mutableState.value.plan as? AppUpdatePlan.Available)?.asset ?: return
        if (mutableState.value.downloading || mutableState.value.prepared != null) return
        viewModelScope.launch {
            mutableState.update {
                it.copy(downloading = true, downloaded = 0, total = asset.size, error = null)
            }
            runCatching {
                repository.prepare(asset) { downloaded, total ->
                    mutableState.update {
                        it.copy(downloaded = downloaded, total = total)
                    }
                }
            }.onSuccess { prepared ->
                mutableState.update {
                    it.copy(downloading = false, prepared = prepared)
                }
            }.onFailure { failure ->
                mutableState.update {
                    it.copy(downloading = false, error = failure.message ?: "APK-Update fehlgeschlagen.")
                }
            }
        }
    }

    fun install() {
        val prepared = mutableState.value.prepared ?: return
        if (mutableState.value.installing) return
        viewModelScope.launch {
            mutableState.update { it.copy(installing = true, error = null) }
            runCatching { installer.install(prepared) }
                .onSuccess { mutableState.update { it.copy(error = null) } }
                .onFailure { failure ->
                    mutableState.update {
                        it.copy(
                            installing = false,
                            error = failure.message ?: "Update-Installation fehlgeschlagen."
                        )
                    }
                }
        }
    }

    fun discard() {
        val prepared = mutableState.value.prepared ?: return
        repository.discard(prepared)
        mutableState.update { it.copy(prepared = null, downloaded = 0, total = 0) }
    }
}
