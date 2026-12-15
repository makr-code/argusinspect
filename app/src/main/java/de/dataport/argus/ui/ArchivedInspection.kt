package de.dataport.argus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.SectionProgressEntity
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.FollowUpKind
import de.dataport.argus.domain.model.FollowUpStatus
import de.dataport.argus.domain.model.PackageMedia
import de.dataport.argus.domain.model.QuestionLayout
import de.dataport.argus.domain.model.followUpTitle
import de.dataport.argus.domain.model.presentationPlan
import androidx.navigation.NavController
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

internal data class ArchiveResponse(val questionId: String, val fieldId: String, val valueJson: String)

internal fun archiveResponses(pkg: ChecklistPackage): List<ArchiveResponse> =
    pkg.inspectionResults?.responses?.map { ArchiveResponse(it.questionId, it.fieldId, it.valueJson) }
        ?: pkg.packageAnswers.map { ArchiveResponse(it.questionId, it.fieldId, it.valueJson) }

internal fun archiveValue(raw: String): String = try {
    when (val value = Json.parseToJsonElement(raw)) {
        JsonNull -> "Nicht angegeben"
        is JsonPrimitive -> value.content
        is JsonArray -> if (value.isNotEmpty() && value.all { it is JsonPrimitive && it != JsonNull }) {
            value.joinToString(", ") { (it as JsonPrimitive).content }
        } else value.toString()
        else -> value.toString()
    }
} catch (_: SerializationException) {
    "Ungültiger JSON-Wert: $raw"
} catch (_: IllegalArgumentException) {
    "Ungültiger JSON-Wert: $raw"
}

internal fun archiveFieldLabel(field: String): String = when (field) {
    "answer" -> "Antwort"
    "free_text" -> "Freitext"
    "finding" -> "Feststellung"
    "operator_statement" -> "Betreiberangabe"
    "evidence" -> "Nachweis"
    "reason" -> "Begründung"
    "action_required" -> "Handlungs- oder Prüfbedarf"
    "responsible_person" -> "Verantwortliche Person"
    "due_date" -> "Frist"
    "assessment" -> "Einordnung"
    "related_history" -> "Verknüpfte Historie"
    else -> field
}

