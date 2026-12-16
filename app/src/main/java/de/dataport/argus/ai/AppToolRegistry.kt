package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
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
        if (descriptor.sideEffectClass != ToolSideEffectClass.READ_ONLY) {
            return failure("SIDE_EFFECT_FORBIDDEN", "Only read-only tools can execute.")
        }
        return ToolEnvelope(ok = true, data = Unit)
    }

    private fun descriptor(id: String, description: String, input: String, output: String) =
        AppToolDescriptor(
            id, "1.0", description, input, output, id, ToolSideEffectClass.READ_ONLY,
            "local-package:read"
        )

    private fun <T> failure(code: String, message: String) =
        ToolEnvelope<T>(false, error = ToolEnvelopeError(code, message))
}
