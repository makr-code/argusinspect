package de.dataport.argus.ui

import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.InspectionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InspectionOverviewTest {
    private fun item(id: String, status: String, sync: String) = InspectionOverviewItem(
        inspection = InspectionEntity(
            inspectionId = id,
            packageId = "package-$id",
            packageVersion = "1",
            checklistId = "checklist",
            checklistVersion = "1",
            facilityId = "facility",
            status = status,
            startedAt = "2026-01-01T10:00:00Z",
            completedAt = null,
            createdBy = "",
            deviceId = "",
            appVersion = "",
            syncStatus = sync,
            lastModifiedAt = "2026-01-01T10:00:00Z",
            fileNumber = "AZ-$id"
        ),
        packageTitle = "Sicherheitsprüfung",
        facilityName = "Musteranlage",
        location = "München"
    )

    @Test
    fun `filters distinguish status and sync independently`() {
        val items = listOf(
            item("1", "draft", "draft"),
            item("2", "in_progress", "sync_pending"),
            item("3", "completed", "synced"),
            item("4", "completed", "sync_pending"),
            item("5", "other", "other")
        )
        fun ids(filter: InspectionFilter) =
            filterInspections(items, filter, "").map { it.inspection.inspectionId }
        assertEquals(listOf("1", "2", "3", "4", "5"), ids(InspectionFilter.ALL))
        assertEquals(listOf("1", "2"), ids(InspectionFilter.OPEN))
        assertEquals(listOf("3", "4"), ids(InspectionFilter.COMPLETED))
        assertEquals(listOf("1", "2", "4", "5"), ids(InspectionFilter.UNSYNCED))
    }

    @Test
    fun `search matches metadata and identifiers case insensitively and respects filter`() {
        val items = listOf(item("1", "draft", "draft"), item("2", "completed", "synced"))
        for (query in listOf(" az-1 ", "PACKAGE-1", "prüfung", "MUSTERANLAGE", "mÜnchen")) {
            assertEquals(1, filterInspections(items, InspectionFilter.OPEN, query).size)
        }
        assertEquals(emptyList<InspectionOverviewItem>(), filterInspections(items, InspectionFilter.COMPLETED, "az-1"))
        assertEquals(2, filterInspections(items, InspectionFilter.ALL, "  ").size)
    }

    @Test
    fun `missing or invalid package is shown as unavailable without hiding the inspection`() {
        val inspection = item("1", "draft", "draft").inspection
        val unrelated = ChecklistPackageEntity("other", "1", "other", "", "{}")
        val invalid = ChecklistPackageEntity("package-1", "1", "title", "", "{}")
        assertNull(inspectionOverviewItems(listOf(inspection), listOf(unrelated)).single().packageTitle)
        assertNull(inspectionOverviewItems(listOf(inspection), listOf(invalid)).single().packageTitle)
        assertEquals(inspection, inspectionOverviewItems(listOf(inspection), emptyList()).single().inspection)
    }

    @Test
    fun `unknown statuses and invalid dates are not mislabeled`() {
        assertEquals("Unbekannter Status: custom", inspectionStatusLabel("custom"))
        assertEquals("Unbekannter Synchronisationsstatus: custom", inspectionSyncLabel("custom"))
        assertEquals("invalid", inspectionDate("invalid"))
        assertEquals(InspectionFilter.ALL, InspectionFilter.fromRoute("invalid"))
        assertEquals(InspectionFilter.OPEN, InspectionFilter.fromRoute("open"))
    }
}
