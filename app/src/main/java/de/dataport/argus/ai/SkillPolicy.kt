package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool

object SkillPolicy {
    // Fail-closed placeholder used before the trusted asset package has loaded.
    val READ_ONLY_FALLBACK = SkillDefinition(
        id = "GLOBAL_SKILL_UNAVAILABLE",
        baseSkillId = "read-only-research",
        label = "Globale Skill-Regeln nicht geladen",
        description = "Werkzeugausführung und Beantwortung gesperrt.",
        intents = emptyList(),
        allowedTools = emptyList(),
        citationRequired = true,
        guidelines = listOf("Ohne vertrauenswürdige globale Skill-Regeln nicht antworten."),
        outputMode = SkillOutputMode.GROUNDED_ANSWER,
        maxToolCalls = 0,
        maxClaims = 1
    )

    fun select(
        globalPackage: AgentSkillPackage,
        loadGlobal: (String) -> AgentSkill,
        packageSkills: List<SkillDefinition>,
        query: String
    ): SkillDefinition {
        val globalNames = globalPackage.skills.mapTo(mutableSetOf()) { it.name }
        packageSkills.forEach {
            require(it.baseSkillId in globalNames) {
                "Package skill '${it.id}' references an unknown global skill '${it.baseSkillId}'."
            }
        }
        val overlay = SkillMatcher.match(packageSkills, query)
        if (overlay != null) return constrain(loadGlobal(overlay.baseSkillId), overlay)
        val summary = globalPackage.skills.firstOrNull { summary ->
            queryTokens(query).intersect(queryTokens(summary.name + " " + summary.description)).isNotEmpty()
        } ?: globalPackage.skills.firstOrNull { it.name == "read-only-research" }
        return summary?.let { loadGlobal(it.name).asDefinition() } ?: READ_ONLY_FALLBACK
    }

    fun constrain(global: AgentSkill, local: SkillDefinition): SkillDefinition {
        require(local.baseSkillId == global.name) { "Package skill points at the wrong global skill." }
        require(local.outputMode != SkillOutputMode.PROPOSAL ||
            global.outputMode == SkillOutputMode.PROPOSAL) {
            "A package skill cannot expand a global answer into a proposal."
        }
        return local.copy(
            baseSkillId = global.name,
            allowedTools = global.allowedTools.intersect(local.allowedTools.toSet()).toList(),
            citationRequired = global.citationRequired || local.citationRequired,
            requiredCitationCategories =
                (global.asDefinition().requiredCitationCategories + local.requiredCitationCategories).distinct(),
            requiredCitationSourceTypes =
                (global.asDefinition().requiredCitationSourceTypes + local.requiredCitationSourceTypes).distinct(),
            globalGuidelines = global.asDefinition().globalGuidelines,
            guidelines = local.guidelines,
            outputMode = if (
                global.outputMode == SkillOutputMode.PROPOSAL &&
                local.outputMode == SkillOutputMode.PROPOSAL
            ) SkillOutputMode.PROPOSAL else SkillOutputMode.GROUNDED_ANSWER,
            maxToolCalls = minOf(global.maxToolCalls, local.maxToolCalls),
            maxClaims = minOf(global.maxClaims, local.maxClaims)
        )
    }

    fun executionIsAllowed(snapshot: ReadOnlyToolSnapshot, skill: SkillDefinition): Boolean {
        val allowed = skill.allowedTools.mapTo(mutableSetOf()) { it.wireName }
        return snapshot.toolCalls.size <= skill.maxToolCalls &&
            snapshot.toolCalls.all { it.name in allowed }
    }

    private fun queryTokens(value: String): Set<String> = value.lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 3 }
        .toSet()
}
