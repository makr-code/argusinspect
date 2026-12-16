package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool
import javax.inject.Inject
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class SkillDefinitionParser @Inject constructor() {
    fun parse(content: String): List<SkillDefinition> {
        val root = Load(
            LoadSettings.builder()
                .setAllowDuplicateKeys(false)
                .setMaxAliasesForCollections(0)
                .setCodePointLimit(2 * 1024 * 1024)
                .build()
        ).loadFromString(content) as? Map<*, *>
            ?: throw PackageImportException("skills.yaml muss ein YAML-Objekt enthalten.")
        allowed(root, "schema_version", "skills")
        if (root["schema_version"] != "1.0") {
            throw PackageImportException("skills.yaml benötigt schema_version 1.0.")
        }
        val items = (root["skills"] as? List<*>)?.takeIf { it.isNotEmpty() }
            ?: throw PackageImportException("skills.yaml muss mindestens einen Skill enthalten.")
        val skills = items.mapIndexed { index, raw ->
            val item = raw as? Map<*, *>
                ?: throw PackageImportException("Skill ${index + 1} ist ungültig.")
            allowed(
                item, "id", "base_skill", "label", "description", "intents", "allowed_tools",
                "citation_required", "required_citation_categories",
                "required_citation_source_types", "guidelines", "output_mode",
                "max_tool_calls", "max_claims"
            )
            val allowedTools = item.strings("allowed_tools").map { name ->
                SkillTool.entries.firstOrNull { it.wireName == name }
                    ?: throw PackageImportException("Skill '${item.required("id")}' verwendet unbekanntes Tool '$name'.")
            }
            val outputMode = when (item.required("output_mode")) {
                "grounded_answer" -> SkillOutputMode.GROUNDED_ANSWER
                "proposal" -> SkillOutputMode.PROPOSAL
                else -> throw PackageImportException(
                    "Skill '${item.required("id")}' hat einen ungültigen output_mode."
                )
            }
            val citationRequired = item["citation_required"] as? Boolean
                ?: throw PackageImportException("citation_required muss ein Boolean sein.")
            val maxToolCalls = item.integer("max_tool_calls", 1, 8)
            val maxClaims = item.integer("max_claims", 1, 8)
            val baseSkillId = (item["base_skill"] as? String)?.takeIf(String::isNotBlank)
                ?: when (outputMode) {
                    SkillOutputMode.PROPOSAL -> "inspection-proposal"
                    SkillOutputMode.GROUNDED_ANSWER -> "read-only-research"
                }
            if (baseSkillId !in GLOBAL_SKILLS) {
                throw PackageImportException(
                    "Skill '${item.required("id")}' referenziert unbekannten globalen Skill '$baseSkillId'."
                )
            }
            val sourceTypes = item.optionalStrings("required_citation_source_types")
            val unknownSourceTypes = sourceTypes - SOURCE_TYPES
            if (unknownSourceTypes.isNotEmpty()) {
                throw PackageImportException(
                    "Skill '${item.required("id")}' enthält unbekannte Quellentypen: " +
                        unknownSourceTypes.sorted().joinToString()
                )
            }
            SkillDefinition(
                id = item.required("id"),
                baseSkillId = baseSkillId,
                label = item.required("label"),
                description = item.required("description"),
                intents = item.strings("intents"),
                allowedTools = allowedTools,
                citationRequired = citationRequired,
                requiredCitationCategories = item.optionalStrings("required_citation_categories"),
                requiredCitationSourceTypes = sourceTypes,
                guidelines = item.strings("guidelines"),
                outputMode = outputMode,
                maxToolCalls = maxToolCalls,
                maxClaims = maxClaims
            )
        }
        val duplicate = skills.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }
        if (duplicate != null) {
            throw PackageImportException("Doppelte Skill-ID '${duplicate.key}'.")
        }
        return skills
    }

    private fun allowed(map: Map<*, *>, vararg keys: String) {
        val unknown = map.keys.filterNot { it in keys }
        if (unknown.isNotEmpty()) {
            throw PackageImportException(
                "Unbekannte Skill-Eigenschaft: " +
                    unknown.sortedBy { it.toString() }.joinToString()
            )
        }
    }

    private fun Map<*, *>.required(key: String): String =
        (this[key] as? String)?.takeIf(String::isNotBlank)
            ?: throw PackageImportException("Skill-Feld '$key' fehlt oder ist leer.")

    private fun Map<*, *>.strings(key: String): List<String> {
        val result = optionalStrings(key)
        if (result.isEmpty()) throw PackageImportException("Skill-Liste '$key' fehlt oder ist leer.")
        return result
    }

    private fun Map<*, *>.optionalStrings(key: String): List<String> {
        if (!containsKey(key)) return emptyList()
        val result = (this[key] as? List<*>)?.map {
            (it as? String)?.takeIf(String::isNotBlank)
                ?: throw PackageImportException("Skill-Liste '$key' enthält einen leeren Wert.")
        } ?: throw PackageImportException("Skill-Feld '$key' muss eine Liste sein.")
        if (result.distinct().size != result.size) {
            throw PackageImportException("Skill-Liste '$key' enthält doppelte Werte.")
        }
        return result
    }

    private fun Map<*, *>.integer(key: String, min: Int, max: Int): Int {
        val number = this[key] as? Number
        val value = number?.toDouble()?.takeIf { it == it.toInt().toDouble() }?.toInt()
            ?: throw PackageImportException("Skill-Feld '$key' muss eine Ganzzahl sein.")
        if (value !in min..max) {
            throw PackageImportException("Skill-Feld '$key' muss zwischen $min und $max liegen.")
        }
        return value
    }

    private companion object {
        val GLOBAL_SKILLS = setOf(
            "read-only-research", "knowledge-grounding", "inspection-proposal"
        )
        val SOURCE_TYPES = setOf(
            "law", "regulation", "technical_rule", "authority_guidance", "site_specific"
        )
    }
}
