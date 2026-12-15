package de.dataport.argus.ui

import de.dataport.argus.domain.model.QuestionLayout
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
}
