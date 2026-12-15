package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.TagCategory
import de.dataport.argus.domain.model.TagDefinition
import javax.inject.Inject
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class TagDefinitionParser @Inject constructor() {
    fun parse(content: String, path: String = "tags.yaml"): List<TagCategory> {
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setMaxAliasesForCollections(0)
            .setCodePointLimit(2 * 1024 * 1024)
            .build()
        val root = try {
            Load(settings).loadFromString(content) as? Map<*, *>
        } catch (_: Exception) {
            null
        } ?: throw PackageImportException("$path muss ein YAML-Objekt enthalten.")
        val unknown = root.keys.filterNot {
            it == "schema_version" || it == "categories"
        }
        if (unknown.isNotEmpty()) {
            throw PackageImportException("Unbekannte Tag-Definition: ${unknown.joinToString()}")
        }
        if (root["schema_version"]?.toString() != "1.0") {
            throw PackageImportException("Tag-Definitionen benötigen schema_version 1.0.")
        }
        return parseCategoryList(
            root["categories"] as? List<*>
                ?: throw PackageImportException("Tag-Definitionen enthalten keine Liste 'categories'.")
        )
    }

    fun parseCategories(definition: Map<*, *>): List<TagCategory> {
        if (!definition.containsKey("tag_categories")) return emptyList()
        val rawCategories = definition["tag_categories"] as? List<*>
            ?: throw PackageImportException("'tag_categories' muss eine Liste sein.")
        return parseCategoryList(rawCategories)
    }

    private fun parseCategoryList(rawCategories: List<*>): List<TagCategory> {
        val categoryIds = mutableSetOf<String>()
        return rawCategories.map { rawCategory ->
            val category = rawCategory as? Map<*, *>
                ?: throw PackageImportException("Ungültige Tag-Kategorie.")
            val unknownCategory = category.keys.filterNot {
                it in setOf("id", "label", "multi_select", "tags")
            }
            if (unknownCategory.isNotEmpty()) {
                throw PackageImportException("Unbekannte Tag-Kategorie-Eigenschaft: ${unknownCategory.joinToString()}")
            }
            val id = category.tagId("id")
            if (!categoryIds.add(id)) throw PackageImportException("Doppelte Tag-Kategorie: $id")
            val label = category.tagLabel("label")
            val multiSelect = when (val value = category["multi_select"]) {
                null -> true
                is Boolean -> value
                else -> throw PackageImportException("multi_select für Kategorie '$id' muss Boolean sein.")
            }
            val rawTags = category["tags"] as? List<*>
                ?: throw PackageImportException("Tag-Kategorie '$id' enthält keine Liste 'tags'.")
            if (rawTags.isEmpty()) throw PackageImportException("Tag-Kategorie '$id' enthält keine Tags.")
            val tagIds = mutableSetOf<String>()
            val tags = rawTags.map { rawTag ->
                val tag = rawTag as? Map<*, *>
                    ?: throw PackageImportException("Ungültiger Tag in Kategorie '$id'.")
                val unknownTag = tag.keys.filterNot { it == "id" || it == "label" }
                if (unknownTag.isNotEmpty()) {
                    throw PackageImportException("Unbekannte Tag-Eigenschaft: ${unknownTag.joinToString()}")
                }
                val tagId = tag.tagId("id")
                if (!tagIds.add(tagId)) {
                    throw PackageImportException("Doppelter Tag '$tagId' in Kategorie '$id'.")
                }
                TagDefinition(tagId, tag.tagLabel("label"))
            }
            TagCategory(id, label, multiSelect, tags)
        }
    }

    private fun Map<*, *>.tagId(key: String): String {
        val value = (this[key] as? String)?.takeIf { it.isNotBlank() }
            ?: throw PackageImportException("Tag-ID '$key' fehlt oder ist leer.")
        if ('.' in value) throw PackageImportException("Tag-ID '$value' darf keinen Punkt enthalten.")
        return value
    }

    private fun Map<*, *>.tagLabel(key: String): String =
        (this[key] as? String)?.takeIf { it.isNotBlank() }
            ?: throw PackageImportException("Tag-Beschriftung '$key' fehlt oder ist leer.")
}
