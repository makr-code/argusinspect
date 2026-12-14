package de.dataport.argus.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.Question
import kotlinx.serialization.json.Json

@Composable
fun ArgusApp(vm: ArgusViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val packages by vm.packages.collectAsState()
    val inspections by vm.inspections.collectAsState()
    val inspection by vm.inspection.collectAsState()
    val responses by vm.responses.collectAsState()
    val findings by vm.findings.collectAsState()
    val progress by vm.progress.collectAsState()
    val message by vm.message.collectAsState()
    var pendingPackage by remember { mutableStateOf<ChecklistPackage?>(null) }
    var findingDialog by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importZip(uri)
    }
    val selectedPackage = inspection?.let { current ->
        packages.firstOrNull { it.packageId == current.packageId && it.packageVersion == current.packageVersion }
            ?.let { runCatching { Json.decodeFromString<ChecklistPackage>(it.packageJson) }.getOrNull() }
    }

    MaterialTheme {
        if (message != null) AlertDialog(
            onDismissRequest = vm::clearMessage,
            title = { Text("Hinweis") }, text = { Text(message.orEmpty()) },
            confirmButton = { TextButton(onClick = vm::clearMessage) { Text("OK") } }
        )
        pendingPackage?.let { pkg ->
            StartDialog(pkg.title, onDismiss = { pendingPackage = null }) { fileNumber, person ->
                vm.start(pkg, fileNumber, person) { nav.navigate("inspection") }
                pendingPackage = null
            }
        }
        if (findingDialog) FindingDialog(
            onDismiss = { findingDialog = false },
            onSave = { category, location, text ->
                vm.saveFinding(category, location, text)
                findingDialog = false
            }
        )
        NavHost(navController = nav, startDestination = "home") {
            composable("home") {
                Page("ARGUS") {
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
                    Button(onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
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
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                TextButton(onClick = { expanded = !expanded }) {
                                    Text("${section.title} · $answered/${section.questions.size} · ${progress.firstOrNull { it.sectionId == section.id }?.status ?: "offen"}")
                                }
                                if (expanded) {
                                    section.questions.forEach { q ->
                                        QuestionCard(q, selectedPackage.schemas[q.responseSchema]?.type.orEmpty(),
                                            selectedPackage.schemas[q.responseSchema]?.options.orEmpty(),
                                            responses) { field, value -> vm.saveResponse(section.id, q.id, field, value) }
                                    }
                                    val incomplete = section.questions.any { q ->
                                        val answer = responseValue(responses, q.id, "answer")
                                        (q.required && answer.isBlank()) ||
                                            (answer in listOf("Abweichung", "Nicht prüfbar") &&
                                                responseValue(responses, q.id, "finding").isBlank())
                                    }
                                    if (incomplete) Text("Pflichtangaben oder Begründungen fehlen.")
                                    Button(onClick = { vm.confirmSection(section.id, incomplete) }) {
                                        Text(if (incomplete) "Als unvollständig markieren" else "Abschnitt als bearbeitet markieren")
                                    }
                                }
                            }
                        }
                    }
                    Text("Zusatzfeststellungen: ${findings.size}", style = MaterialTheme.typography.titleMedium)
                    findings.forEach { finding ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text("${finding.category}: ${finding.findingText}", Modifier.padding(12.dp))
                        }
                    }
                    Button(onClick = { nav.navigate("summary") }) { Text("Zusammenfassung") }
                    TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                }
            }
            composable("summary") {
                Page("Zusammenfassung") {
                    Text("Kontrollstatus: ${inspection?.status.orEmpty()}")
                    Text("Aktenzeichen: ${inspection?.fileNumber.orEmpty()}")
                    Text("Beginn: ${inspection?.startedAt.orEmpty()}")
                    Text("Paket: ${inspection?.packageVersion.orEmpty()} · Checkliste: ${inspection?.checklistVersion.orEmpty()}")
                    listOf("Erfüllt", "Abweichung", "Nicht prüfbar", "Nicht anwendbar").forEach { status ->
                        Text("$status: ${responses.count { it.fieldId == "answer" && responseValue(responses, it.questionId, "answer") == status }}")
                    }
                    Text("Zusatzfeststellungen: ${findings.size}")
                    Text("Synchronisation: ${inspection?.syncStatus.orEmpty()}")
                    TextButton(onClick = { nav.popBackStack() }) { Text("Zurück") }
                }
            }
        }
    }
}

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
private fun StartDialog(title: String, onDismiss: () -> Unit, onStart: (String, String) -> Unit) {
    var fileNumber by remember { mutableStateOf("") }
    var person by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Kontrolle: $title") },
        text = {
            Column {
                OutlinedTextField(fileNumber, { fileNumber = it }, label = { Text("Aktenzeichen") })
                OutlinedTextField(person, { person = it }, label = { Text("Kontrollierende Person") })
            }
        },
        confirmButton = { TextButton(onClick = { onStart(fileNumber, person) }) { Text("Kontrolle beginnen") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun FindingDialog(onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var category by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Zusatzfeststellung") },
        text = {
            Column {
                OutlinedTextField(category, { category = it }, label = { Text("Themenbereich") })
                OutlinedTextField(location, { location = it }, label = { Text("Anlagenbereich / Ort") })
                OutlinedTextField(text, { text = it }, label = { Text("Tatsächliche Feststellung") })
            }
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(category, location, text) }) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

private fun responseValue(responses: List<InspectionResponseEntity>, questionId: String, field: String): String =
    responses.firstOrNull { it.questionId == questionId && it.fieldId == field }?.valueJson
        ?.let { runCatching { Json.decodeFromString<String>(it) }.getOrNull() }.orEmpty()

@Composable
private fun QuestionCard(
    question: Question,
    type: String,
    options: List<String>,
    responses: List<InspectionResponseEntity>,
    onSave: (String, String) -> Unit
) {
    val saved = responseValue(responses, question.id, "answer")
    var value by remember(question.id, saved) { mutableStateOf(saved) }
    val savedFinding = responseValue(responses, question.id, "finding")
    var finding by remember(question.id, savedFinding) { mutableStateOf(savedFinding) }
    var showAuthority by remember { mutableStateOf(false) }
    var showLegal by remember { mutableStateOf(false) }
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
            if (type in listOf("radio", "dropdown")) {
                options.forEach { option ->
                    TextButton(onClick = { value = option; onSave("answer", option) }) {
                        Text("${if (value == option) "●" else "○"} $option")
                    }
                }
            } else {
                OutlinedTextField(value, { value = it }, label = { Text("Antwort") }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { onSave("answer", value) }) { Text("Antwort speichern") }
            }
            if (value == "Abweichung" || value == "Nicht prüfbar") {
                OutlinedTextField(finding, { finding = it }, label = { Text("Tatsächliche Feststellung / Begründung") })
                TextButton(onClick = { onSave("finding", finding) }) { Text("Feststellung speichern") }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeCardPreview() {
    MaterialTheme { ActionCard("Neue Kontrolle starten") {} }
}
