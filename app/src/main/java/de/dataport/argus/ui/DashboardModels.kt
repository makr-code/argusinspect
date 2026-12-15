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
    val openCount: Int,
    val completedCount: Int
)

internal fun dashboardSnapshot(
    inspections: List<InspectionEntity>,
    packages: List<ChecklistPackageEntity>
): DashboardSnapshot {
    val inspectionItems = inspectionOverviewItems(inspections, packages)
        .sortedByDescending { it.inspection.lastModifiedAt }
    return DashboardSnapshot(
        activeInspections = inspectionItems
            .filter { it.inspection.status in setOf("draft", "in_progress") }
            .take(3),
        completedInspections = inspectionItems
            .filter { it.inspection.status == "completed" }
            .take(2),
        openCount = inspections.count { it.status in setOf("draft", "in_progress") },
        completedCount = inspections.count { it.status == "completed" }
    )
}
