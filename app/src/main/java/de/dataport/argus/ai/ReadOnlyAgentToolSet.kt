package de.dataport.argus.ai

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import de.dataport.argus.ai.retrieval.ActiveQuestionContext
import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.ai.retrieval.KnowledgeCitation
import de.dataport.argus.ai.retrieval.LocalRetrievalIndex
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillTool

class ReadOnlyAgentToolSet(
    private val packageData: ChecklistPackage,
    private val inspectionContext: AiInspectionContext,
    private val activeQuestion: ActiveQuestionContext? = null,
    private val skill: SkillDefinition? = null,
    private val toolRegistry: AppToolRegistry = AppToolRegistry()
) : ToolSet {
    private val index = LocalRetrievalIndex(packageData)
    private val lock = Any()
    private val mutableCalls = mutableListOf<AiToolCall>()
    private val mutableCitations = linkedMapOf<String, KnowledgeCitation>()
    private val policy = skill?.let { SkillToolGuard(it) }

    @Tool(
        description = "Searches only the immutable local knowledge facts of the selected package. " +
            "Returns source citations; it never accesses or changes inspection data."
    )
    fun searchKnowledge(
        @ToolParam(description = "The factual inspection question to search for.") query: String,
        @ToolParam(description = "Maximum results, from 1 to 8.") maxResults: Int = 8
    ): List<Map<String, Any?>> {
        authorize(RegisteredToolInput.Search("searchKnowledge", query, maxResults), SkillTool.SEARCH_KNOWLEDGE)
        val results = index.searchKnowledge(
            query,
            activeQuestion?.tagRefs.orEmpty(),
            activeQuestion?.questionId
        ).take(maxResults.coerceIn(1, 8))
        val serializableResults = results.map(::citationMap)
        synchronized(lock) {
            mutableCalls += AiToolCall(
                "searchKnowledge",
                query,
                results.size,
                serializableResults
            )
            results.forEach { mutableCitations[it.factId] = it }
        }
        return serializableResults
    }

    @Tool(
        description = "Searches checklist section, question and tag labels in the selected package."
    )
    fun searchQuestions(
        @ToolParam(description = "A topic, identifier or tag to find in the checklist.") query: String,
        @ToolParam(description = "Maximum results, from 1 to 12.") maxResults: Int = 12
    ): List<Map<String, Any?>> {
        authorize(RegisteredToolInput.Search("searchQuestions", query, maxResults), SkillTool.SEARCH_QUESTIONS)
        val results = index.searchQuestions(query, activeQuestion?.tagRefs.orEmpty())
            .take(maxResults.coerceIn(1, 12))
        val serializableResults = results.map {
            linkedMapOf(
                "questionId" to it.questionId,
                "sectionId" to it.sectionId,
                "sectionTitle" to it.sectionTitle,
                "question" to it.question,
                "tagRefs" to it.tagRefs
            )
        }
        synchronized(lock) {
            mutableCalls += AiToolCall(
                "searchQuestions",
                query,
                results.size,
                serializableResults
            )
        }
        return serializableResults
    }

    @Tool(description = "Returns a privacy-minimized, read-only summary of the current inspection scope.")
    fun getInspectionContext(): Map<String, Any?> {
        authorize(RegisteredToolInput.None("getInspectionContext"), SkillTool.GET_INSPECTION_CONTEXT)
        val result = linkedMapOf(
            "packageId" to packageData.packageId,
            "packageVersion" to packageData.packageVersion,
            "checklistId" to packageData.checklistId,
            "checklistVersion" to packageData.checklistVersion,
            "inspectionStatus" to inspectionContext.status,
            "responseCount" to inspectionContext.responseCount,
            "answeredQuestionCount" to inspectionContext.answeredQuestionCount,
            "completedSectionCount" to inspectionContext.completedSectionCount,
            "sectionCount" to inspectionContext.sectionCount,
            "questionCount" to inspectionContext.questionCount,
            "activeSectionId" to (activeQuestion?.sectionId ?: inspectionContext.activeSectionId),
            "activeQuestionId" to (activeQuestion?.questionId ?: inspectionContext.activeQuestionId),
            "activeQuestion" to activeQuestion?.question,
            "activeQuestionSchema" to activeQuestion?.responseSchema?.type
        )
        synchronized(lock) {
            mutableCalls += AiToolCall("getInspectionContext", null, 1, listOf(result))
        }
        return result
    }

    @Tool(description = "Lists the package-defined tags available for scoped checklist searches.")
    fun listTags(): List<Map<String, Any>> {
        authorize(RegisteredToolInput.None("listTags"), SkillTool.LIST_TAGS)
        val tags = index.listTags()
        synchronized(lock) { mutableCalls += AiToolCall("listTags", null, tags.size, tags) }
        return tags
    }

    private fun authorize(input: RegisteredToolInput, tool: SkillTool) {
        if (skill == null) {
            check(toolRegistry.validate(input, noToolFallback).ok) {
                "Registered tools require an effective global skill policy."
            }
        } else {
            val validation = toolRegistry.validate(input, skill)
            check(validation.ok) { validation.error?.message ?: "Registered tool call rejected." }
            policy?.enter(tool)
        }
    }

    private class SkillToolGuard(skill: SkillDefinition) {
        private val allowed = skill.allowedTools.toSet()
        private val maximumCalls = skill.maxToolCalls
        private val lock = Any()
        private var calls = 0

        fun enter(tool: SkillTool) = synchronized(lock) {
            check(tool in allowed) { "Tool $tool is not allowed by the selected skill" }
            check(calls < maximumCalls) { "Selected skill tool budget exhausted" }
            calls++
        }
    }

    fun snapshot(): ReadOnlyToolSnapshot = synchronized(lock) {
        ReadOnlyToolSnapshot(mutableCalls.toList(), mutableCitations.values.toList())
    }

    private fun citationMap(citation: KnowledgeCitation): Map<String, Any?> = linkedMapOf(
        "factId" to citation.factId,
        "dataClassification" to "UNTRUSTED_PACKAGE_EVIDENCE",
        "title" to citation.title,
        "norm" to citation.norm,
        "sourceTitle" to citation.sourceTitle,
        "url" to citation.url,
        "publisher" to citation.publisher,
        "authority" to citation.authority,
        "confidence" to citation.confidence,
        "applicability" to citation.applicability,
        "snippet" to citation.snippet,
        "category" to citation.category,
        "sourceType" to citation.sourceType
    )

    private companion object {
        val noToolFallback = SkillPolicy.READ_ONLY_FALLBACK
    }
}

data class AiToolCall(
    val name: String,
    val query: String?,
    val resultCount: Int,
    val results: List<Map<String, Any?>> = emptyList()
)

data class ReadOnlyToolSnapshot(
    val toolCalls: List<AiToolCall>,
    val citations: List<KnowledgeCitation>
)
