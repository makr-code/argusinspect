package de.dataport.argus.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import de.dataport.argus.domain.model.SkillDefinition

internal fun validateAssistantResponse(
    raw: String,
    snapshot: ReadOnlyToolSnapshot,
    skill: SkillDefinition = SkillPolicy.READ_ONLY_FALLBACK
): AiAnswer {
    if (!SkillPolicy.executionIsAllowed(snapshot, skill)) {
        return abstainedAnswer(snapshot, skill)
    }
    val json = runCatching {
        Json.parseToJsonElement(raw.trim()) as? JsonObject
    }.getOrNull() ?: return abstainedAnswer(snapshot, skill)
    if (json.keys != REQUIRED_KEYS) return abstainedAnswer(snapshot, skill)

    val modelAbstained = (json["abstained"] as? JsonPrimitive)?.booleanOrNull == true
    val rawClaims = json["claims"] as? JsonArray
        ?: return abstainedAnswer(snapshot, skill)
    if (rawClaims.any { it !is JsonObject }) {
        return abstainedAnswer(snapshot, skill)
    }
    val claims = rawClaims.filterIsInstance<JsonObject>()
    if (modelAbstained || claims.isEmpty() || claims.size > skill.maxClaims) {
        return abstainedAnswer(snapshot, skill)
    }

    val available = snapshot.citations
        .filter { citation ->
            (skill.requiredCitationCategories.isEmpty() ||
                citation.category in skill.requiredCitationCategories) &&
                (skill.requiredCitationSourceTypes.isEmpty() ||
                    citation.sourceType in skill.requiredCitationSourceTypes)
        }
        .associateBy { it.factId }
    val groundedClaims = claims.mapNotNull { claim ->
        val text = (claim["text"] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?.trim()
            .orEmpty()
        val ids = (claim["citationIds"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
            ?.distinct()
            .orEmpty()
        val cited = ids.mapNotNull(available::get)
        if (
            text.isBlank() ||
            text.length > MAX_CLAIM_CHARS ||
            cited.isEmpty() ||
            cited.size != ids.size ||
            !claimSupportedByEvidence(text, cited)
        ) {
            null
        } else {
            text to cited
        }
    }
    if (groundedClaims.size != claims.size) return abstainedAnswer(snapshot, skill)
    val citations = groundedClaims.flatMap { it.second }.distinctBy { it.factId }
    val text = groundedClaims.joinToString("\n\n") { "• ${it.first}" }
    return AiAnswer(
        text = text,
        citations = citations,
        toolCalls = snapshot.toolCalls,
        abstained = false,
        skillId = skill.id,
        skillLabel = skill.label,
        outputMode = skill.outputMode
    )
}

private fun claimSupportedByEvidence(
    claim: String,
    citations: List<de.dataport.argus.ai.retrieval.KnowledgeCitation>
): Boolean {
    val claimTerms = significantTerms(claim)
    if (claimTerms.size < 2) return false
    val evidenceTerms = citations
        .flatMap { significantTerms("${it.title} ${it.norm} ${it.snippet} ${it.applicability}") }
        .toSet()
    val overlap = claimTerms.count(evidenceTerms::contains)
    return overlap >= 2 && overlap.toDouble() / claimTerms.size >= 0.2
}

private fun significantTerms(value: String): Set<String> = value
    .lowercase()
    .split(Regex("[^\\p{L}\\p{N}]+"))
    .filter { it.length >= 4 }
    .filterNot { it in STOP_WORDS }
    .toSet()

private fun abstainedAnswer(snapshot: ReadOnlyToolSnapshot, skill: SkillDefinition) = AiAnswer(
    text = NO_GROUNDED_ANSWER,
    citations = emptyList(),
    toolCalls = snapshot.toolCalls,
    abstained = true,
    skillId = skill.id,
    skillLabel = skill.label,
    outputMode = skill.outputMode
)

private const val NO_GROUNDED_ANSWER =
    "Die lokale Wissensbasis enthält dafür keine belastbaren Angaben. Keine Antwort erzeugt."

private val REQUIRED_KEYS = setOf("claims", "abstained")
private const val MAX_CLAIM_CHARS = 800
private val STOP_WORDS = setOf(
    "dass", "eine", "einer", "eines", "kann", "muss", "soll", "sowie",
    "werden", "wurde", "nicht", "sind", "durch", "diese", "dieser", "nach"
)
