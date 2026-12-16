package de.dataport.argus.ui

import de.dataport.argus.ai.retrieval.AiInspectionContext
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAssistantDockTest {
    @Test
    fun suggestionUsesVisibleSectionForOpenInspection() {
        val suggestion = assistantSuggestion(
            AiInspectionContext(
                status = "open",
                responseCount = 3,
                answeredQuestionCount = 2,
                sectionCount = 4,
                questionCount = 12,
                completedSectionCount = 1,
                activeSectionId = "gas_safety"
            )
        )

        assertTrue(suggestion.query.contains("gas_safety"))
        assertTrue(suggestion.label.contains("Offene Prüfpunkte"))
    }

    @Test
    fun completedInspectionGetsSummarySuggestion() {
        val suggestion = assistantSuggestion(
            AiInspectionContext(
                status = "open",
                responseCount = 12,
                answeredQuestionCount = 12,
                sectionCount = 4,
                questionCount = 12,
                completedSectionCount = 4
            )
        )

        assertTrue(suggestion.label.contains("zusammenfassen"))
        assertFalse(suggestion.query.contains("offene"))
    }
}
