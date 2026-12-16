package de.dataport.argus.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

internal fun validateAssistantResponse(
    raw: String,
    snapshot: ReadOnlyToolSnapshot
): AiAnswer {
    val json = runCatching {
        Json.parseToJsonElement(raw.trim()) as? JsonObject
    }.getOrNull() ?: return abstainedAnswer(snapshot)
    if (json.keys != REQUIRED_KEYS) return abstainedAnswer(snapshot)

    val modelAbstained = (json["abstained"] as? JsonPrimitive)?.booleanOrNull == true
    val claims = (json["claims"] as? JsonArray)
        ?.mapNotNull { it as? JsonObject }
        .orEmpty()
    if (modelAbstained || claims.isEmpty() || claims.size > MAX_CLAIMS) {
        return abstainedAnswer(snapshot)
    }

    val available = snapshot.citations.associateBy { it.factId }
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
    if (groundedClaims.size != claims.size) return abstainedAnswer(snapshot)
    val citations = groundedClaims.flatMap { it.second }.distinctBy { it.factId }
    val text = groundedClaims.joinToString("\n\n") { "• ${it.first}" }
    return AiAnswer(text, citations, snapshot.toolCalls, abstained = false)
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

private fun abstainedAnswer(snapshot: ReadOnlyToolSnapshot) = AiAnswer(
    NO_GROUNDED_ANSWER,
    emptyList(),
    snapshot.toolCalls,
    abstained = true
)

private const val NO_GROUNDED_ANSWER =
    "Die lokale Wissensbasis enthält dafür keine belastbaren Angaben. Keine Antwort erzeugt."

private val REQUIRED_KEYS = setOf("claims", "abstained")
private const val MAX_CLAIMS = 6
private const val MAX_CLAIM_CHARS = 800
private val STOP_WORDS = setOf(
    "dass", "eine", "einer", "eines", "kann", "muss", "soll", "sowie",
    "werden", "wurde", "nicht", "sind", "durch", "diese", "dieser", "nach"
)
