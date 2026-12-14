package de.dataport.argus.ui

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.media.MediaRecorder
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.local.CompletionReview
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.DisclosurePresentation
import de.dataport.argus.domain.model.FollowUpPresentation
import de.dataport.argus.domain.model.HistoricalNoticePlacement
import de.dataport.argus.domain.model.InspectionSectionContext
import de.dataport.argus.domain.model.InspectionValidation
import de.dataport.argus.domain.model.MediaActionPresentation
import de.dataport.argus.domain.model.PresentationContainer
import de.dataport.argus.domain.model.PresentationPriority
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.QuestionBadge
import de.dataport.argus.domain.model.ResolvedQuestionPresentation
import de.dataport.argus.domain.model.ResolvedSectionPresentation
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

@Composable
fun ArgusApp(vm: ArgusViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val packages by vm.packages.collectAsState()
    val inspections by vm.inspections.collectAsState()
    val inspection by vm.inspection.collectAsState()
    val responses by vm.responses.collectAsState()
    val findings by vm.findings.collectAsState()
    val progress by vm.progress.collectAsState()
    val media by vm.media.collectAsState()
    val message by vm.message.collectAsState()
    val summaryDraft by vm.summaryDraft.collectAsState()
    val summaryBusy by vm.summaryBusy.collectAsState()
    var pendingPackage by remember { mutableStateOf<ChecklistPackage?>(null) }
    var findingDialog by rememberSaveable { mutableStateOf(false) }
    var mediaInspectionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var mediaQuestionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var mediaFindingTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var captureFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    var captureInspectionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var captureExtension by rememberSaveable { mutableStateOf<String?>(null) }
    var captureQuestionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var captureFindingTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var voiceRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var voiceTarget by remember { mutableStateOf<MediaTarget?>(null) }
    var permissionInspectionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionQuestionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionFindingTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var recordingVoice by remember { mutableStateOf(false) }
    var pendingVoiceMediaFileName by remember { mutableStateOf<String?>(null) }
    var pendingVoiceMediaInspectionId by remember { mutableStateOf<String?>(null) }
    var completionReview by remember { mutableStateOf<CompletionReview?>(null) }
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
    val inspectionDataReady = visibleInspection?.let { active ->
        responses.all { it.inspectionId == active.inspectionId } &&
            findings.all { it.inspectionId == active.inspectionId } &&
            media.all { it.inspectionId == active.inspectionId } &&
            progress.all { it.inspectionId == active.inspectionId }
    } == true
    val readOnly = visibleInspection?.status == "completed"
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
        } else if (request.file.length() == 0L) {
            request.file.delete()
        } else {
            Toast.makeText(
                context, "Aufnahme abgebrochen. Die Datei wurde nicht zugeordnet und bleibt im App-Speicher.",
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
        if (uri != null) vm.importZip(uri)
    }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) vm.exportInspection(uri)
    }
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = permissionInspectionTarget?.let {
            MediaTarget(it, permissionQuestionTarget, permissionFindingTarget)
        }
        permissionInspectionTarget = null
        permissionQuestionTarget = null
        permissionFindingTarget = null
        if (granted && target != null && visibleInspection?.inspectionId == target.inspectionId && !readOnly) {
            runCatching {
                val destination = vm.createCaptureFile(target, "m4a")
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
                val failedFile = voiceFile
                failedFile?.takeIf { file -> file.length() == 0L }?.delete()
                voiceFile = null
                recordingVoice = false
                val detail = failedFile?.takeIf { file -> file.exists() && file.length() > 0L }
                    ?.let { "\nDie nicht zugeordnete Datei bleibt im App-Speicher." }.orEmpty()
                Toast.makeText(context, (it.message ?: "Sprachnotiz konnte nicht gestartet werden.") + detail, Toast.LENGTH_LONG).show()
            }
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

    fun capture(extension: String, target: MediaTarget) {
        if (captureFilePath != null) {
            Toast.makeText(context, "Eine Aufnahme ist bereits geöffnet.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val destination = vm.createCaptureFile(target, extension)
            captureFilePath = destination.first.absolutePath
            captureInspectionTarget = target.inspectionId
            captureExtension = extension
            captureQuestionTarget = target.questionId
            captureFindingTarget = target.findingId
            if (extension == "jpg") photoLauncher.launch(destination.second) else videoLauncher.launch(destination.second)
        }.onFailure {
            currentCaptureRequest()?.file?.takeIf { file -> file.length() == 0L }?.delete()
            clearCaptureRequest()
            Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
        }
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
            } else if (file.length() == 0L) {
                file.delete()
            } else {
                Toast.makeText(
                    context, "Sprachnotiz konnte nicht abgeschlossen werden. Die nicht zugeordnete Datei bleibt im App-Speicher.",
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
            if (permissionInspectionTarget != null) {
                Toast.makeText(context, "Die Mikrofonberechtigung wird bereits geprüft.", Toast.LENGTH_SHORT).show()
                return
            }
            permissionInspectionTarget = target.inspectionId
            permissionQuestionTarget = target.questionId
            permissionFindingTarget = target.findingId
            runCatching { audioPermission.launch(Manifest.permission.RECORD_AUDIO) }.onFailure {
                permissionInspectionTarget = null
                permissionQuestionTarget = null
                permissionFindingTarget = null
                Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
            }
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

    MaterialTheme {
        if (message != null) AlertDialog(
            onDismissRequest = vm::clearMessage,
            title = { Text("Hinweis") }, text = { Text(message.orEmpty()) },
            confirmButton = { TextButton(onClick = vm::clearMessage) { Text("OK") } }
        )
        pendingPackage?.let { pkg ->
            StartDialog(pkg.title, onDismiss = { pendingPackage = null }) { data ->
                completionReview = null
                inspectionBeforeStart = requestedInspectionId
                waitingForStartedInspection = true
                vm.start(pkg, data) { nav.navigate("inspection") }
                pendingPackage = null
            }
        }
        if (findingDialog) FindingDialog(
            onDismiss = { findingDialog = false },
            onSave = { findingId, category, location, text, operator, evidence, status, action, responsible, dueDate ->
                vm.saveFinding(category, location, text, operator, evidence, status, action, responsible, dueDate, findingId)
                findingDialog = false
            }
        )
        completionReview?.let { review -> AlertDialog(
            onDismissRequest = { completionReview = null; vm.cancelCompletionReview() },
            title = { Text("Kontrolle abschließen") },
            text = { Text(review.warnings.joinToString("\n").ifBlank { "Die Kontrolle wird abgeschlossen." }) },
            confirmButton = {
                TextButton(onClick = {
                    vm.completeInspection(review)
                    completionReview = null
                }) { Text(if (review.warnings.isEmpty()) "Abschließen" else "Trotzdem abschließen") }
            },
            dismissButton = { TextButton(onClick = { completionReview = null; vm.cancelCompletionReview() }) { Text("Zurück") } }
        ) }
        NavHost(navController = nav, startDestination = "home") {
            composable("home") {
                Page("ARGUS") {
                    Text("Offline-/Online-Status: ${if (context.hasNetworkConnection()) "online" else "offline"}")
                    Text("Angemeldete Person: nicht eingerichtet")
                    Text("Nicht synchronisierte Kontrollen: ${inspections.count { it.syncStatus != "synced" }}")
                    ActionCard("Neue Kontrolle starten") { nav.navigate("packages") }
                    ActionCard("Entwurf fortsetzen") { nav.navigate("inspections") }
                    ActionCard("Abgeschlossene Kontrollen") { nav.navigate("inspections") }
                    ActionCard("Checklistenpakete verwalten") { nav.navigate("packages") }
                    ActionCard("Synchronisationsstatus") { nav.navigate("inspections") }
                }
            }
            composable("packages") {
                Page("Checklistenpakete") {
                    Button(onClick = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }) {
                        Text("ZIP-Paket importieren")
                    }
                    TextButton(onClick = vm::importDemo) { Text("Demo-Paket importieren") }
                    packages.forEach { entity ->
                        val pkg = runCatching { Json.decodeFromString<ChecklistPackage>(entity.packageJson) }.getOrNull()
                        if (pkg != null) Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(16.dp)) {
                                Text(pkg.title, style = MaterialTheme.typography.titleMedium)
                                Text("${pkg.facilityName} · ${pkg.location}")
                                Text("Genehmigung: ${pkg.permitNumber}")
                                Text("Paket ${pkg.packageVersion} · Checkliste ${pkg.checklistVersion}")
                                Text("Importiert: ${entity.importedAt} · Freigabe: nicht geprüft")
                                Text("Paketmedien: ${pkg.packagedMedia.size}")
                                Text("SQL-Antwortdatensätze: ${pkg.packageAnswers.size}")
                                val sealed = pkg.inspectionStatus in setOf("completed", "sealed", "archived")
                                TextButton(
                                    enabled = !sealed,
                                    onClick = { pendingPackage = pkg }
                                ) {
                                    Text(if (sealed) "Abgeschlossene Inspektionsakte" else "Kontrolle starten")
                                }
                            }
                        }
                    }
                    TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                }
            }
            composable("inspections") {
                Page("Kontrollen") {
                    inspections.forEach { item ->
                        ActionCard("${item.fileNumber.ifBlank { item.inspectionId }} · ${item.status} · ${item.syncStatus}") {
                            requestedInspectionId = item.inspectionId
                            inspectionBeforeStart = null
                            waitingForStartedInspection = false
                            completionReview = null
                            vm.select(item.inspectionId)
                            nav.navigate("inspection")
                        }
                    }
                    TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                }
            }
            composable("inspection") {
                Page("Kontrolle") {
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
                    Button(enabled = !readOnly, onClick = { findingDialog = true }) { Text("Feststellung hinzufügen") }
                    activePackage.sections.forEach { section ->
                        val sectionPresentation = activePresentation.sections[section.id]
                            ?: error("Für Abschnitt '${section.id}' fehlt die Präsentationsdefinition.")
                        var expanded by remember(section.id, sectionPresentation.initiallyExpanded) {
                            mutableStateOf(sectionPresentation.initiallyExpanded)
                        }
                        val answered = section.questions.count { q -> responseValue(responses, q.id, "answer").isNotBlank() }
                        val sectionStatus = progress.firstOrNull { it.sectionId == section.id }?.status ?: "offen"
                        val sectionFindings = findings.filter { it.sectionId == section.id }
                        PresentationSurface(sectionPresentation.container) {
                            Column(Modifier.padding(12.dp)) {
                                val summary = sectionSummary(
                                    sectionPresentation.summaryFields,
                                    sectionStatus,
                                    answered,
                                    section.questions.size,
                                    section.questions.count {
                                        responseValue(responses, it.id, "answer") == "Abweichung"
                                    },
                                    section.questions.count {
                                        responseValue(responses, it.id, "answer") == "Nicht prüfbar"
                                    },
                                    sectionFindings.size
                                )
                                if (activePresentation.sectionLayout == SectionLayout.ACCORDION) {
                                    TextButton(onClick = { expanded = !expanded }) {
                                        Text(listOf(section.title, summary).filter(String::isNotBlank).joinToString(" · "))
                                    }
                                } else {
                                    Text(
                                        listOf(section.title, summary).filter(String::isNotBlank).joinToString(" · "),
                                        style = MaterialTheme.typography.titleMedium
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
                                    section.questions.forEach { q ->
                                        val questionPresentation = activePresentation.questions[q.id]
                                            ?: error("Für Prüfpunkt '${q.id}' fehlt die Präsentationsdefinition.")
                                        QuestionCard(
                                            q, activePackage.schemas[q.responseSchema]?.type.orEmpty(),
                                            activePackage.schemas[q.responseSchema]?.options.orEmpty(),
                                            questionPresentation,
                                            responses, media.filter { it.questionId == q.id },
                                            recording = recordingVoice && voiceTarget?.inspectionId == activeInspection.inspectionId && voiceTarget?.questionId == q.id,
                                            voiceEnabled = (!readOnly && !recordingVoice) ||
                                                (recordingVoice && voiceTarget?.inspectionId == activeInspection.inspectionId && voiceTarget?.questionId == q.id),
                                            readOnly = readOnly,
                                            onSave = { field, value -> vm.saveResponseValue(section.id, q.id, field, value) },
                                            onPhoto = { capture("jpg", MediaTarget(activeInspection.inspectionId, questionId = q.id)) },
                                            onVideo = { capture("mp4", MediaTarget(activeInspection.inspectionId, questionId = q.id)) },
                                            onDocument = { pickMedia(MediaTarget(activeInspection.inspectionId, questionId = q.id)) },
                                            onVoice = { toggleVoice(MediaTarget(activeInspection.inspectionId, questionId = q.id)) }
                                        )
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
                                    warnings.forEach { Text("• $it", color = MaterialTheme.colorScheme.error) }
                                    Button(
                                        enabled = !readOnly,
                                        onClick = { vm.confirmSection(section.id, warnings.isNotEmpty(), warnings) }
                                    ) {
                                        Text(if (warnings.isNotEmpty()) "Abschnitt als unvollständig markieren" else "Abschnitt als bearbeitet markieren")
                                    }
                                }
                            }
                        }
                    }
                    Text("Zusatzfeststellungen: ${findings.size}", style = MaterialTheme.typography.titleMedium)
                    findings.forEach { finding ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text("${finding.category}: ${finding.findingText}")
                                Text("Einordnung: ${finding.assessment.ifBlank { "nicht bewertet" }}")
                                Text("Ort: ${inspectionJsonText(finding.locationJson)}")
                                finding.evidence.takeIf(String::isNotBlank)?.let { Text("Nachweis: $it") }
                                if (!readOnly) {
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
                                media.filter { it.findingId == finding.findingId }.forEach { Text("Anlage: ${it.fileName}") }
                            }
                        }
                    }
                    TextButton(onClick = {
                        if (recordingVoice) stopVoice()
                        nav.navigate("summary")
                    }) { Text("Zusammenfassung") }
                    TextButton(onClick = {
                        if (recordingVoice) stopVoice()
                        nav.popBackStack()
                    }) { Text("Zurück") }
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
                    Text("Kontrollstatus: ${activeInspection.status}")
                    Text("Aktenzeichen: ${activeInspection.fileNumber}")
                    Text("Kontrollzeitraum: ${activeInspection.startedAt} – ${activeInspection.completedAt ?: "läuft"}")
                    Text("Paket: ${activeInspection.packageVersion} · Checkliste: ${activeInspection.checklistVersion}")
                    listOf("Erfüllt", "Abweichung", "Nicht prüfbar", "Nicht anwendbar").forEach { status ->
                        Text("$status: ${responses.count { it.fieldId == "answer" && responseValue(responses, it.questionId, "answer") == status }}")
                    }
                    Text("Zusatzfeststellungen: ${findings.size}")
                    Text("Medien und Dateien: ${media.size}")
                    Text("Handlungs- oder Prüfbedarf bei Zusatzfeststellungen: ${findings.count { inspectionJsonText(it.actionRequiredJson).isNotBlank() }}")
                    Text("Handlungs- oder Prüfbedarf bei Prüfpunkten: ${responses.count { it.fieldId == "action_required" && inspectionJsonText(it.valueJson).isNotBlank() }}")
                    Text("Nachzureichende Unterlagen: nicht gesondert erfasst")
                    if (recordingVoice) {
                        TextButton(onClick = { stopVoice() }) { Text("Laufende Sprachnotiz stoppen") }
                    }
                    if (voiceRegistrationPending) {
                        Text("Sprachnotiz wird gespeichert …")
                    }
                    OutlinedTextField(
                        if (readOnly && !draft.dirty) activeInspection.requiredFollowUp else draft.followUp,
                        { vm.editSummary(followUp = it) },
                        label = { Text("Nachkontrollbedarf / weitere Hinweise") },
                        readOnly = readOnly || summaryBusy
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
                    Text("Synchronisationsstatus: ${activeInspection.syncStatus}")
                    if (readOnly) {
                        Text("Der Datenexport ist unverschlüsselt und kein importierbares Checklistenpaket.")
                        Button(onClick = { exportPicker.launch("argus-kontrolldaten.zip") }) {
                            Text("Kontrolldaten als ZIP exportieren")
                        }
                    }
                    Button(
                        enabled = !readOnly && draft.assessment.isNotBlank() && !summaryBusy && !recordingVoice && !voiceRegistrationPending,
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

private fun android.content.Context.hasNetworkConnection(): Boolean = runCatching {
    val manager = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    manager.activeNetwork?.let(manager::getNetworkCapabilities)
        ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}.getOrDefault(false)

@Composable
private fun Page(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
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
            TextButton(onClick = {
                onStart(InspectionStartData(fileNumber, reason, person, organisation, operatingState, representative, responsible))
            }) { Text("Kontrolle beginnen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun FindingDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, String, String, String, String) -> Unit
) {
    var category by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var operator by rememberSaveable { mutableStateOf("") }
    var evidence by rememberSaveable { mutableStateOf("") }
    var assessment by rememberSaveable { mutableStateOf("") }
    var action by rememberSaveable { mutableStateOf("") }
    var responsible by rememberSaveable { mutableStateOf("") }
    var dueDate by rememberSaveable { mutableStateOf("") }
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
        onDismissRequest = onDismiss, title = { Text("Zusatzfeststellung") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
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
            TextButton(enabled = text.isNotBlank(), onClick = {
                onSave(UUID.randomUUID().toString(), category, location, text, operator, evidence, assessment, action, responsible, dueDate)
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun ChoiceField(
    label: String, options: List<String>, selected: String, enabled: Boolean = true, onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        TextButton(enabled = enabled, onClick = { expanded = true }) {
            Text(if (selected.isBlank()) "$label auswählen" else "$label: $selected")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option) }, enabled = enabled, onClick = { onSelect(option); expanded = false })
            }
        }
    }
}

private fun responseValue(responses: List<InspectionResponseEntity>, questionId: String, field: String): String =
    responses.firstOrNull { it.questionId == questionId && it.fieldId == field }?.valueJson
        ?.let { raw ->
            runCatching {
                val value = Json.parseToJsonElement(raw)
                if (value is JsonPrimitive && value.isString) value.content else value.toString()
            }.getOrNull()
        }.orEmpty()

private fun responseList(responses: List<InspectionResponseEntity>, questionId: String, field: String): Set<String> =
    responses.firstOrNull { it.questionId == questionId && it.fieldId == field }?.valueJson
        ?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() }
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

private fun sectionSummary(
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
private fun PresentationSurface(
    container: PresentationContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    if (container == PresentationContainer.CARD) {
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), content = content)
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
private fun QuestionCard(
    question: Question,
    type: String,
    options: List<String>,
    presentation: ResolvedQuestionPresentation,
    responses: List<InspectionResponseEntity>,
    media: List<MediaAttachmentEntity>,
    recording: Boolean,
    voiceEnabled: Boolean,
    readOnly: Boolean,
    onSave: (String, String) -> Unit,
    onPhoto: () -> Unit,
    onVideo: () -> Unit,
    onDocument: () -> Unit,
    onVoice: () -> Unit
) {
    val saved = responseValue(responses, question.id, "answer")
    var value by remember(question.id, saved) { mutableStateOf(saved) }
    var showAuthority by remember(question.id, presentation.authorityData) {
        mutableStateOf(presentation.authorityData == DisclosurePresentation.EXPANDED)
    }
    var showLegal by remember(question.id, presentation.legalReferences) {
        mutableStateOf(presentation.legalReferences == DisclosurePresentation.EXPANDED)
    }
    val checked = responseValue(responses, question.id, "answer") == "true"
    val selectedOptions = responseList(responses, question.id, "answer")
    val savedFreeText = responseValue(responses, question.id, "free_text")
    var freeText by remember(question.id, savedFreeText) { mutableStateOf(savedFreeText) }
    val context = LocalContext.current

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
        Column(Modifier.padding(12.dp)) {
            Text(question.question, style = MaterialTheme.typography.titleMedium)
            if (presentation.badge == QuestionBadge.FOLLOW_UP) {
                Text("Nachkontrolle", color = MaterialTheme.colorScheme.primary)
            }
            if (presentation.priority == PresentationPriority.HIGH) {
                Text("Priorität: hoch", color = MaterialTheme.colorScheme.error)
            }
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
            when (type) {
                "radio" -> options.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = value == option,
                            enabled = !readOnly,
                            onClick = { value = option; saveField("answer", option) }
                        )
                        Text(option)
                    }
                }
                "dropdown" -> if (readOnly) {
                    Text("Antwort: $value")
                } else {
                    ChoiceField("Antwort", options, value) { value = it; saveField("answer", it) }
                }
                "checkbox" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, { onSave("answer", Json.encodeToString(it)) }, enabled = !readOnly)
                    Text("Ja")
                }
                "checkbox_group" -> options.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(option in selectedOptions, { selected ->
                            val updated = if (selected) selectedOptions + option else selectedOptions - option
                            onSave("answer", Json.encodeToString(updated.toList()))
                        }, enabled = !readOnly)
                        Text(option)
                    }
                }
                "date" -> TextButton(enabled = !readOnly, onClick = { editTemporal(true) }) {
                    Text(value.ifBlank { "Datum auswählen" })
                }
                "time" -> TextButton(enabled = !readOnly, onClick = { editTemporal(false) }) {
                    Text(value.ifBlank { "Uhrzeit auswählen" })
                }
                "media_collection" -> Unit
                "media_reference", "location" -> {
                    val label = if (type == "media_reference") "Medienreferenz" else "Ort / Koordinaten"
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it; saveField("answer", it) },
                        label = { Text(label) },
                        modifier = Modifier.fillMaxWidth(),
                        readOnly = readOnly
                    )
                    if (!readOnly) {
                        TextButton(onClick = { saveField("answer", value) }) { Text("Antwort speichern") }
                    }
                }
                else -> {
                    OutlinedTextField(
                        value = value,
                        onValueChange = {
                            value = it
                            saveField("answer", it)
                        },
                        label = { Text(when (type) {
                            "integer" -> "Ganzzahl"
                            "textarea" -> "Antwort / Freitext"
                            else -> "Antwort"
                        }) },
                        modifier = Modifier.fillMaxWidth(),
                        readOnly = readOnly,
                        minLines = if (type == "textarea") 3 else 1,
                        keyboardOptions = if (type == "integer") KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default
                    )
                    if (type == "integer" && value.isNotBlank() && value.toLongOrNull() == null) {
                        Text("Bitte eine gültige Ganzzahl eingeben.", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(
                        enabled = !readOnly,
                        onClick = { saveField("answer", value) }
                    ) { Text("Antwort speichern") }
                }
            }
            MediaActions(
                onPhoto, onVideo, onVoice, onDocument,
                actions = presentation.mediaActions,
                recording = recording,
                enabled = !readOnly,
                voiceEnabled = voiceEnabled
            )
            OutlinedTextField(
                freeText,
                { freeText = it; saveField("free_text", it) },
                label = { Text("Freitext / Mediennotiz") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                readOnly = readOnly
            )
            TextButton(enabled = !readOnly, onClick = { saveField("free_text", freeText) }) {
                Text("Freitext speichern")
            }
            media.forEach { Text("Anlage: ${it.fileName} · ${it.mediaType}") }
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
                    val savedFieldValue = responseValue(responses, question.id, field)
                    var fieldValue by remember(question.id, field, savedFieldValue) { mutableStateOf(savedFieldValue) }
                    OutlinedTextField(
                        fieldValue,
                        { fieldValue = it; saveField(field, it) },
                        label = { Text(label) },
                        modifier = Modifier.fillMaxWidth(),
                        readOnly = readOnly
                    )
                    TextButton(enabled = !readOnly, onClick = { saveField(field, fieldValue) }) {
                        Text("$label speichern")
                    }
                }
                val savedAssessment = responseValue(responses, question.id, "assessment")
                if (readOnly) Text("Vorläufige Einordnung: $savedAssessment")
                else ChoiceField(
                    "Vorläufige Einordnung",
                    listOf("Abweichung", "Erhebliche Abweichung", "Sofortiger Prüfbedarf"),
                    savedAssessment
                ) { saveField("assessment", it) }
            }
        }
    }
}

@Composable
private fun MediaActions(
    onPhoto: () -> Unit,
    onVideo: () -> Unit,
    onVoice: () -> Unit,
    onDocument: () -> Unit,
    actions: Set<MediaActionPresentation>,
    recording: Boolean = false,
    enabled: Boolean = true,
    voiceEnabled: Boolean = enabled || recording
) {
    Column {
        if (actions.isNotEmpty()) {
            Text("Medien und Dateien")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (MediaActionPresentation.PHOTO in actions) {
                    TextButton(enabled = enabled, onClick = onPhoto) { Text("Foto") }
                }
                if (MediaActionPresentation.VIDEO in actions) {
                    TextButton(enabled = enabled, onClick = onVideo) { Text("Video") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (MediaActionPresentation.VOICE in actions) {
                    TextButton(enabled = voiceEnabled, onClick = onVoice) {
                        Text(if (recording) "Aufnahme stoppen" else "Sprachnotiz")
                    }
                }
                if (MediaActionPresentation.DOCUMENT in actions) {
                    TextButton(enabled = enabled, onClick = onDocument) { Text("Datei") }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeCardPreview() {
    MaterialTheme { ActionCard("Neue Kontrolle starten") {} }
}
