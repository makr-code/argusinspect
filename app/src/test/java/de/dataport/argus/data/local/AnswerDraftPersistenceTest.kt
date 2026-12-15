package de.dataport.argus.data.local

import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AnswerDraftPersistenceTest {
    @Test
    fun newerRevisionReplacesOlderAndStaleRevisionCannotOverwrite() = runBlocking {
        val dao = FakeAnswerDraftDao()
        val first = draft(revision = 1, value = "\"first\"", updatedAt = "one")
        val newer = draft(revision = 2, value = "\"newer\"", updatedAt = "two")

        dao.saveAnswerDraft(first)
        dao.saveAnswerDraft(newer)

        assertEquals(newer, dao.stored.single())
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                dao.saveAnswerDraft(first.copy(valueJson = "\"stale\""))
            }
        }
        assertEquals(newer, dao.stored.single())
        assertEquals(listOf("one", "two"), dao.modifications)
    }

    @Test
    fun sameRevisionIsIdempotentButDifferentContentIsRejected() = runBlocking {
        val dao = FakeAnswerDraftDao()
        val value = draft(revision = 3)
        dao.saveAnswerDraft(value)
        dao.saveAnswerDraft(value.copy(updatedAt = "newer"))

        assertEquals("newer", dao.stored.single().updatedAt)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveAnswerDraft(value.copy(valueJson = "\"different\"")) }
        }
        Unit
    }

    @Test
    fun rejectsInvalidJsonAndAnswersOutsideCapturedSection() = runBlocking {
        val dao = FakeAnswerDraftDao()

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.saveAnswerDraft(draft(value = "not-json")) }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveAnswerDraft(draft(sectionId = "other")) }
        }
        assertEquals(emptyList<AnswerDraftEntity>(), dao.stored)
        assertEquals(emptyList<String>(), dao.modifications)
    }

    @Test
    fun commitCreatesCanonicalAnswerAndDeletesOnlyMatchingDraft() = runBlocking {
        val dao = FakeAnswerDraftDao()
        val value = draft(revision = 5, updatedAt = "draft-time")
        dao.saveAnswerDraft(value)
        val response = InspectionResponseEntity(
            "response", "one", value.sectionId, "group", value.questionId,
            value.fieldId, value.valueJson, "created", "response-time"
        )

        dao.commitAnswerDraft(value, response)

        assertEquals(response, dao.responses.single())
        assertEquals(emptyList<AnswerDraftEntity>(), dao.stored)
        assertEquals("response-time", dao.modifications.last())

        dao.stored += draft(revision = 6)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.commitAnswerDraft(value, response) }
        }
        assertEquals(6L, dao.stored.single().revision)
        assertEquals(1, dao.responses.size)
    }

    @Test
    fun rejectsCompletedInspectionAndCompletionWithPersistedDraft() = runBlocking {
        val dao = FakeAnswerDraftDao()
        dao.completed = true
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.saveAnswerDraft(draft()) }
        }

        dao.completed = false
        dao.saveAnswerDraft(draft())
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dao.reviewCompletion("one", "", "") }
        }
        assertEquals(1, dao.stored.size)
        Unit
    }

    private fun draft(
        revision: Long = 1,
        value: String = "\"answer\"",
        sectionId: String = "section",
        updatedAt: String = "draft-time"
    ) = AnswerDraftEntity(
        "one", "question", "field", sectionId, value, revision, updatedAt
    )

    private class FakeAnswerDraftDao : ArgusDao by unsupportedAnswerDraftDao() {
        val stored = mutableListOf<AnswerDraftEntity>()
        val responses = mutableListOf<InspectionResponseEntity>()
        val modifications = mutableListOf<String>()
        var completed = false

        override suspend fun getInspection(id: String) = InspectionEntity(
            "one", "package", "1", "checklist", "1", "facility",
            if (completed) "completed" else "in_progress", "start", null,
            "person", "device", "1", "pending", "start"
        ).takeIf { id == "one" }

        override suspend fun getPackage(id: String, version: String) = ChecklistPackageEntity(
            id, version, "Package", "start", """
            {"packageId":"package","packageVersion":"1","title":"Package","facilityId":"facility",
             "facilityName":"Facility","location":"","permitNumber":"","checklistId":"checklist",
             "checklistVersion":"1","sections":[{"id":"section","title":"Section","questions":[
             {"id":"question","question":"Question","responseSchema":"answer"}]}],
             "schemas":{},"presentation":{"schemaVersion":"1.0","inspection":{}},
             "databaseContract":"","mediaContract":""}
            """.trimIndent()
        )

        override suspend fun getAnswerDraft(
            inspectionId: String, questionId: String, fieldId: String
        ) = stored.singleOrNull {
            it.inspectionId == inspectionId && it.questionId == questionId && it.fieldId == fieldId
        }

        override suspend fun getAnswerDrafts(id: String) =
            stored.filter { it.inspectionId == id }

        override fun answerDrafts(id: String): Flow<List<AnswerDraftEntity>> = emptyFlow()

        override suspend fun upsertAnswerDraft(value: AnswerDraftEntity) {
            stored.removeAll {
                it.inspectionId == value.inspectionId &&
                    it.questionId == value.questionId && it.fieldId == value.fieldId
            }
            stored += value
        }

        override suspend fun deleteAnswerDraft(
            inspectionId: String, questionId: String, fieldId: String, revision: Long
        ): Int {
            val removed = stored.removeAll {
                it.inspectionId == inspectionId && it.questionId == questionId &&
                    it.fieldId == fieldId && it.revision == revision
            }
            return if (removed) 1 else 0
        }

        override suspend fun markInspectionModified(id: String, modifiedAt: String): Int {
            if (completed || id != "one") return 0
            modifications += modifiedAt
            return 1
        }

        override suspend fun getResponse(
            inspectionId: String, questionId: String, fieldId: String
        ) = responses.singleOrNull {
            it.inspectionId == inspectionId &&
                it.questionId == questionId && it.fieldId == fieldId
        }

        override suspend fun saveResponse(value: InspectionResponseEntity) {
            responses.removeAll {
                it.inspectionId == value.inspectionId &&
                    it.questionId == value.questionId && it.fieldId == value.fieldId
            }
            responses += value
        }

        override suspend fun saveProgress(value: SectionProgressEntity) = Unit
        override suspend fun getResponses(id: String) = responses.toList()
        override suspend fun getMedia(id: String) = emptyList<MediaAttachmentEntity>()
        override suspend fun getFindings(id: String) = emptyList<DynamicFindingEntity>()
        override suspend fun getProgress(id: String) = emptyList<SectionProgressEntity>()
        override suspend fun getFollowUpItems(id: String) = emptyList<FollowUpItemEntity>()
        override suspend fun getPendingMediaForInspection(id: String) =
            emptyList<PendingMediaEntity>()

        override suspend fun validateAnswerTarget(
            inspectionId: String, sectionId: String, questionId: String
        ) = super<ArgusDao>.validateAnswerTarget(inspectionId, sectionId, questionId)

        override suspend fun saveAnswerDraft(value: AnswerDraftEntity) =
            super<ArgusDao>.saveAnswerDraft(value)

        override suspend fun commitAnswerDraft(
            value: AnswerDraftEntity, response: InspectionResponseEntity
        ) = super<ArgusDao>.commitAnswerDraft(value, response)

        override suspend fun saveAnswer(value: InspectionResponseEntity) =
            super<ArgusDao>.saveAnswer(value)

        override suspend fun reviewCompletion(id: String, assessment: String, followUp: String) =
            super<ArgusDao>.reviewCompletion(id, assessment, followUp)
    }
}

private fun unsupportedAnswerDraftDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader, arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
