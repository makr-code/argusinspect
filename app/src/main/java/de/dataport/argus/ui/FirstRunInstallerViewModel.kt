package de.dataport.argus.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dataport.argus.installer.FirstRunInstallerPlan
import de.dataport.argus.installer.FirstRunInstallerRepository
import de.dataport.argus.installer.RemoteDownloadRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FirstRunInstallerUiState(
    val plan: FirstRunInstallerPlan? = null,
    val checking: Boolean = false,
    val busy: Boolean = false,
    val progress: Long = 0,
    val total: Long = 0,
    val progressLabel: String = "",
    val licenseAccepted: Boolean = false,
    val showPrompt: Boolean = false,
    val error: String? = null
)

@HiltViewModel
class FirstRunInstallerViewModel @Inject constructor(
    private val repository: FirstRunInstallerRepository,
    private val downloads: RemoteDownloadRepository
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        FirstRunInstallerUiState(licenseAccepted = repository.isLicenseAccepted())
    )
    val state = mutableState.asStateFlow()
    private var installJob: Job? = null

    fun checkFirstRun() {
        if (!repository.canAutoCheck() || state.value.checking || state.value.plan != null) return
        check(automatic = true)
    }

    fun checkManually() {
        mutableState.update { it.copy(showPrompt = false, error = null) }
        repository.resetDismissal()
        check(automatic = false)
    }

    fun setLicenseAccepted(accepted: Boolean) {
        repository.setLicenseAccepted(accepted)
        mutableState.update { it.copy(licenseAccepted = accepted) }
    }

    fun dismiss() {
        repository.dismiss()
        mutableState.update { it.copy(showPrompt = false) }
    }

    fun install() {
        val current = state.value
        val plan = current.plan ?: return
        if (current.busy || current.checking) return
        if (!plan.model.installed && (!plan.model.available || !current.licenseAccepted)) return
        installJob = viewModelScope.launch {
            mutableState.update { it.copy(busy = true, error = null, progress = 0, total = 0) }
            try {
                if (!plan.model.installed) {
                    downloads.downloadModel(plan.model) { downloaded, total ->
                        mutableState.update {
                            it.copy(
                                progress = downloaded,
                                total = total,
                                progressLabel = "KI-Modell"
                            )
                        }
                        mutableState.update {
                            it.copy(plan = it.plan?.copy(model = it.plan.model.copy(installed = true)))
                        }
                    }
                }
                plan.packages.filter { it.available && !it.installed }.forEach { packagePlan ->
                    downloads.downloadPackage(packagePlan) { downloaded, total ->
                        mutableState.update {
                            it.copy(
                                progress = downloaded,
                                total = total,
                                progressLabel = "ARGUS-Paket: ${packagePlan.name}"
                            )
                        }
                    }
                    mutableState.update { state ->
                        val refreshed = state.plan ?: return@update state
                        state.copy(
                            plan = refreshed.copy(
                                packages = refreshed.packages.map {
                                    if (it.name == packagePlan.name &&
                                        it.releaseTag == packagePlan.releaseTag
                                    ) it.copy(installed = true)
                                    else it
                                }
                            )
                        )
                    }
                }
                val refreshed = repository.check()
                mutableState.update {
                    it.copy(
                        plan = refreshed,
                        busy = false,
                        showPrompt = false,
                        progressLabel = "Fertig"
                    )
                }
                repository.dismiss()
            } catch (cancelled: CancellationException) {
                val refreshed = withContext(NonCancellable) {
                    runCatching { repository.check() }.getOrNull()
                }
                mutableState.update {
                    it.copy(
                        plan = refreshed ?: it.plan,
                        busy = false,
                        showPrompt = false,
                        error = "Installation abgebrochen. Der bisherige Teil-Download bleibt für eine Fortsetzung erhalten."
                    )
                }
                throw cancelled
            } catch (failure: Throwable) {
                val refreshed = runCatching { repository.check() }.getOrNull()
                mutableState.update {
                    it.copy(
                        plan = refreshed ?: it.plan,
                        busy = false,
                        showPrompt = false,
                        error = failure.message ?: "Installation fehlgeschlagen."
                    )
                }
            }
        }
    }

    fun cancelInstall() {
        installJob?.cancel()
    }

    private fun check(automatic: Boolean) {
        viewModelScope.launch {
            mutableState.update { it.copy(checking = true, error = null) }
            try {
                val plan = repository.check()
                if (automatic) repository.markChecked()
                mutableState.update {
                    it.copy(
                        plan = plan,
                        checking = false,
                        showPrompt = automatic &&
                            (!plan.model.installed || plan.packages.any {
                                it.available && !it.installed
                            }),
                        error = null
                    )
                }
            } catch (failure: Throwable) {
                if (automatic) repository.markChecked()
                mutableState.update {
                    it.copy(
                        checking = false,
                        showPrompt = automatic,
                        error = failure.message ?: "Installationsprüfung nicht verfügbar."
                    )
                }
            }
        }
    }
}
