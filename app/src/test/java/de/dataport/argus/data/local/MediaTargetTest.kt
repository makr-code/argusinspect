package de.dataport.argus.data.local

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MediaTargetTest {
    @Test
    fun questionIsValidatedAgainstCapturedInspectionsPackage() = runBlocking {
        val dao = FakeMediaDao()
        dao.saveInspectionMedia(attachment(questionId = "question-one"))
        assertEquals("one", dao.saved.single().inspectionId)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveInspectionMedia(attachment(questionId = "question-from-other-package")) }
        }
        assertEquals(1, dao.saved.size)
        assertEquals(1, dao.modifications)
    }

    @Test
    fun rejectsForeignOrMissingFindingsBeforeMutatingInspection() = runBlocking {
        val dao = FakeMediaDao()
        for (finding in listOf("foreign", "missing")) {
            assertThrows(IllegalStateException::class.java) {
                runBlocking { dao.saveInspectionMedia(attachment(findingId = finding)) }
            }
        }
        assertEquals(0, dao.modifications)
        dao.saveInspectionMedia(attachment(findingId = "own"))
        assertEquals("own", dao.saved.single().findingId)
    }

    @Test
    fun rejectsLateResultsAfterCompletionAndAmbiguousTargets() = runBlocking {
        val dao = FakeMediaDao()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.saveInspectionMedia(attachment(questionId = "question-one", findingId = "own")) }
        }
        dao.current = dao.current.copy(status = "completed")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveInspectionMedia(attachment(questionId = "question-one")) }
        }
        assertEquals(0, dao.modifications)
        assertEquals(emptyList<MediaAttachmentEntity>(), dao.saved)
    }

    private fun attachment(questionId: String? = null, findingId: String? = null) =
        MediaAttachmentEntity(
            "media", "one", questionId, findingId, "image/jpeg", "capture.jpg",
            "media/one/capture.jpg", null, "now", "person", "device", "checksum", "pending"
        )

    private class FakeMediaDao : ArgusDao by unsupportedMediaDao() {
        var current = InspectionEntity(
            "one", "package-one", "1", "checklist", "1", "facility", "in_progress",
            "start", null, "person", "device", "1", "pending", "start"
        )
        val saved = mutableListOf<MediaAttachmentEntity>()
        var modifications = 0

        override suspend fun getInspection(id: String) = current.takeIf { it.inspectionId == id }

        override suspend fun getPackage(id: String, version: String) = ChecklistPackageEntity(
            id, version, "Package", "start", """
            {"packageId":"package-one","packageVersion":"1","title":"Package","facilityId":"facility",
             "facilityName":"Facility","location":"","permitNumber":"","checklistId":"checklist",
             "checklistVersion":"1","sections":[{"id":"section","title":"Section","questions":[
             {"id":"question-one","question":"Question","responseSchema":"answer"}]}],
             "schemas":{},"presentation":{"schemaVersion":"1.0","inspection":{}},"databaseContract":"","mediaContract":""}
            """.trimIndent()
        )

        override suspend fun getFinding(id: String): DynamicFindingEntity? =
            if (id == "missing") null else DynamicFindingEntity(
                id, if (id == "own") "one" else "two", null, "category", "\"location\"",
                "text", "", "", "", "\"\"", "", "", "now", "person"
            )

        override suspend fun markInspectionModified(id: String, modifiedAt: String): Int {
            modifications++
            return if (current.inspectionId == id && current.status != "completed") 1 else 0
        }

        override suspend fun saveMedia(value: MediaAttachmentEntity) { saved += value }

        override suspend fun validateMediaTarget(id: String, questionId: String?, findingId: String?) =
            super<ArgusDao>.validateMediaTarget(id, questionId, findingId)

        override suspend fun saveInspectionMedia(value: MediaAttachmentEntity) =
            super<ArgusDao>.saveInspectionMedia(value)
    }
}

private fun unsupportedMediaDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader, arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
