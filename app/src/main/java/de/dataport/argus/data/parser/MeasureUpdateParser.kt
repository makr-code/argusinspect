package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.MeasureUpdate
import de.dataport.argus.domain.model.MeasureUpdateType
import java.time.Instant
import javax.inject.Inject
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class MeasureUpdateParser @Inject constructor() {
    fun parse(content: String): List<MeasureUpdate> {
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setMaxAliasesForCollections(0)
            .setCodePointLimit(2 * 1024 * 1024)
            .build()
        val root = Load(settings).loadFromString(content) as? Map<*, *>
            ?: throw PackageImportException("measure_updates.yaml muss ein YAML-Objekt enthalten.")
        root.allowed("schema_version", "measure_updates")
        if (root.requiredString("schema_version") != "1.0") {
            throw PackageImportException("Die Maßnahmenfortschreibungs-Schema-Version wird nicht unterstützt.")
        }
        val values = root["measure_updates"] as? List<*>
            ?: throw PackageImportException("measure_updates muss eine Liste sein.")
        val updates = values.map { raw ->
            val update = raw as? Map<*, *>
                ?: throw PackageImportException("measure_updates enthält einen ungültigen Eintrag.")
            update.allowed(
                "measure_update_id", "measure_id", "inspection_id", "update_type",
                "updated_at", "related_item_id", "evidence_reference", "note"
            )
            val updatedAt = update.requiredString("updated_at")
            runCatching { Instant.parse(updatedAt) }.getOrElse {
                throw PackageImportException("updated_at '$updatedAt' ist kein ISO-Zeitstempel.")
            }
            val updateType = update.requiredString("update_type")
            MeasureUpdate(
                updateId = update.requiredString("measure_update_id"),
                measureId = update.requiredString("measure_id"),
                inspectionId = update.requiredString("inspection_id"),
                updateType = enumValues<MeasureUpdateType>().firstOrNull {
                    it.name.equals(updateType, ignoreCase = true)
                } ?: throw PackageImportException("Unbekannter Maßnahmenfortschreibungstyp '$updateType'."),
                updatedAt = updatedAt,
                relatedItemId = update.requiredString("related_item_id"),
                evidenceReference = update.optionalString("evidence_reference"),
                note = update.optionalString("note")
            )
        }
        val duplicateUpdates = updates.groupBy { it.updateId }.filterValues { it.size > 1 }.keys
        if (duplicateUpdates.isNotEmpty()) {
            throw PackageImportException(
                "Doppelte Maßnahmenfortschreibungs-ID: ${duplicateUpdates.sorted().joinToString()}"
            )
        }
        return updates
    }

    private fun Map<*, *>.allowed(vararg names: String) {
        val unknown = keys.filterNot { it is String && it in names }.map(Any?::toString)
        if (unknown.isNotEmpty()) {
            throw PackageImportException(
                "Unbekannte Maßnahmenfortschreibungs-Eigenschaft: ${unknown.sorted().joinToString()}"
            )
        }
    }

    private fun Map<*, *>.requiredString(name: String): String =
        optionalStringOrNull(name)?.takeIf(String::isNotBlank)
            ?: throw PackageImportException("Maßnahmenfortschreibungs-Eigenschaft '$name' fehlt oder ist leer.")

    private fun Map<*, *>.optionalString(name: String): String = optionalStringOrNull(name).orEmpty()

    private fun Map<*, *>.optionalStringOrNull(name: String): String? {
        if (!containsKey(name)) return null
        return this[name] as? String
            ?: throw PackageImportException("Maßnahmenfortschreibungs-Eigenschaft '$name' muss Text sein.")
    }
}
