package de.dataport.argus.domain.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull

fun ChecklistPackage.initialResponses(): List<Pair<String, PackageAnswer>> {
    val sectionByQuestion = sections.flatMap { section ->
        section.questions.map { question -> question.id to section.id }
    }.toMap()
    return packageAnswers.mapNotNull { answer ->
        val sectionId = sectionByQuestion[answer.questionId] ?: return@mapNotNull null
        if (Json.parseToJsonElement(answer.valueJson) == JsonNull) return@mapNotNull null
        sectionId to answer
    }
}
