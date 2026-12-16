package de.dataport.argus.ai.retrieval

import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.KnowledgeFact
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.Section
import de.dataport.argus.domain.model.TagCategory
import de.dataport.argus.domain.model.TagDefinition
import de.dataport.argus.domain.model.defaultPresentationDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRetrievalIndexTest {
    @Test
    fun `knowledge search ranks active question relation and returns citations`() {
        val index = LocalRetrievalIndex(packageWithKnowledge())

        val results = index.searchKnowledge("Überwachung", questionId = "q-sensors")

        assertEquals("fact-monitoring", results.first().factId)
        assertEquals("BImSchG § 29", results.first().norm)
        assertEquals("Behörde", results.first().publisher)
        assertTrue(results.first().snippet.isNotBlank())
        assertTrue(results.size <= 8)
    }

    @Test
    fun `tag filters find facts related to question tags`() {
        val index = LocalRetrievalIndex(packageWithKnowledge())

        val results = index.searchKnowledge("", tags = listOf("sensors.temperature"))

        assertEquals(listOf("fact-monitoring"), results.map { it.factId })
    }

    @Test
    fun `question search includes section question and tag labels`() {
        val index = LocalRetrievalIndex(packageWithKnowledge())

        val result = index.searchQuestions("Temperaturmessung")

        assertEquals("q-sensors", result.single().questionId)
        assertEquals("section-a", result.single().sectionId)
        assertEquals(listOf("sensors.temperature"), result.single().tagRefs)
    }

    private fun packageWithKnowledge() = ChecklistPackage(
        packageId = "package-a",
        packageVersion = "1",
        title = "Test",
        facilityId = "",
        facilityName = "",
        location = "",
        permitNumber = "",
        checklistId = "checklist-a",
        checklistVersion = "1",
        sections = listOf(
            Section(
                "section-a",
                "Überwachung",
                listOf(
                    Question(
                        id = "q-sensors",
                        question = "Werden Sensoren überwacht?",
                        tagRefs = listOf("sensors.temperature"),
                        responseSchema = "answer"
                    )
                )
            )
        ),
        schemas = emptyMap(),
        tagCategories = listOf(
            TagCategory(
                "sensors",
                "Sensorik",
                tags = listOf(TagDefinition("sensors.temperature", "Temperaturmessung"))
            )
        ),
        knowledgeFacts = listOf(
            KnowledgeFact(
                id = "fact-monitoring",
                title = "Überwachung der Messwerte",
                summary = "Messwerte sind nachweisbar zu überwachen.",
                category = "Überwachung",
                sourceTitle = "Leitfaden",
                publisher = "Behörde",
                sourceUrl = "https://example.invalid/leitfaden",
                normReference = "BImSchG § 29",
                sourceType = "authority",
                applicability = "general",
                authorityLevel = 4,
                confidence = "high",
                evidenceHints = listOf("Kalibrierprotokoll"),
                questionIds = listOf("q-sensors")
            ),
            KnowledgeFact(
                id = "fact-other",
                title = "Unabhängige Überwachung",
                summary = "Anderer Sachverhalt.",
                category = "Sonstiges",
                sourceTitle = "Sonstige Quelle",
                publisher = "Verband",
                sourceType = "secondary",
                applicability = "general",
                authorityLevel = 2,
                confidence = "medium",
                evidenceHints = emptyList(),
                questionIds = emptyList()
            )
        ),
        presentation = defaultPresentationDefinition(),
        databaseContract = "v1",
        mediaContract = "v1"
    )
}
