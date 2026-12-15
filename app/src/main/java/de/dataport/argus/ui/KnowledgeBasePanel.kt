package de.dataport.argus.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.dataport.argus.domain.model.KnowledgeFact

@Composable
internal fun KnowledgeBasePanel(
    facts: List<KnowledgeFact>,
    visibleQuestionIds: Set<String>? = null
) {
    if (facts.isEmpty()) return
    val visibleFacts = facts.filter { fact ->
        visibleQuestionIds == null || fact.questionIds.any(visibleQuestionIds::contains)
    }
    var expanded by rememberSaveable(facts.map { it.id }.joinToString()) {
        mutableStateOf(false)
    }
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Wissensbasis (${visibleFacts.size})", style = MaterialTheme.typography.titleMedium)
            Text(
                "Wissensbasis, keine Rechtsberatung; aktuellen Bescheid und Rechtsstand prüfen.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (expanded && visibleFacts.isEmpty()) {
                Text("Keine Wissenseinträge für die aktuelle Prüfpunktauswahl.")
            }
            if (expanded) visibleFacts.forEach { fact ->
                KnowledgeFactCard(fact)
            }
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Wissensbasis schließen" else "Wissensbasis öffnen")
            }
        }
    }
}

@Composable
private fun KnowledgeFactCard(fact: KnowledgeFact) {
    var expanded by rememberSaveable(fact.id) { mutableStateOf(false) }
    var openError by rememberSaveable(fact.id) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(fact.title, style = MaterialTheme.typography.titleSmall)
            Text(fact.category, style = MaterialTheme.typography.labelMedium)
            if (expanded) {
                Text(fact.summary)
                Text(
                    listOfNotNull(fact.sourceTitle, fact.normReference).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text("Herausgeber: ${fact.publisher}", style = MaterialTheme.typography.bodySmall)
                val metadata = buildList {
                    fact.retrievedAt?.let { add("Stand/Abfrage: $it") }
                    add("Autorität: ${fact.authorityLevel}/4")
                    add("Vertrauen: ${fact.confidence}")
                    add("Typ: ${fact.sourceType}")
                }
                Text(metadata.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                Text("Anwendbarkeit: ${fact.applicability}", style = MaterialTheme.typography.bodySmall)
                Text("Mögliche Nachweise:", style = MaterialTheme.typography.labelMedium)
                fact.evidenceHints.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                if (fact.sourceUrl != null) {
                    Text(fact.sourceUrl, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Öffnet nur nach Betätigung eine externe Quelle; ARGUS ruft Quellen nicht selbst ab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    openError?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    TextButton(onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fact.sourceUrl))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            check(intent.resolveActivity(context.packageManager) != null) {
                                "Keine App zum Öffnen externer Quellen gefunden."
                            }
                            context.startActivity(intent)
                            openError = null
                        }.onFailure {
                            openError = "Die externe Quelle kann auf diesem Gerät nicht geöffnet werden."
                        }
                    }) {
                        Text("Quelle extern öffnen")
                    }
                }
            }
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Details schließen" else "Details öffnen")
            }
        }
    }
}
