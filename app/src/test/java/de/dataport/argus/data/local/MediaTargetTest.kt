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
        assertEquals("in_bearbeitung", dao.progress["section"]?.status)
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
        assertEquals("in_bearbeitung", dao.progress["section-two"]?.status)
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

    @Test
    fun promotingPendingMediaValidatesTargetBeforeAttachingAndDeleting() = runBlocking {
        val dao = FakeMediaDao()
        dao.pending = pending()
        dao.promotePendingMedia("pending", attachment(questionId = "question-one"))
        assertEquals(1, dao.saved.size)
        assertEquals(null, dao.pending)
        assertEquals(false, dao.lastModification == "now")
        assertEquals("in_bearbeitung", dao.progress["section"]?.status)

        dao.current = dao.current.copy(status = "completed")
        dao.pending = pending()
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.promotePendingMedia("pending", attachment(questionId = "question-one")) }
        }
        assertEquals(1, dao.saved.size)
        assertEquals("pending", dao.pending?.pendingId)
    }

    @Test
    fun retargetingCommittedMediaPreservesEvidenceAndResetsBothSections() = runBlocking {
        val dao = FakeMediaDao()
        val original = attachment(questionId = "question-one").copy(
            storageReference = "stored/reference",
            checksum = "immutable-checksum"
        )
        dao.saved += original

        dao.retargetInspectionMedia(
            original.mediaId, original.inspectionId, null, "own", "retargeted"
        )

        assertEquals(original.copy(questionId = null, findingId = "own"), dao.saved.single())
        assertEquals(1, dao.modifications)
        assertEquals("retargeted", dao.lastModification)
        assertEquals("in_bearbeitung", dao.progress["section"]?.status)
        assertEquals("in_bearbeitung", dao.progress["section-two"]?.status)
    }

    @Test
    fun retargetingValidatesOwnershipTargetsCompletionAndIsANoOpForSameTarget() = runBlocking {
        val dao = FakeMediaDao()
        dao.saved += attachment(questionId = "question-one")

        dao.retargetInspectionMedia("media", "one", "question-one", null, "unchanged")
        assertEquals(0, dao.modifications)

        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                dao.retargetInspectionMedia("media", "other", "question-one", null, "changed")
            }
        }
        listOf(
            Pair("question-one", "own"),
            Pair("question-from-other-package", null),
            Pair(null, "foreign")
        ).forEach { (questionId, findingId) ->
            assertThrows(Exception::class.java) {
                runBlocking {
                    dao.retargetInspectionMedia(
                        "media", "one", questionId, findingId, "changed"
                    )
                }
            }
        }
        assertEquals(0, dao.modifications)

        dao.current = dao.current.copy(status = "completed")
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                dao.retargetInspectionMedia("media", "one", "question-one", null, "changed")
            }
        }
        assertEquals(0, dao.modifications)
        assertEquals("question-one", dao.saved.single().questionId)
    }

    private fun attachment(questionId: String? = null, findingId: String? = null) =
        MediaAttachmentEntity(
            "media", "one", questionId, findingId, "image/jpeg", "capture.jpg",
            "media/one/capture.jpg", null, "now", "person", "device", "checksum", "pending"
        )

    private fun pending() = PendingMediaEntity(
        "pending", "one", "media/one/capture.jpg", "capture.jpg", "image/jpeg", "jpg",
        "question-one", null, "now", "person", "device", null, "pending"
    )

    private class FakeMediaDao : ArgusDao by unsupportedMediaDao() {
        var current = InspectionEntity(
            "one", "package-one", "1", "checklist", "1", "facility", "in_progress",
            "start", null, "person", "device", "1", "pending", "start"
        )
        val saved = mutableListOf<MediaAttachmentEntity>()
        var modifications = 0
        var pending: PendingMediaEntity? = null
        var lastModification: String? = null

        override suspend fun getInspection(id: String) = current.takeIf { it.inspectionId == id }

        override suspend fun getPackage(id: String, version: String) = ChecklistPackageEntity(
            id, version, "Package", "start", """
            {"packageId":"package-one","packageVersion":"1","title":"Package","facilityId":"facility",
             "facilityName":"Facility","location":"","permitNumber":"","checklistId":"checklist",
             "checklistVersion":"1","sections":[{"id":"section","title":"Section","questions":[
             {"id":"question-one","question":"Question","responseSchema":"answer"}]},
             {"id":"section-two","title":"Second Section","questions":[
             {"id":"question-two","question":"Second Question","responseSchema":"answer"}]}],
             "schemas":{},"presentation":{"schemaVersion":"1.0","inspection":{}},"databaseContract":"","mediaContract":""}
            """.trimIndent()
        )

        override suspend fun getFinding(id: String): DynamicFindingEntity? =
            if (id == "missing") null else DynamicFindingEntity(
                id, if (id == "own") "one" else "two", "section-two", "category", "\"location\"",
                "text", "", "", "", "\"\"", "", "", "now", "person"
            )

        override suspend fun markInspectionModified(id: String, modifiedAt: String): Int {
            modifications++
            lastModification = modifiedAt
            return if (current.inspectionId == id && current.status != "completed") 1 else 0
        }

        override suspend fun saveMedia(value: MediaAttachmentEntity) {
            saved.removeAll { it.mediaId == value.mediaId }
            saved += value
        }

        override suspend fun getMediaById(id: String) = saved.singleOrNull { it.mediaId == id }

        override suspend fun getPendingMedia(pendingId: String) =
            pending?.takeIf { it.pendingId == pendingId }

        override suspend fun deletePendingMedia(pendingId: String) {
            if (pending?.pendingId == pendingId) pending = null
        }

        override suspend fun validateMediaTarget(id: String, questionId: String?, findingId: String?) =
            super<ArgusDao>.validateMediaTarget(id, questionId, findingId)

        override suspend fun saveInspectionMedia(value: MediaAttachmentEntity) =
            super<ArgusDao>.saveInspectionMedia(value)

        override suspend fun promotePendingMedia(pendingId: String, value: MediaAttachmentEntity) =
            super<ArgusDao>.promotePendingMedia(pendingId, value)

        override suspend fun retargetInspectionMedia(
            mediaId: String,
            inspectionId: String,
            questionId: String?,
            findingId: String?,
            modifiedAt: String
        ) = super<ArgusDao>.retargetInspectionMedia(
            mediaId, inspectionId, questionId, findingId, modifiedAt
        )

        override suspend fun findMediaTargetSectionId(
            inspection: InspectionEntity,
            questionId: String?,
            findingId: String?
        ) = super<ArgusDao>.findMediaTargetSectionId(inspection, questionId, findingId)

        val progress = mutableMapOf<String, SectionProgressEntity>()

        override suspend fun saveProgress(value: SectionProgressEntity) {
            progress[value.sectionId] = value
        }
    }
}

private fun unsupportedMediaDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader, arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
