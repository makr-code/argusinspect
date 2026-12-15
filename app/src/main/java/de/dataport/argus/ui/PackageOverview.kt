package de.dataport.argus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.domain.model.ChecklistPackage
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal enum class PackageFilter(val route: String, val label: String) {
    ALL("all", "Alle"), WORKING("working", "Für Kontrollen"), ARCHIVED("archived", "Abgeschlossene Akten");

    companion object {
        fun fromRoute(route: String?): PackageFilter =
            entries.firstOrNull { it.route == route } ?: ALL
    }
}

internal data class PackageOverviewItem(val entity: ChecklistPackageEntity, val pkg: ChecklistPackage?) {
    val archived: Boolean get() = pkg?.inspectionStatus in setOf("completed", "sealed", "archived")
}

internal fun decodeOverviewPackage(entity: ChecklistPackageEntity): ChecklistPackage? = try {
    Json.decodeFromString<ChecklistPackage>(entity.packageJson)
} catch (_: SerializationException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

internal fun packageOverviewItems(entities: List<ChecklistPackageEntity>): List<PackageOverviewItem> =
    entities.map { entity -> PackageOverviewItem(entity, decodeOverviewPackage(entity)) }

internal fun filterPackages(
    items: List<PackageOverviewItem>, filter: PackageFilter, query: String
): List<PackageOverviewItem> {
    val search = query.trim()
    return items.filter { item ->
        val pkg = item.pkg
        val matchesFilter = when (filter) {
            PackageFilter.ALL -> true
            PackageFilter.WORKING -> pkg != null && !item.archived
            PackageFilter.ARCHIVED -> item.archived
        }
        matchesFilter && (search.isEmpty() || listOfNotNull(
            item.entity.title, item.entity.packageId, item.entity.packageVersion,
            pkg?.title, pkg?.facilityName, pkg?.location, pkg?.permitNumber, pkg?.inspectionId
        ).any { it.contains(search, ignoreCase = true) })
    }
}

internal fun packageStatusLabel(status: String): String = when (status) {
    "", "prepared" -> "Für Kontrollen vorbereitet"
    "in_progress" -> "In Bearbeitung"
    "completed" -> "Abgeschlossene Akte"
    "sealed" -> "Versiegelte Akte"
    "archived" -> "Archivierte Akte"
    else -> "Unbekannter Paketstatus: $status"
}

@Composable
internal fun PackageOverview(
    packages: List<ChecklistPackageEntity>,
    initialFilter: PackageFilter,
    onImport: () -> Unit,
    onExportTemplate: () -> Unit,
    onImportDemo: (Boolean) -> Unit,
    onSelect: (ChecklistPackage, Boolean) -> Unit,
    onBack: () -> Unit
) {
    var filterName by rememberSaveable(initialFilter.name) { mutableStateOf(initialFilter.name) }
    var query by rememberSaveable { mutableStateOf("") }
    val filter = PackageFilter.valueOf(filterName)
    val items = remember(packages) { packageOverviewItems(packages) }
    val visible = filterPackages(items, filter, query)

    Text("Checklistenpakete", style = MaterialTheme.typography.headlineMedium)
    Button(onClick = onImport) { Text("ZIP-Paket importieren") }
    Button(
        onClick = onExportTemplate,
        modifier = Modifier.testTag("export-package-template")
    ) { Text("Leere Paketvorlage exportieren") }
    TextButton(
        onClick = { onImportDemo(true) },
        modifier = Modifier.testTag("import-working-demo")
    ) { Text("Bearbeitbares Demo-Paket importieren") }
    TextButton(onClick = { onImportDemo(false) }) { Text("Abgeschlossene Demo-Akte importieren") }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        label = { Text("Pakete und Akten suchen") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OverviewFilters(PackageFilter.entries, filter, { it.label }) { filterName = it.name }
    Text("${visible.size} von ${items.size} Paketen und Akten", style = MaterialTheme.typography.bodyMedium)
    if (items.isEmpty()) {
        Text("Noch keine Pakete oder Akten importiert.")
    } else if (visible.isEmpty()) {
        Text("Keine Pakete oder Akten für diese Auswahl gefunden.")
    }
    visible.forEach { item ->
        val entity = item.entity
        val pkg = item.pkg
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(pkg?.title ?: entity.title.ifBlank { "Unbekanntes Paket" }, style = MaterialTheme.typography.titleMedium)
                if (pkg == null) {
                    Text("Paketdaten sind nicht lesbar. Das Paket kann nicht geöffnet werden.", color = MaterialTheme.colorScheme.error)
                    Text("Paket-ID: ${entity.packageId} · Version ${entity.packageVersion}")
                } else {
                    val facility = listOf(pkg.facilityName, pkg.location).filter { it.isNotBlank() }.joinToString(" · ")
                    if (facility.isNotBlank()) Text(facility)
                    Text(packageStatusLabel(pkg.inspectionStatus))
                    Text("Genehmigung: ${pkg.permitNumber.ifBlank { "Nicht angegeben" }}")
                    Text("Paket ${pkg.packageVersion} · Checkliste ${pkg.checklistVersion}")
                    Text("Importiert: ${inspectionDate(entity.importedAt)} · Freigabe: nicht geprüft")
                    Text("Paketmedien: ${pkg.packagedMedia.size} · SQL-Antwortdatensätze: ${pkg.packageAnswers.size}")
                    TextButton(
                        onClick = { onSelect(pkg, item.archived) },
                        modifier = Modifier.testTag(
                            "package-select:${pkg.packageId}:${pkg.packageVersion}"
                        )
                    ) {
                        Text(if (item.archived) "Inspektionsakte ansehen" else "Kontrolle starten")
                    }
                }
            }
        }
    }
    TextButton(onClick = onBack) { Text("Zurück") }
}
