package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
import java.text.Normalizer
import java.util.Locale

object SkillMatcher {
    fun match(skills: List<SkillDefinition>, query: String): SkillDefinition? {
        if (skills.isEmpty()) return null
        val boundedQuery = query.trim().take(MAX_QUERY_CHARS)
        val queryTerms = tokens(boundedQuery)
        if (queryTerms.isEmpty()) return null
        return skills
            .asSequence()
            .map { skill ->
                skill to (skill.intents.maxOfOrNull { intent ->
                    intentScore(intent, queryTerms)
                } ?: 0)
            }
            .filter { it.second >= MIN_SCORE }
            .sortedWith(
                compareByDescending<Pair<SkillDefinition, Int>> { it.second }
                    .thenBy { it.first.id }
            )
            .firstOrNull()
            ?.first
    }

    private fun intentScore(
        intent: String,
        queryTerms: Set<String>
    ): Int {
        val intentTerms = tokens(intent)
        if (intentTerms.isEmpty()) return 0
        var score = if (intentTerms.all(queryTerms::contains)) 20 else 0
        score += intentTerms.count(queryTerms::contains) * 3
        return score
    }

    private fun tokens(value: String): Set<String> = normalize(value)
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 2 }
        .toSet()

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .lowercase(Locale.ROOT)
            .replace(Regex("\\p{Mn}+"), "")

    private const val MAX_QUERY_CHARS = 512
    private const val MIN_SCORE = 3
}
