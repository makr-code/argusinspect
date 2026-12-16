package de.dataport.argus.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import de.dataport.argus.ai.AiRuntimeAvailability
import de.dataport.argus.ai.AiBenchmarkPolicy
import de.dataport.argus.ai.ModelImportRepository

@Composable
internal fun AiBenchmarkScreen(viewModel: AiBenchmarkViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importModel)
    }
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-ndjson")
    ) { uri ->
        uri?.let(viewModel::exportHistory)
    }

    Column(
        modifier = Modifier
            .testTag("ai-benchmark-screen")
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "LiteRT-LM CPU-Benchmark",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            "Debug-Diagnose ohne Netzwerkzugriff, gebündeltes Modell oder Zugriff auf gespeicherte " +
                "Kontrolldaten. Import und Benchmark bleiben im privaten App-Speicher."
        )

        if (state.models.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "Kein lokales .litertlm-Modell installiert.",
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            state.models.forEach { model ->
                OutlinedButton(
                    onClick = { viewModel.selectModel(model.id) },
                    enabled = !state.running && !state.importing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val marker = if (state.selectedModelId == model.id) "✓ " else ""
                    Text("$marker${model.displayName} · ${formatBytes(model.byteSize)}")
                }
            }
        }

        when (val availability = state.availability) {
            is AiRuntimeAvailability.Available -> {
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Bereit: ${availability.runtime} · ${availability.abi}")
                        Text("Geräteklasse: ${availability.deviceTier}")
                        Text("Freier Arbeitsspeicher: ${formatBytes(availability.freeMemoryBytes)}")
                        availability.warnings.forEach { Text("Hinweis: $it") }
                    }
                }
            }
            is AiRuntimeAvailability.Unsupported ->
                Text("${availability.reason}: ${availability.detail}")
            null -> CircularProgressIndicator()
        }

        if (state.importing) {
            LinearProgressIndicator(
                progress = {
                    if (state.expectedBytes <= 0) 0f
                    else (state.importedBytes.toFloat() / state.expectedBytes).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth()
            )
            Text("Import: ${formatBytes(state.importedBytes)} von ${formatBytes(state.expectedBytes)}")
        }
        OutlinedTextField(
            value = state.expectedSha256,
            onValueChange = viewModel::updateExpectedSha256,
            label = { Text("Erwarteter SHA-256") },
            singleLine = true,
            enabled = !state.running && !state.importing,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    picker.launch(arrayOf("application/octet-stream"))
                },
                enabled = !state.running && !state.importing &&
                    ModelImportRepository.isValidSha256(state.expectedSha256)
            ) { Text(".litertlm importieren") }
            OutlinedButton(
                onClick = viewModel::deleteSelectedModel,
                enabled = state.selectedModelId != null && !state.running && !state.importing
            ) { Text("Modell entfernen") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = viewModel::runBenchmark,
                enabled = state.availability is AiRuntimeAvailability.Available &&
                    !state.running && !state.importing
            ) { Text("CPU-Benchmark starten") }
            if (state.running) {
                OutlinedButton(onClick = viewModel::cancelBenchmark) { Text("Abbrechen") }
            }
        }
        if (state.running) Text("Benchmark läuft lokal …")
        state.error?.let { Text("Fehler: $it", color = MaterialTheme.colorScheme.error) }
        state.result?.let { result ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Ergebnis", style = MaterialTheme.typography.titleMedium)
                    Text("Initialisierung: ${result.initMs} ms")
                    Text("Zeit bis erstes Token: ${result.timeToFirstTokenMs?.let { "$it ms" } ?: "—"}")
                    Text(
                        "Approx. Prefill: ${"%.1f".format(result.prefillTokensPerSecond)} Token/s " +
                            "(${result.prefillTokenCount} Token)"
                    )
                    Text(
                        "Approx. Decode: ${"%.1f".format(result.decodeTokensPerSecond)} Token/s " +
                            "(${result.decodeTokenCount} Token)"
                    )
                    Text("Strukturiertes JSON: ${if (result.agenticProbe.structuredJson) "ja" else "nein"}")
                    Text("Tool-Auswahl: ${result.agenticProbe.selectedTool ?: "keine"}")
                    Text(
                        "Erwartetes Tool: ${if (result.expectedToolValid) "gültig" else "ungültig"}"
                    )
                    if (result.performanceOutputPreview.isNotBlank()) {
                        Text("Leistungsausgabe: ${result.performanceOutputPreview}")
                    }
                    Text("Agentischer Test: ${result.agenticProbe.elapsedMs} ms")
                    Text("Suite: ${result.suiteVersion} · Modell-SHA: ${result.modelSha256}")
                    if (result.agenticProbe.outputPreview.isNotBlank()) {
                        Text("Ausgabe (gekürzt): ${result.agenticProbe.outputPreview}")
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Modell-Rangmatrix", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Nur der jeweils jüngste Lauf je Modell, für das aktuelle Gerät und dieselbe Suite. " +
                        "Die Rangfolge ist reine Diagnose und wählt kein Produktionsmodell automatisch."
                )
                val ranking = state.ranking
                if (ranking == null || ranking.rankedRuns.isEmpty()) {
                    Text("Kein Modelllauf vorhanden; daher gibt es keinen Gewinner.")
                } else {
                    ranking.winner?.let {
                        Text(
                            "Diagnostischer Bestwert: ${it.result.modelFileName} " +
                                "· ${"%.1f".format(it.score.value)}/100"
                        )
                    } ?: Text("Kein Lauf erfüllt alle harten Qualitätsgates; kein eindeutiger Gewinner.")
                    ranking.rankedRuns.forEachIndexed { index, ranked ->
                        val status = if (ranked.score.hardGatesPassed) {
                            "gültig ${"%.1f".format(ranked.score.value)}/100"
                        } else {
                            "gesperrt: " + ranked.score.gates
                                .filterNot { it.passed }
                                .joinToString { it.name }
                        }
                        Text(
                            "${index + 1}. ${ranked.result.modelFileName} · $status · " +
                                "${"%.1f".format(ranked.result.decodeTokensPerSecond)} Decode-Token/s · " +
                                "${ranked.result.initMs} ms Init"
                        )
                        Text(
                            if (AiBenchmarkPolicy.runtimeIsHealthy(ranked.result)) {
                                "Laufzeitantwort vorhanden; autonomer Agent noch nicht qualifiziert."
                            } else {
                                "Keine belastbare Laufzeitantwort gemessen."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "Lokaler Benchmark-Verlauf (${state.history.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                if (state.history.isEmpty()) {
                    Text("Noch keine Benchmark-Ergebnisse gespeichert.")
                } else {
                    state.history.asReversed().take(10).forEach { item ->
                        Text(
                            "${item.timestamp.ifBlank { item.completedAtEpochMs.toString() }} · " +
                                "${item.modelFileName} · ${item.suiteVersion} · " +
                                "${if (item.jsonValid) "JSON" else "kein JSON"} / " +
                                "${if (item.expectedToolValid) "Tool" else "kein Tool"} / " +
                                "${if (item.performanceOutputValid) "Leistungsausgabe" else "falsche Ausgabe"}"
                        )
                    }
                    if (state.history.size > 10) {
                        Text("… weitere ${state.history.size - 10} Einträge im JSONL-Export")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { exporter.launch("argus-ai-benchmarks.jsonl") },
                        enabled = state.history.isNotEmpty()
                    ) { Text("JSON exportieren") }
                    OutlinedButton(
                        onClick = viewModel::clearHistory,
                        enabled = state.history.isNotEmpty() && !state.running
                    ) { Text("Verlauf löschen") }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "—"
    val mib = bytes / (1024.0 * 1024.0)
    return if (mib >= 1024) "%.2f GiB".format(mib / 1024) else "%.1f MiB".format(mib)
}
