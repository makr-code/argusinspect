package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import de.dataport.argus.ai.AiRuntimeAvailability
import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.ai.AiProposal

@Composable
internal fun AiAssistantScreen(
    packageData: ChecklistPackage?,
    inspectionContext: AiInspectionContext?,
    onApplyProposal: (AiProposal) -> Boolean = { false },
    viewModel: AiAssistantViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(packageData, inspectionContext) {
        viewModel.setScope(packageData, inspectionContext)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag("ai-assistant-screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Lokaler Prüfungsassistent", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Debug-Funktion: nur lesen, nur lokal, keine Cloud, keine automatische Speicherung. " +
                "Quellenangaben und Normbezüge stets fachrechtlich gegen Bescheid und aktuellen " +
                "Rechtsstand prüfen."
        )
        if (packageData == null || inspectionContext == null) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "Öffnen Sie zuerst eine Kontrolle. Der Assistent arbeitet ausschließlich im " +
                        "Gültigkeitsbereich des dort ausgewählten Pakets.",
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "${state.packageTitle.orEmpty()} · ${state.packageId.orEmpty()} · " +
                        "${inspectionContext.answeredQuestionCount}/${inspectionContext.questionCount} " +
                        "Prüfpunkte beantwortet",
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (state.models.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "Kein lokales .litertlm-Modell installiert. Es wird keine KI-Antwort erzeugt.",
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            state.models.forEach { model ->
                OutlinedButton(
                    onClick = { viewModel.selectModel(model.id) },
                    enabled = !state.running,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${if (state.selectedModelId == model.id) "✓ " else ""}${model.displayName}")
                }
            }
        }
        when (val availability = state.availability) {
            is AiRuntimeAvailability.Unsupported ->
                Text("${availability.reason}: ${availability.detail}")
            is AiRuntimeAvailability.Available -> Text("Lokale Laufzeit bereit · ${availability.abi}")
            null -> if (state.models.isNotEmpty()) CircularProgressIndicator()
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::updateQuery,
            label = { Text("Frage zur ausgewählten Kontrolle") },
            minLines = 3,
            enabled = !state.running,
            modifier = Modifier.fillMaxWidth()
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Verwendete Aufgabe: ${state.selectedSkill.label}")
                Text("Globale Basis: ${state.selectedSkill.baseSkillId}")
                Text(state.selectedSkill.description)
                if (state.selectedSkill.outputMode == SkillOutputMode.PROPOSAL) {
                    Text("Unverbindlicher Entwurf · keine automatische Speicherung oder Übernahme")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = viewModel::ask,
                enabled = !state.running && state.query.isNotBlank() &&
                    state.models.isNotEmpty() && packageData != null &&
                    state.availability is AiRuntimeAvailability.Available
            ) { Text("Lokal beantworten") }
            if (state.running) {
                OutlinedButton(onClick = viewModel::cancel) { Text("Abbrechen") }
            }
        }
        if (state.running) Text("Lokal gesucht und begründet …")
        state.error?.let { Text("Hinweis: $it", color = MaterialTheme.colorScheme.error) }
        state.answer?.let { answer ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        when {
                            answer.abstained -> "Keine belastbare KI-Antwort"
                            answer.outputMode == SkillOutputMode.PROPOSAL -> "Unverbindlicher Entwurf"
                            else -> "Begründete Antwort"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (answer.skillLabel.isNotBlank()) {
                        Text("Aufgabe: ${answer.skillLabel}")
                    }
                    Text(answer.text)
                    answer.citations.forEach { citation ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(citation.title, style = MaterialTheme.typography.titleSmall)
                                Text(citation.snippet)
                                Text(
                                    "${citation.publisher} · ${citation.sourceTitle}" +
                                        (citation.norm?.let { " · $it" } ?: "")
                                )
                                citation.url?.let { Text(it) }
                                Text(
                                    "Fakt: ${citation.factId} · Autorität: ${citation.authority} · " +
                                        "Vertrauen: ${citation.confidence} · " +
                                        "Anwendbarkeit: ${citation.applicability}"
                                )
                            }
                        }
                    }
                    if (answer.toolCalls.isNotEmpty()) {
                        Text(
                            "Verwendete Read-only-Tools: " + answer.toolCalls.joinToString {
                                "${it.name} (${it.resultCount})"
                            }
                        )
                    }
                    answer.proposals.forEach { proposal ->
                        AiProposalReview(
                            proposal = proposal,
                            onApply = {
                                if (onApplyProposal(it)) {
                                    viewModel.dismissProposal(proposal.proposalId)
                                }
                            },
                            onDismiss = { viewModel.dismissProposal(proposal.proposalId) }
                        )
                    }
                    OutlinedButton(onClick = viewModel::ask, enabled = !state.running) {
                        Text("Erneut ausführen")
                    }
                }
            }
        }
    }
}
