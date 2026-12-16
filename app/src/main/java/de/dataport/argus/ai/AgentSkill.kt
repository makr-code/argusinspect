package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool

data class AgentSkillPackage(
    val schemaVersion: String,
    val packageId: String,
    val version: String,
    val skills: List<AgentSkillSummary>
)

data class AgentSkillSummary(
    val name: String,
    val description: String,
    val path: String
)

data class AgentSkill(
    val name: String,
    val description: String,
    val license: String,
    val compatibility: String,
    val version: String,
    val allowedTools: List<SkillTool>,
    val body: String,
    val outputMode: SkillOutputMode,
    val maxToolCalls: Int,
    val maxClaims: Int,
    val citationRequired: Boolean
) {
    fun asDefinition(): SkillDefinition = SkillDefinition(
        id = name,
        baseSkillId = name,
        label = name,
        description = description,
        intents = emptyList(),
        allowedTools = allowedTools,
        citationRequired = citationRequired,
        globalGuidelines = body.lineSequence()
            .filter { it.isNotBlank() }
            .take(16)
            .map { it.trim().take(500) }
            .toList(),
        guidelines = emptyList(),
        outputMode = outputMode,
        maxToolCalls = maxToolCalls,
        maxClaims = maxClaims
    )
}
