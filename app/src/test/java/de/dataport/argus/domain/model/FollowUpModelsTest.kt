package de.dataport.argus.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowUpModelsTest {
    @Test
    fun enforcesKindsReferencesDueDatesAndCompletionEvidence() {
        validItem()
        assertThrows(IllegalArgumentException::class.java) {
            validItem(kind = "unknown")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validItem(title = "", description = "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validItem(questionId = "question", findingId = "finding")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validItem(dueDate = "31.12.2026")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validItem(status = "completed", evidence = " ")
        }
        validItem(status = "completed", evidence = "signed receipt")
    }

    @Test
    fun onlyAllowsDocumentedStatusTransitions() {
        assertTrue(FollowUpStatus.OPEN.canTransitionTo(FollowUpStatus.SUBMITTED))
        assertTrue(FollowUpStatus.SUBMITTED.canTransitionTo(FollowUpStatus.OPEN))
        assertTrue(FollowUpStatus.SUBMITTED.canTransitionTo(FollowUpStatus.COMPLETED))
        assertFalse(FollowUpStatus.COMPLETED.canTransitionTo(FollowUpStatus.CANCELLED))
        assertFalse(FollowUpStatus.CANCELLED.canTransitionTo(FollowUpStatus.OPEN))

        validateFollowUpTransition("open", "completed", "receipt")
        assertThrows(IllegalArgumentException::class.java) {
            validateFollowUpTransition("completed", "open", "receipt")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateFollowUpTransition("open", "completed", "")
        }
    }

    @Test
    fun exposesStableLabelsAndDisplayTitle() {
        assertTrue("action" == FollowUpKind.ACTION.value)
        assertTrue("Dokument" == FollowUpKind.DOCUMENT.label)
        assertTrue("Offen" == FollowUpStatus.OPEN.label)
        assertTrue("Description" == followUpTitle(" ", " Description "))
    }

    private fun validItem(
        kind: String = "action",
        title: String = "Action",
        description: String = "",
        questionId: String? = null,
        findingId: String? = null,
        status: String = "open",
        dueDate: String = "2026-12-31",
        evidence: String = ""
    ) = validateFollowUp(
        kind, title, description, questionId, findingId, status, dueDate, evidence
    )
}
