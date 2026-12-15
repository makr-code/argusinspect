package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.KnowledgeFact
import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeParseException
import javax.inject.Inject
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class KnowledgeBaseParser @Inject constructor() {
    companion object {
        private val sourceTypes = setOf(
            "law", "regulation", "technical_rule", "authority_guidance", "site_specific"
        )
        private val confidences = setOf(
            "verified_primary", "verified_secondary", "site_specific", "needs_review"
        )
    }

    fun parse(content: String, questionIds: Set<String>): List<KnowledgeFact> {
        val root = Load(
            LoadSettings.builder()
                .setAllowDuplicateKeys(false)
                .setMaxAliasesForCollections(0)
                .setCodePointLimit(2 * 1024 * 1024)
                .build()
        ).loadFromString(content) as? Map<*, *>
            ?: throw PackageImportException("knowledge.yaml muss ein YAML-Objekt enthalten.")
        allowed(root, "schema_version", "facts")
        if (root["schema_version"] != "1.0") {
            throw PackageImportException("knowledge.yaml benötigt schema_version 1.0.")
        }
        val facts = (root["facts"] as? List<*>)
            ?.takeIf { it.isNotEmpty() }
            ?: throw PackageImportException("knowledge.yaml muss mindestens einen Fakt enthalten.")
        val parsed = facts.mapIndexed { index, raw ->
            val item = raw as? Map<*, *>
                ?: throw PackageImportException("Wissensfakt ${index + 1} ist ungültig.")
            allowed(
                item,
                "id", "title", "summary", "category", "source_title", "publisher",
                "source_url", "norm_reference", "source_type", "retrieved_at",
                "applicability", "authority_level", "confidence", "evidence_hints",
                "question_ids"
            )
            val sourceType = item.required("source_type")
            if (sourceType !in sourceTypes) {
                throw PackageImportException("Unbekannter source_type '$sourceType'.")
            }
            val confidence = item.required("confidence")
            if (confidence !in confidences) {
                throw PackageImportException("Unbekannte confidence '$confidence'.")
            }
            val sourceUrl = item.optional("source_url")?.let(::validateHttpsUrl)
            if (sourceType == "site_specific" && sourceUrl != null) {
                throw PackageImportException("Standortspezifische Fakten dürfen keine externe source_url haben.")
            }
            if (sourceType != "site_specific" && sourceUrl == null) {
                throw PackageImportException("Primäre und fachliche Quellen benötigen eine HTTPS-source_url.")
            }
            val retrievedAt = item.optional("retrieved_at")?.also { date ->
                try {
                    LocalDate.parse(date)
                } catch (_: DateTimeParseException) {
                    throw PackageImportException("retrieved_at '$date' ist kein ISO-Datum.")
                }
            }
            val authorityNumber = item["authority_level"] as? Number
            val authority = authorityNumber?.toDouble()
                ?.takeIf { it == it.toInt().toDouble() }
                ?.toInt()
                ?: throw PackageImportException("authority_level muss eine Ganzzahl sein.")
            if (authority !in 1..4) {
                throw PackageImportException("authority_level muss zwischen 1 und 4 liegen.")
            }
            val evidenceHints = item.strings("evidence_hints")
            val linkedQuestions = item.strings("question_ids")
            val unknownQuestions = linkedQuestions.filterNot(questionIds::contains)
            if (unknownQuestions.isNotEmpty()) {
                throw PackageImportException(
                    "Wissensfakt '${item.required("id")}' referenziert unbekannte Prüfpunkte: " +
                        unknownQuestions.sorted().joinToString()
                )
            }
            KnowledgeFact(
                id = item.required("id"),
                title = item.required("title"),
                summary = item.required("summary"),
                category = item.required("category"),
                sourceTitle = item.required("source_title"),
                publisher = item.required("publisher"),
                sourceUrl = sourceUrl,
                normReference = item.optional("norm_reference"),
                sourceType = sourceType,
                retrievedAt = retrievedAt,
                applicability = item.required("applicability"),
                authorityLevel = authority,
                confidence = confidence,
                evidenceHints = evidenceHints,
                questionIds = linkedQuestions
            )
        }
        val duplicate = parsed.groupingBy { it.id }.eachCount().entries.firstOrNull { it.value > 1 }
        if (duplicate != null) {
            throw PackageImportException("Doppelte Wissensfakt-ID '${duplicate.key}'.")
        }
        return parsed
    }

    private fun validateHttpsUrl(value: String): String {
        val uri = try {
            URI(value)
        } catch (_: Exception) {
            throw PackageImportException("Ungültige source_url '$value'.")
        }
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) {
            throw PackageImportException("source_url muss eine HTTPS-URL ohne Benutzerangaben sein.")
        }
        return value
    }

    private fun allowed(map: Map<*, *>, vararg keys: String) {
        val unknown = map.keys.filterNot { it in keys }
        if (unknown.isNotEmpty()) {
            throw PackageImportException(
                "Unbekannte Wissensbasis-Eigenschaft: ${unknown.sortedBy { it.toString() }.joinToString()}"
            )
        }
    }

    private fun Map<*, *>.required(key: String): String =
        (this[key] as? String)?.takeIf(String::isNotBlank)
            ?: throw PackageImportException("Wissensfeld '$key' fehlt oder ist leer.")

    private fun Map<*, *>.optional(key: String): String? {
        if (!containsKey(key)) return null
        return (this[key] as? String)?.takeIf(String::isNotBlank)
            ?: throw PackageImportException("Wissensfeld '$key' ist ungültig oder leer.")
    }

    private fun Map<*, *>.strings(key: String): List<String> {
        val values = (this[key] as? List<*>)
            ?.takeIf { it.isNotEmpty() }
            ?.map {
                (it as? String)?.takeIf(String::isNotBlank)
                    ?: throw PackageImportException("Liste '$key' enthält einen leeren oder ungültigen Wert.")
            }
            ?: throw PackageImportException("Liste '$key' fehlt oder ist leer.")
        if (values.distinct().size != values.size) {
            throw PackageImportException("Liste '$key' enthält doppelte Werte.")
        }
        return values
    }
}
