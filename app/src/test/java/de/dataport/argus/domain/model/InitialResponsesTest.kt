package de.dataport.argus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InitialResponsesTest {
    @Test
    fun keepsOnlyNonNullAnswersForQuestionsInThePackage() {
        val checklist = ChecklistPackage(
            packageId = "package",
            packageVersion = "1",
            title = "Titel",
            facilityId = "facility",
            facilityName = "Anlage",
            location = "Ort",
            permitNumber = "123",
            checklistId = "checklist",
            checklistVersion = "1",
            sections = listOf(Section("section", "Abschnitt", listOf(
                Question("question", "Frage", responseSchema = "text")
            ))),
            schemas = mapOf("text" to FieldSchema("text")),
            packageAnswers = listOf(
                PackageAnswer("question", "answer", "\"Ja\""),
                PackageAnswer("question", "finding", "null"),
                PackageAnswer("unknown", "answer", "\"Nein\"")
            ),
            presentation = PresentationDefinition(
                schemaVersion = "1.0",
                inspection = InspectionPresentationDefinition()
            ),
            databaseContract = "{}",
            mediaContract = "{}"
        )

        assertEquals(
            listOf("section" to PackageAnswer("question", "answer", "\"Ja\"")),
            checklist.initialResponses()
        )
    }
}
