package de.dataport.argus.ui

import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.defaultPresentationDefinition
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardModelsTest {
    @Test
    fun aggregatesInspectionAndPackageState() {
        val packageJson = Json.encodeToString(
            ChecklistPackage(
                "p", "1", "Paket", "f", "Anlage", "Ort", "", "c", "1",
                emptyList(), emptyMap(),
                databaseContract = "database.yaml",
                mediaContract = "media.yaml",
                presentation = defaultPresentationDefinition()
            )
        )
        val packages = listOf(
            ChecklistPackageEntity("p", "1", "Paket", "2026-01-01T00:00:00Z", packageJson)
        )
        val inspections = listOf(
            inspection("one", "draft", "sync_pending", "2026-01-01T01:00:00Z"),
            inspection("two", "completed", "synced", "2026-01-02T01:00:00Z"),
            inspection("three", "in_progress", "draft", "2026-01-03T01:00:00Z")
        )

        val snapshot = dashboardSnapshot(inspections, packages)

        assertEquals(2, snapshot.openCount)
        assertEquals(1, snapshot.completedCount)
        assertEquals(2, snapshot.unsyncedCount)
        assertEquals(1, snapshot.packageCount)
        assertEquals("three", snapshot.activeInspections.first().inspection.inspectionId)
    }

    @Test
    fun malformedPackagesAreNotOfferedForStarting() {
        val packages = listOf(
            ChecklistPackageEntity("broken", "1", "Fehlerhaft", "2026-01-01T00:00:00Z", "{}")
        )

        assertEquals(0, dashboardSnapshot(emptyList(), packages).packageCount)
    }

    private fun inspection(id: String, status: String, syncStatus: String, modified: String) =
        InspectionEntity(
            id, "p", "1", "c", "1", "f", status, modified, null, "", "",
            "1.0", syncStatus, modified
        )
}
