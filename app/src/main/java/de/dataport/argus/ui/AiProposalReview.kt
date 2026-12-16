package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.dataport.argus.ai.AiProposal
import de.dataport.argus.ai.FindingProposal
import de.dataport.argus.ai.FollowUpProposal

@Composable
internal fun AiProposalReview(
    proposal: AiProposal,
    onApply: (AiProposal) -> Unit,
    onDismiss: () -> Unit
) {
    when (proposal) {
        is FindingProposal -> FindingProposalReview(proposal, onApply, onDismiss)
        is FollowUpProposal -> FollowUpProposalReview(proposal, onApply, onDismiss)
    }
}

@Composable
private fun FindingProposalReview(
    proposal: FindingProposal,
    onApply: (AiProposal) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(proposal.proposalId) { mutableStateOf(proposal) }
    var confirm by remember(proposal.proposalId) { mutableStateOf(false) }
    ReviewCard(proposal, draft.sectionId, onDismiss) {
        ProposalField("Kategorie", draft.category, maxLength = 120) { draft = draft.copy(category = it) }
        ProposalField("Ort / Anlage", draft.location, maxLength = 500) { draft = draft.copy(location = it) }
        ProposalField("Feststellung", draft.text, 4, 4000) { draft = draft.copy(text = it) }
        ProposalField("Betreiberangabe", draft.operatorStatement, 3, 4000) {
            draft = draft.copy(operatorStatement = it)
        }
        ProposalField("Nachweis / Beleg", draft.evidence, 3, 4000) { draft = draft.copy(evidence = it) }
        ProposalField("Bewertung", draft.assessment, 3, 4000) { draft = draft.copy(assessment = it) }
        ProposalField("Maßnahme erforderlich", draft.actionRequired, 3, 4000) {
            draft = draft.copy(actionRequired = it)
        }
        ProposalField("Verantwortlich", draft.responsible, maxLength = 240) {
            draft = draft.copy(responsible = it)
        }
        ProposalField("Fällig am (JJJJ-MM-TT)", draft.dueDate, maxLength = 10) {
            draft = draft.copy(dueDate = it)
        }
        Button(
            onClick = { confirm = true },
            enabled = draft.category.isNotBlank() && draft.text.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Übernehmen") }
    }
    ConfirmProposalDialog(
        visible = confirm,
        summary = draft.text,
        onDismiss = { confirm = false },
        onConfirm = {
            confirm = false
            onApply(draft)
        }
    )
}

@Composable
private fun FollowUpProposalReview(
    proposal: FollowUpProposal,
    onApply: (AiProposal) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(proposal.proposalId) { mutableStateOf(proposal) }
    var confirm by remember(proposal.proposalId) { mutableStateOf(false) }
    ReviewCard(
        proposal,
        draft.questionId?.let { "Prüfpunkt: $it" } ?: draft.findingId?.let { "Feststellung: $it" },
        onDismiss
    ) {
        ProposalField("Art (action oder document)", draft.kind, maxLength = 8) {
            draft = draft.copy(kind = it)
        }
        ProposalField("Titel", draft.title, maxLength = 500) { draft = draft.copy(title = it) }
        ProposalField("Beschreibung", draft.description, 4, 4000) {
            draft = draft.copy(description = it)
        }
        ProposalField("Nachweis / Beleg", draft.evidence, 3, 4000) {
            draft = draft.copy(evidence = it)
        }
        ProposalField("Verantwortlich", draft.responsible, maxLength = 240) {
            draft = draft.copy(responsible = it)
        }
        ProposalField("Fällig am (JJJJ-MM-TT)", draft.dueDate, maxLength = 10) {
            draft = draft.copy(dueDate = it)
        }
        Button(
            onClick = { confirm = true },
            enabled = draft.kind in setOf("action", "document") &&
                (draft.title.isNotBlank() || draft.description.isNotBlank()),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Übernehmen") }
    }
    ConfirmProposalDialog(
        visible = confirm,
        summary = draft.title.ifBlank { draft.description },
        onDismiss = { confirm = false },
        onConfirm = {
            confirm = false
            onApply(draft)
        }
    )
}

@Composable
private fun ReviewCard(
    proposal: AiProposal,
    target: String?,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Unverbindlicher KI-Entwurf · vor Übernahme bearbeiten und prüfen")
            Text("Quelle: ${proposal.sourceSkillId} · Entwurf: ${proposal.proposalId}")
            target?.let { Text("Ziel: $it") }
            proposal.citationIds.forEach { Text("Zitation: $it") }
            content()
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("Entwurf verwerfen")
            }
        }
    }
}

@Composable
private fun ProposalField(
    label: String,
    value: String,
    minLines: Int = 1,
    maxLength: Int = 4000,
    onValue: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValue(it.take(maxLength)) },
        label = { Text(label) },
        minLines = minLines,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ConfirmProposalDialog(
    visible: Boolean,
    summary: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    if (!visible) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("KI-Entwurf wirklich übernehmen?") },
        text = {
            Text(
                "Der nachstehende, von Ihnen bearbeitbare Entwurf wird erst nach dieser " +
                    "Bestätigung als Kontrollinhalt gespeichert:\n\n$summary"
            )
        },
        confirmButton = { Button(onClick = onConfirm) { Text("Bestätigen und übernehmen") } },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
