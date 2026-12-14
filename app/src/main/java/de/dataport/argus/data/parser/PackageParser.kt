package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.FieldSchema
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.Section
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject

class PackageImportException(message: String) : Exception(message)

class PackageParser @Inject constructor() {
    companion object {
        val requiredFiles = setOf(
            "manifest.yaml", "checklist_definition.yaml", "form_schema.yaml",
            "ui_definition.yaml", "database_contract.yaml", "media_contract.yaml"
        )
        private const val MAX_FILE_SIZE = 2 * 1024 * 1024
        private const val MAX_ENTRIES = 32
    }

    fun readZip(input: InputStream): ChecklistPackage {
        val files = mutableMapOf<String, String>()
        ZipInputStream(input).use { zip ->
            var count = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++count > MAX_ENTRIES) throw PackageImportException("Das ZIP enthält zu viele Einträge.")
                if (entry.isDirectory || entry.name !in requiredFiles) {
                    throw PackageImportException("Das ZIP enthält einen unbekannten Eintrag.")
                }
                if (entry.name in files) throw PackageImportException("Eine Paketdatei ist mehrfach vorhanden.")
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = zip.read(buffer)
                    if (read == -1) break
                    if (output.size() + read > MAX_FILE_SIZE) {
                        throw PackageImportException("Eine Paketdatei ist zu groß.")
                    }
                    output.write(buffer, 0, read)
                }
                files[entry.name] = output.toByteArray().toString(Charsets.UTF_8)
                zip.closeEntry()
            }
        }
        return parse(files)
    }

    fun parse(files: Map<String, String>): ChecklistPackage {
        val missing = requiredFiles - files.keys
        if (missing.isNotEmpty()) throw PackageImportException("Pflichtdateien fehlen: ${missing.sorted().joinToString()}")
        try {
            val settings = LoadSettings.builder().setMaxAliasesForCollections(0).setCodePointLimit(MAX_FILE_SIZE).build()
            fun document(name: String): Map<*, *> =
                Load(settings).loadFromString(files.getValue(name)) as? Map<*, *>
                    ?: throw PackageImportException("$name muss ein YAML-Objekt enthalten.")
            fun Map<*, *>.required(key: String): String =
                (this[key] as? String)?.takeIf { it.isNotBlank() }
                    ?: throw PackageImportException("Pflichtfeld '$key' fehlt oder ist ungültig.")
            fun Map<*, *>.optional(key: String) = this[key] as? String ?: ""
            fun Map<*, *>.objects(key: String): List<Map<*, *>> =
                (this[key] as? List<*>)?.map {
                    it as? Map<*, *> ?: throw PackageImportException("'$key' enthält einen ungültigen Eintrag.")
                } ?: throw PackageImportException("Liste '$key' fehlt.")

            val manifest = document("manifest.yaml")
            val definition = document("checklist_definition.yaml")
            val schema = document("form_schema.yaml")
            document("ui_definition.yaml")
            document("database_contract.yaml")
            document("media_contract.yaml")
            val schemas = (schema["schemas"] as? Map<*, *>)?.map { (key, value) ->
                val id = key as? String ?: throw PackageImportException("Ungültige Schema-ID.")
                val field = value as? Map<*, *> ?: throw PackageImportException("Ungültiges Schema '$id'.")
                id to FieldSchema(
                    field.required("type"), field.optional("label"),
                    (field["options"] as? List<*>)?.map {
                        it as? String ?: throw PackageImportException("Ungültige Antwortoption in '$id'.")
                    } ?: emptyList()
                )
            }?.toMap() ?: throw PackageImportException("Formularschemas fehlen.")
            val ids = mutableSetOf<String>()
            fun unique(id: String) {
                if (!ids.add(id)) throw PackageImportException("Doppelte ID in der Checkliste: $id")
            }
            val sections = definition.objects("sections").map { section ->
                val id = section.required("id").also(::unique)
                Section(id, section.required("title"), section.objects("questions").map { question ->
                    val questionId = question.required("id").also(::unique)
                    val schemaId = question.required("response_schema")
                    if (schemaId !in schemas) throw PackageImportException("Unbekanntes Antwortschema: $schemaId")
                    Question(
                        id = questionId,
                        question = question.required("question"),
                        authorityData = question.optional("authority_data"),
                        legalReferences = (question["legal_reference"] as? List<*>)?.map {
                            it as? String ?: throw PackageImportException("Ungültiger Rechtsbezug.")
                        } ?: emptyList(),
                        responseSchema = schemaId,
                        followUpSchema = question.optional("follow_up_schema"),
                        required = question["required"] as? Boolean ?: false
                    )
                })
            }
            return ChecklistPackage(
                manifest.required("package_id"), manifest.required("package_version"),
                manifest.required("title"), manifest.required("facility_id"),
                manifest.required("facility_name"), manifest.required("location"),
                manifest.required("permit_number"), definition.required("checklist_id"),
                definition.required("checklist_version"), sections, schemas,
                files.getValue("ui_definition.yaml"), files.getValue("database_contract.yaml"),
                files.getValue("media_contract.yaml")
            )
        } catch (e: PackageImportException) {
            throw e
        } catch (e: Exception) {
            throw PackageImportException("Das Paket enthält ungültiges YAML.")
        }
    }
}
