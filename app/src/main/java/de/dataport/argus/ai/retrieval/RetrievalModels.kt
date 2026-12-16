package de.dataport.argus.ai.retrieval

import de.dataport.argus.domain.model.FieldSchema

data class KnowledgeCitation(
    val factId: String,
    val title: String,
    val norm: String?,
    val sourceTitle: String,
    val url: String?,
    val publisher: String,
    val authority: Int,
    val confidence: String,
    val applicability: String,
    val snippet: String,
    val category: String = "",
    val sourceType: String = ""
)

data class QuestionSearchResult(
    val questionId: String,
    val sectionId: String,
    val sectionTitle: String,
    val question: String,
    val tagRefs: List<String>
)

data class AiInspectionContext(
    val status: String,
    val responseCount: Int,
    val answeredQuestionCount: Int,
    val sectionCount: Int,
    val questionCount: Int,
    val completedSectionCount: Int,
    val activeSectionId: String? = null,
    val activeQuestionId: String? = null,
    val inspectionId: String = "",
    val findingIds: Set<String> = emptySet()
)

data class ActiveQuestionContext(
    val sectionId: String,
    val sectionTitle: String,
    val questionId: String,
    val question: String,
    val tagRefs: List<String>,
    val responseSchema: FieldSchema?
)
