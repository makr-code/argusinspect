package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import javax.inject.Inject
import javax.inject.Singleton
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

enum class ToolSideEffectClass { READ_ONLY, PROPOSAL_ONLY }

data class AppToolDescriptor(
    val id: String,
    val version: String,
    val description: String,
    val inputSchema: String,
    val outputSchema: String,
    val executorMethod: String,
    val sideEffectClass: ToolSideEffectClass,
    val authScope: String
)

data class ToolEnvelope<T>(
    val ok: Boolean,
    val data: T? = null,
    val error: ToolEnvelopeError? = null
)

data class ToolEnvelopeError(val code: String, val message: String)

sealed interface RegisteredToolInput {
    val toolId: String

    data class Search(
        override val toolId: String,
        val query: String,
        val maxResults: Int
    ) : RegisteredToolInput

    data class None(override val toolId: String) : RegisteredToolInput

    data class DraftFinding(
        val category: String,
        val location: String,
        val text: String,
        val operatorStatement: String = "",
        val evidence: String = "",
        val assessment: String = "",
        val actionRequired: String = "",
        val responsible: String = "",
        val dueDate: String = "",
        val sectionId: String,
        val questionId: String? = null,
        val citationIds: List<String>
    ) : RegisteredToolInput {
        override val toolId: String = "draftFinding"
    }

    data class DraftFollowUp(
        val kind: String,
        val title: String,
        val description: String,
        val responsible: String = "",
        val dueDate: String = "",
        val questionId: String? = null,
        val findingId: String? = null,
        val evidence: String,
        val citationIds: List<String>
    ) : RegisteredToolInput {
        override val toolId: String = "draftFollowUp"
    }
}

@Singleton
class AppToolRegistry @Inject constructor() {
    private val descriptors = listOf(
        descriptor("searchKnowledge", "Read-only local package knowledge search.",
            """{"type":"object","required":["query"],"properties":{"query":{"type":"string","maxLength":512},"maxResults":{"type":"integer","minimum":1,"maximum":8}}}""",
            """{"type":"array","items":{"type":"object"}}"""),
        descriptor("searchQuestions", "Read-only checklist label and tag search.",
            """{"type":"object","required":["query"],"properties":{"query":{"type":"string","maxLength":512},"maxResults":{"type":"integer","minimum":1,"maximum":12}}}""",
            """{"type":"array","items":{"type":"object"}}"""),
        descriptor("getInspectionContext", "Privacy-minimized current inspection context.",
            """{"type":"object","properties":{}}""", """{"type":"object"}"""),
        descriptor("listTags", "List package-defined checklist tags.",
            """{"type":"object","properties":{}}""", """{"type":"array","items":{"type":"object"}}""")
        ,
        proposalDescriptor(
            "draftFinding",
            "Create an in-memory, citation-grounded finding proposal without persistence.",
            FINDING_INPUT_SCHEMA,
            FINDING_OUTPUT_SCHEMA
        ),
        proposalDescriptor(
            "draftFollowUp",
            "Create an in-memory, citation-grounded follow-up proposal without persistence.",
            FOLLOW_UP_INPUT_SCHEMA,
            FOLLOW_UP_OUTPUT_SCHEMA
        )
    ).associateBy { it.id }

    fun all(): List<AppToolDescriptor> = descriptors.values.sortedBy { it.id }
    fun contains(id: String): Boolean = id in descriptors
    fun get(id: String): AppToolDescriptor? = descriptors[id]

    fun validateManifest(content: String) {
        val root = (Load(
            LoadSettings.builder()
                .setAllowDuplicateKeys(false)
                .setMaxAliasesForCollections(0)
                .setCodePointLimit(2 * 1024 * 1024)
                .build()
        ).loadFromString(content) as? Map<*, *>)
            ?: throw IllegalArgumentException("Tool manifest must be a YAML object.")
        check(root["schema_version"] == "1.0" && root["package_id"] == "argus_tools")
        val tools = root["tools"] as? List<*> ?: throw IllegalArgumentException("Tool list is required.")
        require(tools.size == descriptors.size) { "Tool manifest and registry differ." }
        tools.forEach { value ->
            val item = value as? Map<*, *> ?: throw IllegalArgumentException("Invalid tool descriptor.")
            val id = item["id"] as? String ?: throw IllegalArgumentException("Tool id is required.")
            val expected = descriptors[id] ?: throw IllegalArgumentException("Unregistered tool '$id'.")
            require(item["side_effect_class"] == expected.sideEffectClass.name)
            require(item["auth_scope"] == expected.authScope)
            require(item["description"] == expected.description)
            require(item["executor"] == expected.executorMethod)
            require(item["input_schema"] is Map<*, *> && item["output_schema"] is Map<*, *>)
        }
    }

