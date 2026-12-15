package de.dataport.argus.ui

import de.dataport.argus.domain.model.QuestionLayout
import de.dataport.argus.domain.model.SectionSummaryField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionPresentationTest {
    @Test
    fun `segmented answers are derived from schema type and layout`() {
        assertTrue(usesSegmentedAnswerControl("radio", QuestionLayout.COMPACT))
        assertTrue(usesSegmentedAnswerControl("checkbox_group", QuestionLayout.COMPACT))
        assertFalse(usesSegmentedAnswerControl("textarea", QuestionLayout.COMPACT))
        assertFalse(usesSegmentedAnswerControl("radio", QuestionLayout.EXPANDED))
    }

    @Test
    fun `option count and text length never change the answer control`() {
        assertTrue(usesSegmentedAnswerControl("radio", QuestionLayout.COMPACT))
        assertTrue(usesSegmentedAnswerControl("checkbox_group", QuestionLayout.COMPACT))
    }

    @Test
    fun `section summary renders only configured fields`() {
        assertEquals(
            "2/4 · Abweichungen: 1",
            sectionSummary(
                listOf(SectionSummaryField.PROGRESS, SectionSummaryField.DEVIATIONS),
                "bearbeitet",
                2,
                4,
                1,
                1,
                1
            )
        )
    }
}
