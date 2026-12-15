package de.dataport.argus.ui

import de.dataport.argus.data.local.AnswerDraftEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerDraftsTest {
    private val key = AnswerKey("inspection", "question", "answer")

    @Test
    fun `older saves cannot replace the latest edit or its status`() {
        var drafts = emptyMap<AnswerKey, AnswerDraft>().beginAnswerSave(key, "\"a\"")
        val firstRevision = drafts.getValue(key).revision
        drafts = drafts.beginAnswerSave(key, "\"ab\"")
        val latestRevision = drafts.getValue(key).revision

        drafts = drafts.finishAnswerSave(key, firstRevision, true)
        assertEquals("\"ab\"", drafts.getValue(key).valueJson)
        assertEquals(AnswerSaveStatus.SAVING, drafts.getValue(key).status)
        drafts = drafts.finishAnswerSave(key, firstRevision, false)
        assertEquals(AnswerSaveStatus.SAVING, drafts.getValue(key).status)
        drafts = drafts.finishAnswerSave(key, latestRevision, true)
        assertEquals(AnswerSaveStatus.SAVED, drafts.getValue(key).status)
    }

    @Test
    fun `failed input remains available until a retry succeeds`() {
        var drafts = emptyMap<AnswerKey, AnswerDraft>().beginAnswerSave(key, "\"text\"")
        drafts = drafts.finishAnswerSave(key, drafts.getValue(key).revision, false)
        assertEquals(AnswerSaveStatus.FAILED, drafts.getValue(key).status)
        assertEquals("\"text\"", drafts.getValue(key).valueJson)

        drafts = drafts.beginAnswerSave(key, drafts.getValue(key).valueJson)
        assertEquals(AnswerSaveStatus.SAVING, drafts.getValue(key).status)
        drafts = drafts.finishAnswerSave(key, drafts.getValue(key).revision, true)
        assertEquals(AnswerSaveStatus.SAVED, drafts.getValue(key).status)
    }

    @Test
    fun `persisted journal restores values as recovered without replacing newer in memory edits`() {
        val persisted = AnswerDraftEntity(
            "inspection", "question", "answer", "section", "\"recovered\"", 4, "then"
        )
        var drafts = emptyMap<AnswerKey, AnswerDraft>().restoreAnswerDrafts(listOf(persisted))

        assertEquals("\"recovered\"", drafts.getValue(key).valueJson)
        assertEquals(4, drafts.getValue(key).revision)
        assertEquals(AnswerSaveStatus.RECOVERED, drafts.getValue(key).status)

        drafts = drafts.beginAnswerSave(key, "\"newer\"")
        drafts = drafts.restoreAnswerDrafts(listOf(persisted))

        assertEquals("\"newer\"", drafts.getValue(key).valueJson)
        assertEquals(5, drafts.getValue(key).revision)
        assertEquals(AnswerSaveStatus.SAVING, drafts.getValue(key).status)
    }

    @Test
    fun `committed journal entries are discarded only when the revision matches`() {
        val old = AnswerDraftEntity(
            "inspection", "question", "answer", "section", "\"old\"", 1, "then"
        )
        val latest = old.copy(valueJson = "\"latest\"", revision = 2, updatedAt = "now")
        val other = old.copy(fieldId = "other", revision = 7)

        val remaining = listOf(old, latest, other).discardCommittedAnswerDraft(key, 2)

        assertEquals(listOf(old, other), remaining)
    }

    @Test
    fun `drafts are isolated by inspection question and field`() {
        val otherInspection = key.copy(inspectionId = "other")
        val otherQuestion = key.copy(questionId = "other")
        val otherField = key.copy(fieldId = "free_text")
        val drafts = emptyMap<AnswerKey, AnswerDraft>()
            .beginAnswerSave(key, "true")
            .beginAnswerSave(otherInspection, "false")
            .beginAnswerSave(otherQuestion, "\"question\"")
            .beginAnswerSave(otherField, "\"note\"")

        assertEquals(4, drafts.size)
        assertTrue(drafts.containsKey(key))
        assertFalse(drafts.containsKey(key.copy(fieldId = "missing")))
        assertEquals("false", drafts.getValue(otherInspection).valueJson)
    }

    @Test
    fun `pending and failed saves block only their own inspection`() {
        var drafts = emptyMap<AnswerKey, AnswerDraft>().beginAnswerSave(key, "\"text\"")
        assertTrue(drafts.hasUnsavedAnswers("inspection"))
        assertFalse(drafts.hasUnsavedAnswers("other"))
        drafts = drafts.finishAnswerSave(key, drafts.getValue(key).revision, false)
        assertTrue(drafts.hasUnsavedAnswers("inspection"))
        drafts = drafts + (key to drafts.getValue(key).copy(status = AnswerSaveStatus.RECOVERED))
        assertTrue(drafts.hasUnsavedAnswers("inspection"))
        drafts = drafts.beginAnswerSave(key, "\"text\"")
        drafts = drafts.finishAnswerSave(key, drafts.getValue(key).revision, true)
        assertFalse(drafts.hasUnsavedAnswers("inspection"))
    }

    @Test
    fun `recovery raises a newer local edit above the persisted revision`() {
        val local = emptyMap<AnswerKey, AnswerDraft>()
            .beginAnswerSave(key, "\"local\"")
        val persisted = AnswerDraftEntity(
            key.inspectionId, key.questionId, key.fieldId, "section",
            "\"persisted\"", 50, "now"
        )

        val restored = local.restoreAnswerDrafts(listOf(persisted))

        assertEquals("\"local\"", restored.getValue(key).valueJson)
        assertEquals(51, restored.getValue(key).revision)
        assertEquals(AnswerSaveStatus.SAVING, restored.getValue(key).status)
    }
}