    fun validate(input: RegisteredToolInput, skill: SkillDefinition): ToolEnvelope<Unit> {
        val descriptor = descriptors[input.toolId]
            ?: return failure("UNKNOWN_TOOL", "Tool is not registered.")
        if (skill.allowedTools.none { it.wireName == input.toolId }) {
            return failure("TOOL_FORBIDDEN", "Tool is not allowed by the effective skill.")
        }
        if (input is RegisteredToolInput.Search &&
            (input.query.isBlank() || input.query.length > 512 ||
                (input.toolId == "searchKnowledge" && input.maxResults !in 1..8) ||
                (input.toolId == "searchQuestions" && input.maxResults !in 1..12))
        ) {
            return failure("INVALID_INPUT", "Tool input does not match its schema.")
        }
        if (input is RegisteredToolInput.None && input.toolId in setOf("searchKnowledge", "searchQuestions")) {
            return failure("INVALID_INPUT", "Search tools require typed search input.")
        }
        if (descriptor.sideEffectClass == ToolSideEffectClass.PROPOSAL_ONLY &&
            (skill.outputMode != SkillOutputMode.PROPOSAL ||
                skill.baseSkillId != "inspection-proposal")
        ) {
            return failure("SIDE_EFFECT_FORBIDDEN", "Proposal tools require proposal output mode.")
        }
        if (input is RegisteredToolInput.DraftFinding && !validFindingInput(input)) {
            return failure("INVALID_INPUT", "Finding proposal input does not match its schema.")
        }
        if (input is RegisteredToolInput.DraftFollowUp && !validFollowUpInput(input)) {
            return failure("INVALID_INPUT", "Follow-up proposal input does not match its schema.")
        }
        return ToolEnvelope(ok = true, data = Unit)
    }

    private fun descriptor(id: String, description: String, input: String, output: String) =
        AppToolDescriptor(
            id, "1.0", description, input, output, id, ToolSideEffectClass.READ_ONLY,
            "local-package:read"
        )

    private fun proposalDescriptor(id: String, description: String, input: String, output: String) =
        AppToolDescriptor(
            id,
            "1.0",
            description,
            input,
            output,
            id,
            ToolSideEffectClass.PROPOSAL_ONLY,
            "proposal:in-memory"
        )

    private fun validFindingInput(input: RegisteredToolInput.DraftFinding) =
        input.category.isBounded(1, 120) &&
            input.location.isBounded(0, 500) &&
            input.text.isBounded(1, 4000) &&
            input.operatorStatement.isBounded(0, 4000) &&
            input.evidence.isBounded(1, 4000) &&
            input.assessment.isBounded(0, 4000) &&
            input.actionRequired.isBounded(0, 4000) &&
            input.responsible.isBounded(0, 240) &&
            input.dueDate.isBounded(0, 10) &&
            input.sectionId.isBounded(1, 120) &&
            input.questionId.isOptionalBounded(120) &&
            validCitationIds(input.citationIds)

    private fun validFollowUpInput(input: RegisteredToolInput.DraftFollowUp) =
        input.kind in setOf("action", "document") &&
            input.title.isBounded(0, 500) &&
            input.description.isBounded(0, 4000) &&
            (input.title.isNotBlank() || input.description.isNotBlank()) &&
            input.responsible.isBounded(0, 240) &&
            input.dueDate.isBounded(0, 10) &&
            input.questionId.isOptionalBounded(120) &&
            input.findingId.isOptionalBounded(120) &&
            (input.questionId == null || input.findingId == null) &&
            input.evidence.isBounded(1, 4000) &&
            validCitationIds(input.citationIds)

    private fun validCitationIds(ids: List<String>) =
        ids.isNotEmpty() && ids.size <= 8 && ids.all { it.isBounded(1, 120) }

    private fun <T> failure(code: String, message: String) =
        ToolEnvelope<T>(false, error = ToolEnvelopeError(code, message))

