package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.dataport.argus.security.AppLockState

@Composable
fun AppLockScreen(
    state: AppLockState,
    onUnlock: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(32.dp)
                .testTag("app-lock-screen"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "ARGUS gesperrt",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "Bestätigen Sie Ihre Identität, um auf die Kontrolldaten zuzugreifen.",
                modifier = Modifier.padding(top = 12.dp, bottom = 24.dp),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            state.errorMessage?.let {
                Text(
                    text = it,
                    modifier = Modifier
                        .padding(bottom = 16.dp)
                        .testTag("app-lock-error"),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }
            Button(
                onClick = onUnlock,
                modifier = Modifier.testTag("app-lock-unlock")
            ) {
                Text("Entsperren")
            }
            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("app-lock-settings")
            ) {
                Text("Sicherheitseinstellungen")
            }
        }
    }
}