@Composable
internal fun ArchivedInspectionScreen(
    pkg: ChecklistPackage,
    navController: NavController,
    widthSizeClass: WindowWidthSizeClass,
    onBack: () -> Unit
) {
    var selectedMedia by remember { mutableStateOf<MediaAccessItem?>(null) }
    val results = pkg.inspectionResults
    val answers = remember(pkg) { archiveResponses(pkg) }
    val presentation = remember(pkg) { pkg.presentationPlan() }
    val navigationResponses = remember(pkg, answers) {
        answers.map {
            InspectionResponseEntity("", pkg.packageId, "", "", it.questionId, it.fieldId, it.valueJson, "", "")
        }
    }
    val progress = remember(pkg) {
        results?.sectionProgress.orEmpty().map { SectionProgressEntity(pkg.packageId, it.sectionId, it.status) }
    }
    MediaAccessDialogs(selectedMedia) { selectedMedia = null }
    @Composable fun MediaLink(media: PackageMedia, label: String = media.fileName) {
        val item = MediaAccessItem.Packaged(media)
        MediaAccessLink(item, label) { selectedMedia = item }
    }
    InspectionNavigation(
        navController = navController,
        widthSizeClass = widthSizeClass,
        inspectionId = pkg.packageId,
        sections = pkg.sections,
        progress = progress,
        responses = navigationResponses,
        reviewFieldId = pkg.presentation.inspection.reviewFieldId,
        missingStatusLabel = "Nicht dokumentiert",
        title = "Inspektionsakte"
    ) { sectionRequest, visibility ->
        val sectionScrollState = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(sectionScrollState).padding(16.dp)) {
            Text(pkg.title, style = MaterialTheme.typography.headlineSmall)
            Text("Abgeschlossene Inspektionsakte · nur lesbar")
            Text("${pkg.facilityName} · ${pkg.location}")
            Text("Paket: ${pkg.packageId} · Version ${pkg.packageVersion}")
            KnowledgeBasePanel(pkg.knowledgeFacts)
            if (results == null) {
                Text("Keine detaillierten Prüfergebnisse im Paket vorhanden. Angezeigt werden die gespeicherten Paketantworten.")
            } else {
                val inspection = results.inspection
                Text("Aktenzeichen: ${inspection.fileNumber.ifBlank { "Nicht angegeben" }}")
                Text("Zeitraum: ${inspection.startedAt} – ${inspection.completedAt}")
                Text("Prüfende Person: ${inspection.createdBy.ifBlank { "Nicht angegeben" }}")
                Text("Gesamtbewertung: ${inspection.overallAssessment.ifBlank { "Nicht angegeben" }}")
                if (inspection.requiredFollowUp.isNotBlank()) Text("Nachkontrollbedarf: ${inspection.requiredFollowUp}")
            }
            pkg.sections.forEach { section ->
                LaunchedEffect(sectionRequest) {
                    if (sectionRequest?.sectionId == section.id) {
                        withFrameNanos { }
                        visibility.scrollToSection(section.id, sectionScrollState)
                    }
                }
                Column(visibility.sectionModifier(section.id)) {
                    Text(
                        section.title,
                        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.titleLarge
                    )
                    section.questions.forEach { question ->
                        val fields = answers.filter { it.questionId == question.id }
                        val media = results?.media.orEmpty().filter { it.questionId == question.id }
                        val compact = presentation.questions[question.id]?.layout == QuestionLayout.COMPACT
                        var expanded by rememberSaveable(pkg.packageId, pkg.packageVersion, question.id) {
                            mutableStateOf(false)
                        }
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                val reviewField = fields.firstOrNull {
                                    it.fieldId == pkg.presentation.inspection.reviewFieldId
                                }
                                if (pkg.presentation.inspection.reviewFieldId != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = reviewField?.valueJson == "true",
                                            onCheckedChange = null,
                                            enabled = false
                                        )
                                        Column {
                                            QuestionMarkdownContent(
                                                question.question,
                                                pkg.packagedMedia,
                                                { selectedMedia = MediaAccessItem.Packaged(it) },
                                                MaterialTheme.typography.titleMedium
                                            )
                                            Text(
                                                if (reviewField?.valueJson == "true") "Prüfpunkt bearbeitet"
                                                else "Nicht als bearbeitet dokumentiert",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                } else {
                                    QuestionMarkdownContent(
                                        question.question,
                                        pkg.packagedMedia,
                                        { selectedMedia = MediaAccessItem.Packaged(it) },
                                        MaterialTheme.typography.titleMedium
                                    )
                                }
                                QuestionTagBadges(question, pkg.tagCategories)
                                if (fields.isEmpty()) Text("Keine Antwort dokumentiert")
                                val visibleFields = (if (compact && !expanded) {
                                    fields.filter { it.fieldId == "answer" }
                                } else {
                                    fields
                                }).filterNot { it.fieldId == pkg.presentation.inspection.reviewFieldId }
                                visibleFields.forEach { field ->
                                    Text("${archiveFieldLabel(field.fieldId)}: ${archiveValue(field.valueJson)}")
                                }
                                if (compact && media.isNotEmpty()) Text("Anhänge: ${media.size}")
                                if (compact && !expanded && fields.any { it.fieldId == "free_text" && archiveValue(it.valueJson).isNotBlank() }) {
                                    Text("Notiz vorhanden")
                                }
                                if (compact && !expanded && fields.any {
                                        it.fieldId != "answer" &&
                                            it.fieldId != "free_text" &&
                                            it.fieldId != pkg.presentation.inspection.reviewFieldId
                                    }) {
                                    Text("Weitere Angaben vorhanden")
                                }
                                if (!compact || expanded) media.forEach { attachment ->
                                    val packaged = pkg.packagedMedia.firstOrNull { it.archivePath == attachment.archivePath }
                                    if (packaged != null) MediaLink(packaged, "Anlage: ${attachment.fileName}")
                                    else Text("Anlage nicht verfügbar: ${attachment.fileName}")
                                }
                                if (compact) {
                                    TextButton(onClick = { expanded = !expanded }) {
                                        Text(if (expanded) "Details schließen" else "Details öffnen")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Text(
                "Zusatzfeststellungen: ${results?.findings?.size?.toString() ?: "Nicht dokumentiert"}",
                modifier = Modifier.padding(top = 20.dp),
                style = MaterialTheme.typography.titleLarge
            )
            results?.findings.orEmpty().forEach { finding ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${finding.category}: ${finding.findingText}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Abschnitt: " +
                                (pkg.sections.firstOrNull { it.id == finding.sectionId }?.title
                                    ?: "Nicht zugeordnet")
                        )
                        Text("Ort: ${archiveValue(finding.locationJson)}")
                        if (finding.operatorStatement.isNotBlank()) Text("Betreiberangabe: ${finding.operatorStatement}")
                        if (finding.evidence.isNotBlank()) Text("Nachweis: ${finding.evidence}")
                        if (finding.assessment.isNotBlank()) Text("Einordnung: ${finding.assessment}")
                        Text("Handlungs- oder Prüfbedarf: ${archiveValue(finding.actionRequiredJson)}")
                        if (finding.responsiblePerson.isNotBlank()) Text("Verantwortliche Person: ${finding.responsiblePerson}")
                        if (finding.dueDate.isNotBlank()) Text("Frist: ${finding.dueDate}")
                        if (finding.updatedAt != finding.createdAt) {
                            Text("Aktualisiert: ${finding.updatedAt}")
                        }
                        results?.media.orEmpty().filter { it.findingId == finding.findingId }.forEach { attachment ->
                            val packaged = pkg.packagedMedia.firstOrNull { it.archivePath == attachment.archivePath }
                            if (packaged != null) MediaLink(packaged, "Anlage: ${attachment.fileName}")
                            else Text("Anlage nicht verfügbar: ${attachment.fileName}")
                        }
                    }
                }
            }
            if (results != null) {
                Text(
                    "Nachbearbeitungen: ${results.followUps.size}",
                    modifier = Modifier.padding(top = 20.dp),
                    style = MaterialTheme.typography.titleLarge
                )
                results.followUps.forEach { followUp ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "${FollowUpKind.fromValue(followUp.kind).label} · " +
                                    FollowUpStatus.fromValue(followUp.status).label,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                followUpTitle(followUp.title, followUp.description),
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (followUp.description.isNotBlank() &&
                                followUp.description.trim() != followUp.title.trim()
                            ) {
                                Text(followUp.description)
                            }
                            if (followUp.questionId != null) Text("Prüfpunkt: ${followUp.questionId}")
                            if (followUp.findingId != null) Text("Feststellung: ${followUp.findingId}")
                            if (followUp.questionId == null && followUp.findingId == null) {
                                Text("Quelle: Kontrolle allgemein")
                            }
                            if (followUp.responsiblePerson.isNotBlank()) {
                                Text("Verantwortliche Person: ${followUp.responsiblePerson}")
                            }
                            if (followUp.dueDate.isNotBlank()) Text("Frist: ${followUp.dueDate}")
                            if (followUp.evidence.isNotBlank()) Text("Nachweis: ${followUp.evidence}")
                        }
                    }
                }
            }
            if (pkg.packagedMedia.isNotEmpty()) {
                Text("Paketmedien", modifier = Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge)
                pkg.packagedMedia.forEach { MediaLink(it) }
            }
            TextButton(onClick = onBack, modifier = Modifier.padding(top = 12.dp)) { Text("Zurück") }
        }
    }
}
