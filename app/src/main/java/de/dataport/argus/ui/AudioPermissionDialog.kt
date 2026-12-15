package de.dataport.argus.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

internal enum class AudioPermissionDialogState {
    RETRY,
    SETTINGS,
    STALE
}

@Composable
internal fun AudioPermissionDialog(
    state: AudioPermissionDialogState,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val stale = state == AudioPermissionDialogState.STALE
    AlertDialog(
        modifier = Modifier.testTag(
            if (stale) "audio-permission-stale-dialog" else "audio-permission-denied-dialog"
        ),
        onDismissRequest = onDismiss,
        title = { Text(if (stale) "Sprachnotiz nicht gestartet" else "Mikrofonberechtigung erforderlich") },
        text = {
            Text(
                when (state) {
                    AudioPermissionDialogState.RETRY ->
                        "Die Sprachnotiz benötigt Zugriff auf das Mikrofon. Die Berechtigung kann erneut angefragt werden."
                    AudioPermissionDialogState.SETTINGS ->
                        "Die Mikrofonberechtigung wurde nicht erteilt. Sie kann in den App-Einstellungen aktiviert werden."
                    AudioPermissionDialogState.STALE ->
                        "Die ausgewählte Kontrolle hat sich geändert oder ist inzwischen abgeschlossen. Die Sprachnotiz wurde nicht gestartet."
                }
            )
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.testTag(
                    when (state) {
                        AudioPermissionDialogState.RETRY -> "audio-permission-retry"
                        AudioPermissionDialogState.SETTINGS -> "audio-permission-settings"
                        AudioPermissionDialogState.STALE -> "audio-permission-acknowledge"
                    }
                ),
                onClick = when (state) {
                    AudioPermissionDialogState.RETRY -> onRetry
                    AudioPermissionDialogState.SETTINGS -> onOpenSettings
                    AudioPermissionDialogState.STALE -> onDismiss
                }
            ) {
                Text(
                    when (state) {
                        AudioPermissionDialogState.RETRY -> "Berechtigung erneut anfragen"
                        AudioPermissionDialogState.SETTINGS -> "Einstellungen öffnen"
                        AudioPermissionDialogState.STALE -> "Verstanden"
                    }
                )
            }
        },
        dismissButton = {
            if (!stale) {
                TextButton(
                    modifier = Modifier.testTag("audio-permission-cancel"),
                    onClick = onDismiss
                ) {
                    Text("Abbrechen")
                }
            }
        }
    )
}
