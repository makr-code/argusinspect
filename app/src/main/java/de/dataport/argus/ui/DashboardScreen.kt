package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.dataport.argus.domain.model.ChecklistPackage

@Composable
internal fun DashboardScreen(
    state: DashboardUiState,
    networkStatus: NetworkStatus,
    onOpenInspection: (String) -> Unit,
    onStartPackage: (ChecklistPackage) -> Unit,
    onShowDrafts: () -> Unit,
    onShowCompleted: () -> Unit,
    onShowPackages: () -> Unit,
    onShowSync: () -> Unit
) {
    when (state) {
        DashboardUiState.Loading -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Arbeitsübersicht", style = MaterialTheme.typography.headlineMedium)
                CircularProgressIndicator()
                Text("Lokaler Arbeitsstand wird geladen …")
            }
            return
        }
        is DashboardUiState.Error -> {
            DashboardCard("Arbeitsübersicht konnte nicht geladen werden") {
                Text(state.message, color = MaterialTheme.colorScheme.error)
                Text("Die Navigation und vorhandenen lokalen Detailansichten bleiben verfügbar.")
            }
            return
        }
        is DashboardUiState.Content -> Unit
    }
    val snapshot = state.snapshot
    Column(
        modifier = Modifier.testTag("dashboard").padding(bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Arbeitsübersicht", style = MaterialTheme.typography.headlineMedium)
        Text(
            if (networkStatus == NetworkStatus.ONLINE) "Online · lokale Arbeitskopie"
            else "Offline · lokale Arbeitskopie weiterhin verfügbar"
        )

        DashboardStats(snapshot, onShowDrafts, onShowCompleted, onShowPackages, onShowSync)

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 700.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ActiveInspections(snapshot, onOpenInspection, onShowDrafts)
                        RecentCompletions(snapshot, onOpenInspection, onShowCompleted)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        WorkingPackages(snapshot, onStartPackage, onShowPackages)
                        SyncStatus(snapshot, networkStatus, onShowSync)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ActiveInspections(snapshot, onOpenInspection, onShowDrafts)
                    WorkingPackages(snapshot, onStartPackage, onShowPackages)
                    RecentCompletions(snapshot, onOpenInspection, onShowCompleted)
                    SyncStatus(snapshot, networkStatus, onShowSync)
                }
            }
        }
    }
}

@Composable
private fun DashboardStats(
    snapshot: DashboardSnapshot,
    onShowDrafts: () -> Unit,
    onShowCompleted: () -> Unit,
    onShowPackages: () -> Unit,
    onShowSync: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(Modifier.weight(1f), snapshot.openCount, "In Bearbeitung", onShowDrafts)
            StatCard(Modifier.weight(1f), snapshot.completedCount, "Abgeschlossen", onShowCompleted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(Modifier.weight(1f), snapshot.packageCount, "Startbereite Pakete", onShowPackages)
            StatCard(Modifier.weight(1f), snapshot.unsyncedCount, "Nicht synchronisiert", onShowSync)
        }
    }
}

@Composable
private fun StatCard(
    modifier: Modifier,
    value: Int,
    label: String,
    onClick: () -> Unit
) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp)) {
            Text(value.toString(), style = MaterialTheme.typography.headlineMedium)
            Text(label, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onClick) { Text("Anzeigen") }
        }
    }
}

@Composable
private fun ActiveInspections(
    snapshot: DashboardSnapshot,
    onOpen: (String) -> Unit,
    onShowAll: () -> Unit
) {
    DashboardCard("Weiterarbeiten", if (snapshot.activeInspections.isEmpty()) "Keine laufende Kontrolle vorhanden." else null) {
        snapshot.activeInspections.forEach { item ->
            DashboardItem(
                item.inspection.fileNumber.ifBlank { "Ohne Aktenzeichen" },
                listOfNotNull(item.packageTitle, item.facilityName, item.location).joinToString(" · "),
                "Geändert ${inspectionDate(item.inspection.lastModifiedAt)}",
                "Öffnen"
            ) { onOpen(item.inspection.inspectionId) }
        }
        TextButton(onClick = onShowAll) { Text("Alle Entwürfe") }
    }
}

@Composable
private fun WorkingPackages(
    snapshot: DashboardSnapshot,
    onStart: (ChecklistPackage) -> Unit,
    onShowAll: () -> Unit
) {
    DashboardCard("Startbereite Pakete", if (snapshot.workingPackages.isEmpty()) "Keine bearbeitbaren Pakete importiert." else null) {
        snapshot.workingPackages.forEach { item ->
            val pkg = item.pkg ?: return@forEach
            DashboardItem(
                pkg.title,
                listOf(pkg.facilityName, pkg.location).filter(String::isNotBlank).joinToString(" · "),
                "Version ${pkg.packageVersion} · Checkliste ${pkg.checklistVersion}",
                "Kontrolle starten"
            ) { onStart(pkg) }
        }
        TextButton(onClick = onShowAll) { Text(if (snapshot.packageCount == 0) "Paket importieren" else "Alle Pakete") }
    }
}

@Composable
private fun RecentCompletions(
    snapshot: DashboardSnapshot,
    onOpen: (String) -> Unit,
    onShowAll: () -> Unit
) {
    DashboardCard("Zuletzt abgeschlossen", if (snapshot.completedInspections.isEmpty()) "Noch keine abgeschlossene Kontrolle vorhanden." else null) {
        snapshot.completedInspections.forEach { item ->
            DashboardItem(
                item.inspection.fileNumber.ifBlank { "Ohne Aktenzeichen" },
                item.packageTitle ?: "Checklistenpaket nicht verfügbar",
                item.inspection.overallAssessment.ifBlank { "Keine Gesamtbewertung" },
                "Ansehen"
            ) { onOpen(item.inspection.inspectionId) }
        }
        TextButton(onClick = onShowAll) { Text("Alle abgeschlossenen Kontrollen") }
    }
}

@Composable
private fun SyncStatus(
    snapshot: DashboardSnapshot,
    networkStatus: NetworkStatus,
    onShowAll: () -> Unit
) {
    DashboardCard("Synchronisation") {
        Text(if (networkStatus == NetworkStatus.ONLINE) "Netzwerkverbindung vorhanden." else "Keine validierte Netzwerkverbindung.")
        Text(
            if (snapshot.unsyncedCount == 0) "Alle lokalen Kontrollen sind als synchronisiert markiert."
            else "${snapshot.unsyncedCount} Kontrolle(n) sind nicht synchronisiert."
        )
        Text("Das Backend ist noch nicht konfiguriert. Es werden derzeit keine Daten übertragen.")
        TextButton(onClick = onShowAll) { Text("Status anzeigen") }
    }
}

@Composable
private fun DashboardCard(
    title: String,
    emptyText: String? = null,
    content: @Composable () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            emptyText?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            content()
        }
    }
}

@Composable
private fun DashboardItem(
    title: String,
    subtitle: String,
    detail: String,
    action: String,
    onClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle.isNotBlank()) Text(subtitle)
        Text(detail, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onClick) { Text(action) }
    }
}
