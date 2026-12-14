package de.dataport.argus.ui

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.media.MediaRecorder
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.InspectionValidation
import de.dataport.argus.domain.model.Question
import java.io.File
import java.util.Calendar
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private data class MediaTarget(val questionId: String? = null, val findingId: String? = null)
private data class CaptureRequest(val file: File, val uri: Uri, val extension: String, val target: MediaTarget)

@Composable
fun ArgusApp(vm: ArgusViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val packages by vm.packages.collectAsState()
    val inspections by vm.inspections.collectAsState()
    val inspection by vm.inspection.collectAsState()
    val responses by vm.responses.collectAsState()
    val findings by vm.findings.collectAsState()
    val progress by vm.progress.collectAsState()
    val media by vm.media.collectAsState()
    val message by vm.message.collectAsState()
    var pendingPackage by remember { mutableStateOf<ChecklistPackage?>(null) }
    var findingDialog by remember { mutableStateOf(false) }
    var mediaTarget by remember { mutableStateOf(MediaTarget()) }
    var captureRequest by remember { mutableStateOf<CaptureRequest?>(null) }
    var voiceRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var voiceTarget by remember { mutableStateOf(MediaTarget()) }
    var recordingVoice by remember { mutableStateOf(false) }
    var finishWarnings by remember { mutableStateOf<List<String>?>(null) }
    var assessment by remember { mutableStateOf("") }
    var followUp by remember { mutableStateOf("") }
    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        captureRequest?.let { request ->
            if (success) vm.registerCapturedMedia(request.file, request.extension, request.target.questionId, request.target.findingId)
            else request.file.delete()
        }
        captureRequest = null
    }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { success ->
        captureRequest?.let { request ->
            if (success) vm.registerCapturedMedia(request.file, request.extension, request.target.questionId, request.target.findingId)
            else request.file.delete()
        }
        captureRequest = null
    }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importMedia(uri, mediaTarget.questionId, mediaTarget.findingId)
    }
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching {
                val destination = vm.createCaptureFile("m4a") ?: error("Keine Kontrolle ausgewählt.")
                voiceFile = destination.first
                voiceRecorder = MediaRecorder().apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setOutputFile(destination.first.absolutePath)
                    prepare()
                    start()
                }
                recordingVoice = true
            }.onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
        }
    }
    val selectedPackage = inspection?.let { current ->
        packages.firstOrNull { it.packageId == current.packageId && it.packageVersion == current.packageVersion }
            ?.let { runCatching { Json.decodeFromString<ChecklistPackage>(it.packageJson) }.getOrNull() }
    }

    fun capture(extension: String, target: MediaTarget) {
        runCatching {
            val destination = vm.createCaptureFile(extension) ?: error("Keine Kontrolle ausgewählt.")
            captureRequest = CaptureRequest(destination.first, destination.second, extension, target)
            if (extension == "jpg") photoLauncher.launch(destination.second) else videoLauncher.launch(destination.second)
        }.onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
    }

    fun toggleVoice(target: MediaTarget) {
        mediaTarget = target
        if (recordingVoice) {
            runCatching { voiceRecorder?.stop() }
            voiceRecorder?.release()
            voiceRecorder = null
            recordingVoice = false
            voiceFile?.let {
                vm.registerCapturedMedia(it, "m4a", voiceTarget.questionId, voiceTarget.findingId)
            }
            voiceFile = null
        } else {
            voiceTarget = target
            audioPermission.launch(Manifest.permission.RECORD_AUDIO)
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
                assessment = ""
                followUp = ""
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
        if (finishWarnings != null) AlertDialog(
            onDismissRequest = { finishWarnings = null },
            title = { Text("Kontrolle abschließen") },
            text = { Text(finishWarnings.orEmpty().joinToString("\n").ifBlank { "Die Kontrolle wird abgeschlossen." }) },
            confirmButton = {
                TextButton(onClick = {
                    vm.completeInspection(assessment, followUp)
                    finishWarnings = null
                }) { Text("Trotzdem abschließen") }
            },
            dismissButton = { TextButton(onClick = { finishWarnings = null }) { Text("Zurück") } }
        )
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
                    Button(onClick = { documentPicker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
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
                                TextButton(onClick = { pendingPackage = pkg }) { Text("Kontrolle starten") }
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
                            vm.select(item.inspectionId)
                            assessment = item.overallAssessment
                            followUp = item.requiredFollowUp
                            nav.navigate("inspection")
                        }
                    }
                    TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                }
            }
            composable("inspection") {
                Page("Kontrolle") {
                    Text("Aktenzeichen: ${inspection?.fileNumber.orEmpty()}")
                    Button(onClick = { findingDialog = true }) { Text("Feststellung hinzufügen") }
                    selectedPackage?.sections?.forEach { section ->
                        var expanded by remember(section.id) { mutableStateOf(false) }
                        val answered = section.questions.count { q -> responseValue(responses, q.id, "answer").isNotBlank() }
                        val sectionStatus = progress.firstOrNull { it.sectionId == section.id }?.status ?: "offen"
                        val sectionFindings = findings.filter { it.sectionId == section.id }
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                TextButton(onClick = { expanded = !expanded }) {
                                    Text("${section.title} · $sectionStatus · $answered/${section.questions.size} · " +
                                        "Abweichungen: ${section.questions.count { responseValue(responses, it.id, "answer") == "Abweichung" }} · " +
                                        "Nicht prüfbar: ${section.questions.count { responseValue(responses, it.id, "answer") == "Nicht prüfbar" }} · " +
                                        "Feststellungen: ${sectionFindings.size}")
                                }
                                if (expanded) {
                                    section.questions.forEach { q ->
                                        QuestionCard(
                                            q, selectedPackage.schemas[q.responseSchema]?.type.orEmpty(),
                                            selectedPackage.schemas[q.responseSchema]?.options.orEmpty(),
                                            responses, media.filter { it.questionId == q.id },
                                            onSave = { field, value -> vm.saveResponseValue(section.id, q.id, field, value) },
                                            onPhoto = { capture("jpg", MediaTarget(questionId = q.id)) },
                                            onVideo = { capture("mp4", MediaTarget(questionId = q.id)) },
                                            onDocument = { mediaTarget = MediaTarget(questionId = q.id); documentPicker.launch(documentTypes) },
                                            onVoice = { toggleVoice(MediaTarget(questionId = q.id)) }
                                        )
                                    }
                                    val warnings = sectionWarnings(section.questions, responses, media)
                                    warnings.forEach { Text("• $it", color = MaterialTheme.colorScheme.error) }
                                    Button(onClick = { vm.confirmSection(section.id, warnings.isNotEmpty()) }) {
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
                                Text("Ort: ${finding.locationJson}")
                                finding.evidence.takeIf(String::isNotBlank)?.let { Text("Nachweis: $it") }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { capture("jpg", MediaTarget(findingId = finding.findingId)) }) { Text("Foto") }
                                TextButton(onClick = { capture("mp4", MediaTarget(findingId = finding.findingId)) }) { Text("Video") }
                                TextButton(onClick = {
                                    mediaTarget = MediaTarget(findingId = finding.findingId)
                                    documentPicker.launch(documentTypes)
                                }) { Text("Datei") }
                                TextButton(onClick = { toggleVoice(MediaTarget(findingId = finding.findingId)) }) {
                                    Text(if (recordingVoice && voiceTarget.findingId == finding.findingId) "Aufnahme stoppen" else "Sprachnotiz")
                                }
                                }
                                media.filter { it.findingId == finding.findingId }.forEach { Text("Anlage: ${it.fileName}") }
                            }
                        }
                    }
                    TextButton(onClick = { nav.navigate("summary") }) { Text("Zusammenfassung") }
                    TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                }
            }
            composable("summary") {
                Page("Kontrollabschluss") {
                    Text("Kontrollstatus: ${inspection?.status.orEmpty()}")
                    Text("Aktenzeichen: ${inspection?.fileNumber.orEmpty()}")
                    Text("Kontrollzeitraum: ${inspection?.startedAt.orEmpty()} – ${inspection?.completedAt ?: "läuft"}")
                    Text("Paket: ${inspection?.packageVersion.orEmpty()} · Checkliste: ${inspection?.checklistVersion.orEmpty()}")
                    listOf("Erfüllt", "Abweichung", "Nicht prüfbar", "Nicht anwendbar").forEach { status ->
                        Text("$status: ${responses.count { it.fieldId == "answer" && responseValue(responses, it.questionId, "answer") == status }}")
                    }
                    Text("Zusatzfeststellungen: ${findings.size}")
                    Text("Medien und Dateien: ${media.size}")
                    Text("Offene Maßnahmen: ${findings.count { it.actionRequiredJson.isNotBlank() }}")
                    Text("Nachzureichende Unterlagen: ${findings.count { it.dueDate.isNotBlank() }}")
                    OutlinedTextField(followUp, { followUp = it }, label = { Text("Nachkontrollbedarf / weitere Hinweise") })
                    ChoiceField("Abschließende Gesamtbewertung", overallAssessments, assessment) { assessment = it }
                    Text("Synchronisationsstatus: ${inspection?.syncStatus.orEmpty()}")
                    Button(
                        enabled = inspection?.status != "completed" && assessment.isNotBlank(),
                        onClick = {
                            finishWarnings = completionWarnings(selectedPackage, responses, media)
                                .ifEmpty { listOf("Kontrolle und Gesamtbewertung abschließen?") }
                        }
                    ) { Text("Kontrolle abschließen") }
                    TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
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
    var category by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var operator by remember { mutableStateOf("") }
    var evidence by remember { mutableStateOf("") }
    var assessment by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("") }
    var responsible by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf("") }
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
private fun ChoiceField(label: String, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = true }) {
            Text(if (selected.isBlank()) "$label auswählen" else "$label: $selected")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { onSelect(option); expanded = false })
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
    media: List<MediaAttachmentEntity>
): List<String> {
    val answerMap = responses.groupBy { it.questionId }.mapValues { (_, fields) ->
        fields.associate { response ->
            response.fieldId to responseValue(responses, response.questionId, response.fieldId)
        }
    }
    return InspectionValidation.sectionWarnings(questions, answerMap, media.mapNotNull { it.questionId }.toSet())
}

