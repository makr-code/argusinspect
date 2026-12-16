package de.dataport.argus.ai.retrieval

import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.KnowledgeFact
import de.dataport.argus.domain.model.Question
import java.text.Normalizer
import java.util.Locale

class LocalRetrievalIndex(private val packageData: ChecklistPackage) {
    private val tagLabels = packageData.tagCategories
        .flatMap { it.tags }
        .associate { it.id to it.label }

    fun searchKnowledge(
        query: String,
        tags: List<String> = emptyList(),
        questionId: String? = null
    ): List<KnowledgeCitation> {
        val terms = tokens(query)
        if (terms.isEmpty() && tags.isEmpty() && questionId == null) return emptyList()
        val normalizedTags = tags.map(::normalize).toSet()
        return packageData.knowledgeFacts
            .map { fact ->
                fact to knowledgeScore(fact, query, terms, normalizedTags, questionId)
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<KnowledgeFact, Int>> { it.second }
                    .thenByDescending { it.first.authorityLevel }
                    .thenBy { it.first.id }
            )
            .take(8)
            .map { (fact, _) -> fact.toCitation() }
    }

    fun searchQuestions(
        query: String,
        tags: List<String> = emptyList()
    ): List<QuestionSearchResult> {
        val terms = tokens(query)
        if (terms.isEmpty() && tags.isEmpty()) return emptyList()
        val normalizedTags = tags.map(::normalize).toSet()
        return packageData.sections
            .flatMap { section ->
                section.questions.map { question ->
                    Triple(section, question, questionScore(
                        section.id,
                        section.title,
                        question,
                        query,
                        terms,
                        normalizedTags
                    ))
                }
            }
            .filter { it.third > 0 }
            .sortedWith(
                compareByDescending<Triple<de.dataport.argus.domain.model.Section, Question, Int>> {
                    it.third
                }.thenBy { it.first.id }.thenBy { it.second.id }
            )
            .take(12)
            .map { (section, question, _) ->
                QuestionSearchResult(
                    question.id,
                    section.id,
                    section.title,
                    question.question,
                    question.tagRefs
                )
            }
    }

    fun listTags(): List<Map<String, Any>> = packageData.tagCategories.map { category ->
        mapOf(
            "id" to category.id,
            "label" to category.label,
            "tags" to category.tags.map { tag -> mapOf("id" to tag.id, "label" to tag.label) }
        )
    }

    private fun knowledgeScore(
        fact: KnowledgeFact,
        rawQuery: String,
        terms: Set<String>,
        tags: Set<String>,
        questionId: String?
    ): Int {
        var score = 0
        if (questionId != null && questionId in fact.questionIds) score += 40
        val factTags = relatedQuestionTags(fact.questionIds)
        if (tags.isNotEmpty()) score += tags.count { it in factTags } * 20
        score += phraseScore(rawQuery, fact.title, 8)
        score += phraseScore(rawQuery, fact.summary, 5)
        score += phraseScore(rawQuery, fact.category, 5)
        score += phraseScore(rawQuery, fact.sourceTitle, 3)
        score += phraseScore(rawQuery, fact.publisher, 2)
        score += phraseScore(rawQuery, fact.normReference, 7)
        score += fieldScore(terms, fact.title, 7)
        score += fieldScore(terms, fact.summary, 4)
        score += fieldScore(terms, fact.category, 3)
        score += fieldScore(terms, fact.sourceTitle, 2)
        score += fieldScore(terms, fact.publisher, 1)
        score += fieldScore(terms, fact.normReference, 5)
        score += fact.evidenceHints.sumOf { fieldScore(terms, it, 2) }
        return score
    }

    private fun questionScore(
        sectionId: String,
        sectionTitle: String,
        question: Question,
        rawQuery: String,
        terms: Set<String>,
        tags: Set<String>
    ): Int {
        val labelValues = question.tagRefs.map { tagLabels[it].orEmpty() }
        val tagText = (question.tagRefs + labelValues).joinToString(" ")
        val normalizedTagText = normalize(tagText)
        var score = tags.count { normalizedTagText.contains(it) } * 20
        score += phraseScore(rawQuery, question.id, 10)
        score += phraseScore(rawQuery, sectionId, 6)
        score += phraseScore(rawQuery, sectionTitle, 6)
        score += phraseScore(rawQuery, question.question, 8)
        score += phraseScore(rawQuery, tagText, 5)
        score += fieldScore(terms, question.id, 10)
        score += fieldScore(terms, sectionId, 5)
        score += fieldScore(terms, sectionTitle, 5)
        score += fieldScore(terms, question.question, 6)
        score += fieldScore(terms, tagText, 4)
        return score
    }

    private fun relatedQuestionTags(questionIds: List<String>): Set<String> = questionIds
        .flatMap { id ->
            packageData.sections.asSequence()
                .flatMap { it.questions.asSequence() }
                .firstOrNull { it.id == id }
                ?.tagRefs
                .orEmpty()
        }
        .flatMap { ref -> listOf(normalize(ref), normalize(tagLabels[ref].orEmpty())) }
        .filter { it.isNotBlank() }
        .toSet()

    private fun KnowledgeFact.toCitation() = KnowledgeCitation(
        factId = id,
        title = title,
        norm = normReference,
        sourceTitle = sourceTitle,
        url = sourceUrl,
        publisher = publisher,
        authority = authorityLevel,
        confidence = confidence,
        applicability = applicability,
        snippet = summary.take(320),
        category = category,
        sourceType = sourceType
    )

    private companion object {
        fun normalize(value: String?): String = Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFD)
            .lowercase(Locale.ROOT)
            .replace(Regex("\\p{Mn}+"), "")

        fun tokens(value: String): Set<String> = normalize(value)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .toSet()

        fun phraseScore(query: String, value: String?, weight: Int): Int {
            val phrase = normalize(query).trim()
            val normalized = normalize(value)
            return if (phrase.length >= 3 && normalized.contains(phrase)) weight else 0
        }

        fun fieldScore(terms: Set<String>, value: String?, weight: Int): Int {
            val normalized = normalize(value)
            return terms.count { normalized.contains(it) } * weight
        }
    }
}
