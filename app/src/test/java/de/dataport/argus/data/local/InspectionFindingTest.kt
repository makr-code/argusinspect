package de.dataport.argus.data.local

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class InspectionFindingTest {
    @Test
    fun createsFindingAndUpdatesItWithinTheSameInspection() = runBlocking {
        val dao = FakeFindingDao()
        val finding = finding("one")
        dao.saveInspectionFinding(finding)
        val updated = finding.copy(findingText = "updated", createdAt = "later")
        dao.saveInspectionFinding(updated)

        assertEquals(updated, dao.getFinding("finding"))
        assertEquals(listOf("now", "later"), dao.modifications)
        assertEquals(1, dao.inserts)
        assertEquals(1, dao.updates)
    }

    @Test
    fun rejectsReusedIdFromAnotherInspectionWithoutChangingEitherRecord() = runBlocking {
        val dao = FakeFindingDao()
        val original = finding("two")
        dao.records[original.findingId] = original

        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveInspectionFinding(finding("one")) }
        }
        assertEquals(original, dao.getFinding("finding"))
        assertEquals(emptyList<String>(), dao.modifications)
        assertEquals(0, dao.inserts)
        assertEquals(0, dao.updates)
    }

    @Test
    fun rejectsNewAndExistingFindingsForCompletedOrMissingInspections() = runBlocking {
        val dao = FakeFindingDao()
        val original = finding("one")
        dao.records[original.findingId] = original
        dao.editable = false

        for (value in listOf(original.copy(findingText = "changed"), finding("missing").copy(findingId = "new"))) {
            assertThrows(IllegalStateException::class.java) {
                runBlocking { dao.saveInspectionFinding(value) }
            }
        }
        assertEquals(mapOf("finding" to original), dao.records)
        assertEquals(0, dao.inserts)
        assertEquals(0, dao.updates)
    }

    private fun finding(inspectionId: String) = DynamicFindingEntity(
        "finding", inspectionId, null, "category", "\"location\"", "description",
        "", "", "", "\"\"", "", "", "now", "person"
    )

    private class FakeFindingDao : ArgusDao by unsupportedFindingDao() {
        val records = mutableMapOf<String, DynamicFindingEntity>()
        val modifications = mutableListOf<String>()
        var editable = true
        var inserts = 0
        var updates = 0

        override suspend fun getFinding(id: String) = records[id]

        override suspend fun markInspectionModified(id: String, modifiedAt: String): Int {
            if (!editable || id != "one") return 0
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

        override suspend fun saveInspectionFinding(value: DynamicFindingEntity) =
            super<ArgusDao>.saveInspectionFinding(value)
    }
}

private fun unsupportedFindingDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader, arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
