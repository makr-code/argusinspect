package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.InspectionSectionContext
import de.dataport.argus.domain.model.FieldSchema
import de.dataport.argus.domain.model.MeasureUpdate
import de.dataport.argus.domain.model.MeasureUpdateType
import de.dataport.argus.domain.model.InspectionResults
import de.dataport.argus.domain.model.PackageAnswer
import de.dataport.argus.domain.model.PackageMedia
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.Section
import de.dataport.argus.domain.model.questionMarkdownIssues
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.inject.Inject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class PackageImportException(message: String) : Exception(message)

class PackageParser @Inject constructor(
    private val presentationParser: PresentationParser,
    private val sectionContextParser: SectionContextParser,
    private val measureUpdateParser: MeasureUpdateParser,
    private val inspectionResultParser: InspectionResultParser,
    private val tagDefinitionParser: TagDefinitionParser,
    private val knowledgeBaseParser: KnowledgeBaseParser,
    private val skillDefinitionParser: SkillDefinitionParser
) {
    constructor() : this(
        PresentationParser(),
        SectionContextParser(),
        MeasureUpdateParser(),
        InspectionResultParser(),
        TagDefinitionParser(),
        KnowledgeBaseParser(),
        SkillDefinitionParser()
    )

    companion object {
        private const val MANIFEST_PATH = "manifest.yaml"
        private const val MAX_TEXT_FILE_SIZE = 2 * 1024 * 1024
        private const val MAX_MEDIA_FILE_SIZE = 50 * 1024 * 1024
        private const val MAX_ARCHIVE_SIZE = 200 * 1024 * 1024
        private const val MAX_ENTRIES = 1000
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
        val stagingDirectory = File.createTempFile("argus-package-", ".staging").let {
            check(it.delete()) { "Das temporäre Paketverzeichnis kann nicht vorbereitet werden." }
            check(it.mkdir()) { "Das temporäre Paketverzeichnis kann nicht erstellt werden." }
            it
        }
        val stagedEntries = mutableMapOf<String, File>()
        var archiveSize = 0L
        val seenDirectories = mutableSetOf<String>()
        try {
            ZipInputStream(input).use { zip ->
                var count = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++count > MAX_ENTRIES) throw PackageImportException("Das ZIP enthält zu viele Einträge.")
                    validateArchivePath(entry.name, entry.isDirectory)
                    if (entry.isDirectory) {
                        if (!seenDirectories.add(entry.name)) throw PackageImportException("Ein ZIP-Ordner ist mehrfach vorhanden.")
                        if (zip.read() != -1) throw PackageImportException("Der Medieneintrag muss leer sein.")
                        zip.closeEntry()
                        continue
                    }
                    if (entry.name in stagedEntries) {
                        throw PackageImportException("Eine Paketdatei ist mehrfach vorhanden.")
                    }
                    val staged = File(stagingDirectory, UUID.randomUUID().toString())
                    check(staged.createNewFile()) { "Die Paketdatei kann nicht zwischengespeichert werden." }
                    val copied = copyEntry(
                        zip,
                        staged,
                        MAX_MEDIA_FILE_SIZE,
                        MAX_ARCHIVE_SIZE - archiveSize
                    )
                    if (copied.size == 0) throw PackageImportException("Leere Paketdateien sind nicht zulässig.")
                    archiveSize += copied.size
                    stagedEntries[entry.name] = staged
                    zip.closeEntry()
                }
            }

            val manifestFile = stagedEntries[MANIFEST_PATH]
                ?: throw PackageImportException("Das Paketmanifest '$MANIFEST_PATH' fehlt.")
            if (manifestFile.length() > MAX_TEXT_FILE_SIZE) {
                throw PackageImportException("Eine Paketdatei ist zu groß.")
            }
            val manifest = parseYamlDocument(decodeUtf8(manifestFile.readBytes()), MANIFEST_PATH)
            val layout = resolveLayout(manifest)
            val referencedFiles = layout.referencedFiles()
            val missing = referencedFiles - stagedEntries.keys
            if (missing.isNotEmpty()) {
                throw PackageImportException("Pflichtdateien fehlen: ${missing.sorted().joinToString()}")
            }
            val nonReferenced = stagedEntries - referencedFiles
            val invalidPath = nonReferenced.keys.firstOrNull {
                !it.startsWith(layout.mediaDirectory + "/")
            }
            if (invalidPath != null) {
                throw PackageImportException(
                    "Der nicht referenzierte ZIP-Eintrag '$invalidPath' liegt außerhalb des Medien-Ablagepfads."
                )
            }

            referencedFiles.forEach { path ->
                val staged = stagedEntries.getValue(path)
                if (staged.length() > MAX_TEXT_FILE_SIZE) {
                    throw PackageImportException("Eine Paketdatei ist zu groß.")
                }
                files[path] = decodeUtf8(staged.readBytes())
            }
            layout.integrityManifest?.let { path ->
                validateIntegrityManifest(files.getValue(path), stagedEntries.filterKeys { it != path })
            }
            nonReferenced.keys.sorted().forEach { path ->
                val extension = path.substringAfterLast('.', "").lowercase()
                val mediaType = allowedMedia[extension]
                    ?: throw PackageImportException("Das Medienformat .$extension ist nicht zugelassen.")
                val staged = stagedEntries.getValue(path)
                val header = staged.inputStream().use { stream ->
                    ByteArray(16).let { bytes ->
                        val count = stream.read(bytes)
                        bytes.copyOf(maxOf(count, 0))
                    }
                }
                if (!isSafeMedia(extension, header)) {
                    throw PackageImportException("Der Dateiinhalt stimmt nicht mit dem Medienformat überein.")
                }
                if (extension == "txt" || extension == "csv") {
                    val validator = Utf8TextValidator()
                    staged.inputStream().use { stream ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            validator.accept(buffer, read)
                        }
                    }
                    validator.finish()
                }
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
                    staged.copyTo(candidate, overwrite = true)
                    candidate
                }
                media += PackageMedia(
                    path.substringAfterLast('/'),
                    mediaType,
                    target?.absolutePath.orEmpty(),
                    path,
                    staged.inputStream().use { input ->
                        val sha = MessageDigest.getInstance("SHA-256")
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) error("Die Mediendatei kann nicht gelesen werden.")
                            sha.update(buffer, 0, read)
                        }
                        sha.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    }
                )
            }
            return parse(files, media)
        } catch (e: PackageImportException) {
            createdMediaFiles.forEach { it.delete() }
            throw e
        } catch (e: Exception) {
            createdMediaFiles.forEach { it.delete() }
            throw PackageImportException("Das ZIP-Paket ist beschädigt oder ungültig.")
        } finally {
            stagingDirectory.deleteRecursively()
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
                    when (value) {
                        0x09, 0x0a, 0x0d, in 0x20..0x7e -> Unit
                        in 0xc2..0xdf -> continuationBytes = 1
                        0xe0 -> {
                            continuationBytes = 2
                            nextByteMin = 0xa0
                        }
                        in 0xe1..0xec, in 0xee..0xef -> continuationBytes = 2
                        0xed -> {
                            continuationBytes = 2
                            nextByteMax = 0x9f
                        }
                        0xf0 -> {
                            continuationBytes = 3
                            nextByteMin = 0x90
                        }
                        in 0xf1..0xf3 -> continuationBytes = 3
                        0xf4 -> {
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
        try {
            fun document(name: String): Map<*, *> =
                parseYamlDocument(files.getValue(name), name)
            fun Map<*, *>.required(key: String): String =
                (this[key] as? String)?.takeIf { it.isNotBlank() }
                    ?: throw PackageImportException("Pflichtfeld '$key' fehlt oder ist ungültig.")
            fun Map<*, *>.optional(key: String) = this[key] as? String ?: ""
            fun Map<*, *>.objects(key: String): List<Map<*, *>> =
                (this[key] as? List<*>)?.map {
                    it as? Map<*, *> ?: throw PackageImportException("'$key' enthält einen ungültigen Eintrag.")
                } ?: throw PackageImportException("Liste '$key' fehlt.")

            val manifest = document(MANIFEST_PATH)
            val layout = resolveLayout(manifest)
            validateReferencedFiles(files.keys, layout)
            val definition = document(layout.checklistDefinition)
            val schema = document(layout.formSchema)
            document(layout.databaseContract)
            document(layout.mediaContract)
            val presentation = presentationParser.parse(files.getValue(layout.uiDefinition))
            val databaseContract = files.getValue(layout.databaseContract)
            val mediaContract = files.getValue(layout.mediaContract)
            val embeddedTagCategories = tagDefinitionParser.parseCategories(definition)
            val externalTagCategories = layout.tagDefinitions
                ?.let { tagDefinitionParser.parse(files.getValue(it), it) }
            val tagCategories = when {
                externalTagCategories == null -> embeddedTagCategories
                embeddedTagCategories.isEmpty() -> externalTagCategories
                embeddedTagCategories != externalTagCategories ->
                    throw PackageImportException(
                        "Tag-Kategorien aus checklist.yaml und tag_definitions widersprechen sich."
                    )
                else -> embeddedTagCategories
            }
            val sql = parseSql(files.getValue(layout.packageData))
            validateInspectionIdentity(manifest, sql)
            val invalidMedia = media.firstOrNull {
                !it.archivePath.startsWith(layout.mediaDirectory + "/")
            }
            if (invalidMedia != null) {
                throw PackageImportException(
                    "Die Mediendatei '${invalidMedia.archivePath}' liegt außerhalb des definierten Ablagepfads."
                )
            }
            val duplicateMedia = media.groupBy { it.archivePath }.entries.firstOrNull { it.value.size > 1 }
            if (duplicateMedia != null) {
                throw PackageImportException(
                    "Der Medienpfad '${duplicateMedia.key}' ist im Paket mehrfach vorhanden."
                )
            }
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
                    val tagRefs = when (val rawTags = question["tags"]) {
                        null -> emptyList()
                        is List<*> -> rawTags.map {
                            (it as? String)?.takeIf(String::isNotBlank)
                                ?: throw PackageImportException("Ungültige Tag-Referenz bei '$questionId'.")
                        }
                        else -> throw PackageImportException("Ungültige Tag-Referenzen bei '$questionId'.")
                    }
                    if (tagRefs.distinct().size != tagRefs.size) {
                        throw PackageImportException("Doppelte Tag-Referenz bei '$questionId'.")
                    }
                    Question(
                        id = questionId,
                        question = question.required("question"),
                        authorityData = question.optional("authority_data"),
                        legalReferences = references,
                        tagRefs = tagRefs,
                        responseSchema = schemaId,
                        followUpSchema = followUpSchema,
                        required = required
                    )
                })
            }
            val tagReferences = tagCategories.associate { category ->
                category.id to category.tags.map { tag -> "${category.id}.${tag.id}" }.toSet()
            }
            sections.flatMap { it.questions }.forEach { question ->
                question.tagRefs.forEach { ref ->
                    val categoryId = ref.substringBefore('.', missingDelimiterValue = "")
                    if (ref.count { it == '.' } != 1 ||
                        tagReferences[categoryId]?.contains(ref) != true
                    ) {
                        throw PackageImportException(
                            "Prüfpunkt '${question.id}' referenziert unbekannten Tag '$ref'."
                        )
                    }
                }
                tagCategories.filterNot { it.multiSelect }.forEach { category ->
                    val count = question.tagRefs.count { it.startsWith("${category.id}.") }
                    if (count > 1) {
                        throw PackageImportException(
                            "Prüfpunkt '${question.id}' referenziert mehrere Tags der Kategorie '${category.id}'."
                        )
                    }
                }
            }
            sections.flatMap { it.questions }.forEach { question ->
                val issues = questionMarkdownIssues(question.question, media) +
                    questionMarkdownIssues(question.authorityData, media)
                if (issues.isNotEmpty()) {
                    throw PackageImportException(
                        "Ungültige Markdown-Darstellung bei Prüfpunkt '${question.id}': ${issues.joinToString(" ")}"
                    )
                }
            }
            val questions = sections.flatMap { it.questions }.map { it.id }.toSet()
            val knowledgeFacts = layout.knowledge
                ?.let { knowledgeBaseParser.parse(files.getValue(it), questions) }
                .orEmpty()
            val skills = layout.skills
                ?.let { skillDefinitionParser.parse(files.getValue(it)) }
                .orEmpty()
            skills.forEach { skill ->
                val unknownCategories = skill.requiredCitationCategories -
                    knowledgeFacts.map { it.category }.toSet()
                if (unknownCategories.isNotEmpty()) {
                    throw PackageImportException(
                        "Skill '${skill.id}' referenziert unbekannte Zitationskategorien: " +
                            unknownCategories.sorted().joinToString()
                    )
                }
            }
            if (sql.answers.any { it.questionId !in questions }) {
                throw PackageImportException("Die SQL-Datei enthält Antworten zu unbekannten Prüfpunkten.")
            }
            presentation.inspection.reviewFieldId?.let { fieldId ->
                if (sql.answers.any { it.fieldId == fieldId && it.valueJson !in setOf("true", "false") }) {
                    throw PackageImportException("Prüfstatus '$fieldId' muss ein Boolean sein.")
                }
            }
            val unknownSections = presentation.sectionOverrides.keys - sections.map { it.id }.toSet()
            if (unknownSections.isNotEmpty()) {
                throw PackageImportException(
                    "Presentation-Overrides referenzieren unbekannte Abschnitte: ${unknownSections.sorted().joinToString()}"
                )
            }
            val unknownQuestions = presentation.questionOverrides.keys - questions
            if (unknownQuestions.isNotEmpty()) {
                throw PackageImportException(
                    "Presentation-Overrides referenzieren unbekannte Prüfpunkte: ${unknownQuestions.sorted().joinToString()}"
                )
            }
            val sectionIds = sections.map { it.id }.toSet()
            val unknownContextSections = layout.sectionDocuments.map { it.sectionId }.toSet() - sectionIds
            if (unknownContextSections.isNotEmpty()) {
                throw PackageImportException(
                    "Manifest-Kontexte referenzieren unbekannte Abschnitte: ${unknownContextSections.sorted().joinToString()}"
                )
            }
            val sectionContexts = layout.sectionDocuments.associate { document ->
                val context = sectionContextParser.parse(
                    sectionId = document.sectionId,
                    history = document.history?.let(files::getValue),
                    preAssignment = document.preAssignment?.let(files::getValue)
                )
                val section = sections.first { it.id == document.sectionId }
                val itemIds = section.questions.map { it.id }.toSet()
                val unknownItems = (
                    context.history?.priorFindings.orEmpty().map { it.relatedItemId } +
                        context.history?.priorMeasures.orEmpty().map { it.relatedItemId } +
                        context.preAssignment?.instructions.orEmpty().map { it.relatedItemId }
                    ).toSet() - itemIds
                if (unknownItems.isNotEmpty()) {
                    throw PackageImportException(
                        "Abschnittskontext '${document.sectionId}' referenziert unbekannte Prüfpunkte: " +
                            unknownItems.sorted().joinToString()
                    )
                }
                document.sectionId to context
            }
            val measureUpdates = layout.measureUpdates
                ?.let { measureUpdateParser.parse(files.getValue(it)) }
                .orEmpty()
            validateInspectionContexts(manifest, sectionContexts)
            validateRelatedHistoryAnswers(sql, sections, sectionContexts, measureUpdates)
            validateMeasureUpdates(manifest, measureUpdates, sectionContexts, media)
            val inspectionResults = layout.inspectionResults
                ?.let { inspectionResultParser.parse(files.getValue(it)) }
            validateInspectionResults(manifest, inspectionResults, sections, media, sql)
            presentation.inspection.reviewFieldId?.let { fieldId ->
                if (inspectionResults?.responses.orEmpty().any {
                        it.fieldId == fieldId && it.valueJson !in setOf("true", "false")
                    }
                ) {
                    throw PackageImportException("Prüfstatus '$fieldId' muss ein Boolean sein.")
                }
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
                tagCategories = tagCategories,
                knowledgeFacts = knowledgeFacts,
                skills = skills,
                sectionContexts = sectionContexts,
                measureUpdates = measureUpdates,
                packageAnswers = sql.answers,
                inspectionResults = inspectionResults,
                inspectionId = (manifest["inspection_package"] as? Map<*, *>)
                    ?.get("inspection_id") as? String ?: "",
                inspectionStatus = (manifest["inspection_package"] as? Map<*, *>)
                    ?.get("status") as? String ?: "",
                packagedMedia = media,
                presentation = presentation,
                databaseContract = databaseContract,
                mediaContract = mediaContract
            )
        } catch (e: PackageImportException) {
            throw e
        } catch (e: Exception) {
            throw PackageImportException("Das Paket enthält ungültige Daten oder YAML.")
        }
    }

    private fun parseYamlDocument(content: String, name: String): Map<*, *> {
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setMaxAliasesForCollections(0)
            .setCodePointLimit(MAX_TEXT_FILE_SIZE)
            .build()
        return Load(settings).loadFromString(content) as? Map<*, *>
            ?: throw PackageImportException("$name muss ein YAML-Objekt enthalten.")
    }

    private data class PackageLayout(
        val checklistDefinition: String,
        val formSchema: String,
        val packageData: String,
        val uiDefinition: String,
        val databaseContract: String,
        val mediaContract: String,
        val mediaDirectory: String,
        val sectionDocuments: List<SectionDocumentLayout>,
        val measureUpdates: String?,
        val tagDefinitions: String?,
        val knowledge: String?,
        val skills: String?,
        val inspectionResults: String?,
        val integrityManifest: String?
    ) {
        fun referencedFiles() = listOf(
            checklistDefinition, formSchema, packageData, uiDefinition, databaseContract, mediaContract, MANIFEST_PATH
        ) + sectionDocuments.flatMap { listOfNotNull(it.history, it.preAssignment) } +
            listOfNotNull(measureUpdates, tagDefinitions, inspectionResults) +
            listOfNotNull(knowledge, skills) +
            listOfNotNull(integrityManifest)
    }

    private data class SectionDocumentLayout(
        val sectionId: String,
        val history: String?,
        val preAssignment: String?
    )

    private fun resolveLayout(manifest: Map<*, *>): PackageLayout {
        val unknownManifestFields = manifest.keys.filterNot {
            it in setOf(
                "format_version", "inspection_package", "structure", "presentation", "storage"
            )
        }
        if (unknownManifestFields.isNotEmpty()) {
            throw PackageImportException(
                "Unbekannte Manifest-Eigenschaft: " +
                    unknownManifestFields.map(Any?::toString).sorted().joinToString()
            )
        }
        val version = manifest["format_version"]?.toString()
            ?: throw PackageImportException("Die Paketformat-Version fehlt.")
        if (version != "2") {
            throw PackageImportException("Nur Paketformat-Version 2 wird unterstützt.")
        }

        fun map(name: String): Map<*, *> = manifest[name] as? Map<*, *>
            ?: throw PackageImportException("Der YAML-Abschnitt '$name' fehlt.")
        fun Map<*, *>.path(name: String): String {
            val value = (this[name] as? String)?.takeIf(String::isNotBlank)
                ?: throw PackageImportException("Pfad '$name' fehlt oder ist ungültig.")
            validateArchivePath(value, false)
            return value
        }
        fun Map<*, *>.optionalPath(name: String): String? {
            if (!containsKey(name)) return null
            return (this[name] as? String)
                ?.takeIf(String::isNotBlank)
                ?.also { validateArchivePath(it, false) }
                ?: throw PackageImportException("Pfad '$name' fehlt oder ist ungültig.")
        }

        val structure = map("structure")
        val presentation = map("presentation")
        val storage = map("storage")
        val unknownStorage = storage.keys.filterNot {
            it in setOf(
                "database_contract", "media_contract", "media_directory",
                "inspection_results", "integrity_manifest"
            )
        }
        if (unknownStorage.isNotEmpty()) {
            throw PackageImportException(
                "Unbekannte Storage-Eigenschaft: " +
                    unknownStorage.map(Any?::toString).sorted().joinToString()
            )
        }
        val unknownStructure = structure.keys.filterNot {
            it in setOf(
                "checklist_definition", "form_schema", "package_data",
                "section_contexts", "measure_updates", "tag_definitions", "knowledge", "skills"
            )
        }
        if (unknownStructure.isNotEmpty()) {
            throw PackageImportException(
                "Unbekannte Structure-Eigenschaft: ${unknownStructure.map(Any?::toString).sorted().joinToString()}"
            )
        }

        val sectionDocuments = if (!structure.containsKey("section_contexts")) {
            emptyList()
        } else when (val rawContexts = structure["section_contexts"]) {
            is List<*> -> rawContexts.map { raw ->
                val context = raw as? Map<*, *>
                    ?: throw PackageImportException("section_contexts enthält einen ungültigen Eintrag.")
                val unknown = context.keys.filterNot {
                    it in setOf("section_id", "history", "pre_assignment")
                }
                if (unknown.isNotEmpty()) {
                    throw PackageImportException(
                        "Unbekannte Abschnittskontext-Eigenschaft: ${unknown.joinToString()}"
                    )
                }
                val sectionId = (context["section_id"] as? String)?.takeIf(String::isNotBlank)
                    ?: throw PackageImportException("section_id fehlt in section_contexts.")
                fun optionalPath(name: String): String? {
                    if (!context.containsKey(name)) return null
                    return (context[name] as? String)?.takeIf(String::isNotBlank)?.also {
                        validateArchivePath(it, false)
                    } ?: throw PackageImportException("Pfad '$name' für Abschnitt '$sectionId' ist ungültig.")
                }
                val history = optionalPath("history")
                val preAssignment = optionalPath("pre_assignment")
                if (history == null && preAssignment == null) {
                    throw PackageImportException("Abschnittskontext '$sectionId' referenziert keine Datei.")
                }
                SectionDocumentLayout(sectionId, history, preAssignment)
            }
            else -> throw PackageImportException("section_contexts muss eine Liste sein.")
        }
        if (structure.containsKey("section_contexts") && sectionDocuments.isEmpty()) {
            throw PackageImportException("section_contexts darf nicht ausdrücklich leer sein.")
        }
        val measureUpdates = if (structure.containsKey("measure_updates")) {
            (structure["measure_updates"] as? String)
                ?.takeIf(String::isNotBlank)
                ?.also { validateArchivePath(it, false) }
                ?: throw PackageImportException("measure_updates muss ein gültiger Dateipfad sein.")
        } else {
            null
        }
        val sectionIds = sectionDocuments.map { it.sectionId }
        if (sectionIds.distinct().size != sectionIds.size) {
            throw PackageImportException("section_contexts enthält doppelte Abschnitt-IDs.")
        }
        val mediaDirectory = storage.path("media_directory").removeSuffix("/")
        if (mediaDirectory.isEmpty()) throw PackageImportException("Der Medien-Ablagepfad ist ungültig.")
        val inspectionResults = storage.optionalPath("inspection_results")
        val integrityManifest = storage.optionalPath("integrity_manifest")
        return PackageLayout(
            checklistDefinition = structure.path("checklist_definition"),
            formSchema = structure.path("form_schema"),
            packageData = structure.path("package_data"),
            uiDefinition = presentation.path("ui_definition"),
            databaseContract = storage.path("database_contract"),
            mediaContract = storage.path("media_contract"),
            mediaDirectory = mediaDirectory,
            sectionDocuments = sectionDocuments,
            measureUpdates = measureUpdates,
            tagDefinitions = structure.optionalPath("tag_definitions"),
            knowledge = structure.optionalPath("knowledge"),
            skills = structure.optionalPath("skills"),
            inspectionResults = inspectionResults,
            integrityManifest = integrityManifest
        )
    }

    private fun validateInspectionIdentity(manifest: Map<*, *>, sql: ParsedSql) {
        val raw = manifest["inspection_package"] ?: return
        val inspection = raw as? Map<*, *>
            ?: throw PackageImportException("inspection_package muss ein YAML-Objekt sein.")
        fun required(name: String): String = (inspection[name] as? String)
            ?.takeIf(String::isNotBlank)
            ?: throw PackageImportException("inspection_package.$name fehlt oder ist ungültig.")
        if (required("inspection_id") != sql.metadata["package_id"] ||
            required("facility_id") != sql.metadata["facility_id"] ||
            required("title") != sql.metadata["title"]
        ) {
            throw PackageImportException("Die Inspektionsidentität in Manifest und Paketdaten stimmt nicht überein.")
        }
        val status = required("status")
        if (status !in setOf("prepared", "in_progress", "completed", "sealed", "archived")) {
            throw PackageImportException("Der Inspektionsstatus '$status' wird nicht unterstützt.")
        }
        val checklist = inspection["checklist_reference"] as? Map<*, *>
            ?: throw PackageImportException("inspection_package.checklist_reference muss ein YAML-Objekt sein.")
        if (checklist["checklist_id"] != sql.metadata["checklist_id"] ||
            checklist["checklist_version"] != sql.metadata["checklist_version"]
        ) {
            throw PackageImportException("Die Checklistenidentität in Manifest und Paketdaten stimmt nicht überein.")
        }
    }

    private fun validateInspectionResults(
        manifest: Map<*, *>,
        results: InspectionResults?,
        sections: List<Section>,
        media: List<PackageMedia>,
        sql: ParsedSql
    ) {
        if (results == null) return
        val inspection = manifest["inspection_package"] as? Map<*, *>
            ?: throw PackageImportException("inspection_results benötigt inspection_package.")
        if (results.inspection.inspectionId != inspection["inspection_id"] ||
            results.inspection.facilityId != inspection["facility_id"] ||
            results.inspection.packageId != inspection["inspection_id"] ||
            results.inspection.status != inspection["status"] ||
            results.inspection.packageVersion != sql.metadata["package_version"]
        ) {
            throw PackageImportException("inspection_results stimmt nicht mit dem Manifest überein.")
        }
        if (results.inspection.completedAt.isBlank()) {
            throw PackageImportException("inspection_results benötigt completed_at.")
        }
        val sectionByQuestion = sections.flatMap { section ->
            section.questions.map { it.id to section.id }
        }.toMap()
        val sectionIds = sections.map { it.id }.toSet()
        if (results.responses.any {
                sectionByQuestion[it.questionId] != it.sectionId
            }
        ) {
            throw PackageImportException("inspection_results referenziert unbekannte Prüfpunkte oder Abschnitte.")
        }
        if (results.findings.any { it.sectionId != null && it.sectionId !in sectionIds }) {
            throw PackageImportException("inspection_results referenziert unbekannte Feststellungsabschnitte.")
        }
        val findingIds = results.findings.map { it.findingId }.toSet()
        if (findingIds.size != results.findings.size) {
            throw PackageImportException("inspection_results enthält doppelte Feststellungs-IDs.")
        }
        if (results.followUps.any {
                (it.questionId != null && it.questionId !in sectionByQuestion) ||
                    (it.findingId != null && it.findingId !in findingIds)
            }
        ) {
            throw PackageImportException("inspection_results enthält eine ungültige Nachbearbeitungsquelle.")
        }
        if (results.sectionProgress.any { it.sectionId !in sectionIds }) {
            throw PackageImportException("inspection_results referenziert unbekannten Abschnittsfortschritt.")
        }
        val responseIds = results.responses.map {
            Triple(it.sectionId, it.questionId, it.fieldId)
        }.toSet()
        if (responseIds.size != results.responses.size) {
            throw PackageImportException("inspection_results enthält doppelte Antworten.")
        }
        val progressIds = results.sectionProgress.map { it.sectionId }.toSet()
        if (progressIds.size != results.sectionProgress.size) {
            throw PackageImportException("inspection_results enthält doppelten Abschnittsfortschritt.")
        }
        if (results.media.map { it.mediaId }.toSet().size != results.media.size) {
            throw PackageImportException("inspection_results enthält doppelte Medien-IDs.")
        }
        if (results.inspection.status in setOf("completed", "sealed", "archived")) {
            val resultAnswers = results.responses.associate {
                it.questionId to it.fieldId to it.valueJson
            }
            val sqlAnswers = sql.answers.associate {
                it.questionId to it.fieldId to it.valueJson
            }
            if (resultAnswers != sqlAnswers) {
                throw PackageImportException(
                    "Versiegelte inspection_results und package_data enthalten unterschiedliche Antworten."
                )
            }
        }
        results.media.forEach { item ->
            val packaged = media.firstOrNull {
                it.archivePath == item.archivePath && it.mediaType == item.mediaType
            } ?: throw PackageImportException("inspection_results referenziert eine fehlende Mediendatei.")
            if (packaged.checksum != item.checksum) {
                throw PackageImportException("inspection_results enthält eine falsche Medien-Checksumme.")
            }
            val targets = listOfNotNull(item.questionId, item.findingId).size
            if (targets != 1 ||
                (item.questionId != null && item.questionId !in sectionByQuestion) ||
                (item.findingId != null && item.findingId !in findingIds)
            ) {
                throw PackageImportException("inspection_results enthält ein ungültiges Medienziel.")
            }
        }
    }

    private fun validateIntegrityManifest(content: String, entries: Map<String, File>) {
        val root = parseYamlDocument(content, "integrity")
        if (root.keys.any { it !in setOf("schema_version", "files") }) {
            throw PackageImportException("Integrity enthält unbekannte Eigenschaften.")
        }
        if (root["schema_version"]?.toString() != "1.0") {
            throw PackageImportException("Die Integrity-Schema-Version wird nicht unterstützt.")
        }
        val files = root["files"] as? List<*>
            ?: throw PackageImportException("integrity.files muss eine Liste sein.")
        val checksums = files.associate { raw ->
            val item = raw as? Map<*, *>
                ?: throw PackageImportException("integrity.files enthält einen ungültigen Eintrag.")
            if (item.keys.any { it !in setOf("path", "sha256") }) {
                throw PackageImportException("Integrity-Eintrag enthält unbekannte Eigenschaften.")
            }
            val path = (item["path"] as? String)?.takeIf(String::isNotBlank)
                ?: throw PackageImportException("Integrity-Pfad fehlt.")
            val checksum = (item["sha256"] as? String)
                ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                ?: throw PackageImportException("Integrity-Hash für '$path' ist ungültig.")
            path to checksum
        }
        if (checksums.size != files.size) {
            throw PackageImportException("Integrity enthält doppelte Pfade.")
        }
        if (checksums.keys != entries.keys) {
            throw PackageImportException("Integrity deckt nicht alle Paketdateien ab.")
        }
        checksums.forEach { (path, expected) ->
            val digest = entries.getValue(path).inputStream().use { input ->
                val sha = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) throw PackageImportException("Integrity-Datei kann nicht gelesen werden.")
                    sha.update(buffer, 0, read)
                }
                sha.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            }
            if (digest != expected) {
                throw PackageImportException("Integrität von '$path' ist verletzt.")
            }
        }
    }

    private fun validateInspectionContexts(
        manifest: Map<*, *>,
        contexts: Map<String, InspectionSectionContext>
    ) {
        if (contexts.isEmpty()) return
        val inspection = manifest["inspection_package"] as? Map<*, *>
            ?: throw PackageImportException(
                "section_contexts benötigt eine gültige inspection_package-Identität im Manifest."
            )
        val inspectionId = inspection["inspection_id"] as? String
            ?: throw PackageImportException("inspection_package.inspection_id fehlt oder ist ungültig.")
        val sourceIds = mutableSetOf<String>()
        (inspection["history"] as? Map<*, *>)?.let { history ->
            (history["predecessor_inspection_id"] as? String)
                ?.takeIf(String::isNotBlank)
                ?.let(sourceIds::add)
            val considered = history["considered_inspection_ids"] ?: return@let
            val ids = considered as? List<*>
                ?: throw PackageImportException(
                    "inspection_package.history.considered_inspection_ids muss eine Liste sein."
                )
            ids.forEach {
                val id = it as? String
                    ?: throw PackageImportException("Eine betrachtete Inspektions-ID ist ungültig.")
                sourceIds += id
            }
        }
        val rawSources = inspection["source_packages"] ?: emptyList<Any>()
        val sources = rawSources as? List<*>
            ?: throw PackageImportException("inspection_package.source_packages muss eine Liste sein.")
        sources.forEach { raw ->
            val source = raw as? Map<*, *>
                ?: throw PackageImportException("inspection_package.source_packages enthält einen ungültigen Eintrag.")
            val id = source["inspection_id"] as? String
                ?: throw PackageImportException("Eine Quellpaket-ID fehlt oder ist ungültig.")
            sourceIds += id
        }
        contexts.forEach { (sectionId, context) ->
            context.preAssignment?.let { assignment ->
                if (assignment.inspectionId != inspectionId) {
                    throw PackageImportException(
                        "Pre-Assignment von Abschnitt '$sectionId' gehört nicht zu '$inspectionId'."
                    )
                }
            }
            val history = context.history
            val referencedInspectionIds = buildSet {
                addAll(history?.sourceInspections.orEmpty().map { it.inspectionId })
                addAll(history?.priorFindings.orEmpty().map { it.sourceInspectionId })
                addAll(history?.priorMeasures.orEmpty().map { it.sourceInspectionId })
                addAll(
                    context.preAssignment?.instructions.orEmpty()
                        .mapNotNull { it.sourceInspectionId.takeIf(String::isNotBlank) }
                )
            }
            if (referencedInspectionIds.isNotEmpty() && sourceIds.isEmpty()) {
                throw PackageImportException("Historische Quellinspektionen sind im Manifest nicht deklariert.")
            }
            val undeclared = referencedInspectionIds - sourceIds
            if (undeclared.isNotEmpty()) {
                throw PackageImportException(
                    "Abschnitt '$sectionId' referenziert nicht deklarierte Inspektionen: " +
                        undeclared.sorted().joinToString()
                )
            }
            val measureList = history?.priorMeasures.orEmpty()
            val measures = measureList.associateBy { it.measureId }
            if (measures.size != measureList.size) {
                throw PackageImportException("Abschnitt '$sectionId' enthält doppelte historische Maßnahmen-IDs.")
            }
            context.preAssignment?.instructions.orEmpty().forEach { instruction ->
                val measureId = instruction.sourceMeasureId.takeIf(String::isNotBlank) ?: return@forEach
                val measure = measures[measureId]
                    ?: throw PackageImportException(
                        "Abschnitt '$sectionId' referenziert unbekannte historische Maßnahme '$measureId'."
                    )
                if (instruction.sourceInspectionId.isNotBlank() &&
                    instruction.sourceInspectionId != measure.sourceInspectionId
                ) {
                    throw PackageImportException(
                        "Maßnahme '$measureId' gehört nicht zur referenzierten Inspektion " +
                            "'${instruction.sourceInspectionId}'."
                    )
                }
                if (measure.relatedItemId != instruction.relatedItemId) {
                    throw PackageImportException(
                            "Maßnahme '$measureId' gehört nicht zu Prüfpunkt '${instruction.relatedItemId}'."
                    )
                }
            }
        }
    }

    private fun validateRelatedHistoryAnswers(
        sql: ParsedSql,
        sections: List<Section>,
        contexts: Map<String, InspectionSectionContext>,
        updates: List<MeasureUpdate>
    ) {
        sql.answers.filter { it.fieldId == "related_history" }.forEach { answer ->
            val section = sections.firstOrNull { candidate ->
                candidate.questions.any { it.id == answer.questionId }
            } ?: throw PackageImportException(
                "Historienbezug enthält einen unbekannten Prüfpunkt '${answer.questionId}'."
            )
            val value = runCatching { Json.parseToJsonElement(answer.valueJson) }.getOrNull() as? JsonObject
                ?: throw PackageImportException(
                    "Historienbezug von '${answer.questionId}' muss ein JSON-Objekt sein."
                )
            val allowed = setOf(
                "prior_inspection_id", "prior_measure_id", "measure_update_id", "follow_up_status"
            )
            if (value.keys.any { it !in allowed }) {
                throw PackageImportException(
                    "Historienbezug von '${answer.questionId}' enthält unbekannte Eigenschaften."
                )
            }
            fun required(name: String): String =
                (value[name] as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.contentOrNull
                    ?.takeIf(String::isNotBlank)
                    ?: throw PackageImportException(
                            "Historienbezug von '${answer.questionId}' benötigt '$name'."
                    )
            val inspectionId = required("prior_inspection_id")
            val measureId = required("prior_measure_id")
            val followUpStatus = required("follow_up_status")
            if (followUpStatus !in setOf(
                    "offen", "weiter offen", "fortgefuehrt", "wieder offen", "erledigt"
                )
            ) {
                throw PackageImportException(
                    "Historienbezug von '${answer.questionId}' enthält einen unbekannten Status."
                )
            }
            val measure = contexts[section.id]
                ?.history
                ?.priorMeasures
                ?.firstOrNull { it.measureId == measureId }
                ?: throw PackageImportException(
                    "Historienbezug von '${answer.questionId}' referenziert eine unbekannte Maßnahme."
                )
            if (measure.sourceInspectionId != inspectionId) {
                throw PackageImportException(
                    "Historienbezug von '${answer.questionId}' verweist auf die falsche Inspektion."
                )
            }
            if (measure.relatedItemId != answer.questionId) {
                throw PackageImportException(
                    "Historienbezug von '${answer.questionId}' verweist auf eine Maßnahme eines anderen Prüfpunkts."
                )
            }
            val updateId = if (value.containsKey("measure_update_id")) {
                (value["measure_update_id"] as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.contentOrNull
                    ?.takeIf(String::isNotBlank)
                    ?: throw PackageImportException(
                        "Historienbezug von '${answer.questionId}' enthält eine ungültige Maßnahmenfortschreibungs-ID."
                    )
            } else {
                null
            }
            if (updateId == null && updates.any { it.measureId == measureId }) {
                throw PackageImportException(
                    "Historienbezug von '${answer.questionId}' benötigt die zugehörige Maßnahmenfortschreibung."
                )
            }
            if (updateId != null) {
                val update = updates.firstOrNull { it.updateId == updateId }
                    ?: throw PackageImportException(
                        "Historienbezug von '${answer.questionId}' referenziert eine unbekannte Maßnahmenfortschreibung."
                    )
                if (update.measureId != measureId || update.relatedItemId != answer.questionId) {
                    throw PackageImportException(
                        "Historienbezug von '${answer.questionId}' gehört nicht zur referenzierten Fortschreibung."
                    )
                }
                val expectedStatus = when (update.updateType) {
                    MeasureUpdateType.VERIFIED_CLOSED -> "erledigt"
                    MeasureUpdateType.VERIFIED_OPEN -> "weiter offen"
                    MeasureUpdateType.CONTINUED -> "fortgefuehrt"
                    MeasureUpdateType.REOPENED -> "wieder offen"
                }
                if (followUpStatus != expectedStatus) {
                    throw PackageImportException(
                        "Historienstatus von '${answer.questionId}' widerspricht der Maßnahmenfortschreibung."
                    )
                }
            }
        }
    }

    private fun validateMeasureUpdates(
        manifest: Map<*, *>,
        updates: List<MeasureUpdate>,
        contexts: Map<String, InspectionSectionContext>,
        media: List<PackageMedia>
    ) {
        if (updates.isEmpty()) return
        val inspection = manifest["inspection_package"] as? Map<*, *>
            ?: throw PackageImportException(
                "measure_updates benötigt eine gültige inspection_package-Identität."
            )
        val inspectionId = inspection["inspection_id"] as? String
            ?: throw PackageImportException("inspection_package.inspection_id fehlt.")
        val historyMeasureList = contexts.values.flatMap { it.history?.priorMeasures.orEmpty() }
        val historyMeasures = historyMeasureList.associateBy { it.measureId }
        if (historyMeasures.size != historyMeasureList.size) {
            throw PackageImportException("Historische Maßnahmen-IDs sind paketweit nicht eindeutig.")
        }
        val updatedMeasures = mutableSetOf<String>()
        updates.forEach { update ->
            if (update.inspectionId != inspectionId) {
                throw PackageImportException(
                    "Maßnahmenfortschreibung '${update.updateId}' gehört nicht zu '$inspectionId'."
                )
            }
            if (!updatedMeasures.add(update.measureId)) {
                throw PackageImportException(
                    "Maßnahme '${update.measureId}' wird in einem Paket mehrfach fortgeschrieben."
                )
            }
            val measure = historyMeasures[update.measureId]
                ?: throw PackageImportException(
                    "Maßnahmenfortschreibung '${update.updateId}' referenziert eine unbekannte Maßnahme."
                )
            if (update.relatedItemId != measure.relatedItemId) {
                throw PackageImportException(
                    "Maßnahmenfortschreibung '${update.updateId}' verweist auf den falschen Prüfpunkt."
                )
            }
            if (update.updateType == MeasureUpdateType.VERIFIED_CLOSED &&
                update.evidenceReference.isBlank()
            ) {
                throw PackageImportException(
                    "Erledigte Maßnahmenfortschreibung '${update.updateId}' benötigt einen Nachweis."
                )
            }
            if (update.evidenceReference.startsWith("package://")) {
                val archivePath = update.evidenceReference.removePrefix("package://")
                if (media.none { it.archivePath == archivePath }) {
                    throw PackageImportException(
                        "Nachweis von Maßnahmenfortschreibung '${update.updateId}' fehlt im Paket."
                    )
                }
            }
        }
    }

    private fun validateReferencedFiles(files: Set<String>, layout: PackageLayout) {
        val references = layout.referencedFiles()
        val duplicateReferences = references.groupBy { it }.filterValues { it.size > 1 }.keys
        if (duplicateReferences.isNotEmpty()) {
            throw PackageImportException(
                "Manifest referenziert Dateien mehrfach: ${duplicateReferences.sorted().joinToString()}"
            )
        }
        val referenced = references.toSet()
        val missing = referenced - files
        if (missing.isNotEmpty()) {
            throw PackageImportException("Pflichtdateien fehlen: ${missing.sorted().joinToString()}")
        }
        val unexpected = files - referenced
        if (unexpected.isNotEmpty()) {
            throw PackageImportException(
                "Das YAML beschreibt nicht alle Paketdateien: ${unexpected.sorted().joinToString()}"
            )
        }
    }

    private fun validateArchivePath(path: String, directory: Boolean) {
        val normalized = path.removeSuffix("/")
        if (normalized.isEmpty() || path.length > 512 || path.startsWith('/') || '\\' in path ||
            normalized.split('/').any { it.isEmpty() || it.length > 120 || it == "." || it == ".." } ||
            (directory && !path.endsWith("/")) || (!directory && path.endsWith("/"))
        ) {
            throw PackageImportException("Der ZIP-Pfad ist ungültig: $path")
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
