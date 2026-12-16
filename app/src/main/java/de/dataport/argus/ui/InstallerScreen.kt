package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun FirstRunInstallerDialog(
    state: FirstRunInstallerUiState,
    onLicenseAccepted: (Boolean) -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) onDismiss() },
        title = { Text("ARGUS-Komponenten installieren") },
        text = {
            InstallerContent(
                state,
                onLicenseAccepted,
                onCheck = null,
                onCancel
            )
        },
        confirmButton = {
            Button(
                onClick = onInstall,
                enabled = canInstall(state)
            ) { Text(if (hasPartialDownload(state)) "Fortsetzen / jetzt installieren" else "Jetzt installieren") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.busy) { Text("Später / offline weiter") }
        }
    )
}

@Composable
internal fun InstallerScreen(
    state: FirstRunInstallerUiState,
    onLicenseAccepted: (Boolean) -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onCheck: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        InstallerContent(state, onLicenseAccepted, onCheck, onCancel)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onInstall, enabled = canInstall(state)) {
                Text(if (hasPartialDownload(state)) "Download fortsetzen" else "Jetzt installieren")
            }
            OutlinedButton(onClick = onCheck, enabled = !state.busy && !state.checking) {
                Text("Installation prüfen")
            }
        }
    }
}

@Composable
private fun InstallerContent(
    state: FirstRunInstallerUiState,
    onLicenseAccepted: (Boolean) -> Unit,
    onCheck: (() -> Unit)?,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Es werden nur Verfügbarkeitsinformationen geprüft. Ein Download startet erst nach Ihrer ausdrücklichen Bestätigung.",
            style = MaterialTheme.typography.bodyMedium
        )
        if (state.checking) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator()
                Text("Verfügbarkeit wird geprüft …")
            }
        }
        val model = state.plan?.model
        if (model == null) {
            Text(state.error ?: "Prüfung steht noch aus.")
        } else if (model.installed) {
            Text("KI-Modell ist bereits installiert und geprüft.")
        } else {
            Text("KI-Modell", style = MaterialTheme.typography.titleMedium)
            Text("${model.file} · ${formatInstallerBytes(model.size)} (${model.size} Byte)")
            Text("Lizenz: ${model.license}")
            Text("Modellkarte: ${model.cardUrl}")
            Text(
                "Der Download verbraucht ${formatInstallerBytes(model.size)} mobilen oder " +
                    "WLAN-Datenverkehr und benötigt ausreichend privaten App-Speicher."
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = state.licenseAccepted,
                        enabled = !state.busy,
                        role = Role.Checkbox,
                        onValueChange = onLicenseAccepted
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = state.licenseAccepted,
                    onCheckedChange = null
                )
                Text("Ich bestätige die Apache-2.0-Lizenz, Downloadgröße und Datennutzung.")
            }
            if (!model.available) {
                Text("Modell nicht verfügbar: ${availabilityText(model.unavailableReason)}")
            }
        }

        val packagePlans = state.plan?.packages.orEmpty()
        val packagePlanUnavailable = state.plan?.packageUnavailableReason
        when {
            packagePlans.isNotEmpty() -> {
                Text("ARGUS-Paket", style = MaterialTheme.typography.titleMedium)
                packagePlans.forEach { packagePlan ->
                    Text(
                        "${packagePlan.name} · ${packagePlan.releaseTag} · " +
                            if (packagePlan.installed) "bereits installiert"
                            else "${packagePlan.size} Byte"
                    )
                }
                Text("Alle Release-Downloads werden mit verpflichtender SHA-256-Prüfung installiert.")
            }
            packagePlanUnavailable != null -> Text(
                "Paketveröffentlichung: ${availabilityText(packagePlanUnavailable)}"
            )
        }

        state.error?.takeIf { state.plan != null }?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.busy) {
            Text("${state.progressLabel}: ${state.progress} / ${state.total} Byte")
            if (state.total > 0) {
                LinearProgressIndicator(
                    progress = { state.progress.toFloat() / state.total.toFloat() },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            TextButton(onClick = onCancel) { Text("Download abbrechen") }
        }
        if (onCheck != null && !state.busy && !state.checking) {
            Text("Die Prüfung kann jederzeit erneut manuell ausgeführt werden.")
        }
    }
}

private fun canInstall(state: FirstRunInstallerUiState): Boolean {
    val plan = state.plan ?: return false
    if (state.busy || state.checking) return false
    val needsModel = !plan.model.installed
    if (needsModel && (!plan.model.available || !state.licenseAccepted)) return false
    return plan.model.available && !plan.model.installed ||
        plan.packages.any { it.available && !it.installed }
}

private fun hasPartialDownload(state: FirstRunInstallerUiState): Boolean =
    state.error?.contains("abgebrochen", ignoreCase = true) == true ||
        state.progress > 0 && state.progress < state.total

private fun formatInstallerBytes(bytes: Long): String {
    val mib = bytes / (1024.0 * 1024.0)
    return if (mib >= 1024) "%.2f GiB".format(mib / 1024) else "%.1f MiB".format(mib)
}

private fun availabilityText(reason: String?): String = when (reason) {
    "no_release" -> "Derzeit ist kein GitHub-Release veröffentlicht."
    "no_stable_release" -> "Kein stabiles Release verfügbar."
    "no_package_asset" -> "Das neueste stabile Release enthält kein zulässiges .arguspkg.zip mit .sha256."
    "size_mismatch" -> "Die gemeldete Downloadgröße stimmt nicht mit dem Manifest überein."
    "invalid_release_response" -> "Die Release-Antwort ist ungültig."
    else -> "Offline oder vorübergehend nicht erreichbar; die App bleibt nutzbar."
}
