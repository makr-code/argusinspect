package de.dataport.argus.data.local

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InspectionFindingTest {
    @Test
    fun createsFindingAndUpdatesItWithinTheSameInspection() = runBlocking {
        val dao = FakeFindingDao()
        val finding = finding("one")
        dao.saveInspectionFinding(finding)
        val updated = finding.copy(
            findingText = "updated",
            sectionId = "other",
            updatedAt = "later"
        )
        dao.saveInspectionFinding(updated)

        assertEquals(updated, dao.getFinding("finding"))
        assertEquals(listOf("now", "later"), dao.modifications)
        assertEquals(setOf("section", "other"), dao.progress.keys)
        assertTrue(dao.progress.values.all { it.status == "in_bearbeitung" })
        assertEquals(1, dao.inserts)
        assertEquals(1, dao.updates)
    }

    @Test
    fun legacyFindingMayKeepMissingSection() = runBlocking {
        val dao = FakeFindingDao()
        val original = finding("one").copy(sectionId = null, updatedAt = "old")
        dao.records[original.findingId] = original

        val updated = original.copy(findingText = "updated", updatedAt = "new")
        dao.saveInspectionFinding(updated)

        assertEquals(updated, dao.getFinding("finding"))
        assertEquals(listOf("new"), dao.modifications)
    }

    @Test
    fun rejectsNewFindingWithoutValidSection() = runBlocking {
        val dao = FakeFindingDao()

        listOf(null, "", "missing").forEach { sectionId ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    dao.saveInspectionFinding(
                        finding("one").copy(findingId = "new-$sectionId", sectionId = sectionId)
                    )
                }
            }
        }
        assertTrue(dao.records.isEmpty())
        assertTrue(dao.modifications.isEmpty())
    }

    @Test
    fun rejectsReusedIdAndImmutableCreationMetadata() = runBlocking {
        val dao = FakeFindingDao()
        val original = finding("two")
        dao.records[original.findingId] = original

        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveInspectionFinding(finding("one")) }
        }
        dao.records[original.findingId] = finding("one")
        listOf(
            finding("one").copy(createdAt = "changed"),
            finding("one").copy(createdBy = "changed")
        ).forEach { value ->
            assertThrows(IllegalStateException::class.java) {
                runBlocking { dao.saveInspectionFinding(value) }
            }
        }

        assertEquals(finding("one"), dao.getFinding("finding"))
        assertTrue(dao.modifications.isEmpty())
        assertEquals(0, dao.inserts)
        assertEquals(0, dao.updates)
    }

    @Test
    fun rejectsNewAndExistingFindingsForCompletedOrMissingInspections() = runBlocking {
        val dao = FakeFindingDao()
        val original = finding("one")
        dao.records[original.findingId] = original
        dao.editable = false

        for (value in listOf(
            original.copy(findingText = "changed"),
            finding("missing").copy(findingId = "new")
        )) {
            assertThrows(IllegalStateException::class.java) {
                runBlocking { dao.saveInspectionFinding(value) }
            }
        }
        assertEquals(mapOf("finding" to original), dao.records)
        assertEquals(0, dao.inserts)
        assertEquals(0, dao.updates)
    }

    @Test
    fun rejectsBlankFindingData() = runBlocking {
        val dao = FakeFindingDao()

        listOf(
            finding("one").copy(category = " "),
            finding("one").copy(findingText = " "),
            finding("one").copy(updatedAt = " ")
        ).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { dao.saveInspectionFinding(value) }
            }
        }
        assertTrue(dao.records.isEmpty())
    }

    @Test
    fun deletesUnreferencedFindingAndMarksInspectionModified() = runBlocking {
        val dao = FakeFindingDao()
        val value = finding("one")
        dao.records[value.findingId] = value

        dao.deleteInspectionFinding("one", value.findingId)

        assertFalse(dao.records.containsKey(value.findingId))
        assertEquals(1, dao.deletes)
        assertEquals(1, dao.modifications.size)
        assertEquals("in_bearbeitung", dao.progress["section"]?.status)
        assertTrue(dao.modifications.single().isNotBlank())
    }

    @Test
    fun deletionRejectsWrongInspectionReferencesAndCompletedInspection() = runBlocking {
        listOf(
            ReferenceCase(wrongInspection = true),
            ReferenceCase(media = 1),
            ReferenceCase(pendingMedia = 1),
            ReferenceCase(followUps = 1),
            ReferenceCase(completed = true)
        ).forEach { reference ->
            val dao = FakeFindingDao().apply {
                records["finding"] = finding("one")
                editable = !reference.completed
                mediaReferences = reference.media
                pendingReferences = reference.pendingMedia
                followUpReferences = reference.followUps
            }
            val inspectionId = if (reference.wrongInspection) "two" else "one"
            assertThrows(IllegalStateException::class.java) {
                runBlocking { dao.deleteInspectionFinding(inspectionId, "finding") }
            }
            assertTrue(dao.records.containsKey("finding"))
            assertEquals(0, dao.deletes)
        }
    }

    private data class ReferenceCase(
        val wrongInspection: Boolean = false,
        val media: Int = 0,
        val pendingMedia: Int = 0,
        val followUps: Int = 0,
        val completed: Boolean = false
    )

    private fun finding(inspectionId: String) = DynamicFindingEntity(
        "finding", inspectionId, "section", "category", "\"location\"", "description",
        "", "", "", "\"\"", "", "", "created", "person", "now"
    )

    private class FakeFindingDao : ArgusDao by unsupportedFindingDao() {
        val records = mutableMapOf<String, DynamicFindingEntity>()
        val modifications = mutableListOf<String>()
        var editable = true
        var inserts = 0
        var updates = 0
        var pendingReferences = 0
        var deletes = 0
        var mediaReferences = 0
        var followUpReferences = 0
        val progress = mutableMapOf<String, SectionProgressEntity>()

        private val inspection = InspectionEntity(
            "one", "package", "1", "checklist", "1", "facility", "in_progress",
            "started", null, "person", "device", "1", "sync_pending", "modified"
        )

        override suspend fun getInspection(id: String) =
            if (id == inspection.inspectionId && editable) inspection
            else if (id == inspection.inspectionId) inspection.copy(status = "completed")
            else null

        override suspend fun getPackage(id: String, version: String) = ChecklistPackageEntity(
            id, version, "Package", "imported", """
            {"packageId":"package","packageVersion":"1","title":"Package","facilityId":"facility",
             "facilityName":"Facility","location":"Location","permitNumber":"permit",
             "checklistId":"checklist","checklistVersion":"1","sections":[
             {"id":"section","title":"Section","questions":[]},
             {"id":"other","title":"Other","questions":[]}],
             "schemas":{},"databaseContract":"","mediaContract":""}
            """.trimIndent()
        )

        override suspend fun getFinding(id: String) = records[id]

        override suspend fun markInspectionModified(id: String, modifiedAt: String): Int {
            if (!editable || id != inspection.inspectionId) return 0
            modifications += modifiedAt
            return 1
        }

        override suspend fun insertFinding(value: DynamicFindingEntity) {
            check(value.findingId !in records)
            inserts++
            records[value.findingId] = value
        }

        override suspend fun updateFinding(value: DynamicFindingEntity): Int {
            if (value.findingId !in records) return 0
            updates++
            records[value.findingId] = value
            return 1
        }

        override suspend fun removeFinding(findingId: String): Int {
            deletes++
            return if (records.remove(findingId) == null) 0 else 1
        }

        override suspend fun countMediaForFinding(findingId: String) = mediaReferences

        override suspend fun countFollowUpsForFinding(findingId: String) = followUpReferences

        override suspend fun saveInspectionFinding(value: DynamicFindingEntity) =
            super<ArgusDao>.saveInspectionFinding(value)

        override suspend fun countPendingMediaForFinding(findingId: String) = pendingReferences

        override suspend fun saveProgress(value: SectionProgressEntity) {
            progress[value.sectionId] = value
        }

        override suspend fun deleteInspectionFinding(inspectionId: String, findingId: String) =
            super<ArgusDao>.deleteInspectionFinding(inspectionId, findingId)
    }
}

private fun unsupportedFindingDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader, arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
