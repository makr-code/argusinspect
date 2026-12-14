package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.FieldSchema
import de.dataport.argus.domain.model.PackageAnswer
import de.dataport.argus.domain.model.PackageMedia
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.Section
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.inject.Inject
import kotlinx.serialization.json.Json
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class PackageImportException(message: String) : Exception(message)

class PackageParser @Inject constructor() {
    companion object {
        val requiredFiles = setOf(
            "manifest.yaml", "checklist_definition.yaml", "form_schema.yaml",
            "ui_definition.yaml", "database_contract.yaml", "media_contract.yaml", "package_data.sql"
        )
        private const val MAX_TEXT_FILE_SIZE = 2 * 1024 * 1024
        private const val MAX_MEDIA_FILE_SIZE = 50 * 1024 * 1024
        private const val MAX_ARCHIVE_SIZE = 200 * 1024 * 1024
        private const val MAX_ENTRIES = 100
        private val allowedMedia = mapOf(
            "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png",
            "webp" to "image/webp", "heic" to "image/heic",
            "mp4" to "video/mp4", "mov" to "video/quicktime",
            "pdf" to "application/pdf", "txt" to "text/plain", "csv" to "text/csv",
            "m4a" to "audio/mp4", "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg"
        )
        private val metadataKeys = setOf(
            "package_id", "package_version", "title", "facility_id", "facility_name",
            "location", "permit_number", "checklist_id", "checklist_version"
        )
    }

