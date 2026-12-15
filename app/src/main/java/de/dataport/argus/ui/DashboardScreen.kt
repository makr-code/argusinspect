package de.dataport.argus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun DashboardScreen(
    state: DashboardUiState,
    onOpenInspection: (String) -> Unit,
    onStartInspection: () -> Unit,
    onShowDrafts: () -> Unit,
    onShowCompleted: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (state is DashboardUiState.Content) Modifier.testTag("dashboard")
                else Modifier
            ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when (state) {
            DashboardUiState.Loading -> {
                CircularProgressIndicator()
                Text("Daten werden geladen")
            }

            is DashboardUiState.Error -> {
                Text(
                    "Daten konnten nicht geladen werden",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(state.message, color = MaterialTheme.colorScheme.error)
            }

            is DashboardUiState.Content -> {
                Button(
                    onClick = onStartInspection,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard-start-inspection")
                ) {
                    Text("Neue Kontrolle")
                }

                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= 700.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            ActiveInspections(
                                snapshot = state.snapshot,
                                onOpen = onOpenInspection,
                                onShowAll = onShowDrafts,
                                modifier = Modifier.weight(2f)
                            )
                            RecentCompletion(
                                snapshot = state.snapshot,
                                onOpen = onOpenInspection,
                                onShowAll = onShowCompleted,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            ActiveInspections(
                                snapshot = state.snapshot,
                                onOpen = onOpenInspection,
                                onShowAll = onShowDrafts
                            )
                            RecentCompletion(
                                snapshot = state.snapshot,
                                onOpen = onOpenInspection,
                                onShowAll = onShowCompleted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveInspections(
    snapshot: DashboardSnapshot,
    onOpen: (String) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Weiterarbeiten", style = MaterialTheme.typography.titleLarge)
        val latest = snapshot.activeInspections.firstOrNull()
        if (latest == null) {
            Text("Keine laufende Kontrolle vorhanden.", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }

        Card(
            onClick = { onOpen(latest.inspection.inspectionId) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dashboard-resume-${latest.inspection.inspectionId}"),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        ) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    latest.inspection.fileNumber.ifBlank { "Ohne Aktenzeichen" },
                    style = MaterialTheme.typography.titleLarge
                )
                InspectionSubtitle(latest)
                Text(
                    "Zuletzt geändert ${inspectionDate(latest.inspection.lastModifiedAt)}",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(4.dp))
                FilledTonalButton(onClick = { onOpen(latest.inspection.inspectionId) }) {
                    Text("Fortsetzen")
                }
            }
        }

        snapshot.activeInspections.drop(1).take(2).forEach { item ->
            CompactInspectionRow(
                item = item,
                actionLabel = "Öffnen",
                testTag = "dashboard-resume-${item.inspection.inspectionId}",
                onClick = { onOpen(item.inspection.inspectionId) }
            )
        }

        if (snapshot.openCount > snapshot.activeInspections.size) {
            TextButton(
                onClick = onShowAll,
                modifier = Modifier.testTag("dashboard-open-drafts")
            ) {
                Text("Alle laufenden Kontrollen (${snapshot.openCount})")
            }
        }
    }
}

@Composable
private fun RecentCompletion(
    snapshot: DashboardSnapshot,
    onOpen: (String) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latest = snapshot.completedInspections.firstOrNull() ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Zuletzt abgeschlossen",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onShowAll,
                modifier = Modifier.testTag("dashboard-open-completed")
            ) {
                Text("Alle ansehen")
            }
        }
        CompactInspectionRow(
            item = latest,
            actionLabel = "Ansehen",
            onClick = { onOpen(latest.inspection.inspectionId) }
        )
    }
}

@Composable
private fun CompactInspectionRow(
    item: InspectionOverviewItem,
    actionLabel: String,
    testTag: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.inspection.fileNumber.ifBlank { "Ohne Aktenzeichen" },
                style = MaterialTheme.typography.titleMedium
            )
            InspectionSubtitle(item)
            Text(
                "Geändert ${inspectionDate(item.inspection.lastModifiedAt)}",
                style = MaterialTheme.typography.bodySmall
            )
        }
        TextButton(onClick = onClick) { Text(actionLabel) }
    }
}

@Composable
private fun InspectionSubtitle(item: InspectionOverviewItem) {
    val subtitle = listOfNotNull(
        item.packageTitle,
        item.facilityName,
        item.location
    ).joinToString(" · ")
    if (subtitle.isNotBlank()) {
        Text(subtitle, style = MaterialTheme.typography.bodyMedium)
    }
}
