package de.dataport.argus.data.local

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class InspectionMetadataTest {
    @Test
    fun updatesMetadataWithoutChangingIdentifiersStatusOrAssessment() = runBlocking {
        val dao = FakeMetadataDao()
        val unchanged = dao.current

        val count = dao.updateInspectionMetadata(
            "one", "AZ-2", "Anlass", "Prüfer", "Behörde", "Betrieb",
            "Vertretung", "Verantwortlich", "start", "later"
        )

        assertEquals(1, count)
        assertEquals("AZ-2", dao.current.fileNumber)
        assertEquals("Anlass", dao.current.reason)
        assertEquals("Prüfer", dao.current.createdBy)
        assertEquals("Behörde", dao.current.organisation)
        assertEquals("Betrieb", dao.current.operatingState)
        assertEquals("Vertretung", dao.current.operatorRepresentative)
        assertEquals("Verantwortlich", dao.current.responsiblePerson)
        assertEquals("later", dao.current.lastModifiedAt)
        assertEquals(unchanged.inspectionId, dao.current.inspectionId)
        assertEquals(unchanged.packageId, dao.current.packageId)
        assertEquals(unchanged.packageVersion, dao.current.packageVersion)
        assertEquals(unchanged.checklistId, dao.current.checklistId)
        assertEquals(unchanged.checklistVersion, dao.current.checklistVersion)
        assertEquals(unchanged.facilityId, dao.current.facilityId)
        assertEquals(unchanged.deviceId, dao.current.deviceId)
        assertEquals(unchanged.status, dao.current.status)
        assertEquals(unchanged.overallAssessment, dao.current.overallAssessment)
        assertEquals(unchanged.requiredFollowUp, dao.current.requiredFollowUp)
    }

    @Test
    fun rejectsStaleMetadataWithExplicitMessage() {
        val dao = FakeMetadataDao()
        val failure = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                dao.updateInspectionMetadata(
                    "one", "AZ-2", "", "", "", "", "", "", "old", "later"
                )
            }
        }
        assertEquals(
            "Die Kontrolldaten sind veraltet. Bitte die Kontrolle erneut öffnen und die Eingabe wiederholen.",
            failure.message
        )
        assertEquals("start", dao.current.lastModifiedAt)
    }

    @Test
    fun rejectsCompletedInspection() {
        val dao = FakeMetadataDao()
        dao.current = dao.current.copy(status = "completed")
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                dao.updateInspectionMetadata(
                    "one", "AZ-2", "", "", "", "", "", "", "start", "later"
                )
            }
        }
        assertEquals("", dao.current.fileNumber)
    }

    private class FakeMetadataDao : ArgusDao by unsupportedMetadataDao() {
        var current = InspectionEntity(
            "one", "pkg", "v1", "checklist", "c1", "facility", "draft", "start",
            null, "person", "device", "1.0", "sync_pending", "start",
            overallAssessment = "Bewertung", requiredFollowUp = "Folge"
        )

        override suspend fun getInspection(id: String) =
            current.takeIf { it.inspectionId == id }

        override suspend fun updateInspectionMetadataRow(
            id: String,
            fileNumber: String,
            reason: String,
            person: String,
            organisation: String,
            operatingState: String,
            operatorRepresentative: String,
            responsiblePerson: String,
            expectedLastModifiedAt: String,
            modifiedAt: String
        ): Int {
            if (
                id != current.inspectionId ||
                current.status == "completed" ||
                current.lastModifiedAt != expectedLastModifiedAt
            ) return 0
            current = current.copy(
                fileNumber = fileNumber,
                reason = reason,
                createdBy = person,
                organisation = organisation,
                operatingState = operatingState,
                operatorRepresentative = operatorRepresentative,
                responsiblePerson = responsiblePerson,
                lastModifiedAt = modifiedAt
            )
            return 1
        }

        override suspend fun updateInspectionMetadata(
            id: String,
            fileNumber: String,
            reason: String,
            person: String,
            organisation: String,
            operatingState: String,
            operatorRepresentative: String,
            responsiblePerson: String,
            expectedLastModifiedAt: String,
            modifiedAt: String
        ) = super<ArgusDao>.updateInspectionMetadata(
            id, fileNumber, reason, person, organisation, operatingState,
            operatorRepresentative, responsiblePerson, expectedLastModifiedAt, modifiedAt
        )
    }
}

private fun unsupportedMetadataDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader, arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