    fun readZip(input: InputStream, mediaDirectory: File? = null): ChecklistPackage {
        val files = mutableMapOf<String, String>()
        val media = mutableListOf<PackageMedia>()
        val createdMediaFiles = mutableListOf<File>()
        var archiveSize = 0L
        var mediaDirectoryEntrySeen = false
        try {
            ZipInputStream(input).use { zip ->
                var count = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++count > MAX_ENTRIES) throw PackageImportException("Das ZIP enthält zu viele Einträge.")
                    if (entry.isDirectory) {
                        if (entry.name != "media/" || mediaDirectoryEntrySeen) {
                            throw PackageImportException("Der Ordner im ZIP ist nicht zulässig.")
                        }
                        if (zip.read() != -1) throw PackageImportException("Der Medieneintrag muss leer sein.")
                        mediaDirectoryEntrySeen = true
                        zip.closeEntry()
                        continue
                    }
                    val isMedia = entry.name.startsWith("media/")
                    if (!isMedia && entry.name !in requiredFiles) {
                        throw PackageImportException("Das ZIP enthält einen unbekannten Eintrag.")
                    }
                    if (isMedia) {
                        val fileName = entry.name.removePrefix("media/")
                        if (!fileName.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}")) ||
                            fileName.contains("..") || '/' in fileName || '\\' in fileName
                        ) {
                            throw PackageImportException("Der Medienpfad im ZIP ist ungültig.")
                        }
                        if (media.any { it.fileName.equals(fileName, ignoreCase = true) }) {
                            throw PackageImportException("Eine Mediendatei ist mehrfach vorhanden.")
                        }
                        val extension = fileName.substringAfterLast('.', "").lowercase()
                        val mediaType = allowedMedia[extension]
                            ?: throw PackageImportException("Das Medienformat .$extension ist nicht zugelassen.")
                        val target = mediaDirectory?.let { directory ->
                            if (!directory.exists() && !directory.mkdirs()) {
                                throw PackageImportException("Der Medienordner kann nicht erstellt werden.")
                            }
                            if (!directory.isDirectory) {
                                throw PackageImportException("Der Medienordner ist ungültig.")
                            }
                            var candidate: File
                            do {
                                candidate = File(directory, "${UUID.randomUUID()}.$extension")
                            } while (!candidate.createNewFile())
                            createdMediaFiles += candidate
                            candidate
                        }
                        val isText = extension == "txt" || extension == "csv"
                        val copied = copyEntry(
                            zip,
                            target,
                            MAX_MEDIA_FILE_SIZE,
                            MAX_ARCHIVE_SIZE - archiveSize,
                            isText
                        )
                        if (copied.size == 0) throw PackageImportException("Leere Mediendateien sind nicht zulässig.")
                        val size = copied.size
                        archiveSize += size
                        if (archiveSize > MAX_ARCHIVE_SIZE) throw PackageImportException("Das entpackte Paket ist zu groß.")
                        if (!isSafeMedia(extension, copied.header)) {
                            target?.delete()
                            throw PackageImportException("Der Dateiinhalt stimmt nicht mit dem Medienformat überein.")
                        }
                        media += PackageMedia(fileName, mediaType, target?.absolutePath.orEmpty())
                    } else {
                        if (entry.name in files) throw PackageImportException("Eine Paketdatei ist mehrfach vorhanden.")
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read == -1) break
                            if (output.size() + read > MAX_TEXT_FILE_SIZE) {
                                throw PackageImportException("Eine Paketdatei ist zu groß.")
                            }
                            archiveSize += read
                            if (archiveSize > MAX_ARCHIVE_SIZE) throw PackageImportException("Das entpackte Paket ist zu groß.")
                            output.write(buffer, 0, read)
                        }
                        files[entry.name] = decodeUtf8(output.toByteArray())
                    }
                    zip.closeEntry()
                }
            }
            return parse(files, media)
        } catch (e: PackageImportException) {
            createdMediaFiles.forEach { it.delete() }
            throw e
        } catch (e: Exception) {
            createdMediaFiles.forEach { it.delete() }
            throw PackageImportException("Das ZIP-Paket ist beschädigt oder ungültig.")
        }
    }

    private data class CopiedEntry(
        val size: Int,
        val header: ByteArray
    )

    private class Utf8TextValidator {
        private var continuationBytes = 0
        private var nextByteMin = 0x80
        private var nextByteMax = 0xbf
        private var position = 0
        private var startsWithM = false

        fun accept(bytes: ByteArray, count: Int) {
            for (index in 0 until count) {
                val value = bytes[index].toInt() and 0xff
                if (position == 0) startsWithM = value == 'M'.code
                if (position == 1 && startsWithM && value == 'Z'.code) invalid()
                position++
                if (continuationBytes > 0) {
                    if (value !in nextByteMin..nextByteMax) invalid()
                    continuationBytes--
                    nextByteMin = 0x80
                    nextByteMax = 0xbf
                } else {
                    when {
                        value == 0x09 || value == 0x0a || value == 0x0d || value in 0x20..0x7e -> Unit
                        value in 0xc2..0xdf -> continuationBytes = 1
                        value == 0xe0 -> {
                            continuationBytes = 2
                            nextByteMin = 0xa0
                        }
                        value in 0xe1..0xec || value in 0xee..0xef -> continuationBytes = 2
                        value == 0xed -> {
                            continuationBytes = 2
                            nextByteMax = 0x9f
                        }
                        value == 0xf0 -> {
                            continuationBytes = 3
                            nextByteMin = 0x90
                        }
                        value in 0xf1..0xf3 -> continuationBytes = 3
                        value == 0xf4 -> {
                            continuationBytes = 3
                            nextByteMax = 0x8f
                        }
                        else -> invalid()
                    }
                }
            }
        }

        fun finish() {
            if (continuationBytes != 0) invalid()
        }

        private fun invalid(): Nothing =
            throw PackageImportException("Eine Textmediendatei enthält ungültiges UTF-8 oder nicht zugelassene Daten.")
    }

    private fun copyEntry(
        zip: ZipInputStream,
        target: File?,
        maxSize: Int,
        remainingArchiveSize: Long,
        validateText: Boolean = false
    ): CopiedEntry {
        val fileOutput = target?.outputStream()
        val header = ByteArray(16)
        var headerSize = 0
        var size = 0
        val textValidator = if (validateText) Utf8TextValidator() else null
        val buffer = ByteArray(8192)
        try {
            while (true) {
                val read = zip.read(buffer)
                if (read == -1) break
                if (size + read > maxSize) throw PackageImportException("Eine Mediendatei ist zu groß.")
                if (size.toLong() + read > remainingArchiveSize) {
                    throw PackageImportException("Das entpackte Paket ist zu groß.")
                }
                val copy = minOf(read, header.size - headerSize)
                if (copy > 0) {
                    buffer.copyInto(header, headerSize, 0, copy)
                    headerSize += copy
                }
                textValidator?.accept(buffer, read)
                fileOutput?.write(buffer, 0, read)
                size += read
            }
            fileOutput?.close()
            textValidator?.finish()
            return CopiedEntry(size, header.copyOf(headerSize))
        } catch (e: Exception) {
            fileOutput?.close()
            target?.delete()
            throw e
        }
    }

    private fun decodeUtf8(bytes: ByteArray): String = try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: Exception) {
        throw PackageImportException("Eine Paketdatei enthält ungültiges UTF-8.")
    }

    private fun isSafeMedia(extension: String, header: ByteArray): Boolean {
        fun starts(vararg bytes: Int) = header.size >= bytes.size && bytes.indices.all { (header[it].toInt() and 0xff) == bytes[it] }
        return when (extension) {
            "jpg", "jpeg" -> starts(0xff, 0xd8, 0xff)
            "png" -> starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
            "webp" -> header.size >= 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP"
            "heic", "mp4", "mov", "m4a" ->
                header.size >= 12 && header.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp"
            "pdf" -> header.copyOfRange(0, minOf(header.size, 5)).toString(Charsets.US_ASCII) == "%PDF-"
            "txt", "csv" -> true
            "mp3" -> starts(0x49, 0x44, 0x33) || header.size >= 2 && header[0] == 0xff.toByte() &&
                (header[1].toInt() and 0xe0) == 0xe0
            "wav" -> header.size >= 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WAVE"
            "ogg" -> header.size >= 4 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "OggS"
            else -> false
        }
    }

    fun parse(files: Map<String, String>, media: List<PackageMedia> = emptyList()): ChecklistPackage {
        val missing = requiredFiles - files.keys
        if (missing.isNotEmpty()) throw PackageImportException("Pflichtdateien fehlen: ${missing.sorted().joinToString()}")
        try {
            val settings = LoadSettings.builder()
                .setAllowDuplicateKeys(false)
                .setMaxAliasesForCollections(0)
                .setCodePointLimit(MAX_TEXT_FILE_SIZE)
                .build()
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
            if (manifest["format_version"]?.toString() != "1") {
                throw PackageImportException("Die Paketformat-Version wird nicht unterstützt.")
            }
            val definition = document("checklist_definition.yaml")
            val schema = document("form_schema.yaml")
            document("ui_definition.yaml")
            document("database_contract.yaml")
            document("media_contract.yaml")
            val ui = files.getValue("ui_definition.yaml")
            val databaseContract = files.getValue("database_contract.yaml")
            val mediaContract = files.getValue("media_contract.yaml")
            val sql = parseSql(files.getValue("package_data.sql"))
            if (definition.required("checklist_id") != sql.metadata.getValue("checklist_id") ||
                definition.required("checklist_version") != sql.metadata.getValue("checklist_version")
            ) {
                throw PackageImportException("Die Checklistenfassung in YAML und SQL stimmt nicht überein.")
            }
            val schemas = (schema["schemas"] as? Map<*, *>)?.map { (key, value) ->
                val id = key as? String ?: throw PackageImportException("Ungültige Schema-ID.")
                val field = value as? Map<*, *> ?: throw PackageImportException("Ungültiges Schema '$id'.")
                val type = field.required("type")
                if (type !in setOf(
                        "text", "textarea", "integer", "date", "time", "checkbox", "checkbox_group",
                        "radio", "dropdown", "media_collection", "media_reference", "location"
                    )
                ) throw PackageImportException("Unbekannter Feldtyp '$type'.")
                val options = when (val rawOptions = field["options"]) {
                    null -> emptyList()
                    is List<*> -> rawOptions.map {
                        (it as? String)?.takeIf(String::isNotBlank)
                            ?: throw PackageImportException("Ungültige Antwortoption in '$id'.")
                    }
                    else -> throw PackageImportException("Ungültige Antwortoptionen in '$id'.")
                }
                if (type in setOf("radio", "dropdown", "checkbox_group") && options.isEmpty()) {
                    throw PackageImportException("Antwortoptionen für '$id' fehlen.")
                }
                if (options.distinct().size != options.size) {
                    throw PackageImportException("Doppelte Antwortoption in '$id'.")
                }
                id to FieldSchema(
                    type, field.optional("label"), options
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
                    val followUpSchema = when (val value = question["follow_up_schema"]) {
                        null -> ""
                        is String -> value
                        else -> throw PackageImportException("Ungültiges Folgeschema bei '$questionId'.")
                    }
                    if (followUpSchema.isNotEmpty() && followUpSchema !in schemas) {
                        throw PackageImportException("Unbekanntes Folgeschema: $followUpSchema")
                    }
                    val required = when (val rawRequired = question["required"]) {
                        null -> false
                        is Boolean -> rawRequired
                        else -> throw PackageImportException("Ungültiger Pflichtfeldstatus bei '$questionId'.")
                    }
                    val references = when (val rawReferences = question["legal_reference"]) {
                        null -> emptyList()
                        is List<*> -> rawReferences.map {
                            it as? String ?: throw PackageImportException("Ungültiger Rechtsbezug.")
                        }
                        else -> throw PackageImportException("Ungültiger Rechtsbezug bei '$questionId'.")
                    }
                    Question(
                        id = questionId,
                        question = question.required("question"),
                        authorityData = question.optional("authority_data"),
                        legalReferences = references,
                        responseSchema = schemaId,
                        followUpSchema = followUpSchema,
                        required = required
                    )
                })
            }
            val questions = sections.flatMap { it.questions }.map { it.id }.toSet()
            if (sql.answers.any { it.questionId !in questions }) {
                throw PackageImportException("Die SQL-Datei enthält Antworten zu unbekannten Prüfpunkten.")
            }
            return ChecklistPackage(
                packageId = sql.metadata.getValue("package_id"),
                packageVersion = sql.metadata.getValue("package_version"),
                title = sql.metadata.getValue("title"),
                facilityId = sql.metadata.getValue("facility_id"),
                facilityName = sql.metadata.getValue("facility_name"),
                location = sql.metadata.getValue("location"),
                permitNumber = sql.metadata.getValue("permit_number"),
                checklistId = sql.metadata.getValue("checklist_id"),
                checklistVersion = sql.metadata.getValue("checklist_version"),
                sections = sections,
                schemas = schemas,
                packageAnswers = sql.answers,
                packagedMedia = media,
                uiDefinition = ui,
                databaseContract = databaseContract,
                mediaContract = mediaContract
            )
        } catch (e: PackageImportException) {
            throw e
        } catch (e: Exception) {
            throw PackageImportException("Das Paket enthält ungültige Daten oder YAML.")
        }
    }

    private data class ParsedSql(val metadata: Map<String, String>, val answers: List<PackageAnswer>)

    private fun parseSql(script: String): ParsedSql {
        if (script.length > MAX_TEXT_FILE_SIZE) throw PackageImportException("Die SQL-Datei ist zu groß.")
        val statements = splitSqlStatements(script)
        val metadata = linkedMapOf<String, String>()
        val answers = mutableListOf<PackageAnswer>()
        val answerKeys = mutableSetOf<Pair<String, String>>()
        var metadataTable = false
        var answersTable = false
        val createMetadata = Regex(
            """(?is)^CREATE\s+TABLE(?:\s+IF\s+NOT\s+EXISTS)?\s+package_metadata\s*\(\s*key\s+TEXT\s+PRIMARY\s+KEY\s*,\s*value\s+TEXT\s+NOT\s+NULL\s*\)$"""
        )
        val createAnswers = Regex(
            """(?is)^CREATE\s+TABLE(?:\s+IF\s+NOT\s+EXISTS)?\s+package_answers\s*\(\s*question_id\s+TEXT\s+NOT\s+NULL\s*,\s*field_id\s+TEXT\s+NOT\s+NULL\s*,\s*value_json\s+TEXT\s+NOT\s+NULL\s*,\s*PRIMARY\s+KEY\s*\(\s*question_id\s*,\s*field_id\s*\)\s*\)$"""
        )
        val literal = """'((?:''|[^'])*+)'"""
        val insertMetadata = Regex("""(?is)^INSERT\s+INTO\s+package_metadata\s*\(\s*key\s*,\s*value\s*\)\s*VALUES\s*\(\s*$literal\s*,\s*$literal\s*\)$""")
        val insertAnswer = Regex("""(?is)^INSERT\s+INTO\s+package_answers\s*\(\s*question_id\s*,\s*field_id\s*,\s*value_json\s*\)\s*VALUES\s*\(\s*$literal\s*,\s*$literal\s*,\s*$literal\s*\)$""")
        for (statement in statements) {
            when {
                createMetadata.matches(statement) && !metadataTable -> metadataTable = true
                createAnswers.matches(statement) && !answersTable -> answersTable = true
                else -> {
                    val meta = insertMetadata.matchEntire(statement)
                    val answer = insertAnswer.matchEntire(statement)
                    when {
                        meta != null -> {
                            val key = unescapeSql(meta.groupValues[1])
                            val value = unescapeSql(meta.groupValues[2])
                            if (key !in metadataKeys || value.isBlank() || metadata.put(key, value) != null) {
                                throw PackageImportException("Ungültige oder doppelte Metadaten in der SQL-Datei.")
                            }
                        }
                        answer != null -> {
                            val questionId = unescapeSql(answer.groupValues[1])
                            val fieldId = unescapeSql(answer.groupValues[2])
                            val value = unescapeSql(answer.groupValues[3])
                            if (questionId.isBlank() || fieldId.isBlank()) {
                                throw PackageImportException("Ungültige Antwort in der SQL-Datei.")
                            }
                            try {
                                Json.parseToJsonElement(value)
                            } catch (_: Exception) {
                                throw PackageImportException("Eine Antwort in der SQL-Datei enthält ungültiges JSON.")
                            }
                            if (!answerKeys.add(questionId to fieldId)) {
                                throw PackageImportException("Eine Antwort ist in der SQL-Datei mehrfach vorhanden.")
                            }
                            answers += PackageAnswer(questionId, fieldId, value)
                        }
                        else -> throw PackageImportException("Die SQL-Datei enthält nicht zugelassene SQL-Befehle.")
                    }
                }
            }
        }
        if (!metadataTable || !answersTable || metadata.keys != metadataKeys) {
            throw PackageImportException("Die SQL-Datei enthält kein vollständiges ARGUS-Metadaten- und Antwortschema.")
        }
        return ParsedSql(metadata, answers)
    }

    private fun splitSqlStatements(script: String): List<String> {
        val statements = mutableListOf<String>()
        val current = StringBuilder()
        var inString = false
        var index = 0
        while (index < script.length) {
            val char = script[index]
            if (char == '\'') {
                current.append(char)
                if (inString && index + 1 < script.length && script[index + 1] == '\'') {
                    current.append(script[index + 1])
                    index++
                } else {
                    inString = !inString
                }
            } else if (char == ';' && !inString) {
                if (current.isNotBlank()) statements += current.toString().trim()
                current.clear()
            } else {
                current.append(char)
            }
            index++
        }
        if (inString) throw PackageImportException("Die SQL-Datei enthält eine nicht abgeschlossene Zeichenkette.")
        if (current.isNotBlank()) statements += current.toString().trim()
        return statements
    }

    private fun unescapeSql(value: String) = value.replace("''", "'")
}
