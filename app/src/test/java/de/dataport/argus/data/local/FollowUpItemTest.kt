package de.dataport.argus.data.local

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FollowUpItemTest {
    @Test
    fun createsGeneralItemsAndValidatesQuestionAndFindingOwners() = runBlocking {
        val dao = FakeFollowUpDao()
        val general = item()
        dao.saveFollowUpItem(general)
        assertEquals(general, dao.records[general.followUpId])

        dao.saveFollowUpItem(item("question").copy(questionId = "question-one"))
        dao.saveFollowUpItem(item("finding").copy(findingId = "own"))
        assertEquals(3, dao.records.size)

        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveFollowUpItem(item("bad-question").copy(questionId = "foreign")) }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveFollowUpItem(item("bad-finding").copy(findingId = "foreign")) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.saveFollowUpItem(item("ambiguous").copy(
                    questionId = "question-one", findingId = "own"
                ))
            }
        }
        assertEquals(3, dao.records.size)
    }

    @Test
    fun rejectsInvalidValuesAndStartsNewItemsOpen() = runBlocking {
        val dao = FakeFollowUpDao()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.saveFollowUpItem(item().copy(title = "", description = "")) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.saveFollowUpItem(item().copy(dueDate = "tomorrow")) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.saveFollowUpItem(item().copy(status = "completed", evidence = "")) }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveFollowUpItem(item().copy(status = "submitted")) }
        }
        assertEquals(emptyMap<String, FollowUpItemEntity>(), dao.records)
    }

    @Test
    fun supportsTransitionsButPreservesIdentityAndTerminalItems() = runBlocking {
        val dao = FakeFollowUpDao()
        dao.saveFollowUpItem(item())
        dao.saveFollowUpItem(item().copy(status = "submitted", updatedAt = "submitted"))
        dao.saveFollowUpItem(item().copy(status = "open", updatedAt = "reopened"))
        dao.saveFollowUpItem(item().copy(status = "completed", evidence = "signed", updatedAt = "done"))
        assertEquals("completed", dao.records["follow-up"]?.status)

        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveFollowUpItem(item().copy(status = "open", updatedAt = "late")) }
        }
        assertEquals("completed", dao.records["follow-up"]?.status)
    }

    @Test
    fun preventsChangingSourceKindOrCreationFields() = runBlocking {
        val dao = FakeFollowUpDao()
        dao.saveFollowUpItem(item().copy(findingId = "own"))
        listOf(
            item().copy(findingId = "own", kind = "document"),
            item().copy(findingId = null),
            item().copy(findingId = "own", createdAt = "changed"),
            item().copy(findingId = "own", createdBy = "changed"),
            item().copy(findingId = "own", inspectionId = "two")
        ).forEach { invalid ->
            assertThrows(IllegalStateException::class.java) {
                runBlocking { dao.saveFollowUpItem(invalid) }
            }
        }
        assertEquals("action", dao.records["follow-up"]?.kind)
        assertEquals("own", dao.records["follow-up"]?.findingId)
    }

    @Test
    fun deletesOnlyOutstandingItemsFromActiveInspections() = runBlocking {
        val dao = FakeFollowUpDao()
        dao.saveFollowUpItem(item())
        dao.deleteFollowUpItem("one", "follow-up")
        assertEquals(emptyMap<String, FollowUpItemEntity>(), dao.records)

        dao.records["follow-up"] = item(status = "completed")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.deleteFollowUpItem("one", "follow-up") }
        }
        dao.records["follow-up"] = item(status = "submitted")
        dao.current = dao.current.copy(status = "completed")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.deleteFollowUpItem("one", "follow-up") }
        }
        Unit
    }

    private fun item(
        id: String = "follow-up",
        status: String = "open"
    ) = FollowUpItemEntity(
        id, "one", "action", "Title", "Description", null, null, status,
        "Person", "2026-12-31", "", "created", "updated", "author"
    )

    private class FakeFollowUpDao : ArgusDao by unsupportedFollowUpDao() {
        val records = mutableMapOf<String, FollowUpItemEntity>()
        var current = InspectionEntity(
            "one", "pkg", "1", "checklist", "1", "facility", "in_progress",
            "start", null, "person", "device", "1", "pending", "start"
        )

        override suspend fun getInspection(id: String) =
            current.takeIf { it.inspectionId == id }

        override suspend fun getPackage(id: String, version: String) = ChecklistPackageEntity(
            id, version, "Package", "start", """
            {"packageId":"pkg","packageVersion":"1","title":"Package","facilityId":"facility",
             "facilityName":"Facility","location":"","permitNumber":"","checklistId":"checklist",
             "checklistVersion":"1","sections":[{"id":"section","title":"Section","questions":[
             {"id":"question-one","question":"Question","responseSchema":"answer"}]}],
             "schemas":{},"presentation":{"schemaVersion":"1.0","inspection":{}},"databaseContract":"","mediaContract":""}
            """.trimIndent()
        )

        override suspend fun getFinding(id: String): DynamicFindingEntity? =
            if (id == "own") DynamicFindingEntity(
                id, "one", null, "category", "\"location\"", "text", "", "", "", "\"\"",
                "", "", "created", "author"
            ) else null

        override suspend fun getFollowUpItem(itemId: String) = records[itemId]

        override suspend fun insertFollowUpItem(value: FollowUpItemEntity) {
            check(value.followUpId !in records)
            records[value.followUpId] = value
        }

        override suspend fun updateFollowUpItem(value: FollowUpItemEntity): Int {
            if (value.followUpId !in records) return 0
            records[value.followUpId] = value
            return 1
        }

        override suspend fun removeFollowUpItem(itemId: String): Int =
            if (records.remove(itemId) == null) 0 else 1

        override suspend fun markInspectionModified(id: String, modifiedAt: String): Int =
            if (id == current.inspectionId && current.status != "completed") 1 else 0

        override suspend fun validateMediaTarget(
            id: String, questionId: String?, findingId: String?
        ) = super<ArgusDao>.validateMediaTarget(id, questionId, findingId)

        override suspend fun saveFollowUpItem(value: FollowUpItemEntity) =
            super<ArgusDao>.saveFollowUpItem(value)

        override suspend fun deleteFollowUpItem(inspectionId: String, itemId: String) =
            super<ArgusDao>.deleteFollowUpItem(inspectionId, itemId)
    }
}

private fun unsupportedFollowUpDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader, arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