    private companion object {
        const val FINDING_OUTPUT_SCHEMA =
            """{"type":"object","additionalProperties":false,"required":["proposalId","type","requestId","sourceSkillId","inspectionId","createdAt","citationIds","evidence","proposal"],"properties":{"proposalId":{"type":"string","maxLength":40},"type":{"const":"finding"},"requestId":{"type":"string","maxLength":40},"sourceSkillId":{"type":"string","maxLength":120},"inspectionId":{"type":"string","maxLength":120},"createdAt":{"type":"string","maxLength":40},"citationIds":{"type":"array","maxItems":8,"items":{"type":"string","maxLength":120}},"evidence":{"type":"string","maxLength":4000},"proposal":{"type":"object","additionalProperties":false,"required":["category","location","text","operatorStatement","evidence","assessment","actionRequired","responsible","dueDate","sectionId","questionId"],"properties":{"category":{"type":"string","maxLength":120},"location":{"type":"string","maxLength":500},"text":{"type":"string","maxLength":4000},"operatorStatement":{"type":"string","maxLength":4000},"evidence":{"type":"string","maxLength":4000},"assessment":{"type":"string","maxLength":4000},"actionRequired":{"type":"string","maxLength":4000},"responsible":{"type":"string","maxLength":240},"dueDate":{"type":"string","maxLength":10},"sectionId":{"type":"string","maxLength":120},"questionId":{"type":["string","null"],"maxLength":120}}}}}"""
        const val FOLLOW_UP_OUTPUT_SCHEMA =
            """{"type":"object","additionalProperties":false,"required":["proposalId","type","requestId","sourceSkillId","inspectionId","createdAt","citationIds","evidence","proposal"],"properties":{"proposalId":{"type":"string","maxLength":40},"type":{"const":"followUp"},"requestId":{"type":"string","maxLength":40},"sourceSkillId":{"type":"string","maxLength":120},"inspectionId":{"type":"string","maxLength":120},"createdAt":{"type":"string","maxLength":40},"citationIds":{"type":"array","maxItems":8,"items":{"type":"string","maxLength":120}},"evidence":{"type":"string","maxLength":4000},"proposal":{"type":"object","additionalProperties":false,"required":["kind","title","description","responsible","dueDate","questionId","findingId"],"properties":{"kind":{"enum":["action","document"]},"title":{"type":"string","maxLength":500},"description":{"type":"string","maxLength":4000},"responsible":{"type":"string","maxLength":240},"dueDate":{"type":"string","maxLength":10},"questionId":{"type":["string","null"],"maxLength":120},"findingId":{"type":["string","null"],"maxLength":120}}}}}"""
        const val FINDING_INPUT_SCHEMA =
            """{"type":"object","additionalProperties":false,"required":["category","text","evidence","sectionId","citationIds"],"properties":{"category":{"type":"string","minLength":1,"maxLength":120},"location":{"type":"string","maxLength":500},"text":{"type":"string","minLength":1,"maxLength":4000},"operatorStatement":{"type":"string","maxLength":4000},"evidence":{"type":"string","minLength":1,"maxLength":4000},"assessment":{"type":"string","maxLength":4000},"actionRequired":{"type":"string","maxLength":4000},"responsible":{"type":"string","maxLength":240},"dueDate":{"type":"string","maxLength":10},"sectionId":{"type":"string","minLength":1,"maxLength":120},"questionId":{"type":"string","maxLength":120},"citationIds":{"type":"array","minItems":1,"maxItems":8,"items":{"type":"string","maxLength":120}}}}"""
        const val FOLLOW_UP_INPUT_SCHEMA =
            """{"type":"object","additionalProperties":false,"required":["kind","evidence","citationIds"],"properties":{"kind":{"enum":["action","document"]},"title":{"type":"string","maxLength":500},"description":{"type":"string","maxLength":4000},"responsible":{"type":"string","maxLength":240},"dueDate":{"type":"string","maxLength":10},"questionId":{"type":"string","maxLength":120},"findingId":{"type":"string","maxLength":120},"evidence":{"type":"string","minLength":1,"maxLength":4000},"citationIds":{"type":"array","minItems":1,"maxItems":8,"items":{"type":"string","maxLength":120}}}}"""
    }
}

private fun String.isBounded(min: Int, max: Int) =
    length in min..max && (min == 0 || isNotBlank())
private fun String?.isOptionalBounded(max: Int) = this == null || (isNotBlank() && length <= max)
