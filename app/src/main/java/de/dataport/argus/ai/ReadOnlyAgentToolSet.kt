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
import de.dataport.argus.domain.model.FollowUpKind
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

class ReadOnlyAgentToolSet(
    private val packageData: ChecklistPackage,
    private val inspectionContext: AiInspectionContext,
    private val activeQuestion: ActiveQuestionContext? = null,
    private val skill: SkillDefinition? = null,
    private val toolRegistry: AppToolRegistry = AppToolRegistry(),
    private val requestId: String = UUID.randomUUID().toString()
) : ToolSet {
    private val index = LocalRetrievalIndex(packageData)
    private val lock = Any()
    private val mutableCalls = mutableListOf<AiToolCall>()
    private val mutableCitations = linkedMapOf<String, KnowledgeCitation>()
    private val mutableProposals = linkedMapOf<String, ProposalEnvelope>()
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

    @Tool(description = "Creates an uncommitted, editable finding proposal. It never writes to storage.")
    fun draftFinding(
        @ToolParam(description = "Finding category.") category: String,
        @ToolParam(description = "Location or asset.") location: String = "",
        @ToolParam(description = "Neutral proposed finding text.") text: String,
        @ToolParam(description = "Proposed operator statement.") operatorStatement: String = "",
        @ToolParam(description = "Evidence supporting the proposal.") evidence: String,
        @ToolParam(description = "Neutral assessment.") assessment: String = "",
        @ToolParam(description = "Proposed required action.") actionRequired: String = "",
        @ToolParam(description = "Responsible person, if known.") responsible: String = "",
        @ToolParam(description = "Due date as YYYY-MM-DD, if known.") dueDate: String = "",
        @ToolParam(description = "An existing package section ID.") sectionId: String,
        @ToolParam(description = "An optional existing question ID in that section.") questionId: String? = null,
        @ToolParam(description = "Fact IDs previously returned by searchKnowledge.") citationIds: List<String>
    ): Map<String, Any?> {
        val input = RegisteredToolInput.DraftFinding(
            category, location, text, operatorStatement, evidence, assessment,
            actionRequired, responsible, dueDate, sectionId, questionId, citationIds
        )
        authorize(input, SkillTool.DRAFT_FINDING)
        val proposal = FindingProposal(
            category = category.trim(),
            location = location.trim(),
            text = text.trim(),
            operatorStatement = operatorStatement.trim(),
            evidence = evidence.trim(),
            assessment = assessment.trim(),
            actionRequired = actionRequired.trim(),
            responsible = responsible.trim(),
            dueDate = dueDate.trim(),
            sectionId = sectionId,
            questionId = questionId,
            proposalId = UUID.randomUUID().toString(),
            citationIds = citationIds.distinct(),
            sourceSkillId = requireNotNull(skill).id,
            requestId = requestId,
            inspectionId = inspectionContext.inspectionId,
            createdAt = Instant.now().toString()
        )
        validateProposal(proposal)
        return recordProposal(ProposalEnvelope(proposal.proposalId, "finding", proposal), "draftFinding")
    }

    @Tool(description = "Creates an uncommitted, editable follow-up proposal. It never writes to storage.")
    fun draftFollowUp(
        @ToolParam(description = "action or document.") kind: String,
        @ToolParam(description = "Short title.") title: String = "",
        @ToolParam(description = "Proposed follow-up description.") description: String = "",
        @ToolParam(description = "Responsible person, if known.") responsible: String = "",
        @ToolParam(description = "Due date as YYYY-MM-DD, if known.") dueDate: String = "",
        @ToolParam(description = "Optional existing question ID.") questionId: String? = null,
        @ToolParam(description = "Optional existing finding ID.") findingId: String? = null,
        @ToolParam(description = "Evidence supporting the proposal.") evidence: String,
        @ToolParam(description = "Fact IDs previously returned by searchKnowledge.") citationIds: List<String>
    ): Map<String, Any?> {
        val input = RegisteredToolInput.DraftFollowUp(
            kind, title, description, responsible, dueDate, questionId, findingId,
            evidence, citationIds
        )
        authorize(input, SkillTool.DRAFT_FOLLOW_UP)
        val proposal = FollowUpProposal(
            kind = kind,
            title = title.trim(),
            description = description.trim(),
            responsible = responsible.trim(),
            dueDate = dueDate.trim(),
            questionId = questionId,
            findingId = findingId,
            proposalId = UUID.randomUUID().toString(),
            citationIds = citationIds.distinct(),
            evidence = evidence.trim(),
            sourceSkillId = requireNotNull(skill).id,
            requestId = requestId,
            inspectionId = inspectionContext.inspectionId,
            createdAt = Instant.now().toString()
        )
        validateProposal(proposal)
        return recordProposal(ProposalEnvelope(proposal.proposalId, "followUp", proposal), "draftFollowUp")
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
        ReadOnlyToolSnapshot(
            mutableCalls.toList(),
            mutableCitations.values.toList(),
            mutableProposals.values.toList()
        )
    }

    private fun recordProposal(envelope: ProposalEnvelope, toolName: String): Map<String, Any?> =
        synchronized(lock) {
            check(mutableProposals.size < requireNotNull(skill).maxClaims) {
                "Proposal limit exceeded."
            }
            mutableProposals[envelope.id] = envelope
            val serializable = envelope.serializable()
            mutableCalls += AiToolCall(toolName, null, 1, listOf(serializable))
            serializable
        }

    private fun validateProposal(proposal: AiProposal) {
        require(inspectionContext.inspectionId.isNotBlank()) {
            "A proposal requires an explicit inspection scope."
        }
        val cited = synchronized(lock) {
            proposal.citationIds.mapNotNull(mutableCitations::get)
        }
        require(cited.size == proposal.citationIds.size && cited.isNotEmpty()) {
            "Proposal citations must come from prior searchKnowledge results."
        }
        require(cited.all { citation ->
            (skill?.requiredCitationCategories?.takeIf { it.isNotEmpty() }?.let {
                citation.category in it
            } ?: true) &&
                (skill?.requiredCitationSourceTypes?.takeIf { it.isNotEmpty() }?.let {
                    citation.sourceType in it
                } ?: true)
        }) { "Proposal citations do not satisfy the skill policy." }
        require(claimSupportedByEvidence(proposal.evidence, cited)) {
            "Proposal evidence is not supported by its citations."
        }
        when (proposal) {
            is FindingProposal -> {
                val section = packageData.sections.singleOrNull { it.id == proposal.sectionId }
                    ?: error("Unknown section reference.")
                if (proposal.questionId != null) {
                    require(section.questions.any { it.id == proposal.questionId }) {
                        "Question is not in the proposed section."
                    }
                }
                require(proposal.category.isNotBlank() && proposal.text.isNotBlank()) {
                    "A finding proposal requires category and text."
                }
                validateDueDate(proposal.dueDate)
            }
            is FollowUpProposal -> {
                FollowUpKind.fromValue(proposal.kind)
                require(!(proposal.questionId != null && proposal.findingId != null)) {
                    "A follow-up may target either a question or a finding."
                }
                proposal.questionId?.let { questionId ->
                    require(packageData.sections.any { section ->
                        section.questions.any { it.id == questionId }
                    }) { "Unknown question reference." }
                }
                proposal.findingId?.let {
                    require(it in inspectionContext.findingIds) { "Unknown finding reference." }
                }
                validateDueDate(proposal.dueDate)
            }
        }
    }

    private fun validateDueDate(value: String) {
        if (value.isBlank()) return
        try {
            LocalDate.parse(value)
        } catch (_: DateTimeParseException) {
            throw IllegalArgumentException("Due date must use YYYY-MM-DD.")
        }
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
    val citations: List<KnowledgeCitation>,
    val proposals: List<ProposalEnvelope> = emptyList()
)
