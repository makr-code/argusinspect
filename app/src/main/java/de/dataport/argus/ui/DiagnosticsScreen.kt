package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.dataport.argus.diagnostics.DiagnosticEvent
import de.dataport.argus.BuildConfig

@Composable
internal fun DiagnosticsScreen(
    events: List<DiagnosticEvent>,
    busy: Boolean,
    developmentAppLockEnabled: Boolean,
    onDevelopmentAppLockEnabled: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
    onExport: () -> Unit
) {
    var confirmingClear by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.testTag("diagnostics-screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (BuildConfig.DEBUG) {
            Card(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "App-Sperre im Debug-Build",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            "Standardmäßig deaktiviert. Release-Builds können nicht entsperrt werden."
                        )
                    }
                    Switch(
                        checked = developmentAppLockEnabled,
                        onCheckedChange = onDevelopmentAppLockEnabled,
                        modifier = Modifier.testTag("development-app-lock-toggle")
                    )
                }
            }
        }
        Text(
            "Lokaler, begrenzter Betriebsdiagnosebericht. Der Export enthält keine Antworten, " +
                "Nutzer-, Kontroll- oder Paket-IDs und keine Medieninhalte oder Dateipfade. " +
                "Enthalten sind ausschließlich lokale Vorgangsmetadaten und allgemeine Geräteinformationen."
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRefresh, enabled = !busy) { Text("Aktualisieren") }
            OutlinedButton(
                onClick = { confirmingClear = true },
                enabled = !busy && events.isNotEmpty()
            ) { Text("Löschen") }
            Button(
                onClick = onExport,
                enabled = !busy,
                modifier = Modifier.testTag("diagnostics-export")
            ) { Text("ZIP exportieren") }
        }
        Text(
            "${events.size} lokale Diagnoseereignisse",
            style = MaterialTheme.typography.titleMedium
        )
        if (events.isEmpty()) {
            Text("Keine Diagnoseereignisse vorhanden.")
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                events.forEach { event ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "${event.event} · ${event.outcome}",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text("Zeit: ${event.timestamp}")
                            Text("Dauer: ${event.durationMs?.let { "$it ms" } ?: "—"}")
                            event.errorType?.let { Text("Fehlerart: $it") }
                            if (event.details.isNotEmpty()) {
                                Text(
                                    "Details: " + event.details.entries
                                        .sortedBy { it.key }
                                        .joinToString { "${it.key}=${it.value}" }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmingClear) {
        AlertDialog(
            onDismissRequest = { confirmingClear = false },
            title = { Text("Diagnoseereignisse löschen?") },
            text = { Text("Die lokal gespeicherten Diagnoseereignisse werden dauerhaft entfernt.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmingClear = false
                    onClear()
                }) { Text("Löschen") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingClear = false }) { Text("Abbrechen") }
            }
        )
    }
}
