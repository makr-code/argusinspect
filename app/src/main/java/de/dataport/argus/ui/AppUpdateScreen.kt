package de.dataport.argus.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import de.dataport.argus.BuildConfig
import de.dataport.argus.update.AppUpdatePlan

@Composable
internal fun AppUpdateScreen(viewModel: AppUpdateViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.check() }
    Column(
        modifier = Modifier.testTag("app-update-screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Installierte Version: ${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}",
            style = MaterialTheme.typography.titleMedium
        )
        Text("Geprüft werden ausschließlich stabile v*-GitHub-Releases mit SHA-256 und " +
            "derselben ARGUS-APK-Signatur.")
        when (val plan = state.plan) {
            null -> Text("Updateprüfung steht aus.")
            AppUpdatePlan.Current -> Text("ARGUS ist auf dem aktuellen Release-Stand.")
            is AppUpdatePlan.Unavailable -> Text("Updateprüfung: ${plan.reason}")
            is AppUpdatePlan.Available -> {
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("ARGUS ${plan.asset.versionName}")
                        Text("VersionCode ${plan.asset.versionCode} · ${plan.asset.size} Byte")
                        Text(plan.asset.name)
                        TextButton(onClick = {
                            if (plan.asset.releaseNotesUrl.isNotBlank()) {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(plan.asset.releaseNotesUrl))
                                )
                            }
                        }) { Text("Release-Hinweise öffnen") }
                    }
                }
            }
        }
        if (state.downloading) {
            LinearProgressIndicator(
                progress = {
                    if (state.total <= 0) 0f
                    else (state.downloaded.toFloat() / state.total).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth()
            )
            Text("${state.downloaded} / ${state.total} Byte")
        }
        state.prepared?.let { prepared ->
            Text("APK geladen und geprüft: ${prepared.sha256}")
            Button(
                onClick = viewModel::install,
                enabled = !state.installing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Android-Installation bestätigen")
            }
            OutlinedButton(onClick = viewModel::discard, enabled = !state.installing) {
                Text("APK verwerfen")
            }
        }
        if (state.prepared == null) {
            Button(
                onClick = viewModel::download,
                enabled = state.plan is AppUpdatePlan.Available &&
                    !state.downloading && !state.checking
            ) { Text("APK laden und prüfen") }
        }
        OutlinedButton(onClick = viewModel::check, enabled = !state.checking && !state.downloading) {
            Text("Erneut prüfen")
        }
        state.error?.let { Text("Fehler: $it", color = MaterialTheme.colorScheme.error) }
    }
}
