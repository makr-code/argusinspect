package de.dataport.argus.ui

import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.domain.model.ChecklistPackage
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageOverviewTest {
    private fun entity(id: String, status: String, version: String = "1"): ChecklistPackageEntity {
        val pkg = ChecklistPackage(
            packageId = id,
            packageVersion = version,
            title = "Überwachung $id",
            facilityId = "facility",
            facilityName = "Musteranlage",
            location = "München",
            permitNumber = "G-2026",
            checklistId = "checklist",
            checklistVersion = "1",
            sections = emptyList(),
            schemas = emptyMap(),
            inspectionStatus = status,
            inspectionId = "akte-$id",
            databaseContract = "",
            mediaContract = ""
        )
        return ChecklistPackageEntity(id, version, pkg.title, "2026-01-01T10:00:00Z", Json.encodeToString(pkg))
    }

    @Test
    fun `filters preserve all package versions and distinguish sealed statuses`() {
        val invalid = ChecklistPackageEntity("damaged", "1", "Defekt", "", "{}")
        val items = packageOverviewItems(
            listOf(entity("a", "prepared"), entity("a", "in_progress", "2"),
                entity("b", "completed"), entity("c", "sealed"), entity("d", "archived"), invalid)
        )
        assertEquals(6, filterPackages(items, PackageFilter.ALL, "").size)
        assertEquals(listOf("1", "2"), filterPackages(items, PackageFilter.WORKING, "").map { it.entity.packageVersion })
        assertEquals(listOf("b", "c", "d"), filterPackages(items, PackageFilter.ARCHIVED, "").map { it.entity.packageId })
        assertNull(items.last().pkg)
        assertFalse(items.first().archived)
        assertTrue(items[2].archived)
    }

    @Test
    fun `search matches identifiers and package metadata and respects filter`() {
        val items = packageOverviewItems(listOf(entity("eins", "prepared"), entity("zwei", "sealed")))
        for (query in listOf(" EINS ", "überwachung", "MUSTERANLAGE", "mÜnchen", "g-2026", "akte-eins")) {
            assertEquals(1, filterPackages(items, PackageFilter.WORKING, query).size)
        }
        assertTrue(filterPackages(items, PackageFilter.ARCHIVED, "eins").isEmpty())
        assertEquals(2, filterPackages(items, PackageFilter.ALL, "  ").size)
        val broken = packageOverviewItems(listOf(ChecklistPackageEntity("bad-id", "1", "Defekt", "", "{}")))
        assertEquals(1, filterPackages(broken, PackageFilter.ALL, "bad-id").size)
    }

    @Test
    fun `package status labels do not invent an unknown state`() {
        assertEquals("Für Kontrollen vorbereitet", packageStatusLabel(""))
        assertEquals("Für Kontrollen vorbereitet", packageStatusLabel("prepared"))
        assertEquals("In Bearbeitung", packageStatusLabel("in_progress"))
        assertEquals("Abgeschlossene Akte", packageStatusLabel("completed"))
        assertEquals("Versiegelte Akte", packageStatusLabel("sealed"))
        assertEquals("Archivierte Akte", packageStatusLabel("archived"))
        assertEquals("Unbekannter Paketstatus: other", packageStatusLabel("other"))
        assertEquals(PackageFilter.WORKING, PackageFilter.fromRoute("working"))
        assertEquals(PackageFilter.ALL, PackageFilter.fromRoute(null))
        assertEquals(PackageFilter.ALL, PackageFilter.fromRoute("other"))
    }
}
