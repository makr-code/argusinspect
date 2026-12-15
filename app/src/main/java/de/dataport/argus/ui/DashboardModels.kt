package de.dataport.argus.ui

import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.InspectionEntity

internal sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data class Content(val snapshot: DashboardSnapshot) : DashboardUiState
    data class Error(val message: String) : DashboardUiState
}

internal enum class NetworkStatus {
    ONLINE,
    OFFLINE
}

internal data class DashboardSnapshot(
    val activeInspections: List<InspectionOverviewItem>,
    val completedInspections: List<InspectionOverviewItem>,
    val workingPackages: List<PackageOverviewItem>,
    val openCount: Int,
    val completedCount: Int,
    val unsyncedCount: Int,
    val packageCount: Int
)

internal fun dashboardSnapshot(
    inspections: List<InspectionEntity>,
    packages: List<ChecklistPackageEntity>
): DashboardSnapshot {
    val inspectionItems = inspectionOverviewItems(inspections, packages)
        .sortedByDescending { it.inspection.lastModifiedAt }
    val packageItems = packageOverviewItems(packages)
        .filter { it.pkg != null && !it.archived }
        .sortedByDescending { it.entity.importedAt }
    return DashboardSnapshot(
        activeInspections = inspectionItems
            .filter { it.inspection.status in setOf("draft", "in_progress") }
            .take(3),
        completedInspections = inspectionItems
            .filter { it.inspection.status == "completed" }
            .take(2),
        workingPackages = packageItems.take(3),
        openCount = inspections.count { it.status in setOf("draft", "in_progress") },
        completedCount = inspections.count { it.status == "completed" },
        unsyncedCount = inspections.count { it.syncStatus != "synced" },
        packageCount = packageItems.size
    )
}
