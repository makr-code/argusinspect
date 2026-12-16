package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool

object SkillPolicy {
    val READ_ONLY_FALLBACK = SkillDefinition(
        id = "READ_ONLY_FALLBACK",
        label = "Schreibgeschützte Recherche",
        description = "Allgemeine paketgebundene Recherche mit Zitationspflicht.",
        intents = emptyList(),
        allowedTools = SkillTool.entries,
        citationRequired = true,
        guidelines = listOf(
            "Nur aus lokal abgerufenen Paketquellen antworten.",
            "Keine Schreib-, Lösch-, Abschluss- oder Speicheraktion vorschlagen."
        ),
        outputMode = SkillOutputMode.GROUNDED_ANSWER,
        maxToolCalls = 4,
        maxClaims = 6
    )

    fun select(skills: List<SkillDefinition>, query: String): SkillDefinition =
        SkillMatcher.match(skills, query) ?: READ_ONLY_FALLBACK

    fun executionIsAllowed(snapshot: ReadOnlyToolSnapshot, skill: SkillDefinition): Boolean {
        val allowed = skill.allowedTools.mapTo(mutableSetOf()) { it.wireName }
        return snapshot.toolCalls.size <= skill.maxToolCalls &&
            snapshot.toolCalls.all { it.name in allowed }
    }
}
