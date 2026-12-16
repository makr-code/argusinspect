package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.dataport.argus.ai.AiAnswer
import de.dataport.argus.ai.AiProposal
import de.dataport.argus.ai.AiRuntimeAvailability
import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.SkillOutputMode

@Composable
internal fun AiAssistantDock(
    packageData: ChecklistPackage?,
    inspectionContext: AiInspectionContext?,
    readOnly: Boolean,
    onApplyProposal: (AiProposal) -> Boolean,
    onOpenInstaller: () -> Unit,
    viewModel: AiAssistantViewModel
) {
    val state by viewModel.state.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var researchMessageId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(packageData, inspectionContext) {
        viewModel.setScope(packageData, inspectionContext)
    }
    LaunchedEffect(state.messages.size, state.running) {
        if (expanded && state.messages.isNotEmpty()) {
            listState.animateScrollToItem((state.messages.size - 1).coerceAtLeast(0))
        }
    }

    fun canAnswer() =
        inspectionContext != null &&
            state.models.isNotEmpty() &&
            state.availability is AiRuntimeAvailability.Available

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .testTag("ai-assistant-dock"),
        tonalElevation = 4.dp,
        shadowElevation = 8.dp
    ) {
        Column {
            if (!expanded && !state.running && inspectionContext != null && canAnswer()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .testTag("ai-assistant-suggestion")
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                assistantSuggestion(inspectionContext).label,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                viewModel.updateQuery(
                                    assistantSuggestion(inspectionContext).query
                                )
                                expanded = true
                                viewModel.ask()
                            }) { Text("Ja") }
                        }
                    }
                }
            }
            if (expanded) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("ARGUS-Assistent", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Nur lokal · schreibgeschützt bis zur Bestätigung",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        state.models.firstOrNull { it.id == state.selectedModelId }?.let {
                            Text(
                                "Recherchemodell: ${it.displayName} · JSON-/Tool-Agent separat bewertet",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    TextButton(onClick = { expanded = false }) { Text("Einklappen") }
                }
                HorizontalDivider()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.messages.isEmpty()) {
                        item {
                            AiWelcomeCard(
                                inspectionContext = inspectionContext,
                                modelAvailable = state.models.isNotEmpty(),
                                onPrompt = {
                                    expanded = true
                                    viewModel.updateQuery(it)
                                    viewModel.ask()
                                },
                                onOpenInstaller = onOpenInstaller
                            )
                        }
                    }
                    items(state.messages, key = { it.id }) { message ->
                        val query = message.query
                        if (query != null) {
                            UserChatBubble(query)
                        }
                        val answer = message.answer
                        if (answer != null) {
                            AssistantChatBubble(
                                messageId = message.id,
                                answer = answer,
                                researchExpanded = researchMessageId == message.id,
                                onToggleResearch = {
                                    researchMessageId =
                                        if (researchMessageId == message.id) null else message.id
                                },
                                canApplyProposals = !readOnly,
                                onApplyProposal = { if (onApplyProposal(it)) viewModel.dismissProposal(it.proposalId) },
                                onDismissProposal = viewModel::dismissProposal
                            )
                        }
                    }
                    if (state.running) {
                        item {
                            WorkingBubble()
                        }
                    }
                    state.error?.let { error ->
                        item {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    error,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
                HorizontalDivider()
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = {
                        expanded = true
                        viewModel.updateQuery(it)
                    },
                    placeholder = {
                        Text(
                            if (inspectionContext == null) {
                                "Kontrolle öffnen, dann ARGUS fragen …"
                            } else {
                                "Frage an ARGUS …"
                            }
                        )
                    },
                    enabled = inspectionContext != null && !state.running,
                    maxLines = 4,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai-assistant-input")
                )
                if (state.running) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    TextButton(
                        onClick = viewModel::cancel,
                        modifier = Modifier.testTag("ai-assistant-cancel")
                    ) { Text("Stopp") }
                } else {
                    Button(
                        onClick = {
                            expanded = true
                            viewModel.ask()
                        },
                        enabled = state.query.isNotBlank() &&
                            inspectionContext != null &&
                            state.models.isNotEmpty() &&
                            state.availability is AiRuntimeAvailability.Available,
                        modifier = Modifier.testTag("ai-assistant-send")
                    ) {
                        Text("Senden")
                    }
                    if (!expanded && inspectionContext != null) {
                        TextButton(onClick = { expanded = true }) { Text("Verlauf") }
                    }
                }
            }
        }
    }
}

