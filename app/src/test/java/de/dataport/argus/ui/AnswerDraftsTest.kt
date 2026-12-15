package de.dataport.argus.ui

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
        drafts = drafts.beginAnswerSave(key, "\"text\"")
        drafts = drafts.finishAnswerSave(key, drafts.getValue(key).revision, true)
        assertFalse(drafts.hasUnsavedAnswers("inspection"))
    }
}
