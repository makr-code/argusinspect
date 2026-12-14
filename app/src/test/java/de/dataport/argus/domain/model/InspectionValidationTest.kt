package de.dataport.argus.domain.model

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class InspectionValidationTest {
    private val question = Question(
        id = "q1",
        question = "Prüffrage?",
        responseSchema = "status",
        required = true
    )

    @Test
    fun flagsMissingRequiredAnswerAndDeviationFinding() {
        val warnings = InspectionValidation.sectionWarnings(
            listOf(question),
            mapOf("q1" to mapOf("answer" to "Abweichung")),
            emptySet()
        )
        assertFalse(warnings.any { it.contains("Pflichtantwort fehlt") })
        assertTrue(warnings.any { it.contains("Abweichung ohne Feststellung") })
    }

    @Test
    fun requiresReasonForNotCheckableAndEvidenceForSeriousFinding() {
        val warnings = InspectionValidation.sectionWarnings(
            listOf(question),
            mapOf(
                "q1" to mapOf(
                    "answer" to "Nicht prüfbar",
                    "assessment" to "Erhebliche Abweichung"
                )
            ),
            emptySet()
        )
        assertTrue(warnings.any { it.contains("Begründung") })
        assertTrue(warnings.any { it.contains("Erhebliche Feststellung") })
    }

    @Test
    fun acceptsSeriousFindingWithMediaOrEvidence() {
        val mediaWarnings = InspectionValidation.sectionWarnings(
            listOf(question),
            mapOf("q1" to mapOf("answer" to "Abweichung", "assessment" to "Erhebliche Abweichung")),
            setOf("q1")
        )
        val evidenceWarnings = InspectionValidation.sectionWarnings(
            listOf(question),
            mapOf("q1" to mapOf(
                "answer" to "Abweichung",
                "assessment" to "Erhebliche Abweichung",
                "evidence" to "Bescheid Seite 2",
                "finding" to "Abweichung beschrieben"
            )),
            emptySet()
        )
        assertFalse(mediaWarnings.any { it.contains("Erhebliche Feststellung") })
        assertFalse(evidenceWarnings.any { it.contains("Erhebliche Feststellung") })
    }

    @Test
    fun requiresNonemptyCheckboxGroupAndMediaForMandatoryFields() {
        val group = question.copy(id = "group", responseSchema = "choices")
        val media = question.copy(id = "media", responseSchema = "photos")
        val schemas = mapOf("choices" to "checkbox_group", "photos" to "media_collection")
        val warnings = InspectionValidation.sectionWarnings(
            listOf(group, media),
            mapOf("group" to mapOf("answer" to "[]")),
            emptySet(),
            schemas
        )
        assertTrue(warnings.any { it.startsWith("group:") })
        assertTrue(warnings.any { it.startsWith("media:") })
        val valid = InspectionValidation.sectionWarnings(
            listOf(group, media),
            mapOf("group" to mapOf("answer" to "[\"A\"]")),
            setOf("media"),
            schemas
        )
        assertTrue(valid.isEmpty())
    }

    @Test
    fun persistedAnswersRejectInvalidSchemaValues() {
        val questions = listOf(
            question.copy(id = "choice", responseSchema = "choice"),
            question.copy(id = "group", responseSchema = "group"),
            question.copy(id = "flag", responseSchema = "flag"),
            question.copy(id = "count", responseSchema = "count"),
            question.copy(id = "date", responseSchema = "date", required = false)
        )
        val schemas = mapOf(
            "choice" to FieldSchema("radio", options = listOf("A", "B")),
            "group" to FieldSchema("checkbox_group", options = listOf("A", "B")),
            "flag" to FieldSchema("checkbox"),
            "count" to FieldSchema("integer"),
            "date" to FieldSchema("date")
        )
        val invalid = InspectionValidation.persistedSectionWarnings(
            questions, mapOf(
                "choice" to mapOf("answer" to "\"C\""),
                "group" to mapOf("answer" to "[null, \"C\"]"),
                "flag" to mapOf("answer" to "\"false\""),
                "count" to mapOf("answer" to "\"1.5\""),
                "date" to mapOf("answer" to "\"2025-02-30\"")
            ), emptySet(), schemas
        )
        questions.forEach { question ->
            assertTrue(invalid.any { it.startsWith("${question.id}:") && it.contains("Ungültige") })
        }
        val valid = InspectionValidation.persistedSectionWarnings(
            questions, mapOf(
                "choice" to mapOf("answer" to "\"A\""),
                "group" to mapOf("answer" to "[\"A\"]"),
                "flag" to mapOf("answer" to "false"),
                "count" to mapOf("answer" to "\"42\""),
                "date" to mapOf("answer" to "\"2024-02-29\"")
            ), emptySet(), schemas
        )
        assertTrue(valid.isEmpty())
    }

    @Test
    fun missingOrMalformedPersistedAnswersAreNotAccepted() {
        val schemas = mapOf("status" to FieldSchema("text"))
        listOf("null", "{}", "not-json").forEach { raw ->
            val warnings = InspectionValidation.persistedSectionWarnings(
                listOf(question), mapOf("q1" to mapOf("answer" to raw)), emptySet(), schemas
            )
            assertTrue(warnings.isNotEmpty())
        }
        assertTrue(InspectionValidation.persistedSectionWarnings(
            listOf(question), emptyMap(), emptySet(), emptyMap()
        ).any { it.contains("Antwortschema fehlt") })
    }

    @Test
    fun nullFollowUpDoesNotSatisfyDeviationRequirements() {
        val warnings = InspectionValidation.persistedSectionWarnings(
            listOf(question),
            mapOf("q1" to mapOf("answer" to "\"Abweichung\"", "finding" to "null")),
            emptySet(),
            mapOf("status" to FieldSchema("radio", options = listOf("Abweichung")))
        )
        assertTrue(warnings.any { it.contains("Abweichung ohne Feststellung") })
    }

    @Test
    fun incompleteIntegerIsNotMistakenForLastValidAnswer() {
        val number = question.copy(responseSchema = "number")
        val schemas = mapOf("number" to FieldSchema("integer"))
        val warnings = InspectionValidation.persistedSectionWarnings(
            listOf(number), mapOf("q1" to mapOf("answer" to "\"-\"")), emptySet(), schemas
        )
        assertTrue(warnings.any { it.contains("Ungültige Antwort") })
    }

    @Test
    fun seriousDynamicFindingRequiresEvidenceReasonOrMedia() {
        fun warnings(evidence: String = "", reason: String = "", media: Boolean = false) =
            InspectionValidation.findingWarnings("Ort", "Erhebliche Abweichung", evidence, reason, media)
        assertTrue(warnings().isNotEmpty())
        assertTrue(warnings(evidence = "Nachweis").isEmpty())
        assertTrue(warnings(reason = "Begründung").isEmpty())
        assertTrue(warnings(media = true).isEmpty())
        assertTrue(InspectionValidation.findingWarnings("Ort", "Abweichung", "", "", false).isEmpty())
    }
}