internal data class AssistantSuggestion(val label: String, val query: String)

internal fun assistantSuggestion(context: AiInspectionContext): AssistantSuggestion =
    if (context.completedSectionCount < context.sectionCount) {
        AssistantSuggestion(
            label = "Offene Prüfpunkte recherchieren?",
            query = buildString {
                append("Welche offenen Prüfpunkte sind fachlich noch kritisch?")
                context.activeSectionId?.let {
                    append(" Berücksichtige besonders den aktuell sichtbaren Abschnitt '")
                    append(it)
                    append("'.")
                }
            }
        )
    } else {
        AssistantSuggestion(
            label = "Kontrollergebnis fachlich zusammenfassen?",
            query = "Fasse die fachlich relevanten Ergebnisse mit Quellen zusammen."
        )
    }

@Composable
private fun AiWelcomeCard(
    inspectionContext: AiInspectionContext?,
    modelAvailable: Boolean,
    onPrompt: (String) -> Unit,
    onOpenInstaller: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (inspectionContext == null) {
                    "Öffnen Sie eine Kontrolle. Danach bezieht ARGUS alle Antworten nur auf deren " +
                        "Paket, Antworten, Feststellungen und Wissensquellen."
                } else {
                    "${inspectionContext.answeredQuestionCount} von " +
                        "${inspectionContext.questionCount} Prüfpunkten beantwortet. " +
                        "Was soll ich für diese Kontrolle recherchieren?"
                }
            )
            if (!modelAvailable) {
                Text(
                    "Für lokale Antworten ist noch kein KI-Modell installiert.",
                    color = MaterialTheme.colorScheme.error
                )
                TextButton(onClick = onOpenInstaller) { Text("Modellinstallation öffnen") }
            } else if (inspectionContext != null) {
                listOf(
                    "Welche fachlichen Anforderungen gelten hier?",
                    "Welche Nachweise fehlen noch?",
                    "Fasse die offenen Prüfpunkte zusammen"
                ).forEach { prompt ->
                    TextButton(onClick = { onPrompt(prompt) }) { Text(prompt) }
                }
            }
        }
    }
}

@Composable
private fun UserChatBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            ),
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            Text(text, modifier = Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun AssistantChatBubble(
    messageId: String,
    answer: AiAnswer,
    researchExpanded: Boolean,
    canApplyProposals: Boolean,
    onToggleResearch: () -> Unit,
    onApplyProposal: (AiProposal) -> Unit,
    onDismissProposal: (String) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .testTag("ai-assistant-answer-$messageId")
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when {
                        answer.abstained -> "Keine belastbare KI-Antwort"
                        answer.outputMode == SkillOutputMode.PROPOSAL -> "Entwurf zur Prüfung"
                        else -> "ARGUS"
                    },
                    style = MaterialTheme.typography.titleSmall
                )
                Text(answer.text)
                if (answer.citations.isNotEmpty()) {
                    TextButton(onClick = onToggleResearch) {
                        Text(
                            if (researchExpanded) {
                                "Recherche ausblenden"
                            } else {
                                "Recherche anzeigen (${answer.citations.size})"
                            }
                        )
                    }
                }
                if (researchExpanded) {
                    answer.citations.forEach { citation ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(citation.title, style = MaterialTheme.typography.titleSmall)
                                Text(citation.snippet)
                                Text(
                                    listOfNotNull(
                                        citation.publisher,
                                        citation.sourceTitle,
                                        citation.norm
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                citation.url?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
                if (answer.toolCalls.isNotEmpty()) {
                    Text(
                        "Lokal geprüft: " +
                            answer.toolCalls.joinToString { "${it.name} (${it.resultCount})" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (canApplyProposals) {
                    answer.proposals.forEach { proposal ->
                        AiProposalReview(
                            proposal = proposal,
                            onApply = onApplyProposal,
                            onDismiss = { onDismissProposal(proposal.proposalId) }
                        )
                    }
                } else if (answer.proposals.isNotEmpty()) {
                    Text(
                        "Diese Kontrolle ist abgeschlossen. KI-Entwürfe können hier nur angezeigt, " +
                            "nicht übernommen werden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkingBubble() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(
            "ARGUS recherchiert lokal und prüft Belege …",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
