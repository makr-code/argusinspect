package de.dataport.argus.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.InspectionEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

@Composable
internal fun <T> OverviewFilters(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            val bringIntoView = remember { BringIntoViewRequester() }
            LaunchedEffect(selected) {
                if (selected == option) {
                    withFrameNanos { }
                    bringIntoView.bringIntoView()
                }
            }
            FilterChip(
                selected = selected == option,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                modifier = Modifier.bringIntoViewRequester(bringIntoView)
            )
        }
    }
}

internal enum class InspectionFilter(val route: String, val label: String) {
    ALL("all", "Alle"),
    OPEN("open", "In Bearbeitung"),
    COMPLETED("completed", "Abgeschlossen"),
    UNSYNCED("unsynced", "Nicht synchronisiert");

    companion object {
        fun fromRoute(route: String?): InspectionFilter =
            entries.firstOrNull { it.route == route } ?: ALL
    }
}

internal data class InspectionOverviewItem(
    val inspection: InspectionEntity,
    val packageTitle: String?,
    val facilityName: String?,
    val location: String?
)

internal fun inspectionStatusLabel(status: String): String = when (status) {
    "draft" -> "Entwurf"
    "in_progress" -> "In Bearbeitung"
    "completed" -> "Abgeschlossen"
    else -> "Unbekannter Status: $status"
}

internal fun inspectionSyncLabel(status: String): String = when (status) {
    "draft" -> "Noch nicht synchronisiert"
    "sync_pending" -> "Synchronisation ausstehend"
    "synced" -> "Synchronisiert"
    else -> "Unbekannter Synchronisationsstatus: $status"
}

internal fun inspectionDate(value: String): String = try {
    DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.GERMANY)
        .format(Instant.parse(value).atZone(ZoneId.systemDefault()))
} catch (_: DateTimeParseException) {
    value
}

internal fun inspectionOverviewItems(
    inspections: List<InspectionEntity>,
    packages: List<ChecklistPackageEntity>
): List<InspectionOverviewItem> {
    val metadata = packages.associate { entity ->
        val pkg = decodeOverviewPackage(entity)
        (entity.packageId to entity.packageVersion) to pkg
    }
    return inspections.map { inspection ->
        val pkg = metadata[inspection.packageId to inspection.packageVersion]
        InspectionOverviewItem(inspection, pkg?.title, pkg?.facilityName, pkg?.location)
    }
}

internal fun filterInspections(
    items: List<InspectionOverviewItem>,
    filter: InspectionFilter,
    query: String
): List<InspectionOverviewItem> {
    val search = query.trim()
    return items.filter { item ->
        val inspection = item.inspection
        val matchesFilter = when (filter) {
            InspectionFilter.ALL -> true
            InspectionFilter.OPEN -> inspection.status in setOf("draft", "in_progress")
            InspectionFilter.COMPLETED -> inspection.status == "completed"
            InspectionFilter.UNSYNCED -> inspection.syncStatus != "synced"
        }
        matchesFilter && (search.isEmpty() || listOfNotNull(
            inspection.fileNumber, inspection.inspectionId, inspection.packageId,
            item.packageTitle, item.facilityName, item.location
        ).any { it.contains(search, ignoreCase = true) })
    }
}

@Composable
internal fun InspectionOverview(
    inspections: List<InspectionEntity>,
    packages: List<ChecklistPackageEntity>,
    initialFilter: InspectionFilter,
    onSelect: (String) -> Unit,
    onBack: () -> Unit
) {
    var filterName by rememberSaveable(initialFilter.name) { mutableStateOf(initialFilter.name) }
    var query by rememberSaveable { mutableStateOf("") }
    val filter = InspectionFilter.valueOf(filterName)
    val items = remember(inspections, packages) {
        inspectionOverviewItems(inspections, packages)
    }
    val visible = filterInspections(items, filter, query)

    Text("Kontrollen", style = MaterialTheme.typography.headlineMedium)
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        label = { Text("Kontrollen suchen") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OverviewFilters(InspectionFilter.entries, filter, { it.label }) { filterName = it.name }
    if (filter == InspectionFilter.UNSYNCED) {
        Text(
            "Die Synchronisation ist noch nicht verfügbar; es werden keine Daten übertragen.",
            style = MaterialTheme.typography.bodyMedium
        )
    }
    Text("${visible.size} von ${items.size} Kontrollen", style = MaterialTheme.typography.bodyMedium)
    if (items.isEmpty()) {
        Text("Noch keine lokalen Kontrollen vorhanden.")
    } else if (visible.isEmpty()) {
        Text("Keine Kontrollen für diese Auswahl gefunden.")
    }
    visible.forEach { item ->
        val inspection = item.inspection
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    inspection.fileNumber.ifBlank { "Ohne Aktenzeichen" },
                    style = MaterialTheme.typography.titleMedium
                )
                if (inspection.fileNumber.isBlank()) {
                    Text("Kontroll-ID: ${inspection.inspectionId}", style = MaterialTheme.typography.bodySmall)
                }
                Text(item.packageTitle?.takeIf { it.isNotBlank() } ?: "Checklistenpaket nicht verfügbar")
                val facility = listOfNotNull(
                    item.facilityName?.takeIf { it.isNotBlank() },
                    item.location?.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (facility.isNotEmpty()) Text(facility)
                Text("${inspectionStatusLabel(inspection.status)} · ${inspectionSyncLabel(inspection.syncStatus)}")
                Text("Zuletzt geändert: ${inspectionDate(inspection.lastModifiedAt)}")
                TextButton(onClick = { onSelect(inspection.inspectionId) }) {
                    Text(if (inspection.status == "completed") "Kontrolle ansehen" else "Kontrolle öffnen")
                }
            }
        }
    }
    TextButton(onClick = onBack) { Text("Zurück") }
}
