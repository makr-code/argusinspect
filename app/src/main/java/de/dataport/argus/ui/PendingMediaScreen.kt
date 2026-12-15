package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.data.local.PendingMediaEntity
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.Question
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

@Composable
internal fun PendingMediaScreen(
    pendingMedia: List<PendingMediaEntity>,
    inspections: List<InspectionEntity>,
    packages: List<ChecklistPackageEntity>,
    onRetry: (PendingMediaEntity, MediaTarget) -> Unit,
    onDiscard: (String) -> Unit,
    onReconcile: () -> Unit,
    onBack: () -> Unit
) {
    var assignTarget by remember { mutableStateOf<PendingMediaEntity?>(null) }
    Text(
        "Abgebrochene oder vorübergehend nicht gespeicherte Aufnahmen bleiben nur im privaten App-Speicher. " +
            "Sie werden erst nach einer erfolgreichen Zuordnung exportiert."
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onReconcile) { Text("Speicher erneut prüfen") }
        TextButton(onClick = onBack) { Text("Zurück") }
    }
    if (pendingMedia.isEmpty()) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Keine nicht zugeordneten Medien", style = MaterialTheme.typography.titleMedium)
                Text("Alle Aufnahmen sind zugeordnet oder verworfen.")
            }
        }
    } else {
        pendingMedia.forEach { pending ->
            val inspection = inspections.firstOrNull { it.inspectionId == pending.inspectionId }
            val active = inspection != null && inspection.status != "completed"
            val questions = inspection?.let { current ->
                packages.firstOrNull {
                    it.packageId == current.packageId && it.packageVersion == current.packageVersion
                }?.decodePackage()?.sections?.flatMap { it.questions }
            }.orEmpty()
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (pending.status == "failed")
                        MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(pending.fileName, style = MaterialTheme.typography.titleMedium)
                    Text("Kontrolle: ${inspection?.fileNumber?.ifBlank { pending.inspectionId } ?: pending.inspectionId}")
                    Text("Typ: ${pending.mediaType}")
                    Text("Status: ${pending.statusLabel()}")
                    pending.failureReason?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text("Aktuelles Ziel: ${pending.targetLabel(questions)}")
                    if (inspection == null) {
                        Text("Die ursprüngliche Kontrolle ist nicht mehr verfügbar. Die Datei kann nur verworfen werden.")
                    } else if (!active) {
                        Text("Die Kontrolle ist abgeschlossen und kann nicht mehr verändert werden.")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val originalTarget = pending.existingTarget()
                        if (originalTarget != null) {
                            Button(
                                enabled = active,
                                onClick = { onRetry(pending, originalTarget) }
                            ) { Text("Erneut zuordnen") }
                        }
                        TextButton(
                            enabled = active && questions.isNotEmpty(),
                            onClick = { assignTarget = pending }
                        ) { Text("Ziel wählen") }
                        TextButton(onClick = { onDiscard(pending.pendingId) }) {
                            Text("Verwerfen")
                        }
                    }
                }
            }
        }
    }

    assignTarget?.let { pending ->
        val inspection = inspections.firstOrNull { it.inspectionId == pending.inspectionId }
        val questions = inspection?.let { current ->
            packages.firstOrNull {
                it.packageId == current.packageId && it.packageVersion == current.packageVersion
            }?.decodePackage()?.sections?.flatMap { it.questions }
        }.orEmpty()
        AlertDialog(
            onDismissRequest = { assignTarget = null },
            title = { Text("Prüfpunkt auswählen") },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Die Datei wird der aktuellen Kontrolle und dem gewählten Prüfpunkt zugeordnet.")
                    questions.forEach { question ->
                        TextButton(
                            onClick = {
                                onRetry(
                                    pending,
                                    MediaTarget(pending.inspectionId, questionId = question.id)
                                )
                                assignTarget = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(question.label()) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { assignTarget = null }) { Text("Abbrechen") }
            }
        )
    }
}

private fun ChecklistPackageEntity.decodePackage(): ChecklistPackage? =
    runCatching { Json.decodeFromString<ChecklistPackage>(packageJson) }.getOrNull()

private fun PendingMediaEntity.existingTarget(): MediaTarget? = when {
    questionId != null && findingId == null ->
        MediaTarget(inspectionId, questionId = questionId)
    findingId != null && questionId == null ->
        MediaTarget(inspectionId, findingId = findingId)
    else -> null
}

private fun PendingMediaEntity.statusLabel(): String = when (status) {
    "failed" -> "erneute Zuordnung erforderlich"
    else -> "nicht zugeordnet"
}

private fun PendingMediaEntity.targetLabel(questions: List<Question>): String = when {
    questionId != null -> questions.firstOrNull { it.id == questionId }?.label()
        ?: "Prüfpunkt $questionId"
    findingId != null -> "Feststellung $findingId"
    else -> "noch nicht ausgewählt"
}

private fun Question.label(): String = question.lineSequence().firstOrNull()
    ?.take(120)
    ?.ifBlank { id }
    ?: id
