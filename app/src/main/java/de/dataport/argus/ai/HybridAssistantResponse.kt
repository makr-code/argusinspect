package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition

internal fun prepareHybridEvidence(
    query: String,
    tools: ReadOnlyAgentToolSet,
    skill: SkillDefinition
): String {
    if (skill.allowedTools.any { it.wireName == "getInspectionContext" }) {
        tools.getInspectionContext()
    }
    if (skill.allowedTools.any { it.wireName == "searchKnowledge" }) {
        tools.searchKnowledge(query, 6)
    }
    if (skill.allowedTools.any { it.wireName == "searchQuestions" }) {
        tools.searchQuestions(query, 6)
    }
    val snapshot = tools.snapshot()
    return snapshot.toolCalls
        .flatMap { call -> call.results }
        .joinToString("\n") { result ->
            result.entries.sortedBy { it.key }.joinToString(" | ") { (key, value) ->
                "$key=$value"
            }
        }
        .take(12_000)
}

internal fun validateHybridAssistantResponse(
    raw: String,
    snapshot: ReadOnlyToolSnapshot,
    skill: SkillDefinition
): AiAnswer {
    if (!SkillPolicy.executionIsAllowed(snapshot, skill) ||
        snapshot.citations.isEmpty() ||
        skill.outputMode != de.dataport.argus.domain.model.SkillOutputMode.GROUNDED_ANSWER
    ) {
        return validateAssistantResponse("{\"claims\":[],\"abstained\":true}", snapshot, skill)
    }
    val paragraphs = raw
        .lineSequence()
        .flatMap { line -> line.split(Regex("\\n\\n+")).asSequence() }
        .map { it.trim().trimStart('-', '•', '*').trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(skill.maxClaims.coerceAtMost(5))
        .toList()
    val supported = paragraphs.mapNotNull { paragraph ->
        val citations = snapshot.citations.filter { claimSupportedByEvidence(paragraph, listOf(it)) }
            .take(3)
        paragraph.takeIf {
            it.length in 2..800 && citations.isNotEmpty()
        }?.let { it to citations }
    }
    if (paragraphs.isEmpty() || supported.size != paragraphs.size) {
        return validateAssistantResponse("{\"claims\":[],\"abstained\":true}", snapshot, skill)
    }
    return AiAnswer(
        text = supported.joinToString("\n\n") { "• ${it.first}" },
        citations = supported.flatMap { it.second }.distinctBy { it.factId },
        toolCalls = snapshot.toolCalls,
        abstained = false,
        skillId = skill.id,
        skillLabel = skill.label,
        outputMode = skill.outputMode
    )
}
