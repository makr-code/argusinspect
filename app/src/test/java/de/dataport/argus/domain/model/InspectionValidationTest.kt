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
}