private fun completionWarnings(
    checklist: ChecklistPackage?,
    responses: List<InspectionResponseEntity>,
    media: List<MediaAttachmentEntity>
): List<String> = checklist?.sections?.flatMap { sectionWarnings(it.questions, responses, media) }.orEmpty()

@Composable
private fun QuestionCard(
    question: Question,
    type: String,
    options: List<String>,
    responses: List<InspectionResponseEntity>,
    media: List<MediaAttachmentEntity>,
    onSave: (String, String) -> Unit,
    onPhoto: () -> Unit,
    onVideo: () -> Unit,
    onDocument: () -> Unit,
    onVoice: () -> Unit
) {
    val saved = responseValue(responses, question.id, "answer")
    var value by remember(question.id, saved) { mutableStateOf(saved) }
    var showAuthority by remember { mutableStateOf(false) }
    var showLegal by remember { mutableStateOf(false) }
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

    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(question.question, style = MaterialTheme.typography.titleMedium)
            if (question.authorityData.isNotBlank()) {
                TextButton(onClick = { showAuthority = !showAuthority }) { Text("Vorhandene Daten der Behörde") }
                if (showAuthority) Text(question.authorityData)
            }
            if (question.legalReferences.isNotEmpty()) {
                TextButton(onClick = { showLegal = !showLegal }) { Text("Rechtsbezug / Aktenfundstelle") }
                if (showLegal) question.legalReferences.forEach { Text(it) }
            }
            when (type) {
                "radio" -> options.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = value == option, onClick = { value = option; saveField("answer", option) })
                        Text(option)
                    }
                }
                "dropdown" -> ChoiceField("Antwort", options, value) { value = it; saveField("answer", it) }
                "checkbox" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, { onSave("answer", Json.encodeToString(it)) })
                    Text("Ja")
                }
                "checkbox_group" -> options.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(option in selectedOptions, { selected ->
                            val updated = if (selected) selectedOptions + option else selectedOptions - option
                            onSave("answer", Json.encodeToString(updated.toList()))
                        })
                        Text(option)
                    }
                }
                "date" -> TextButton(onClick = { editTemporal(true) }) { Text(value.ifBlank { "Datum auswählen" }) }
                "time" -> TextButton(onClick = { editTemporal(false) }) { Text(value.ifBlank { "Uhrzeit auswählen" }) }
                "media_collection" -> Unit
                "media_reference" -> OutlinedTextField(value, { value = it }, label = { Text("Medienreferenz") })
                "location" -> OutlinedTextField(value, { value = it }, label = { Text("Ort / Koordinaten") })
                else -> {
                    OutlinedTextField(
                        value = value, onValueChange = { value = it },
                        label = { Text(when (type) {
                            "integer" -> "Ganzzahl"
                            "textarea" -> "Antwort / Freitext"
                            else -> "Antwort"
                        }) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = if (type == "textarea") 3 else 1,
                        keyboardOptions = if (type == "integer") KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default
                    )
                    TextButton(
                        enabled = type != "integer" || value.isBlank() || value.toLongOrNull() != null,
                        onClick = { saveField("answer", value) }
                    ) { Text("Antwort speichern") }
                }
            }
            MediaActions(onPhoto, onVideo, onVoice, onDocument, recording = recordingVoice)
            OutlinedTextField(
                freeText,
                { freeText = it },
                label = { Text("Freitext / Mediennotiz") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )
            TextButton(onClick = { saveField("free_text", freeText) }) { Text("Freitext speichern") }
            media.forEach { Text("Anlage: ${it.fileName} · ${it.mediaType}") }
            if (value in listOf("Abweichung", "Nicht prüfbar")) {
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
                    OutlinedTextField(fieldValue, { fieldValue = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { saveField(field, fieldValue) }) { Text("$label speichern") }
                }
                ChoiceField("Vorläufige Einordnung", listOf("Abweichung", "Erhebliche Abweichung", "Sofortiger Prüfbedarf"), responseValue(responses, question.id, "assessment")) {
                    saveField("assessment", it)
                }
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
    recording: Boolean = false
) {
    Column {
        Text("Medien und Dateien")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onPhoto) { Text("Foto") }
            TextButton(onClick = onVideo) { Text("Video") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onVoice) { Text(if (recording) "Aufnahme stoppen" else "Sprachnotiz") }
            TextButton(onClick = onDocument) { Text("Datei") }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeCardPreview() {
    MaterialTheme { ActionCard("Neue Kontrolle starten") {} }
}
