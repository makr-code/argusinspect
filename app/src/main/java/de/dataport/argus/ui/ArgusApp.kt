package de.dataport.argus.ui

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.MediaRecorder
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.dataport.argus.BuildConfig
import de.dataport.argus.R
import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.data.local.DynamicFindingEntity
import de.dataport.argus.data.local.FollowUpItemEntity
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.local.CompletionReview
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.DisclosurePresentation
import de.dataport.argus.domain.model.FollowUpPresentation
import de.dataport.argus.domain.model.FollowUpKind
import de.dataport.argus.domain.model.FollowUpStatus
import de.dataport.argus.domain.model.HistoricalNoticePlacement
import de.dataport.argus.domain.model.InspectionSectionContext
import de.dataport.argus.domain.model.InspectionValidation
import de.dataport.argus.domain.model.MediaActionPresentation
import de.dataport.argus.domain.model.PackageMedia
import de.dataport.argus.domain.model.PresentationContainer
import de.dataport.argus.domain.model.PresentationPriority
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.QuestionBadge
import de.dataport.argus.domain.model.QuestionLayout
import de.dataport.argus.domain.model.ResolvedQuestionPresentation
import de.dataport.argus.domain.model.ResolvedSectionPresentation
import de.dataport.argus.domain.model.Section
import de.dataport.argus.domain.model.SectionLayout
import de.dataport.argus.domain.model.SectionSummaryField
import de.dataport.argus.domain.model.inspectionJsonText
import de.dataport.argus.domain.model.presentationPlan
import de.dataport.argus.domain.model.resolvedMeasureStates
import java.io.File
import java.util.Calendar
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private data class CaptureRequest(val file: File, val extension: String, val target: MediaTarget)
private data class FindingDialogRequest(
    val initial: DynamicFindingEntity? = null,
    val sectionId: String? = null
)
private data class InspectionMetadataRequest(
    val inspectionId: String,
    val initialData: InspectionStartData,
    val expectedLastModifiedAt: String
)
private data class RestoreRequest(val uri: Uri, val password: CharArray)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun ArgusApp(
    windowSizeClass: WindowSizeClass,
    vm: ArgusViewModel = hiltViewModel(),
    installerVm: FirstRunInstallerViewModel = hiltViewModel(),
    aiAssistantVm: AiAssistantViewModel = hiltViewModel(),
    reauthenticate: ((() -> Unit) -> Unit) = { it() }
) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val packages by vm.packages.collectAsState()
    val inspections by vm.inspections.collectAsState()
    val inspection by vm.inspection.collectAsState()
    val responses by vm.responses.collectAsState()
    val answerDrafts by vm.answerDrafts.collectAsState()
    val findings by vm.findings.collectAsState()
    val progress by vm.progress.collectAsState()
    val followUps by vm.followUps.collectAsState()
    val media by vm.media.collectAsState()
    val pendingMedia by vm.pendingMedia.collectAsState()
    val message by vm.message.collectAsState()
    val summaryDraft by vm.summaryDraft.collectAsState()
    val summaryBusy by vm.summaryBusy.collectAsState()
    val dashboard by vm.dashboard.collectAsState()
    val installerState by installerVm.state.collectAsState()
    val diagnosticEvents by vm.diagnosticEvents.collectAsState()
    val diagnosticsBusy by vm.diagnosticsBusy.collectAsState()
    val developmentAppLockEnabled by vm.developmentAppLockEnabled.collectAsState()
    val backupBusy by vm.backupBusy.collectAsState()
    val restoreReady by vm.restoreReady.collectAsState()
    var pendingPackage by remember { mutableStateOf<ChecklistPackage?>(null) }
    var selectedAttachment by remember { mutableStateOf<MediaAccessItem?>(null) }
    var archivePackageId by rememberSaveable { mutableStateOf<String?>(null) }
    var archivePackageVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var activeAssistantSectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var findingDialog by remember { mutableStateOf<FindingDialogRequest?>(null) }
    var deletingFinding by remember { mutableStateOf<DynamicFindingEntity?>(null) }
    var mediaRetargetRequest by remember { mutableStateOf<MediaAttachmentEntity?>(null) }
    var mediaInspectionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var mediaQuestionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var mediaFindingTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var captureFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    var captureInspectionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var captureExtension by rememberSaveable { mutableStateOf<String?>(null) }
    var captureQuestionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var captureFindingTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var captureReservationPending by remember { mutableStateOf(false) }
    var voiceRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var voiceTarget by remember { mutableStateOf<MediaTarget?>(null) }
    var permissionInspectionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionQuestionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionFindingTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var audioPermissionDialog by rememberSaveable { mutableStateOf<AudioPermissionDialogState?>(null) }
    var recordingVoice by remember { mutableStateOf(false) }
    var pendingVoiceMediaFileName by remember { mutableStateOf<String?>(null) }
    var pendingVoiceMediaInspectionId by remember { mutableStateOf<String?>(null) }
    var completionReview by remember { mutableStateOf<CompletionReview?>(null) }
    var inspectionMetadataRequest by remember { mutableStateOf<InspectionMetadataRequest?>(null) }
    var protectedExportDialog by remember { mutableStateOf(false) }
    var pendingProtectedPassword by remember { mutableStateOf<CharArray?>(null) }
    var encryptedImportUri by remember { mutableStateOf<Uri?>(null) }
    var backupExportDialog by remember { mutableStateOf(false) }
    var pendingBackupPassword by remember { mutableStateOf<CharArray?>(null) }
    var restorePasswordUri by remember { mutableStateOf<Uri?>(null) }
    var restoreRequest by remember { mutableStateOf<RestoreRequest?>(null) }
    val pendingProtectedPasswordState = rememberUpdatedState(pendingProtectedPassword)
    val pendingBackupPasswordState = rememberUpdatedState(pendingBackupPassword)
    val restoreRequestState = rememberUpdatedState(restoreRequest)
    DisposableEffect(Unit) {
        onDispose {
            pendingProtectedPasswordState.value?.fill(0.toChar())
            pendingBackupPasswordState.value?.fill(0.toChar())
            restoreRequestState.value?.password?.fill(0.toChar())
        }
    }
    var requestedInspectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectionBeforeStart by rememberSaveable { mutableStateOf<String?>(null) }
    var waitingForStartedInspection by rememberSaveable { mutableStateOf(false) }
    val visibleInspection = inspection?.takeIf { current ->
        if (waitingForStartedInspection) current.inspectionId != inspectionBeforeStart
        else current.inspectionId == requestedInspectionId
    }
    LaunchedEffect(visibleInspection?.inspectionId, waitingForStartedInspection) {
        if (waitingForStartedInspection && visibleInspection != null) {
            requestedInspectionId = visibleInspection.inspectionId
            inspectionBeforeStart = null
            waitingForStartedInspection = false
        }
    }
    LaunchedEffect(dashboard !is DashboardUiState.Loading) {
        if (dashboard !is DashboardUiState.Loading) installerVm.checkFirstRun()
    }
    LaunchedEffect(installerState.plan?.model?.installed) {
        if (installerState.plan?.model?.installed == true) aiAssistantVm.refreshModels()
    }
    val inspectionDataReady = visibleInspection?.let { active ->
        responses.all { it.inspectionId == active.inspectionId } &&
            findings.all { it.inspectionId == active.inspectionId } &&
            followUps.all { it.inspectionId == active.inspectionId } &&
            media.all { it.inspectionId == active.inspectionId } &&
            progress.all { it.inspectionId == active.inspectionId }
    } == true
    val readOnly = visibleInspection?.status == "completed"
    val requestedInspectionIdState = rememberUpdatedState(requestedInspectionId)
    val readOnlyState = rememberUpdatedState(readOnly)
    LaunchedEffect(visibleInspection?.inspectionId, readOnly) {
        if (readOnly || mediaRetargetRequest?.inspectionId != visibleInspection?.inspectionId) {
            mediaRetargetRequest = null
        }
    }
    val voiceRegistrationPending = pendingVoiceMediaFileName != null &&
        pendingVoiceMediaInspectionId == visibleInspection?.inspectionId
    LaunchedEffect(pendingVoiceMediaFileName, pendingVoiceMediaInspectionId, media, message) {
        val fileName = pendingVoiceMediaFileName
        val targetInspectionId = pendingVoiceMediaInspectionId
        if (fileName != null && targetInspectionId != null) {
            val saved = media.any {
                it.inspectionId == targetInspectionId && it.fileName == fileName
            }
            if (saved || message != null) {
                pendingVoiceMediaFileName = null
                pendingVoiceMediaInspectionId = null
            }
        }
    }

    fun clearCaptureRequest() {
        captureFilePath = null
        captureInspectionTarget = null
        captureExtension = null
        captureQuestionTarget = null
        captureFindingTarget = null
    }

    fun currentCaptureRequest(): CaptureRequest? {
        val path = captureFilePath ?: return null
        val extension = captureExtension ?: return null
        val inspectionId = captureInspectionTarget ?: return null
        return CaptureRequest(
            File(path), extension,
            MediaTarget(inspectionId, captureQuestionTarget, captureFindingTarget)
        )
    }

    fun finishCapture(success: Boolean) {
        val request = currentCaptureRequest()
        clearCaptureRequest()
        if (request == null) return
        if (success) {
            vm.registerCapturedMedia(request.file, request.extension, request.target)
        } else {
            vm.reconcilePendingMedia()
            Toast.makeText(
                context, "Aufnahme abgebrochen. Nicht leere Dateien können unter „Medienwiederherstellung“ zugeordnet werden.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        finishCapture(success)
    }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { success ->
        finishCapture(success)
    }
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = mediaInspectionTarget?.let { MediaTarget(it, mediaQuestionTarget, mediaFindingTarget) }
        mediaInspectionTarget = null
        mediaQuestionTarget = null
        mediaFindingTarget = null
        if (uri != null && target != null) vm.importMedia(uri, target)
    }
    fun pickMedia(target: MediaTarget) {
        if (mediaInspectionTarget != null) return
        mediaInspectionTarget = target.inspectionId
        mediaQuestionTarget = target.questionId
        mediaFindingTarget = target.findingId
        runCatching { mediaPicker.launch(documentTypes) }.onFailure {
            mediaInspectionTarget = null
            mediaQuestionTarget = null
            mediaFindingTarget = null
            Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
        }
    }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importZip(uri) { encryptedImportUri = uri }
    }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) vm.exportInspection(uri)
    }
    val templateExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) vm.exportPackageTemplate(uri)
    }
    val protectedExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = pendingProtectedPassword
        pendingProtectedPassword = null
        if (uri != null && password != null) {
            vm.exportInspectionProtected(uri, password)
        } else {
            password?.fill(0.toChar())
        }
    }
    val diagnosticExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) vm.exportDiagnostics(uri)
    }
    val backupExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = pendingBackupPassword
        pendingBackupPassword = null
        if (uri != null && password != null) vm.createBackup(uri, password)
        else password?.fill(0.toChar())
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restorePasswordUri = uri
    }
    fun currentPermissionTarget(): MediaTarget? = permissionInspectionTarget?.let {
        MediaTarget(it, permissionQuestionTarget, permissionFindingTarget)
    }

    fun clearPermissionTarget() {
        permissionInspectionTarget = null
        permissionQuestionTarget = null
        permissionFindingTarget = null
    }

    fun clearPermissionRequest() {
        clearPermissionTarget()
        audioPermissionDialog = null
    }

    fun permissionTargetStillValid(target: MediaTarget) =
        requestedInspectionIdState.value == target.inspectionId &&
            (visibleInspection == null || !readOnlyState.value)

    fun startReservedVoice(target: MediaTarget) {
        captureReservationPending = true
        vm.reserveCaptureFile(
            target,
            "m4a",
            onReserved = { destination ->
                captureReservationPending = false
                if (!permissionTargetStillValid(target)) {
                    vm.reconcilePendingMedia()
                    audioPermissionDialog = AudioPermissionDialogState.STALE
                    return@reserveCaptureFile
                }
                runCatching {
                    voiceTarget = target
                    voiceFile = destination.first
                    val recorder = MediaRecorder()
                    voiceRecorder = recorder
                    recorder.apply {
                        setAudioSource(MediaRecorder.AudioSource.MIC)
                        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                        setOutputFile(destination.first.absolutePath)
                        prepare()
                        start()
                    }
                    recordingVoice = true
                }.onFailure {
                    runCatching { voiceRecorder?.release() }
                    voiceRecorder = null
                    voiceFile = null
                    voiceTarget = null
                    recordingVoice = false
                    vm.reconcilePendingMedia()
                    Toast.makeText(
                        context,
                        (it.message ?: "Sprachnotiz konnte nicht gestartet werden.") +
                            "\nNicht leere Aufnahmen sind anschließend wiederherstellbar.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onFailed = { captureReservationPending = false }
        )
    }

    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = currentPermissionTarget()
        val shouldShowRationale = context.findActivity()?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(
                it,
                Manifest.permission.RECORD_AUDIO
            )
        } == true
        when (
            decideAudioPermission(
                granted,
                shouldShowRationale,
                target != null && permissionTargetStillValid(target)
            )
        ) {
            AudioPermissionOutcome.GRANT_START -> {
                val grantedTarget = requireNotNull(target)
                clearPermissionRequest()
                startReservedVoice(grantedTarget)
            }
            AudioPermissionOutcome.DENY_RETRY ->
                audioPermissionDialog = AudioPermissionDialogState.RETRY
            AudioPermissionOutcome.DENY_SETTINGS ->
                audioPermissionDialog = AudioPermissionDialogState.SETTINGS
            AudioPermissionOutcome.DENY_STALE -> {
                clearPermissionTarget()
                audioPermissionDialog = AudioPermissionDialogState.STALE
            }
        }
    }

    fun launchAudioPermissionRequest(target: MediaTarget) {
        if (permissionInspectionTarget != null) {
            Toast.makeText(context, "Die Mikrofonberechtigung wird bereits geprüft.", Toast.LENGTH_SHORT).show()
            return
        }
        permissionInspectionTarget = target.inspectionId
        permissionQuestionTarget = target.questionId
        permissionFindingTarget = target.findingId
        runCatching { audioPermission.launch(Manifest.permission.RECORD_AUDIO) }.onFailure {
            clearPermissionRequest()
            Toast.makeText(
                context,
                it.message ?: "Die Mikrofonberechtigung konnte nicht angefragt werden.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
    val selectedPackage = remember(
        visibleInspection?.packageId,
        visibleInspection?.packageVersion,
        packages
    ) {
        visibleInspection?.let { current ->
            packages.firstOrNull {
                it.packageId == current.packageId && it.packageVersion == current.packageVersion
            }?.let {
                runCatching { Json.decodeFromString<ChecklistPackage>(it.packageJson) }.getOrNull()
            }
        }
    }
    val presentationPlan = remember(selectedPackage) { selectedPackage?.presentationPlan() }
    val assistantInspectionContext = remember(
        visibleInspection,
        selectedPackage,
        responses,
        progress,
        findings,
        activeAssistantSectionId
    ) {
        visibleInspection?.let { current ->
            AiInspectionContext(
                inspectionId = current.inspectionId,
                status = current.status,
                responseCount = responses.size,
                answeredQuestionCount = responses
                    .filter { it.fieldId == "answer" && it.valueJson.trim().isNotEmpty() }
                    .map { it.questionId }
                    .toSet()
                    .size,
                sectionCount = selectedPackage?.sections?.size ?: 0,
                questionCount = selectedPackage?.sections?.sumOf { it.questions.size } ?: 0,
                completedSectionCount = progress.count { it.status == "completed" },
                activeSectionId = activeAssistantSectionId,
                findingIds = findings.mapTo(mutableSetOf()) { it.findingId }
            )
        }
    }

    fun capture(extension: String, target: MediaTarget) {
        if (captureFilePath != null || captureReservationPending) {
            Toast.makeText(context, "Eine Aufnahme ist bereits geöffnet.", Toast.LENGTH_SHORT).show()
            return
        }
        captureReservationPending = true
        vm.reserveCaptureFile(
            target,
            extension,
            onReserved = { destination ->
                captureReservationPending = false
                runCatching {
                    captureFilePath = destination.first.absolutePath
                    captureInspectionTarget = target.inspectionId
                    captureExtension = extension
                    captureQuestionTarget = target.questionId
                    captureFindingTarget = target.findingId
                    if (extension == "jpg") {
                        photoLauncher.launch(destination.second)
                    } else {
                        videoLauncher.launch(destination.second)
                    }
                }.onFailure {
                    clearCaptureRequest()
                    vm.reconcilePendingMedia()
                    Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
                }
            },
            onFailed = { captureReservationPending = false }
        )
    }

    fun stopVoice() {
        val file = voiceFile
        val recorder = voiceRecorder
        val stopped = recorder?.let { runCatching { it.stop() }.isSuccess } ?: false
        runCatching { recorder?.release() }
        voiceRecorder = null
        recordingVoice = false
        voiceFile = null
        if (file != null) {
            val target = voiceTarget
            if (stopped && target != null) {
                pendingVoiceMediaFileName = file.name
                pendingVoiceMediaInspectionId = target.inspectionId
                vm.clearMessage()
                vm.registerCapturedMedia(file, "m4a", target)
            } else {
                vm.reconcilePendingMedia()
                Toast.makeText(
                    context, "Sprachnotiz konnte nicht abgeschlossen werden. Nicht leere Aufnahmen sind wiederherstellbar.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        voiceTarget = null
    }

    fun toggleVoice(target: MediaTarget) {
        if (recordingVoice) {
            stopVoice()
        } else {
            if (captureReservationPending) {
                Toast.makeText(context, "Eine Aufnahme wird vorbereitet.", Toast.LENGTH_SHORT).show()
                return
            }
            if (permissionInspectionTarget != null) {
                Toast.makeText(context, "Die Mikrofonberechtigung wird bereits geprüft.", Toast.LENGTH_SHORT).show()
                return
            }
            launchAudioPermissionRequest(target)
        }
    }

    val voiceRecordingState = rememberUpdatedState(recordingVoice)
    val stopVoiceAction = rememberUpdatedState { stopVoice() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && voiceRecordingState.value) stopVoiceAction.value()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (voiceRecordingState.value) stopVoiceAction.value()
            vm.cancelCompletionReview()
        }
    }

    ArgusTheme {
        MediaAccessDialogs(selectedAttachment) { selectedAttachment = null }
        audioPermissionDialog?.let { state ->
            AudioPermissionDialog(
                state = state,
                onRetry = {
                    val target = currentPermissionTarget()
                    if (target == null || !permissionTargetStillValid(target)) {
                        clearPermissionTarget()
                        audioPermissionDialog = AudioPermissionDialogState.STALE
                    } else {
                        audioPermissionDialog = null
                        runCatching {
                            audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }.onFailure {
                            clearPermissionRequest()
                            Toast.makeText(
                                context,
                                it.message ?: "Die Mikrofonberechtigung konnte nicht erneut angefragt werden.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                },
                onOpenSettings = {
                    val target = currentPermissionTarget()
                    clearPermissionRequest()
                    if (target != null && !permissionTargetStillValid(target)) {
                        audioPermissionDialog = AudioPermissionDialogState.STALE
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                            )
                        }.onFailure {
                            Toast.makeText(
                                context,
                                it.message ?: "Die App-Einstellungen konnten nicht geöffnet werden.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                },
                onDismiss = ::clearPermissionRequest
            )
        }
        if (message != null) AlertDialog(
            onDismissRequest = vm::clearMessage,
            title = { Text("Hinweis") }, text = { Text(message.orEmpty()) },
            confirmButton = { TextButton(onClick = vm::clearMessage) { Text("OK") } }
        )
        if (backupExportDialog) {
            PasswordDialog(
                title = "ARGUS-Sicherung erstellen",
                confirmationRequired = true,
                explanation = "Alle Kontrollen, Pakete und Medien werden geschützt exportiert. Verwenden Sie mindestens 12 Zeichen; das Passwort kann nicht wiederhergestellt werden.",
                confirmLabel = "Weiter",
                onDismiss = { backupExportDialog = false },
                onConfirm = { password ->
                    pendingBackupPassword = password
                    backupExportDialog = false
                    runCatching { backupExportPicker.launch("argus-sicherung.argusbackup") }
                        .onFailure {
                            pendingBackupPassword?.fill(0.toChar())
                            pendingBackupPassword = null
                            Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
                        }
                }
            )
        }
        restorePasswordUri?.let { uri ->
            PasswordDialog(
                title = "ARGUS-Sicherung wiederherstellen",
                confirmationRequired = false,
                explanation = "Geben Sie das Passwort der .argusbackup-Datei ein. Die Sicherung wird vollständig geprüft, bevor vorhandene Daten ersetzt werden.",
                confirmLabel = "Prüfen",
                onDismiss = { restorePasswordUri = null },
                onConfirm = { password ->
                    restorePasswordUri = null
                    restoreRequest = RestoreRequest(uri, password)
                }
            )
        }
        restoreRequest?.let { request ->
            AlertDialog(
                onDismissRequest = {
                    request.password.fill(0.toChar())
                    restoreRequest = null
                },
                title = { Text("Vorhandene Daten ersetzen?") },
                text = {
                    Text("Die aktuelle Datenbank und alle lokalen Paket- und Mediendaten werden nach erfolgreicher Prüfung ersetzt. Die App muss anschließend beendet und manuell erneut geöffnet werden. Bei einem Installationsfehler werden die Originaldaten wiederhergestellt.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        restoreRequest = null
                        vm.restoreBackup(request.uri, request.password)
                    }) { Text("Wiederherstellen") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        request.password.fill(0.toChar())
                        restoreRequest = null
                    }) { Text("Abbrechen") }
                }
            )
        }
        if (restoreReady) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Wiederherstellung vorbereitet") },
                text = { Text("Die Sicherung ist gültig. Beenden Sie ARGUS jetzt und öffnen Sie die App anschließend erneut. Erst beim nächsten Start wird die vorbereitete Wiederherstellung übernommen.") },
                confirmButton = {
                    TextButton(onClick = {
                        context.findActivity()?.finishAffinity()
                        Process.killProcess(Process.myPid())
                    }) {
                        Text("App jetzt beenden")
                    }
                }
            )
        }
        if (protectedExportDialog) {
            PasswordDialog(
                title = "Kontrolldaten geschützt exportieren",
                confirmationRequired = true,
                explanation = "Die portierbare .argus-Datei wird mit AES-256-GCM geschützt. Verwenden Sie mindestens 12 Zeichen. Das Passwort kann nicht wiederhergestellt werden.",
                confirmLabel = "Weiter",
                onDismiss = { protectedExportDialog = false },
                onConfirm = { password ->
                    pendingProtectedPassword = password
                    protectedExportDialog = false
                    runCatching {
                        protectedExportPicker.launch("argus-kontrolldaten.argus")
                    }.onFailure {
                        pendingProtectedPassword?.fill(0.toChar())
                        pendingProtectedPassword = null
                        Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
                    }
                }
            )
        }
        encryptedImportUri?.let { uri ->
            PasswordDialog(
                title = "Geschütztes Paket importieren",
                confirmationRequired = false,
                explanation = "Geben Sie das Passwort der portierbaren .argus-Datei ein. Es wird weder gespeichert noch kann es wiederhergestellt werden.",
                confirmLabel = "Importieren",
                onDismiss = { encryptedImportUri = null },
                onConfirm = { password ->
                    encryptedImportUri = null
                    vm.importZipEncrypted(uri, password)
                }
            )
        }
        pendingPackage?.let { pkg ->
            StartDialog(pkg.title, onDismiss = { pendingPackage = null }) { data ->
                completionReview = null
                inspectionBeforeStart = requestedInspectionId
                waitingForStartedInspection = true
                vm.start(pkg, data) { nav.navigate("inspection") }
                pendingPackage = null
            }
        }
        findingDialog?.let { request ->
            FindingDialog(
                sections = selectedPackage?.sections.orEmpty(),
                initial = request.initial,
                initialSectionId = request.sectionId,
                onDismiss = { findingDialog = null },
                onSave = { sectionId, findingId, category, location, text, operator, evidence, status, action, responsible, dueDate ->
                    vm.saveFinding(
                        sectionId, category, location, text, operator, evidence, status, action,
                        responsible, dueDate, findingId
                    )
                    findingDialog = null
                }
            )
        }
        deletingFinding?.let { finding ->
            AlertDialog(
                onDismissRequest = { deletingFinding = null },
                title = { Text("Feststellung löschen") },
                text = { Text("„${finding.findingText}“ wirklich löschen?") },
                confirmButton = {
                    TextButton(onClick = {
                        vm.deleteFinding(finding.findingId)
                        deletingFinding = null
                    }) { Text("Löschen") }
                },
                dismissButton = {
                    TextButton(onClick = { deletingFinding = null }) { Text("Abbrechen") }
                }
            )
        }
        mediaRetargetRequest?.takeIf {
            !readOnly && it.inspectionId == visibleInspection?.inspectionId
        }?.let { attachment ->
            MediaRetargetDialog(
                attachment = attachment,
                packageQuestions = selectedPackage?.sections?.flatMap { it.questions }.orEmpty(),
                findings = findings.filter { it.inspectionId == attachment.inspectionId },
                onDismiss = { mediaRetargetRequest = null },
                onSave = { target ->
                    vm.retargetMedia(attachment, target)
                    mediaRetargetRequest = null
                }
            )
        }
        completionReview?.let { review -> AlertDialog(
            onDismissRequest = { completionReview = null; vm.cancelCompletionReview() },
            title = { Text("Kontrolle abschließen") },
            text = { Text(review.warnings.joinToString("\n").ifBlank { "Die Kontrolle wird abgeschlossen." }) },
            confirmButton = {
                TextButton(onClick = {
                    vm.completeInspection(review)
                    completionReview = null
                }, modifier = Modifier.testTag("inspection-complete-confirm")) {
                    Text(if (review.warnings.isEmpty()) "Abschließen" else "Trotzdem abschließen")
                }
            },
            dismissButton = { TextButton(onClick = { completionReview = null; vm.cancelCompletionReview() }) { Text("Zurück") } }
        ) }
        inspectionMetadataRequest?.let { request ->
            InspectionMetadataDialog(
                initialData = request.initialData,
                onDismiss = { inspectionMetadataRequest = null },
                onSave = { data ->
                    vm.saveInspectionMetadata(
                        request.inspectionId, data, request.expectedLastModifiedAt
                    ) {
                        if (inspectionMetadataRequest?.inspectionId == request.inspectionId) {
                            inspectionMetadataRequest = null
                        }
                    }
                }
            )
        }
        if (installerState.showPrompt) {
            FirstRunInstallerDialog(
                state = installerState,
                onLicenseAccepted = installerVm::setLicenseAccepted,
                onInstall = installerVm::install,
                onCancel = installerVm::cancelInstall,
                onDismiss = installerVm::dismiss
            )
        }
        Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
        AppNavigation(nav, windowSizeClass.widthSizeClass) {
        NavHost(navController = nav, startDestination = "home") {
            composable("home") {
                Page("ARGUS", showTitle = false) {
                    DashboardScreen(
                        state = dashboard,
                        onOpenInspection = { id ->
                            requestedInspectionId = id
                            inspectionBeforeStart = null
                            waitingForStartedInspection = false
                            vm.select(id)
                            nav.navigate("inspection")
                        },
                        onStartInspection = { nav.navigate("packages/working") },
                        onShowDrafts = { nav.navigate("inspections/open") },
                        onShowCompleted = { nav.navigate("inspections/completed") }
                    )
                }
            }
            composable("packages/{filter}") { entry ->
                Page("Checklistenpakete", showTitle = false) {
                    PackageOverview(
                        packages = packages,
                        initialFilter = PackageFilter.fromRoute(entry.arguments?.getString("filter")),
                        onImport = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                        onExportTemplate = {
                            templateExportPicker.launch("argus-paketvorlage.zip")
                        },
                        onImportDemo = { vm.importDemo(working = it) },
                        onSelect = { pkg, archived ->
                            if (archived) {
                                archivePackageId = pkg.packageId
                                archivePackageVersion = pkg.packageVersion
                                nav.navigate("archive")
                            } else {
                                pendingPackage = pkg
                            }
                        },
                        onBack = { nav.popBackStack() }
                    )
                }
            }
            composable("archive") {
                val entity = packages.firstOrNull {
                    it.packageId == archivePackageId && it.packageVersion == archivePackageVersion
                }
                val archive = entity?.let { runCatching { Json.decodeFromString<ChecklistPackage>(it.packageJson) }.getOrNull() }
                if (archive == null) {
                    Page("Inspektionsakte") {
                        Text("Die ausgewählte Inspektionsakte ist nicht verfügbar.")
                        TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                    }
                } else {
                    ArchivedInspectionScreen(
                        archive,
                        nav,
                        windowSizeClass.widthSizeClass,
                        onBack = { nav.popBackStack() }
                    )
                }
            }
            composable("inspections/{filter}") { entry ->
                Page("Kontrollen", showTitle = false) {
                    InspectionOverview(
                        inspections = inspections,
                        packages = packages,
                        initialFilter = InspectionFilter.fromRoute(entry.arguments?.getString("filter")),
                        onSelect = { id ->
                            requestedInspectionId = id
                            inspectionBeforeStart = null
                            waitingForStartedInspection = false
                            completionReview = null
                            vm.select(id)
                            nav.navigate("inspection")
                        },
                        onBack = { nav.popBackStack() }
                    )
                }
            }
            composable("recovery") {
                Page("Medienwiederherstellung", showTitle = false) {
                    PendingMediaScreen(
                        pendingMedia = pendingMedia,
                        inspections = inspections,
                        packages = packages,
                        onRetry = vm::retryPendingMedia,
                        onDiscard = vm::discardPendingMedia,
                        onReconcile = vm::reconcilePendingMedia,
                        onBack = { nav.popBackStack() }
                    )
                }
            }
            composable("diagnostics") {
                LaunchedEffect(Unit) { vm.refreshDiagnostics() }
                Page("Diagnose", showTitle = false) {
                    DiagnosticsScreen(
                        events = diagnosticEvents,
                        busy = diagnosticsBusy,
                        developmentAppLockEnabled = developmentAppLockEnabled,
                        onDevelopmentAppLockEnabled = vm::setDevelopmentAppLockEnabled,
                        onRefresh = vm::refreshDiagnostics,
                        onClear = vm::clearDiagnostics,
                        onExport = {
                            reauthenticate {
                                diagnosticExportPicker.launch("argus-diagnostics.zip")
                            }
                        }
                    )
                }
            }
            composable("installer") {
                LaunchedEffect(Unit) { installerVm.checkManually() }
                Page("Installationen", showTitle = false, scroll = false) {
                    InstallerScreen(
                        state = installerState,
                        onLicenseAccepted = installerVm::setLicenseAccepted,
                        onInstall = installerVm::install,
                        onCancel = installerVm::cancelInstall,
                        onCheck = installerVm::checkManually
                    )
                }
            }
            composable("app-update") {
                Page("App-Update", showTitle = false) {
                    AppUpdateScreen()
                }
            }
            if (BuildConfig.DEBUG) {
                composable("ai-assistant") {
                    Page("Lokaler KI-Assistent", showTitle = false, scroll = false) {
                        val activeInspection = visibleInspection
                        val context = activeInspection?.let { current ->
                            val questionIds = responses.map { it.questionId }.toSet()
                            AiInspectionContext(
                                inspectionId = current.inspectionId,
                                status = current.status,
                                responseCount = responses.size,
                                answeredQuestionCount = questionIds.size,
                                sectionCount = selectedPackage?.sections?.size ?: 0,
                                questionCount = selectedPackage?.sections
                                    ?.sumOf { it.questions.size } ?: 0,
                                completedSectionCount = progress.count { it.status == "completed" },
                                findingIds = findings.mapTo(mutableSetOf()) { it.findingId }
                            )
                        }
                        AiAssistantScreen(
                            selectedPackage,
                            context,
                            onApplyProposal = { proposal ->
                                when (proposal) {
                                    is de.dataport.argus.ai.FindingProposal ->
                                        vm.applyAiFindingProposal(proposal)
                                    is de.dataport.argus.ai.FollowUpProposal ->
                                        vm.applyAiFollowUpProposal(proposal)
                                }
                            }
                        )
                    }
                }
                composable("ai-benchmark") {
                    Page("LiteRT-LM-Benchmark", showTitle = false, scroll = false) {
                        AiBenchmarkScreen()
                    }
                }
            }
            composable("backup") {
                Page("Datensicherung", showTitle = false) {
                    Text("Erstellen Sie eine verschlüsselte Sicherung von Datenbank, Paketarchiven, Paketmedien und Kontrollenmedien oder stellen Sie eine zuvor exportierte .argusbackup-Datei wieder her.")
                    Button(
                        enabled = !backupBusy,
                        onClick = { reauthenticate { backupExportDialog = true } },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Sicherung erstellen") }
                    Button(
                        enabled = !backupBusy,
                        onClick = {
                            reauthenticate {
                                runCatching {
                                    restorePicker.launch(
                                        arrayOf("application/octet-stream", "application/zip")
                                    )
                                }.onFailure {
                                    Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Sicherung wiederherstellen") }
                    if (backupBusy) Text("Sicherung wird verarbeitet …")
                }
            }
            composable("inspection") {
                InspectionNavigation(
                    navController = nav,
                    widthSizeClass = windowSizeClass.widthSizeClass,
                    inspectionId = visibleInspection?.inspectionId,
                    sections = selectedPackage?.sections.orEmpty().takeIf { inspectionDataReady }.orEmpty(),
                    progress = progress,
                    responses = responses,
                    reviewFieldId = selectedPackage?.presentation?.inspection?.reviewFieldId,
                    onSummary = {
                        if (recordingVoice) stopVoice()
                        nav.navigate("summary")
                    },
                    onVisibleSectionChanged = { activeAssistantSectionId = it }
                ) { sectionRequest, visibility ->
                val sectionScrollState = rememberScrollState()
                Page("Kontrolle", showTitle = false, scrollState = sectionScrollState) {
                    val activeInspection = visibleInspection
                    if (activeInspection == null || !inspectionDataReady) {
                        Text("Kontrolle wird geladen …")
                        TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                    } else if (selectedPackage == null || presentationPlan == null) {
                        Text("Das Kontrollpaket oder seine Präsentationsdefinition ist nicht verfügbar.")
                        TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                    } else {
                    val activePackage = selectedPackage
                    val activePresentation = presentationPlan
                    Text("Aktenzeichen: ${activeInspection.fileNumber}")
                    Button(
                        enabled = !readOnly,
                        onClick = { findingDialog = FindingDialogRequest() }
                    ) { Text("Feststellung hinzufügen") }
                    var tagQuery by remember(activePackage.packageId, activePackage.packageVersion) {
                        mutableStateOf("")
                    }
                    var selectedTags by remember(activePackage.packageId, activePackage.packageVersion) {
                        mutableStateOf<Map<String, Set<String>>>(emptyMap())
                    }
                    var alphabeticalTags by remember(activePackage.packageId, activePackage.packageVersion) {
                        mutableStateOf(false)
                    }
                    InspectionTagFilterPanel(
                        activePackage.tagCategories,
                        tagQuery,
                        selectedTags,
                        alphabeticalTags,
                        { tagQuery = it },
                        { selectedTags = it },
                        { alphabeticalTags = it }
                    )
                    val visibleKnowledgeQuestionIds = activePackage.sections.flatMap { section ->
                        filterQuestions(
                            section.questions,
                            section.title,
                            activePackage.tagCategories,
                            selectedTags,
                            tagQuery,
                            alphabeticalTags
                        ).map { it.id }
                    }.toSet()
                    KnowledgeBasePanel(activePackage.knowledgeFacts, visibleKnowledgeQuestionIds)
                    var visibleQuestionCount = 0
                    activePackage.sections.forEach sectionLoop@{ section ->
                        val visibleQuestions = filterQuestions(
                            section.questions,
                            section.title,
                            activePackage.tagCategories,
                            selectedTags,
                            tagQuery,
                            alphabeticalTags
                        )
                        visibleQuestionCount += visibleQuestions.size
                        val forceVisible = sectionRequest?.sectionId == section.id
                        if (visibleQuestions.isEmpty() && !forceVisible) return@sectionLoop
                        val sectionPresentation = activePresentation.sections[section.id]
                            ?: error("Für Abschnitt '${section.id}' fehlt die Präsentationsdefinition.")
                        var expanded by remember(section.id, sectionPresentation.initiallyExpanded) {
                            mutableStateOf(sectionPresentation.initiallyExpanded)
                        }
                        LaunchedEffect(sectionRequest) {
                            if (sectionRequest?.sectionId == section.id) {
                                expanded = true
                                withFrameNanos { }
                                visibility.scrollToSection(section.id, sectionScrollState)
                            }
                        }
                        val answered = section.questions.count { q -> responseValue(responses, q.id, "answer").isNotBlank() }
                        val sectionStatus = progress.firstOrNull { it.sectionId == section.id }?.status ?: "offen"
                        val sectionFindings = findings.filter { it.sectionId == section.id }
                        PresentationSurface(sectionPresentation.container) {
                            Column(visibility.sectionModifier(section.id).padding(12.dp)) {
                                val deviations = section.questions.count {
                                    responseValue(responses, it.id, "answer") == "Abweichung"
                                }
                                val notCheckable = section.questions.count {
                                    responseValue(responses, it.id, "answer") == "Nicht prüfbar"
                                }
                                if (activePresentation.sectionLayout == SectionLayout.ACCORDION) {
                                    SectionHeader(
                                        section.id,
                                        title = section.title,
                                        expanded = expanded,
                                        status = sectionStatus,
                                        answered = answered,
                                        questionCount = section.questions.size,
                                        deviations = deviations,
                                        notCheckable = notCheckable,
                                        findings = sectionFindings.size,
                                        fields = sectionPresentation.summaryFields,
                                        onToggle = { expanded = !expanded }
                                    )
                                } else {
                                    SectionHeader(
                                        section.id,
                                        title = section.title,
                                        expanded = true,
                                        status = sectionStatus,
                                        answered = answered,
                                        questionCount = section.questions.size,
                                        deviations = deviations,
                                        notCheckable = notCheckable,
                                        findings = sectionFindings.size,
                                        fields = sectionPresentation.summaryFields,
                                        onToggle = null
                                    )
                                }
                                if (activePresentation.sectionLayout == SectionLayout.SEQUENTIAL || expanded) {
                                    val sectionContext = activePackage.sectionContexts[section.id]
                                    if (sectionContext != null &&
                                        sectionPresentation.historicalNoticePlacement ==
                                        HistoricalNoticePlacement.BEFORE_QUESTIONS
                                    ) {
                                        HistoricalNotice(
                                            section.id,
                                            sectionContext,
                                            sectionPresentation,
                                            activePackage
                                        )
                                    }
                                    (if (forceVisible && visibleQuestions.isEmpty()) section.questions
                                    else visibleQuestions).forEach { q ->
                                        val questionPresentation = activePresentation.questions[q.id]
                                            ?: error("Für Prüfpunkt '${q.id}' fehlt die Präsentationsdefinition.")
                                        key(activeInspection.inspectionId, q.id) {
                                            QuestionCard(
                                                q, activePackage.schemas[q.responseSchema]?.type.orEmpty(),
                                                activePackage.schemas[q.responseSchema]?.options.orEmpty(),
                                                questionPresentation,
                                                activePackage.tagCategories,
                                                activePackage.presentation.inspection.reviewFieldId,
                                                responses, media.filter { it.questionId == q.id },
                                                activePackage.packagedMedia,
                                                warnings = sectionWarnings(
                                                    listOf(q), responses, media, activePackage.schemas
                                                ),
                                                drafts = answerDrafts.filterKeys {
                                                    it.inspectionId == activeInspection.inspectionId && it.questionId == q.id
                                                }.mapKeys { it.key.fieldId },
                                                recording = recordingVoice && voiceTarget?.inspectionId == activeInspection.inspectionId && voiceTarget?.questionId == q.id,
                                                voiceEnabled = (!readOnly && !recordingVoice) ||
                                                    (recordingVoice && voiceTarget?.inspectionId == activeInspection.inspectionId && voiceTarget?.questionId == q.id),
                                                readOnly = readOnly,
                                                onOpenMedia = { selectedAttachment = MediaAccessItem.Inspection(it) },
                                                onRetargetMedia = { mediaRetargetRequest = it },
                                                onOpenPackagedMedia = {
                                                    selectedAttachment = MediaAccessItem.Packaged(it)
                                                },
                                                onSave = { field, value -> vm.saveResponseValue(section.id, q.id, field, value) },
                                                onPhoto = { capture("jpg", MediaTarget(activeInspection.inspectionId, questionId = q.id)) },
                                                onVideo = { capture("mp4", MediaTarget(activeInspection.inspectionId, questionId = q.id)) },
                                                onDocument = { pickMedia(MediaTarget(activeInspection.inspectionId, questionId = q.id)) },
                                                onVoice = { toggleVoice(MediaTarget(activeInspection.inspectionId, questionId = q.id)) }
                                            )
                                        }
                                    }
                                    if (sectionContext != null &&
                                        sectionPresentation.historicalNoticePlacement ==
                                        HistoricalNoticePlacement.AFTER_QUESTIONS
                                    ) {
                                        HistoricalNotice(
                                            section.id,
                                            sectionContext,
                                            sectionPresentation,
                                            activePackage
                                        )
                                    }
                                    val warnings = sectionWarnings(
                                        section.questions,
                                        responses,
                                        media,
                                        activePackage.schemas
                                    )
                                    if (warnings.isNotEmpty()) {
                                        Card(
                                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                            colors = CardDefaults.cardColors(
                                                containerColor = MaterialTheme.colorScheme.errorContainer
                                            )
                                        ) {
                                            Column(
                                                Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    "${warnings.size} offene Angabe${if (warnings.size == 1) "" else "n"}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                                warnings.forEach {
                                                    Text(
                                                        "• $it",
                                                        color = MaterialTheme.colorScheme.onErrorContainer
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Button(
                                        enabled = !readOnly,
                                        modifier = Modifier.testTag("section-confirm:${section.id}"),
                                        onClick = { vm.confirmSection(section.id, warnings.isNotEmpty(), warnings) }
                                    ) {
                                        Text(if (warnings.isNotEmpty()) "Abschnitt als unvollständig markieren" else "Abschnitt als bearbeitet markieren")
                                    }
                                    TextButton(
                                        enabled = !readOnly,
                                        onClick = {
                                            findingDialog = FindingDialogRequest(sectionId = section.id)
                                        }
                                    ) { Text("Feststellung in diesem Abschnitt hinzufügen") }
                                }
                            }
                        }
                    }
                    if (visibleQuestionCount == 0) {
                        Text("Keine Prüfpunkte entsprechen den aktuellen Filterkriterien.")
                    }
                    Text("Zusatzfeststellungen: ${findings.size}", style = MaterialTheme.typography.titleMedium)
                    findings.forEach { finding ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text("${finding.category}: ${finding.findingText}")
                                Text(
                                    "Abschnitt: " +
                                        (activePackage.sections.firstOrNull {
                                            it.id == finding.sectionId
                                        }?.title ?: "Nicht zugeordnet")
                                )
                                Text("Einordnung: ${finding.assessment.ifBlank { "nicht bewertet" }}")
                                Text("Ort: ${inspectionJsonText(finding.locationJson)}")
                                finding.evidence.takeIf(String::isNotBlank)?.let { Text("Nachweis: $it") }
                                if (!readOnly) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = {
                                            findingDialog = FindingDialogRequest(initial = finding)
                                        }) { Text("Bearbeiten") }
                                        TextButton(onClick = { deletingFinding = finding }) {
                                            Text("Löschen")
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { capture("jpg", MediaTarget(activeInspection.inspectionId, findingId = finding.findingId)) }) { Text("Foto") }
                                        TextButton(onClick = { capture("mp4", MediaTarget(activeInspection.inspectionId, findingId = finding.findingId)) }) { Text("Video") }
                                        TextButton(onClick = {
                                            pickMedia(MediaTarget(activeInspection.inspectionId, findingId = finding.findingId))
                                        }) { Text("Datei") }
                                        TextButton(
                                            enabled = !recordingVoice || (voiceTarget?.inspectionId == activeInspection.inspectionId && voiceTarget?.findingId == finding.findingId),
                                            onClick = { toggleVoice(MediaTarget(activeInspection.inspectionId, findingId = finding.findingId)) }
                                        ) {
                                            Text(if (recordingVoice && voiceTarget?.inspectionId == activeInspection.inspectionId && voiceTarget?.findingId == finding.findingId) "Aufnahme stoppen" else "Sprachnotiz")
                                        }
                                    }
                                }
                                media.filter { it.findingId == finding.findingId }.forEach { attachment ->
                                    val item = MediaAccessItem.Inspection(attachment)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        MediaAccessLink(item, "Anlage: ${attachment.fileName}") {
                                            selectedAttachment = item
                                        }
                                        if (!readOnly) {
                                            TextButton(onClick = { mediaRetargetRequest = attachment }) {
                                                Text("Zuordnung ändern")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    FollowUpSection(
                        items = followUps,
                        questions = activePackage.sections.flatMap { it.questions },
                        findings = findings,
                        readOnly = readOnly,
                        onAdd = vm::addFollowUp,
                        onUpdate = vm::updateFollowUp,
                        onDelete = vm::deleteFollowUp
                    )
                    TextButton(onClick = {
                        if (recordingVoice) stopVoice()
                        nav.navigate("summary")
                    }, modifier = Modifier.testTag("inspection-summary")) { Text("Zusammenfassung") }
                    TextButton(onClick = {
                        if (recordingVoice) stopVoice()
                        nav.popBackStack()
                    }) { Text("Zurück") }
                    }
                }
                }
            }
            composable("summary") {
                var discardDialog by remember { mutableStateOf(false) }
                val currentDraft = summaryDraft?.takeIf { it.inspectionId == visibleInspection?.inspectionId }
                val hasUnsavedDraft = currentDraft?.dirty == true
                fun leaveSummary() {
                    if (summaryBusy) return
                    if (hasUnsavedDraft) discardDialog = true else nav.popBackStack()
                }
                BackHandler(enabled = summaryBusy || hasUnsavedDraft) { leaveSummary() }
                if (discardDialog) {
                    AlertDialog(
                        onDismissRequest = { discardDialog = false },
                        title = { Text("Ungespeicherte Änderungen") },
                        text = { Text("Änderungen verwerfen und zum zuletzt gespeicherten Entwurf zurückkehren?") },
                        confirmButton = {
                            TextButton(onClick = {
                                discardDialog = false
                                vm.discardSummary()
                                nav.popBackStack()
                            }) { Text("Verwerfen") }
                        },
                        dismissButton = {
                            TextButton(onClick = { discardDialog = false }) { Text("Weiter bearbeiten") }
                        }
                    )
                }
                Page("Kontrollabschluss") {
                    val activeInspection = visibleInspection
                    val draft = summaryDraft?.takeIf { it.inspectionId == activeInspection?.inspectionId }
                    if (activeInspection == null || !inspectionDataReady || draft == null) {
                        Text("Kontrolle wird geladen …")
                        TextButton(onClick = { leaveSummary() }) { Text("Zurück") }
                    } else {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Kontrollübersicht", style = MaterialTheme.typography.titleLarge)
                            Text("Aktenzeichen: ${activeInspection.fileNumber.ifBlank { "Nicht angegeben" }}")
                            Text("Kontrollanlass: ${activeInspection.reason.ifBlank { "Nicht angegeben" }}")
                            Text("Kontrollierende Person: ${activeInspection.createdBy.ifBlank { "Nicht angegeben" }}")
                            Text("Behörde / Organisation: ${activeInspection.organisation.ifBlank { "Nicht angegeben" }}")
                            Text("Betriebszustand: ${activeInspection.operatingState.ifBlank { "Nicht angegeben" }}")
                            Text("Anwesende Betreibervertretung: ${activeInspection.operatorRepresentative.ifBlank { "Nicht angegeben" }}")
                            Text("Verantwortliche Person vor Ort: ${activeInspection.responsiblePerson.ifBlank { "Nicht angegeben" }}")
                            Text("Status: ${inspectionStatusLabel(activeInspection.status)}")
                            Text("Zeitraum: ${inspectionDate(activeInspection.startedAt)} – ${activeInspection.completedAt?.let(::inspectionDate) ?: "läuft"}")
                            Text("Paket: ${activeInspection.packageVersion} · Checkliste: ${activeInspection.checklistVersion}")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("Erfüllt", "Abweichung", "Nicht prüfbar", "Nicht anwendbar").forEach { status ->
                                    val count = responses.count {
                                        it.fieldId == "answer" &&
                                            responseValue(responses, it.questionId, "answer") == status
                                    }
                                    StatusChip(status, count, status == "Abweichung" && count > 0)
                                }
                            }
                            Text("Zusatzfeststellungen: ${findings.size}")
                            Text("Medien und Dateien: ${media.size}")
                            Text("Prüfbedarf bei Zusatzfeststellungen: ${findings.count { inspectionJsonText(it.actionRequiredJson).isNotBlank() }}")
                            Text("Prüfbedarf bei Prüfpunkten: ${responses.count { it.fieldId == "action_required" && inspectionJsonText(it.valueJson).isNotBlank() }}")
                            FollowUpSummary(followUps)
                            if (!readOnly) {
                                TextButton(onClick = {
                                    inspectionMetadataRequest = InspectionMetadataRequest(
                                        activeInspection.inspectionId,
                                        InspectionStartData(
                                            activeInspection.fileNumber,
                                            activeInspection.reason,
                                            activeInspection.createdBy,
                                            activeInspection.organisation,
                                            activeInspection.operatingState,
                                            activeInspection.operatorRepresentative,
                                            activeInspection.responsiblePerson
                                        ),
                                        activeInspection.lastModifiedAt
                                    )
                                }) { Text("Kontrolldaten bearbeiten") }
                            }
                        }
                    }
                    if (!readOnly) FollowUpCompletionWarning(followUps)
                    if (recordingVoice) {
                        TextButton(onClick = { stopVoice() }) { Text("Laufende Sprachnotiz stoppen") }
                    }
                    if (voiceRegistrationPending) {
                        Text("Sprachnotiz wird gespeichert …")
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Bewertung", style = MaterialTheme.typography.titleLarge)
                            OutlinedTextField(
                                if (readOnly && !draft.dirty) activeInspection.requiredFollowUp else draft.followUp,
                                { vm.editSummary(followUp = it) },
                                label = { Text("Nachkontrollbedarf / weitere Hinweise") },
                                readOnly = readOnly || summaryBusy,
                                modifier = Modifier.fillMaxWidth()
                            )
                    if (readOnly) {
                        val displayedAssessment = if (draft.dirty) draft.assessment else activeInspection.overallAssessment
                        Text("Abschließende Gesamtbewertung: ${displayedAssessment.ifBlank { "nicht bewertet" }}")
                        if (draft.dirty) Text("Die Kontrolle ist abgeschlossen. Ungespeicherte Änderungen können nicht gespeichert werden.")
                    }
                    else {
                        ChoiceField("Abschließende Gesamtbewertung", overallAssessments, draft.assessment, !summaryBusy) {
                            vm.editSummary(assessment = it)
                        }
                        Text(if (draft.dirty) "Ungespeicherte Änderungen" else "Entwurf gespeichert")
                        Text("Änderungen vor dem Verlassen als Entwurf speichern.")
                        Button(enabled = draft.dirty && !summaryBusy, onClick = vm::saveSummary) {
                            Text("Entwurf speichern")
                        }
                    }
                        }
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Datenübernahme & Export", style = MaterialTheme.typography.titleLarge)
                            Text("Synchronisationsstatus: ${inspectionSyncLabel(activeInspection.syncStatus)}")
                            Text("Es ist kein Backend konfiguriert. Es werden derzeit keine Daten übertragen.")
                            if (readOnly) {
                                Text("Die Inspektionsakte kann wieder importiert, aber nicht als neue Kontrolle gestartet werden. Die unverschlüsselte ZIP-Option bleibt verfügbar.")
                                Button(
                                    onClick = {
                                        reauthenticate {
                                            exportPicker.launch("argus-kontrolldaten.zip")
                                        }
                                    },
                                    modifier = Modifier.testTag("inspection-export")
                                ) {
                                    Text("Unverschlüsselte ZIP exportieren")
                                }
                                Button(
                                    onClick = {
                                        reauthenticate { protectedExportDialog = true }
                                    },
                                    modifier = Modifier.testTag("inspection-protected-export")
                                ) {
                                    Text("Geschützt exportieren")
                                }
                            }
                        }
                    }
                    Button(
                        enabled = !readOnly && draft.assessment.isNotBlank() && !summaryBusy && !recordingVoice && !voiceRegistrationPending,
                        modifier = Modifier.testTag("inspection-complete"),
                        onClick = {
                            vm.prepareCompletion { review -> completionReview = review }
                        }
                    ) { Text("Kontrolle abschließen") }
                    TextButton(enabled = !summaryBusy, onClick = { leaveSummary() }) { Text("Zurück") }
                    }
                }
            }
        }
        }
        }
            AiAssistantDock(
                packageData = selectedPackage,
                inspectionContext = assistantInspectionContext,
                readOnly = readOnly,
                onApplyProposal = { proposal ->
                    when (proposal) {
                        is de.dataport.argus.ai.FindingProposal ->
                            vm.applyAiFindingProposal(proposal)
                        is de.dataport.argus.ai.FollowUpProposal ->
                            vm.applyAiFollowUpProposal(proposal)
                    }
                },
                onOpenInstaller = { nav.navigate("installer") },
                viewModel = aiAssistantVm
            )
        }
    }
}

private val documentTypes = arrayOf(
    "application/pdf", "text/plain", "text/csv", "image/jpeg", "image/png", "image/webp",
    "image/heic", "video/mp4", "video/quicktime", "audio/mp4", "audio/mpeg", "audio/wav", "audio/ogg"
)

private val overallAssessments = listOf(
    "Keine wesentlichen Auffälligkeiten",
    "Abweichungen mit Nachforderung oder Nachbesserung",
    "Erhebliche Abweichung mit weiterem Prüfbedarf",
    "Sofortiger Handlungsbedarf",
    "Verdacht auf ungenehmigte Änderung",
    "Fachbehörde beteiligen"
)

@Composable
private fun Page(
    title: String,
    showTitle: Boolean = true,
    scrollState: ScrollState = rememberScrollState(),
    scroll: Boolean = true,
    content: @Composable () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .then(if (scroll) Modifier.verticalScroll(scrollState) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showTitle) Text(title, style = MaterialTheme.typography.headlineMedium)
        content()
    }
}

@Composable
private fun ActionCard(title: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(title) }
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    confirmationRequired: Boolean,
    explanation: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    val validLength = password.length >= 12
    val matching = !confirmationRequired || password == confirmation
    val valid = validLength && matching
    fun dismiss() {
        password = ""
        confirmation = ""
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(explanation)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Passwort") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = attempted && !validLength,
                    supportingText = {
                        if (attempted && !validLength) Text("Mindestens 12 Zeichen erforderlich.")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (confirmationRequired) {
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = { confirmation = it },
                        label = { Text("Passwort bestätigen") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        isError = attempted && !matching,
                        supportingText = {
                            if (attempted && !matching) Text("Die Passwörter stimmen nicht überein.")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                attempted = true
                if (valid) {
                    val chars = password.toCharArray()
                    password = ""
                    confirmation = ""
                    onConfirm(chars)
                }
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = ::dismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun StartDialog(title: String, onDismiss: () -> Unit, onStart: (InspectionStartData) -> Unit) {
    var fileNumber by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var person by remember { mutableStateOf("") }
    var organisation by remember { mutableStateOf("") }
    var operatingState by remember { mutableStateOf("") }
    var representative by remember { mutableStateOf("") }
    var responsible by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Kontrolle: $title") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(fileNumber, { fileNumber = it }, label = { Text("Aktenzeichen") })
                OutlinedTextField(reason, { reason = it }, label = { Text("Kontrollanlass") })
                OutlinedTextField(person, { person = it }, label = { Text("Kontrollierende Person") })
                OutlinedTextField(organisation, { organisation = it }, label = { Text("Behörde / Organisation") })
                OutlinedTextField(operatingState, { operatingState = it }, label = { Text("Betriebszustand") })
                OutlinedTextField(representative, { representative = it }, label = { Text("Anwesende Betreibervertretung") })
                OutlinedTextField(responsible, { responsible = it }, label = { Text("Verantwortliche Person vor Ort") })
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.testTag("start-inspection-confirm"), onClick = {
                onStart(InspectionStartData(fileNumber, reason, person, organisation, operatingState, representative, responsible))
            }) { Text("Kontrolle beginnen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun InspectionMetadataDialog(
    initialData: InspectionStartData,
    onDismiss: () -> Unit,
    onSave: (InspectionStartData) -> Unit
) {
    var fileNumber by remember(initialData) { mutableStateOf(initialData.fileNumber) }
    var reason by remember(initialData) { mutableStateOf(initialData.reason) }
    var person by remember(initialData) { mutableStateOf(initialData.person) }
    var organisation by remember(initialData) { mutableStateOf(initialData.organisation) }
    var operatingState by remember(initialData) { mutableStateOf(initialData.operatingState) }
    var representative by remember(initialData) { mutableStateOf(initialData.operatorRepresentative) }
    var responsible by remember(initialData) { mutableStateOf(initialData.responsiblePerson) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kontrolldaten bearbeiten") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(fileNumber, { fileNumber = it }, label = { Text("Aktenzeichen") })
                OutlinedTextField(reason, { reason = it }, label = { Text("Kontrollanlass") })
                OutlinedTextField(person, { person = it }, label = { Text("Kontrollierende Person") })
                OutlinedTextField(organisation, { organisation = it }, label = { Text("Behörde / Organisation") })
                OutlinedTextField(operatingState, { operatingState = it }, label = { Text("Betriebszustand") })
                OutlinedTextField(representative, { representative = it }, label = { Text("Anwesende Betreibervertretung") })
                OutlinedTextField(responsible, { responsible = it }, label = { Text("Verantwortliche Person vor Ort") })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    InspectionStartData(
                        fileNumber, reason, person, organisation, operatingState,
                        representative, responsible
                    )
                )
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun FindingDialog(
    sections: List<Section>,
    initial: DynamicFindingEntity?,
    initialSectionId: String?,
    onDismiss: () -> Unit,
    onSave: (
        String, String?, String, String, String, String, String, String, String, String, String
    ) -> Unit
) {
    val key = initial?.findingId ?: "new-${initialSectionId.orEmpty()}"
    var sectionId by remember(key) {
        mutableStateOf(initial?.sectionId ?: initialSectionId.orEmpty())
    }
    var category by remember(key) { mutableStateOf(initial?.category.orEmpty()) }
    var location by remember(key) {
        mutableStateOf(initial?.locationJson?.let(::inspectionJsonText).orEmpty())
    }
    var text by remember(key) { mutableStateOf(initial?.findingText.orEmpty()) }
    var operator by remember(key) { mutableStateOf(initial?.operatorStatement.orEmpty()) }
    var evidence by remember(key) { mutableStateOf(initial?.evidence.orEmpty()) }
    var assessment by remember(key) { mutableStateOf(initial?.assessment.orEmpty()) }
    var action by remember(key) {
        mutableStateOf(initial?.actionRequiredJson?.let(::inspectionJsonText).orEmpty())
    }
    var responsible by remember(key) { mutableStateOf(initial?.responsiblePerson.orEmpty()) }
    var dueDate by remember(key) { mutableStateOf(initial?.dueDate.orEmpty()) }
    val categories = listOf(
        "Genehmigungsumfang / mögliche Änderung", "Betriebsorganisation", "Immissionsschutz",
        "Gewässer- und Bodenschutz", "Abfall", "Bau, Brandschutz und Sicherheit",
        "Natur- und Artenschutz", "Denkmalschutz", "Sonstiges"
    )
    val assessments = listOf(
        "Keine Auffälligkeit", "Abweichung", "Erhebliche Abweichung",
        "Sofortiger Prüfbedarf", "Weiterer Sachverhalt zu klären"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Zusatzfeststellung hinzufügen" else "Zusatzfeststellung bearbeiten") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FindingSectionField(sections, sectionId) { sectionId = it }
                ChoiceField("Themenbereich", categories, category) { category = it }
                OutlinedTextField(location, { location = it }, label = { Text("Anlagenbereich / Ort") })
                OutlinedTextField(text, { text = it }, label = { Text("Tatsächliche Feststellung") })
                OutlinedTextField(operator, { operator = it }, label = { Text("Betreiberangabe") })
                OutlinedTextField(evidence, { evidence = it }, label = { Text("Nachweis / Fundstelle") })
                ChoiceField("Vorläufige Einordnung", assessments, assessment) { assessment = it }
                OutlinedTextField(action, { action = it }, label = { Text("Handlungs- oder Prüfbedarf") })
                OutlinedTextField(responsible, { responsible = it }, label = { Text("Verantwortliche Person") })
                OutlinedTextField(dueDate, { dueDate = it }, label = { Text("Frist") })
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank() &&
                    category.isNotBlank() &&
                    sections.any { it.id == sectionId },
                onClick = {
                    onSave(
                        sectionId, initial?.findingId, category, location, text, operator,
                        evidence, assessment, action, responsible, dueDate
                    )
                }
            ) {
                Text("Speichern")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun MediaRetargetDialog(
    attachment: MediaAttachmentEntity,
    packageQuestions: List<Question>,
    findings: List<DynamicFindingEntity>,
    onDismiss: () -> Unit,
    onSave: (MediaTarget) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Medienzuordnung ändern") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Datei: ${attachment.fileName}", style = MaterialTheme.typography.titleSmall)
                Text("Prüfpunkt", style = MaterialTheme.typography.labelLarge)
                packageQuestions.forEach { question ->
                    val isCurrent = attachment.questionId == question.id
                    TextButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isCurrent,
                        onClick = {
                            onSave(
                                MediaTarget(
                                    attachment.inspectionId,
                                    questionId = question.id
                                )
                            )
                        }
                    ) {
                        Text(
                            "Prüfpunkt: ${question.question}" +
                                if (isCurrent) " (aktuelle Zuordnung)" else ""
                        )
                    }
                }
                Text("Feststellung", style = MaterialTheme.typography.labelLarge)
                findings.forEach { finding ->
                    val isCurrent = attachment.findingId == finding.findingId
                    TextButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isCurrent,
                        onClick = {
                            onSave(
                                MediaTarget(
                                    attachment.inspectionId,
                                    findingId = finding.findingId
                                )
                            )
                        }
                    ) {
                        Text(
                            "Feststellung: ${finding.findingText}" +
                                if (isCurrent) " (aktuelle Zuordnung)" else ""
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun FindingSectionField(
    sections: List<Section>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = sections.firstOrNull { it.id == selectedId }
    Column {
        TextButton(onClick = { expanded = true }) {
            Text(if (selected == null) "Abschnitt auswählen" else "Abschnitt: ${selected.title}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            sections.forEach { section ->
                DropdownMenuItem(
                    text = { Text(section.title) },
                    onClick = {
                        onSelect(section.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun FollowUpSection(
    items: List<FollowUpItemEntity>,
    questions: List<Question>,
    findings: List<DynamicFindingEntity>,
    readOnly: Boolean,
    onAdd: (FollowUpKind, String, String, String?, String?, String, String) -> Unit,
    onUpdate: (FollowUpItemEntity, String, String, FollowUpStatus, String, String, String) -> Unit,
    onDelete: (String) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FollowUpItemEntity?>(null) }
    var deleting by remember { mutableStateOf<FollowUpItemEntity?>(null) }

    Text("Nachbearbeitung", style = MaterialTheme.typography.titleMedium)
    if (!readOnly) {
        Button(onClick = { showAddDialog = true }) { Text("Nachbearbeitung hinzufügen") }
    }
    if (items.isEmpty()) {
        Text("Keine Nachbearbeitungen erfasst.")
    } else {
        items.forEach { item ->
            val kind = FollowUpKind.fromValue(item.kind)
            val status = FollowUpStatus.fromValue(item.status)
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("${kind.label}: ${item.title.ifBlank { item.description }}", style = MaterialTheme.typography.titleSmall)
                    if (item.description.isNotBlank() && item.title.isNotBlank()) Text(item.description)
                    Text("Status: ${status.label}")
                    Text("Verantwortlich: ${item.responsiblePerson.ifBlank { "nicht angegeben" }}")
                    Text("Fällig: ${item.dueDate.ifBlank { "keine Frist" }}")
                    Text("Nachweis: ${item.evidence.ifBlank { "kein Nachweis" }}")
                    item.questionId?.let { sourceId ->
                        Text("Prüfpunkt: ${questions.firstOrNull { it.id == sourceId }?.question ?: sourceId}")
                    }
                    item.findingId?.let { sourceId ->
                        val source = findings.firstOrNull { it.findingId == sourceId }
                        Text("Feststellung: ${source?.findingText ?: sourceId}")
                    }
                    if (!readOnly && status.isOutstanding) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { editing = item }) { Text("Bearbeiten") }
                            TextButton(onClick = { deleting = item }) { Text("Löschen") }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        FollowUpDialog(
            item = null,
            questions = questions,
            findings = findings,
            onDismiss = { showAddDialog = false },
            onAdd = { kind, title, description, questionId, findingId, responsible, dueDate ->
                onAdd(kind, title, description, questionId, findingId, responsible, dueDate)
                showAddDialog = false
            },
            onUpdate = onUpdate
        )
    }
    editing?.let { item ->
        FollowUpDialog(
            item = item,
            questions = questions,
            findings = findings,
            onDismiss = { editing = null },
            onAdd = onAdd,
            onUpdate = { edited, title, description, status, responsible, dueDate, evidence ->
                onUpdate(edited, title, description, status, responsible, dueDate, evidence)
                editing = null
            }
        )
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Nachbearbeitung löschen") },
            text = { Text("„${item.title.ifBlank { item.description }}“ wirklich löschen?") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(item.followUpId)
                    deleting = null
                }) { Text("Löschen") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Abbrechen") }
            }
        )
    }
}

@Composable
private fun FollowUpDialog(
    item: FollowUpItemEntity?,
    questions: List<Question>,
    findings: List<DynamicFindingEntity>,
    onDismiss: () -> Unit,
    onAdd: (FollowUpKind, String, String, String?, String?, String, String) -> Unit,
    onUpdate: (FollowUpItemEntity, String, String, FollowUpStatus, String, String, String) -> Unit
) {
    val isEdit = item != null
    var kind by remember(item?.followUpId) {
        mutableStateOf(item?.let { FollowUpKind.fromValue(it.kind) } ?: FollowUpKind.ACTION)
    }
    var title by remember(item?.followUpId) { mutableStateOf(item?.title.orEmpty()) }
    var description by remember(item?.followUpId) { mutableStateOf(item?.description.orEmpty()) }
    var questionId by remember(item?.followUpId) { mutableStateOf(item?.questionId) }
    var findingId by remember(item?.followUpId) { mutableStateOf(item?.findingId) }
    var status by remember(item?.followUpId) {
        mutableStateOf(item?.let { FollowUpStatus.fromValue(it.status) } ?: FollowUpStatus.OPEN)
    }
    val originalStatus = item?.let { FollowUpStatus.fromValue(it.status) } ?: FollowUpStatus.OPEN
    var responsible by remember(item?.followUpId) { mutableStateOf(item?.responsiblePerson.orEmpty()) }
    var dueDate by remember(item?.followUpId) { mutableStateOf(item?.dueDate.orEmpty()) }
    var evidence by remember(item?.followUpId) { mutableStateOf(item?.evidence.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "Nachbearbeitung bearbeiten" else "Nachbearbeitung hinzufügen") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isEdit) {
                    Text("Art: ${kind.label} (nach Erstellung nicht änderbar)")
                    item.questionId?.let { source ->
                        Text("Prüfpunkt: ${questions.firstOrNull { it.id == source }?.question ?: source}")
                    }
                    item.findingId?.let { source ->
                        Text("Feststellung: ${findings.firstOrNull { it.findingId == source }?.findingText ?: source}")
                    }
                    if (item.questionId == null && item.findingId == null) Text("Quelle: allgemein")
                } else {
                    NamedChoiceField(
                        "Art",
                        FollowUpKind.entries.map { it.value to it.label },
                        kind.value
                    ) { kind = FollowUpKind.fromValue(it) }
                    NamedChoiceField(
                        "Prüfpunkt",
                        listOf("" to "Kein Prüfpunkt") + questions.map { it.id to it.question },
                        questionId.orEmpty()
                    ) {
                        questionId = it.ifBlank { null }
                        if (questionId != null) findingId = null
                    }
                    NamedChoiceField(
                        "Feststellung",
                        listOf("" to "Keine Feststellung") +
                            findings.map { it.findingId to "${it.category}: ${it.findingText}" },
                        findingId.orEmpty()
                    ) {
                        findingId = it.ifBlank { null }
                        if (findingId != null) questionId = null
                    }
                    Text("Eine Nachbearbeitung kann höchstens einem Prüfpunkt oder einer Feststellung zugeordnet sein.")
                }
                OutlinedTextField(
                    title,
                    { title = it },
                    label = { Text("Titel") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    description,
                    { description = it },
                    label = { Text("Beschreibung") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    responsible,
                    { responsible = it },
                    label = { Text("Verantwortliche Person") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    dueDate,
                    { dueDate = it },
                    label = { Text("Fällig am") },
                    supportingText = { Text("Format: JJJJ-MM-TT; leer möglich") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (isEdit) {
                    val statusOptions = buildList {
                        add(originalStatus)
                        addAll(FollowUpStatus.entries.filter {
                            originalStatus.canTransitionTo(it)
                        })
                    }.distinct()
                    NamedChoiceField(
                        "Status",
                        statusOptions.map { it.value to it.label },
                        status.value
                    ) { status = FollowUpStatus.fromValue(it) }
                    OutlinedTextField(
                        evidence,
                        { evidence = it },
                        label = { Text("Nachweis") },
                        supportingText = {
                            Text(
                                if (status == FollowUpStatus.COMPLETED) {
                                    "Für den Abschluss ist ein Nachweis erforderlich."
                                } else {
                                    "Nachweis oder Fundstelle"
                                }
                            )
                        },
                        isError = status == FollowUpStatus.COMPLETED && evidence.isBlank(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (item == null) {
                    onAdd(kind, title, description, questionId, findingId, responsible, dueDate)
                } else {
                    onUpdate(item, title, description, status, responsible, dueDate, evidence)
                }
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

private data class FollowUpSummaryState(
    val total: Int,
    val byKind: Map<FollowUpKind, Int>,
    val byStatus: Map<FollowUpStatus, Int>,
    val outstanding: Int
)

private fun followUpSummary(items: List<FollowUpItemEntity>): FollowUpSummaryState {
    val byKind = FollowUpKind.entries.associateWith { kind ->
        items.count { it.kind == kind.value }
    }
    val byStatus = FollowUpStatus.entries.associateWith { status ->
        items.count { it.status == status.value }
    }
    return FollowUpSummaryState(
        total = items.size,
        byKind = byKind,
        byStatus = byStatus,
        outstanding = byStatus.filterKeys { it.isOutstanding }.values.sum()
    )
}

@Composable
private fun FollowUpSummary(items: List<FollowUpItemEntity>) {
    val summary = followUpSummary(items)
    Text("Nachbearbeitung: ${summary.total} gesamt")
    Text(
        "Art: " + FollowUpKind.entries.joinToString(" · ") {
            "${it.label} ${summary.byKind[it] ?: 0}"
        }
    )
    Text(
        "Status: " + FollowUpStatus.entries.joinToString(" · ") {
            "${it.label} ${summary.byStatus[it] ?: 0}"
        }
    )
    Text("Noch offen: ${summary.outstanding}")
}

@Composable
private fun FollowUpCompletionWarning(items: List<FollowUpItemEntity>) {
    val outstanding = followUpSummary(items).outstanding
    if (outstanding == 0) return
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "$outstanding Nachbearbeitung${if (outstanding == 1) "" else "en"} noch offen",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                "Offene Nachbearbeitungen werden beim Abschluss als Warnung angezeigt. Der Abschluss bleibt möglich.",
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@Composable
private fun NamedChoiceField(
    label: String,
    options: List<Pair<String, String>>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selectedId }?.second
    Column {
        TextButton(onClick = { expanded = true }) {
            Text(if (selectedLabel == null) "$label auswählen" else "$label: $selectedLabel")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, optionLabel) ->
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    onClick = {
                        onSelect(id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ChoiceField(
    label: String, options: List<String>, selected: String, enabled: Boolean = true, onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        TextButton(
            enabled = enabled,
            onClick = { expanded = true },
            modifier = Modifier.testTag("choice:$label")
        ) {
            Text(if (selected.isBlank()) "$label auswählen" else "$label: $selected")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    enabled = enabled,
                    onClick = { onSelect(option); expanded = false },
                    modifier = Modifier.testTag("choice-option:$label:$option")
                )
            }
        }
    }
}

private fun responseValue(responses: List<InspectionResponseEntity>, questionId: String, field: String): String =
    responseText(responses.firstOrNull { it.questionId == questionId && it.fieldId == field }?.valueJson)

private fun responseText(raw: String?): String =
    raw?.let {
            runCatching {
                val value = Json.parseToJsonElement(it)
                if (value is JsonPrimitive && value.isString) value.content else value.toString()
            }.getOrNull()
        }.orEmpty()

private fun responseList(responses: List<InspectionResponseEntity>, questionId: String, field: String): Set<String> =
    responseListValue(responses.firstOrNull { it.questionId == questionId && it.fieldId == field }?.valueJson)

private fun responseListValue(raw: String?): Set<String> =
    raw?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() }
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty()

private fun sectionWarnings(
    questions: List<Question>,
    responses: List<InspectionResponseEntity>,
    media: List<MediaAttachmentEntity>,
    schemas: Map<String, de.dataport.argus.domain.model.FieldSchema>
): List<String> {
    val questionIdsWithMedia = media.mapNotNull { it.questionId }.toSet()
    val answerMap = responses.groupBy { it.questionId }.mapValues { (_, fields) ->
        fields.associate { response ->
            response.fieldId to response.valueJson
        }
    }
    return InspectionValidation.persistedSectionWarnings(questions, answerMap, questionIdsWithMedia, schemas)
}

internal fun sectionSummary(
    fields: List<SectionSummaryField>,
    status: String,
    answered: Int,
    questionCount: Int,
    deviations: Int,
    notCheckable: Int,
    findings: Int
): String = fields.mapNotNull { field ->
    when (field) {
        SectionSummaryField.STATUS -> status
        SectionSummaryField.PROGRESS -> "$answered/$questionCount"
        SectionSummaryField.DEVIATIONS -> "Abweichungen: $deviations"
        SectionSummaryField.NOT_CHECKABLE -> "Nicht prüfbar: $notCheckable"
        SectionSummaryField.FINDINGS -> "Feststellungen: $findings"
    }
}.joinToString(" · ")

@Composable
private fun SectionHeader(
    sectionId: String,
    title: String,
    expanded: Boolean,
    status: String,
    answered: Int,
    questionCount: Int,
    deviations: Int,
    notCheckable: Int,
    findings: Int,
    fields: List<SectionSummaryField>,
    onToggle: (() -> Unit)?
) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (SectionSummaryField.STATUS in fields) {
                    Text(
                        sectionStatusLabel(status),
                        style = MaterialTheme.typography.labelMedium,
                        color = when (status) {
                            "bearbeitet" -> MaterialTheme.colorScheme.primary
                            "unvollstaendig" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            if (onToggle != null) {
                TextButton(
                    onClick = onToggle,
                    modifier = Modifier.testTag("section-toggle:$sectionId")
                ) {
                    Text(if (expanded) "Einklappen" else "Öffnen")
                }
            }
        }
        if (questionCount > 0 && SectionSummaryField.PROGRESS in fields) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { answered.toFloat() / questionCount.toFloat() },
                modifier = Modifier.fillMaxWidth()
            )
            Text("$answered von $questionCount Prüfpunkten beantwortet", style = MaterialTheme.typography.bodySmall)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (SectionSummaryField.DEVIATIONS in fields) {
                StatusChip("Abweichungen", deviations, deviations > 0)
            }
            if (SectionSummaryField.NOT_CHECKABLE in fields) {
                StatusChip("Nicht prüfbar", notCheckable, notCheckable > 0)
            }
            if (SectionSummaryField.FINDINGS in fields) {
                StatusChip("Feststellungen", findings, findings > 0)
            }
        }
    }
}

@Composable
private fun StatusChip(label: String, count: Int, attention: Boolean) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (attention) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            "$label: $count",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (attention) MaterialTheme.colorScheme.onErrorContainer
                else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

internal fun usesSegmentedAnswerControl(type: String, layout: QuestionLayout): Boolean =
    layout == QuestionLayout.COMPACT && type in setOf("radio", "checkbox_group")

@Composable
private fun PresentationSurface(
    container: PresentationContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    if (container == PresentationContainer.CARD) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            content = content
        )
    } else {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), content = content)
    }
}

@Composable
private fun HistoricalNotice(
    sectionId: String,
    context: InspectionSectionContext,
    presentation: ResolvedSectionPresentation,
    packageModel: ChecklistPackage
) {
    var expanded by remember(sectionId, context, presentation.historicalNoticeInitiallyExpanded) {
        mutableStateOf(presentation.historicalNoticeInitiallyExpanded)
    }
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "Historischer Hinweis – keine aktuelle Feststellung",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.error
            )
            if (presentation.historicalNoticeCollapsible) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Hinweise einklappen" else "Historie und Prüfschwerpunkte anzeigen")
                }
            }
            if (!presentation.historicalNoticeCollapsible || expanded) {
                context.history?.sourceInspections.orEmpty().forEach { source ->
                    Text("${source.inspectionDate} · ${source.inspectionType} · ${source.inspectionId}")
                }
                context.history?.priorFindings.orEmpty().forEach { finding ->
                    Text("Historische Feststellung: ${finding.findingSummary}")
                    if (finding.operatorStatementSummary.isNotBlank()) {
                        Text("Betreiberangabe damals: ${finding.operatorStatementSummary}")
                    }
                    if (finding.statusAtLastInspection.isNotBlank()) {
                        Text("Status damals: ${finding.statusAtLastInspection}")
                    }
                }
                packageModel.resolvedMeasureStates(sectionId).forEach { state ->
                    val update = state.update
                    Text(
                        "Maßnahme: ${state.measure.title} · Status damals: ${state.measure.statusAtExport}" +
                            " · aktueller Verlauf: ${state.effectiveStatus}" +
                            state.measure.dueDate.takeIf(String::isNotBlank)
                                ?.let { " · ursprüngliche Frist: $it" }.orEmpty()
                    )
                    if (update != null) {
                        Text("Fortschreibung ${update.inspectionId}: ${update.note}")
                        if (update.evidenceReference.isNotBlank()) {
                            Text("Nachweis: ${update.evidenceReference}")
                        }
                    }
                }
                context.preAssignment?.instructions.orEmpty().forEach { instruction ->
                    Text("Prüfschwerpunkt: ${instruction.title}", style = MaterialTheme.typography.titleSmall)
                    Text(instruction.instruction)
                    if (instruction.expectedEvidence.isNotEmpty()) {
                        Text("Erwartete Nachweise: ${instruction.expectedEvidence.joinToString()}")
                    }
                    if (instruction.note.isNotBlank()) Text(instruction.note)
                }
            }
        }
    }
}

@Composable
private fun DisclosureContent(
    title: String,
    presentation: DisclosurePresentation,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    when (presentation) {
        DisclosurePresentation.HIDDEN -> Unit
        DisclosurePresentation.COLLAPSIBLE -> {
            TextButton(onClick = onToggle) { Text(title) }
            if (expanded) content()
        }
        DisclosurePresentation.EXPANDED -> {
            Text(title, style = MaterialTheme.typography.labelLarge)
            content()
        }
    }
}

@Composable
private fun AnswerTextField(
    questionId: String,
    fieldId: String,
    initialValue: String,
    label: String,
    saveLabel: String,
    readOnly: Boolean,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onSave: (String) -> Unit
) {
    var value by remember(questionId, fieldId) { mutableStateOf(initialValue) }
    var lastLocalValue by remember(questionId, fieldId) { mutableStateOf<String?>(null) }
    LaunchedEffect(initialValue) {
        if (initialValue != lastLocalValue) value = initialValue
    }
    OutlinedTextField(
        value = value,
        onValueChange = {
            value = it
            lastLocalValue = it
            onSave(it)
        },
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        readOnly = readOnly,
        minLines = minLines,
        keyboardOptions = keyboardOptions
    )
    TextButton(enabled = !readOnly, onClick = { onSave(value) }) { Text(saveLabel) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionCard(
    question: Question,
    type: String,
    options: List<String>,
    presentation: ResolvedQuestionPresentation,
    tagCategories: List<de.dataport.argus.domain.model.TagCategory>,
    reviewFieldId: String?,
    responses: List<InspectionResponseEntity>,
    media: List<MediaAttachmentEntity>,
    packagedMedia: List<PackageMedia>,
    warnings: List<String>,
    drafts: Map<String, AnswerDraft>,
    recording: Boolean,
    voiceEnabled: Boolean,
    readOnly: Boolean,
    onOpenMedia: (MediaAttachmentEntity) -> Unit,
    onRetargetMedia: (MediaAttachmentEntity) -> Unit,
    onOpenPackagedMedia: (PackageMedia) -> Unit,
    onSave: (String, String) -> Unit,
    onPhoto: () -> Unit,
    onVideo: () -> Unit,
    onDocument: () -> Unit,
    onVoice: () -> Unit
) {
    fun fieldValue(field: String): String = drafts[field]?.let { responseText(it.valueJson) }
        ?: responseValue(responses, question.id, field)
    val value = fieldValue("answer")
    val savedReview = reviewFieldId?.let(::fieldValue).orEmpty()
    val reviewed = savedReview == "true"
    var showAuthority by remember(question.id, presentation.authorityData) {
        mutableStateOf(presentation.authorityData == DisclosurePresentation.EXPANDED)
    }
    var showLegal by remember(question.id, presentation.legalReferences) {
        mutableStateOf(presentation.legalReferences == DisclosurePresentation.EXPANDED)
    }
    val selectedOptions = drafts["answer"]?.let { responseListValue(it.valueJson) }
        ?: responseList(responses, question.id, "answer")
    val freeText = fieldValue("free_text")
    val context = LocalContext.current
    val compact = presentation.layout == QuestionLayout.COMPACT
    var detailsExpanded by rememberSaveable(question.id) {
        mutableStateOf(
            presentation.authorityData == DisclosurePresentation.EXPANDED ||
                presentation.legalReferences == DisclosurePresentation.EXPANDED ||
                presentation.followUp == FollowUpPresentation.INLINE
        )
    }
    val segmentedOptions = usesSegmentedAnswerControl(type, presentation.layout)

    fun saveField(field: String, raw: String) = onSave(field, Json.encodeToString(raw))
    fun editTemporal(isDate: Boolean) {
        val calendar = Calendar.getInstance()
        val listener = DatePickerDialog.OnDateSetListener { _, year, month, day ->
            saveField("answer", "%04d-%02d-%02d".format(year, month + 1, day))
        }
        if (isDate) {
            DatePickerDialog(context, listener, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
        } else {
            TimePickerDialog(context, { _, hour, minute -> saveField("answer", "%02d:%02d".format(hour, minute)) },
                calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), true).show()
        }
    }

    PresentationSurface(presentation.container) {
        Column(
            Modifier
                .testTag("question:${question.id}")
                .padding(if (compact) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (reviewFieldId != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                        value = reviewed,
                        enabled = !readOnly,
                        role = Role.Checkbox,
                        onValueChange = { onSave(reviewFieldId, Json.encodeToString(it)) }
                    ).semantics {
                        contentDescription = "Prüfpunkt bearbeitet: ${question.question}"
                    },
                    verticalAlignment = Alignment.Top
                ) {
                    Checkbox(
                        checked = reviewed,
                        onCheckedChange = null,
                        enabled = !readOnly,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        QuestionMarkdownContent(
                            question.question,
                            packagedMedia,
                            onOpenPackagedMedia,
                            MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (reviewed) "Prüfpunkt bearbeitet" else "Als bearbeitet markieren",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (reviewed) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                QuestionMarkdownContent(
                    question.question,
                    packagedMedia,
                    onOpenPackagedMedia,
                    MaterialTheme.typography.titleMedium
                )
            }
            QuestionTagBadges(question, tagCategories)
            if (presentation.badge == QuestionBadge.FOLLOW_UP) {
                Text("Nachkontrolle", color = MaterialTheme.colorScheme.primary)
            }
            if (presentation.priority == PresentationPriority.HIGH) {
                Text("Priorität: hoch", color = MaterialTheme.colorScheme.error)
            }
            if (question.required) {
                Text("Pflichtantwort", style = MaterialTheme.typography.labelMedium)
            }
            warnings.forEach { warning ->
                Text(warning.removePrefix("${question.id}: "), color = MaterialTheme.colorScheme.error)
            }

            Text("Antwort", style = MaterialTheme.typography.labelLarge)
            QuestionAnswerControl(
                question = question,
                type = type,
                options = options,
                value = value,
                selectedOptions = selectedOptions,
                segmented = segmentedOptions,
                readOnly = readOnly,
                compact = compact,
                onSingleSelect = { saveField("answer", it) },
                onMultipleSelect = { onSave("answer", Json.encodeToString(it.toList())) },
                onBooleanSelect = { onSave("answer", Json.encodeToString(it)) },
                onDate = { editTemporal(true) },
                onTime = { editTemporal(false) }
            )
            if (type == "integer" && value.isNotBlank() && value.toLongOrNull() == null) {
                Text("Bitte eine gültige Ganzzahl eingeben.", color = MaterialTheme.colorScheme.error)
            }

            if (presentation.mediaActions.isNotEmpty() && (!readOnly || recording)) {
                CompactMediaActions(
                    onPhoto, onVideo, onVoice, onDocument, actions = presentation.mediaActions,
                    recording = recording, enabled = !readOnly, voiceEnabled = voiceEnabled
                )
            }
            if (media.isNotEmpty()) {
                Text("Anhänge: ${media.size}", style = MaterialTheme.typography.bodySmall)
            }
            if (freeText.isNotBlank()) {
                Text("Notiz vorhanden", style = MaterialTheme.typography.bodySmall)
            }
            if (compact) {
                TextButton(onClick = { detailsExpanded = !detailsExpanded }) {
                    Text(if (detailsExpanded) "Details schließen" else "Details öffnen")
                }
            }
            if (!compact || detailsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (question.authorityData.isNotBlank() &&
                        presentation.authorityData != DisclosurePresentation.HIDDEN
                    ) {
                        DisclosureContent(
                            "Vorhandene Daten der Behörde",
                            presentation.authorityData,
                            showAuthority,
                            { showAuthority = !showAuthority }
                        ) { Text(question.authorityData) }
                    }
                    if (question.legalReferences.isNotEmpty() &&
                        presentation.legalReferences != DisclosurePresentation.HIDDEN
                    ) {
                        DisclosureContent(
                            "Rechtsbezug / Aktenfundstelle",
                            presentation.legalReferences,
                            showLegal,
                            { showLegal = !showLegal }
                        ) { question.legalReferences.forEach { Text(it) } }
                    }
                    AnswerTextField(
                        questionId = question.id,
                        fieldId = "free_text",
                        initialValue = freeText,
                        label = "Freitext / Mediennotiz",
                        saveLabel = "Freitext speichern",
                        minLines = 2,
                        readOnly = readOnly
                    ) { saveField("free_text", it) }
                    media.forEach { attachment ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            MediaAccessLink(
                                MediaAccessItem.Inspection(attachment),
                                "Anlage: ${attachment.fileName}"
                            ) { onOpenMedia(attachment) }
                            if (!readOnly) {
                                TextButton(onClick = { onRetargetMedia(attachment) }) {
                                    Text("Zuordnung ändern")
                                }
                            }
                        }
                    }
                    val showFollowUp = when (presentation.followUp) {
                        FollowUpPresentation.HIDDEN -> false
                        FollowUpPresentation.INLINE -> true
                        FollowUpPresentation.INLINE_WHEN_DEVIATION ->
                            value in listOf("Abweichung", "Nicht prüfbar")
                    }
                    if (showFollowUp) {
                        listOf(
                            "finding" to "Tatsächliche Feststellung",
                            "operator_statement" to "Betreiberangabe",
                            "evidence" to "Nachweis / Fundstelle",
                            "action_required" to "Weiterer Handlungs- oder Prüfbedarf",
                            "responsible_person" to "Verantwortliche Person",
                            "due_date" to "Frist"
                        ).forEach { (field, label) ->
                            val savedValue = fieldValue(field)
                            AnswerTextField(question.id, field, savedValue, label, "$label speichern", readOnly) {
                                saveField(field, it)
                            }
                        }
                        val savedAssessment = fieldValue("assessment")
                        if (readOnly) {
                            Text("Vorläufige Einordnung: ${savedAssessment.ifBlank { "Nicht angegeben" }}")
                        } else {
                            ChoiceField(
                                "Vorläufige Einordnung",
                                listOf("Abweichung", "Erhebliche Abweichung", "Sofortiger Prüfbedarf"),
                                savedAssessment
                            ) { saveField("assessment", it) }
                        }
                    }
                }
            }
            drafts.filterValues { it.status != AnswerSaveStatus.SAVED }.forEach { (field, draft) ->
                val label = when (field) {
                    reviewFieldId -> "Prüfstatus"
                    "answer" -> "Antwort"
                    "free_text" -> "Freitext / Mediennotiz"
                    "finding" -> "Tatsächliche Feststellung"
                    "operator_statement" -> "Betreiberangabe"
                    "evidence" -> "Nachweis / Fundstelle"
                    "assessment" -> "Vorläufige Einordnung"
                    "action_required" -> "Weiterer Handlungs- oder Prüfbedarf"
                    "responsible_person" -> "Verantwortliche Person"
                    "due_date" -> "Frist"
                    else -> field
                }
                when (draft.status) {
                    AnswerSaveStatus.SAVING -> Text(
                        "$label wird dauerhaft gespeichert.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AnswerSaveStatus.RECOVERED -> Text(
                        "$label wurde wiederhergestellt und wird erneut gespeichert.",
                        color = MaterialTheme.colorScheme.primary
                    )
                    AnswerSaveStatus.FAILED -> Text(
                        "$label konnte nicht gespeichert werden.",
                        color = MaterialTheme.colorScheme.error
                    )
                    AnswerSaveStatus.SAVED -> Unit
                }
                if (draft.status == AnswerSaveStatus.RECOVERED ||
                    draft.status == AnswerSaveStatus.FAILED
                ) {
                    TextButton(enabled = !readOnly, onClick = { onSave(field, draft.valueJson) }) {
                        Text("$label erneut speichern")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionAnswerControl(
    question: Question,
    type: String,
    options: List<String>,
    value: String,
    selectedOptions: Set<String>,
    segmented: Boolean,
    readOnly: Boolean,
    compact: Boolean,
    onSingleSelect: (String) -> Unit,
    onMultipleSelect: (Set<String>) -> Unit,
    onBooleanSelect: (Boolean) -> Unit,
    onDate: () -> Unit,
    onTime: () -> Unit
) {
    when (type) {
        "radio" -> {
            if (segmented) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    options.forEach { option ->
                        val selected = value == option
                        Surface(
                            modifier = Modifier
                                .testTag("answer:${question.id}:$option")
                                .heightIn(min = 48.dp).selectable(
                                selected = selected,
                                enabled = !readOnly,
                                role = Role.RadioButton,
                                onClick = { onSingleSelect(option) }
                            ),
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (selected) Text("✓", color = MaterialTheme.colorScheme.primary)
                                Text(option)
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.selectableGroup()) {
                    options.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .testTag("answer:${question.id}:$option")
                                .heightIn(min = 48.dp).selectable(
                                selected = value == option,
                                enabled = !readOnly,
                                role = Role.RadioButton,
                                onClick = { onSingleSelect(option) }
                            ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = value == option,
                                onClick = null,
                                enabled = !readOnly
                            )
                            Text(option, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        "checkbox_group" -> {
            if (segmented) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    options.forEach { option ->
                        val selected = option in selectedOptions
                        FilterChip(
                            selected = selected,
                            enabled = !readOnly,
                            onClick = {
                                onMultipleSelect(
                                    if (selected) selectedOptions - option else selectedOptions + option
                                )
                            },
                            label = { Text(option) },
                            leadingIcon = if (selected) {
                                { Text("✓") }
                            } else {
                                null
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            } else {
                Column {
                    options.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                                value = option in selectedOptions,
                                enabled = !readOnly,
                                role = Role.Checkbox,
                                onValueChange = { selected ->
                                    onMultipleSelect(
                                        if (selected) selectedOptions + option else selectedOptions - option
                                    )
                                }
                            ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = option in selectedOptions,
                                onCheckedChange = null,
                                enabled = !readOnly
                            )
                            Text(option, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        "dropdown" -> if (readOnly) {
            Text(value.ifBlank { "Keine Antwort" })
        } else {
            ChoiceField("Antwort", options, value, onSelect = onSingleSelect)
        }
        "checkbox" -> Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = value == "true",
                enabled = !readOnly,
                role = Role.Checkbox,
                onValueChange = onBooleanSelect
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = value == "true", onCheckedChange = null, enabled = !readOnly)
            Text("Ja")
        }
        "date" -> if (readOnly) {
            Text(value.ifBlank { "Nicht angegeben" })
        } else {
            TextButton(onClick = onDate) { Text(value.ifBlank { "Datum auswählen" }) }
        }
        "time" -> if (readOnly) {
            Text(value.ifBlank { "Nicht angegeben" })
        } else {
            TextButton(onClick = onTime) { Text(value.ifBlank { "Uhrzeit auswählen" }) }
        }
        "media_collection" -> Text(
            if (compact) "Medien über die Aktionsleiste ergänzen" else "Medien und Dateien über die Aktionsleiste ergänzen",
            style = MaterialTheme.typography.bodyMedium
        )
        "media_reference", "location" -> AnswerTextField(
            questionId = question.id,
            fieldId = "answer",
            initialValue = value,
            label = if (type == "media_reference") "Medienreferenz" else "Ort / Koordinaten",
            saveLabel = "Antwort speichern",
            readOnly = readOnly,
            onSave = onSingleSelect
        )
        else -> AnswerTextField(
            questionId = question.id,
            fieldId = "answer",
            initialValue = value,
            label = when (type) {
                "integer" -> "Ganzzahl"
                "textarea" -> "Antwort / Freitext"
                else -> "Antwort"
            },
            saveLabel = "Antwort speichern",
            readOnly = readOnly,
            minLines = if (type == "textarea") if (compact) 2 else 3 else 1,
            keyboardOptions = if (type == "integer") {
                KeyboardOptions(keyboardType = KeyboardType.Number)
            } else {
                KeyboardOptions.Default
            },
            onSave = onSingleSelect
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactMediaActions(
    onPhoto: () -> Unit,
    onVideo: () -> Unit,
    onVoice: () -> Unit,
    onDocument: () -> Unit,
    actions: Set<MediaActionPresentation>,
    recording: Boolean,
    enabled: Boolean,
    voiceEnabled: Boolean
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        @Composable fun Action(label: String, icon: Int, active: Boolean, click: () -> Unit) {
            IconButton(onClick = click, enabled = active) {
                Icon(painterResource(icon), contentDescription = label)
            }
        }
        if (MediaActionPresentation.PHOTO in actions) Action("Foto aufnehmen", R.drawable.ic_action_photo, enabled, onPhoto)
        if (MediaActionPresentation.VIDEO in actions) Action("Video aufnehmen", R.drawable.ic_action_video, enabled, onVideo)
        if (MediaActionPresentation.VOICE in actions) {
            Action(if (recording) "Aufnahme stoppen" else "Sprachnotiz aufnehmen", R.drawable.ic_action_audio, voiceEnabled, onVoice)
        }
        if (MediaActionPresentation.DOCUMENT in actions) Action("Datei hinzufügen", R.drawable.ic_action_file, enabled, onDocument)
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeCardPreview() {
    MaterialTheme { ActionCard("Neue Kontrolle starten") {} }
}
