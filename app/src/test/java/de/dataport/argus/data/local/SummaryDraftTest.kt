package de.dataport.argus.data.local

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SummaryDraftTest {
    @Test
    fun savesAndRestoresEmptyAndNonemptyDrafts() = runBlocking {
        val dao = FakeDao()
        dao.saveSummaryDraft("one", "Bewertung", "Nachkontrolle", "", "", "later")
        assertEquals("Bewertung", dao.getInspection("one")?.overallAssessment)
        assertEquals("Nachkontrolle", dao.getInspection("one")?.requiredFollowUp)
        dao.saveSummaryDraft("one", "", "", "Bewertung", "Nachkontrolle", "latest")
        assertEquals("", dao.getInspection("one")?.requiredFollowUp)
    }

    @Test
    fun rejectsStaleAndCompletedDraftWrites() = runBlocking {
        val dao = FakeDao()
        dao.saveSummaryDraft("one", "new", "text", "", "", "later")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveSummaryDraft("one", "stale", "", "", "", "later") }
        }
        dao.current = dao.current.copy(status = "completed")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveSummaryDraft("one", "", "", "new", "text", "later") }
        }
        assertEquals("new", dao.current.overallAssessment)
    }

    @Test
    fun draftChangesInvalidateReviewAndFailedSaveCannotBeReviewed() = runBlocking {
        val dao = FakeDao()
        dao.saveSummaryDraft("one", "first", "", "", "", "later")
        val review = dao.reviewCompletion("one", "first", "")
        dao.saveSummaryDraft("one", "second", "changed", "first", "", "latest")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.completeInspection("one", "first", "", "done", review) }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.reviewCompletion("one", "unsaved", "") }
        }
        assertEquals("in_progress", dao.current.status)
    }

    @Test
    fun completionReviewIncludesOutstandingFollowUpsAsWarnings() = runBlocking {
        val dao = FakeDao()
        dao.followUps += FollowUpItemEntity(
            "open", "one", "action", "Nachbesserung", "", null, null,
            "open", "", "", "", "created", "updated", "person"
        )
        dao.followUps += FollowUpItemEntity(
            "done", "one", "document", "Nachweis", "", null, null,
            "completed", "", "", "evidence", "created", "updated", "person"
        )

        val review = dao.reviewCompletion("one", "", "")

        assertEquals(dao.followUps, review.followUps)
        assertEquals(
            listOf("Nachbearbeitung (Maßnahme): Nachbesserung ist offen."),
            review.warnings
        )
    }

    @Test
    fun completionReviewRejectsUnresolvedCapturedMedia() = runBlocking {
        val dao = FakeDao()
        dao.pendingMedia += PendingMediaEntity(
            "pending", "one", "media/one/capture.jpg", "capture.jpg", "image/jpeg", "jpg",
            "question", null, "now", "person", "device", null, "pending"
        )

        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.reviewCompletion("one", "", "") }
        }
        Unit
    }

    @Test
    fun completionEnqueuesOneLocalSyncOperation() = runBlocking {
        val dao = FakeDao()
        dao.saveSummaryDraft("one", "Bewertung", "", "", "", "later")
        val review = dao.reviewCompletion("one", "Bewertung", "")

        dao.completeInspection("one", "Bewertung", "", "2026-01-01T00:00:00Z", review)

        assertEquals("completed", dao.current.status)
        assertEquals("sync_pending", dao.current.syncStatus)
        assertEquals("one", dao.outbox?.inspectionId)
        assertEquals(SyncOutboxStatus.QUEUED, dao.outbox?.status)
        assertEquals(0, dao.outbox?.attemptCount)
    }

    private class FakeDao : ArgusDao by unsupportedDao() {
        val followUps = mutableListOf<FollowUpItemEntity>()
        val pendingMedia = mutableListOf<PendingMediaEntity>()
        var outbox: SyncOutboxEntity? = null
        var current = InspectionEntity(
            "one", "pkg", "1", "checklist", "1", "facility", "draft", "start",
            null, "person", "device", "1", "draft", "start"
        )

        override suspend fun getInspection(id: String): InspectionEntity? =
            current.takeIf { it.inspectionId == id }

        override suspend fun updateSummaryDraft(
            id: String, assessment: String, followUp: String, expectedAssessment: String,
            expectedFollowUp: String, modifiedAt: String
        ): Int {
            if (id != current.inspectionId || current.status == "completed" ||
                current.overallAssessment != expectedAssessment || current.requiredFollowUp != expectedFollowUp
            ) return 0
            current = current.copy(
                overallAssessment = assessment, requiredFollowUp = followUp, status = "in_progress",
                syncStatus = "sync_pending", lastModifiedAt = modifiedAt
            )
            return 1
        }

        override suspend fun saveSummaryDraft(
            id: String, assessment: String, followUp: String, expectedAssessment: String,
            expectedFollowUp: String, modifiedAt: String
        ) = super<ArgusDao>.saveSummaryDraft(id, assessment, followUp, expectedAssessment, expectedFollowUp, modifiedAt)

        override suspend fun getPackage(id: String, version: String) = ChecklistPackageEntity(
            id, version, "Package", "start", """
            {"packageId":"pkg","packageVersion":"1","title":"Package","facilityId":"facility",
             "facilityName":"Facility","location":"","permitNumber":"","checklistId":"checklist",
             "checklistVersion":"1","sections":[],"schemas":{},"presentation":{"schemaVersion":"1.0","inspection":{}},
             "databaseContract":"","mediaContract":""}
            """.trimIndent()
        )

        override suspend fun getResponses(id: String) = emptyList<InspectionResponseEntity>()
        override suspend fun getAnswerDrafts(id: String) = emptyList<AnswerDraftEntity>()
        override suspend fun getMedia(id: String) = emptyList<MediaAttachmentEntity>()
        override suspend fun getFindings(id: String) = emptyList<DynamicFindingEntity>()
        override suspend fun getProgress(id: String) = emptyList<SectionProgressEntity>()
        override suspend fun getFollowUpItems(id: String) = followUps.toList()
        override suspend fun getPendingMediaForInspection(inspectionId: String) =
            pendingMedia.filter { it.inspectionId == inspectionId }

        override suspend fun reviewCompletion(id: String, assessment: String, followUp: String) =
            super<ArgusDao>.reviewCompletion(id, assessment, followUp)

        override suspend fun completeInspection(
            id: String, assessment: String, followUp: String, completedAt: String, review: CompletionReview
        ) = super<ArgusDao>.completeInspection(id, assessment, followUp, completedAt, review)

        override suspend fun updateCompletedInspection(
            id: String, assessment: String, followUp: String, completedAt: String
        ): Int {
            current = current.copy(
                status = "completed",
                syncStatus = "sync_pending",
                overallAssessment = assessment,
                requiredFollowUp = followUp,
                completedAt = completedAt,
                lastModifiedAt = completedAt
            )
            return 1
        }

        override suspend fun getSyncOutboxForInspection(inspectionId: String) =
            outbox?.takeIf { it.inspectionId == inspectionId }

        override suspend fun insertSyncOutbox(value: SyncOutboxEntity): Long {
            if (outbox != null) return -1
            outbox = value
            return 1
        }

        override suspend fun enqueueCompletedInspectionSync(
            inspectionId: String, operationId: String, completedAt: String
        ) = super<ArgusDao>.enqueueCompletedInspectionSync(
            inspectionId, operationId, completedAt
        )
    }
}

private fun unsupportedDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader, arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
