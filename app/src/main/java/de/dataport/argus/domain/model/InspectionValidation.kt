package de.dataport.argus.domain.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull

object InspectionValidation {
    fun sectionWarnings(
        questions: List<Question>,
        answers: Map<String, Map<String, String>>,
        questionIdsWithMedia: Set<String>,
        schemaTypes: Map<String, String> = emptyMap()
    ): List<String> = buildList {
        questions.forEach { question ->
            val fields = answers[question.id].orEmpty()
            val answer = fields["answer"].orEmpty()
            val actualFinding = fields["finding"].orEmpty()
            val reason = fields["reason"].orEmpty()
            val evidence = fields["evidence"].orEmpty()
            val serious = fields["assessment"] == "Erhebliche Abweichung"
            val answered = when (schemaTypes[question.responseSchema]) {
                "media_collection" -> question.id in questionIdsWithMedia
                "checkbox_group" -> runCatching {
                    (Json.parseToJsonElement(answer) as? JsonArray)?.isNotEmpty() == true
                }.getOrDefault(false)
                else -> answer.isNotBlank() && answer != JsonNull.toString()
            }
            if (question.required && !answered) add("${question.id}: Pflichtantwort fehlt.")
            if (answer == "Abweichung" && actualFinding.isBlank()) {
                add("${question.id}: Abweichung ohne Feststellung.")
            }
            if (answer == "Nicht prüfbar" && reason.isBlank() && actualFinding.isBlank()) {
                add("${question.id}: Begründung für „Nicht prüfbar“ fehlt.")
            }
            if (serious && evidence.isBlank() && actualFinding.isBlank() && question.id !in questionIdsWithMedia) {
                add("${question.id}: Erhebliche Feststellung ohne Medien, Nachweis oder Begründung.")
            }
        }
    }
}
