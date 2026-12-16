package de.dataport.argus.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode

internal fun validateAssistantResponse(
    raw: String,
    snapshot: ReadOnlyToolSnapshot,
    skill: SkillDefinition
): AiAnswer {
    if (!SkillPolicy.executionIsAllowed(snapshot, skill)) {
        return abstainedAnswer(snapshot, skill)
    }
    val json = runCatching {
        Json.parseToJsonElement(raw.trim()) as? JsonObject
    }.getOrNull() ?: return abstainedAnswer(snapshot, skill)
    val requiredKeys = if (skill.outputMode == SkillOutputMode.PROPOSAL) {
        PROPOSAL_REQUIRED_KEYS
    } else {
        REQUIRED_KEYS
    }
    if (json.keys != requiredKeys) return abstainedAnswer(snapshot, skill)

    val abstainedValue = json["abstained"] as? JsonPrimitive
        ?: return abstainedAnswer(snapshot, skill)
    if (abstainedValue.isString) return abstainedAnswer(snapshot, skill)
    val modelAbstained = abstainedValue.booleanOrNull
        ?: return abstainedAnswer(snapshot, skill)
    val rawClaims = json["claims"] as? JsonArray
        ?: return abstainedAnswer(snapshot, skill)
    if (rawClaims.any { it !is JsonObject || it.keys != CLAIM_KEYS }) {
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
        val ids = stringArray(claim["citationIds"])
            ?.takeIf { it.isNotEmpty() && it.size <= MAX_CITATIONS }
            ?: return@mapNotNull null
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
    val proposals = if (skill.outputMode == SkillOutputMode.PROPOSAL) {
        val rawProposalIds = stringArray(json["proposalIds"])
            ?: return abstainedAnswer(snapshot, skill)
        val proposalIds = rawProposalIds.distinct()
        val availableProposals = snapshot.proposals.associateBy { it.id }
        if (
            proposalIds.isEmpty() ||
            proposalIds.size != rawProposalIds.size ||
            proposalIds.size > skill.maxClaims ||
            proposalIds.size != snapshot.proposals.size ||
            proposalIds.any { it !in availableProposals } ||
            snapshot.proposals.any { envelope ->
                envelope.proposal.sourceSkillId != skill.id ||
                    envelope.proposal.citationIds.any { it !in available }
            }
        ) {
            return abstainedAnswer(snapshot, skill)
        }
        proposalIds.map { availableProposals.getValue(it).proposal }
    } else {
        if (snapshot.proposals.isNotEmpty()) return abstainedAnswer(snapshot, skill)
        emptyList()
    }
    val citations = groundedClaims.flatMap { it.second }.distinctBy { it.factId }
    val text = groundedClaims.joinToString("\n\n") { "• ${it.first}" }
    return AiAnswer(
        text = text,
        citations = citations,
        toolCalls = snapshot.toolCalls,
        abstained = false,
        skillId = skill.id,
        skillLabel = skill.label,
        outputMode = skill.outputMode,
        proposals = proposals
    )
}

internal fun claimSupportedByEvidence(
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

private fun stringArray(value: kotlinx.serialization.json.JsonElement?): List<String>? {
    val values = value as? JsonArray ?: return null
    if (values.any { it !is JsonPrimitive || !it.isString }) return null
    return values.map { (it as JsonPrimitive).content }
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
private val PROPOSAL_REQUIRED_KEYS = setOf("claims", "proposalIds", "abstained")
private val CLAIM_KEYS = setOf("text", "citationIds")
private const val MAX_CLAIM_CHARS = 800
private const val MAX_CITATIONS = 8
private val STOP_WORDS = setOf(
    "dass", "eine", "einer", "eines", "kann", "muss", "soll", "sowie",
    "werden", "wurde", "nicht", "sind", "durch", "diese", "dieser", "nach"
)
