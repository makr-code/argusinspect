package de.dataport.argus.domain.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalTime

object InspectionValidation {
    fun findingWarnings(
        label: String,
        assessment: String,
        evidence: String,
        reason: String,
        hasMedia: Boolean
    ): List<String> =
        if (assessment == "Erhebliche Abweichung" && evidence.isBlank() && reason.isBlank() && !hasMedia) {
            listOf("$label: Erhebliche Feststellung ohne Medien, Nachweis oder Begründung.")
        } else emptyList()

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
                    (Json.parseToJsonElement(answer) as? JsonArray)?.any {
                        it is JsonPrimitive && it.isString && it.content.isNotBlank()
                    } == true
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

    fun persistedSectionWarnings(
        questions: List<Question>,
        answers: Map<String, Map<String, String>>,
        questionIdsWithMedia: Set<String>,
        schemas: Map<String, FieldSchema>
    ): List<String> {
        val decoded = answers.mapValues { (_, fields) ->
            fields.mapValues { (field, raw) ->
                runCatching {
                    val value = Json.parseToJsonElement(raw)
                    when {
                        value == JsonNull -> ""
                        value is JsonPrimitive && value.isString -> value.content
                        field == "answer" -> value.toString()
                        else -> ""
                    }
                }.getOrDefault("")
            }
        }
        return buildList {
            addAll(sectionWarnings(questions, decoded, questionIdsWithMedia, schemas.mapValues { it.value.type }))
            questions.forEach { question ->
                val schema = schemas[question.responseSchema]
                if (schema == null) {
                    add("${question.id}: Antwortschema fehlt.")
                    return@forEach
                }
                val raw = answers[question.id]?.get("answer") ?: return@forEach
                val value = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
                if (value == JsonNull) return@forEach
                val valid = when (schema.type) {
                    "media_collection" -> true
                    "checkbox_group" -> value is JsonArray && value.all {
                        it is JsonPrimitive && it.isString && it.content.isNotBlank() &&
                            it.content in schema.options
                    }
                    "checkbox" -> value is JsonPrimitive && !value.isString &&
                        value.content in setOf("true", "false")
                    "integer" -> value is JsonPrimitive && value.content.let {
                        it.isBlank() || it.toLongOrNull() != null
                    }
                    "radio", "dropdown" -> value is JsonPrimitive && value.isString &&
                        (value.content.isBlank() || value.content in schema.options)
                    "date" -> value is JsonPrimitive && value.isString &&
                        (value.content.isBlank() || runCatching { LocalDate.parse(value.content) }.isSuccess)
                    "time" -> value is JsonPrimitive && value.isString &&
                        (value.content.isBlank() || runCatching { LocalTime.parse(value.content) }.isSuccess)
                    else -> value is JsonPrimitive && value.isString
                }
                if (!valid) add("${question.id}: Ungültige Antwort für das Antwortschema.")
            }
        }
    }
}
