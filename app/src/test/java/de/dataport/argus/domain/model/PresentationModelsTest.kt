package de.dataport.argus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.Json

class PresentationModelsTest {
    @Test
    fun resolvesQuestionAndSectionOverridesInStablePriorityOrder() {
        val packageModel = ChecklistPackage(
            packageId = "package",
            packageVersion = "1",
            title = "Titel",
            facilityId = "facility",
            facilityName = "Anlage",
            location = "Ort",
            permitNumber = "123",
            checklistId = "checklist",
            checklistVersion = "1",
            sections = listOf(
                Section(
                    "A",
                    "Abschnitt A",
                    listOf(
                        Question("q1", "Frage", responseSchema = "text"),
                        Question("q2", "Weitere Frage", responseSchema = "text")
                    )
                )
            ),
            schemas = mapOf("text" to FieldSchema("text")),
            presentation = PresentationDefinition(
                schemaVersion = "1.0",
                inspection = InspectionPresentationDefinition(
                    sectionLayout = SectionLayout.SEQUENTIAL,
                    sectionDefaultExpanded = true
                ),
                sectionDefaults = SectionPresentationRule(
                    container = PresentationContainer.PLAIN,
                    summaryFields = listOf(SectionSummaryField.PROGRESS)
                ),
                sectionOverrides = mapOf(
                    "A" to SectionPresentationRule(container = PresentationContainer.CARD)
                ),
                questionDefaults = QuestionPresentationRule(
                    authorityData = DisclosurePresentation.COLLAPSIBLE,
                    layout = QuestionLayout.COMPACT,
                    mediaActions = listOf(MediaActionPresentation.DOCUMENT)
                ),
                questionOverrides = mapOf(
                    "q1" to QuestionPresentationRule(
                        authorityData = DisclosurePresentation.EXPANDED,
                        layout = QuestionLayout.EXPANDED,
                        priority = PresentationPriority.HIGH
                    )
                )
            ),
            databaseContract = "{}",
            mediaContract = "{}"
        )

        val plan = packageModel.presentationPlan()

        assertEquals(SectionLayout.SEQUENTIAL, plan.sectionLayout)
        assertEquals(PresentationContainer.CARD, plan.sections.getValue("A").container)
        assertTrue(plan.sections.getValue("A").initiallyExpanded)
        assertEquals(
            listOf(SectionSummaryField.PROGRESS),
            plan.sections.getValue("A").summaryFields
        )
        assertEquals(DisclosurePresentation.EXPANDED, plan.questions.getValue("q1").authorityData)
        assertEquals(setOf(MediaActionPresentation.DOCUMENT), plan.questions.getValue("q1").mediaActions)
        assertEquals(PresentationPriority.HIGH, plan.questions.getValue("q1").priority)
        assertEquals(QuestionLayout.EXPANDED, plan.questions.getValue("q1").layout)
        assertEquals(QuestionLayout.COMPACT, plan.questions.getValue("q2").layout)
        assertEquals(
            QuestionLayout.EXPANDED,
            packageModel.copy(presentation = defaultPresentationDefinition())
                .presentationPlan().questions.getValue("q1").layout
        )
        assertEquals(
            PresentationContainer.PLAIN,
            packageModel.copy(presentation = defaultPresentationDefinition())
                .presentationPlan().sections.getValue("A").container
        )
    }

    @Test
    fun decodesLegacyRoomJsonWithSafePresentationDefaults() {
        val packageModel = Json.decodeFromString<ChecklistPackage>(
            """
            {
              "packageId":"package",
              "packageVersion":"1",
              "title":"Titel",
              "facilityId":"facility",
              "facilityName":"Anlage",
              "location":"Ort",
              "permitNumber":"123",
              "checklistId":"checklist",
              "checklistVersion":"1",
              "sections":[],
              "schemas":{},
              "uiDefinition":"layout: accordion",
              "databaseContract":"{}",
              "mediaContract":"{}"
            }
            """.trimIndent()
        )

        assertEquals("1.0", packageModel.presentation.schemaVersion)
        assertEquals(SectionLayout.ACCORDION, packageModel.presentationPlan().sectionLayout)
    }
}
