package de.dataport.argus.ui

import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.TagCategory
import de.dataport.argus.domain.model.TagDefinition
import org.junit.Assert.assertEquals
import org.junit.Test

class TagFilterTest {
    private val categories = listOf(
        TagCategory(
            "bereich",
            "Bereich",
            false,
            listOf(TagDefinition("anlage", "Anlage"), TagDefinition("buero", "Büro"))
        ),
        TagCategory(
            "thema",
            "Thema",
            true,
            listOf(TagDefinition("sicherheit", "Sicherheit"), TagDefinition("unterlagen", "Unterlagen"))
        )
    )
    private val questions = listOf(
        Question("q1", "Fluchtwege prüfen", tagRefs = listOf("bereich.anlage", "thema.sicherheit"), responseSchema = "text"),
        Question("q2", "Unterlagen prüfen", tagRefs = listOf("bereich.buero", "thema.unterlagen"), responseSchema = "text"),
        Question("q3", "Anlage dokumentieren", tagRefs = listOf("bereich.anlage"), responseSchema = "text")
    )

    @Test
    fun `combines tags with or in and and across categories`() {
        assertEquals(
            listOf("q1"),
            filterQuestions(
                questions,
                tagCategories = categories,
                selectedTags = mapOf(
                    "bereich" to setOf("bereich.anlage"),
                    "thema" to setOf("thema.sicherheit", "thema.unterlagen")
                )
            ).map { it.id }
        )
        assertEquals(
            listOf("q1", "q2"),
            filterQuestions(
                questions,
                tagCategories = categories,
                selectedTags = mapOf("thema" to setOf("thema.sicherheit", "thema.unterlagen"))
            ).map { it.id }
        )
    }

    @Test
    fun `searches question section category and tag labels and sorts`() {
        assertEquals(listOf("q1"), filterQuestions(
            questions,
            sectionTitle = "Organisation",
            tagCategories = categories,
            query = "sicherheit"
        ).map { it.id })
        assertEquals(listOf("q3", "q1", "q2"), filterQuestions(
            questions,
            tagCategories = categories,
            alphabetical = true
        ).map { it.id })
    }
}
