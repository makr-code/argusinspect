package de.dataport.argus.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.DynamicFindingEntity
import de.dataport.argus.data.local.FollowUpItemEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.local.SectionProgressEntity
import de.dataport.argus.data.parser.PackageParser
import de.dataport.argus.domain.model.ChecklistPackage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class InspectionPackageWriter private constructor(
    private val cacheDirectory: () -> File,
    private val filesDirectory: () -> File,
    private val parser: PackageParser
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        parser: PackageParser
    ) : this({ context.cacheDir }, { context.filesDir }, parser)

    internal constructor(cacheDirectory: File, filesDirectory: File, parser: PackageParser) :
        this({ cacheDirectory }, { filesDirectory }, parser)

    suspend fun write(
        inspection: InspectionEntity,
        sourcePackage: ChecklistPackageEntity,
        responses: List<InspectionResponseEntity>,
        findings: List<DynamicFindingEntity>,
        progress: List<SectionProgressEntity>,
        attachments: List<MediaAttachmentEntity>,
        output: OutputStream,
        followUps: List<FollowUpItemEntity> = emptyList()
    ) {
        require(inspection.status == "completed") { "Inspection is not completed" }
        val sourceArchive = File(sourcePackage.archivePath)
        require(sourceArchive.isFile && sourceArchive.canRead()) {
            "Canonical source package is unavailable"
        }
        require(sha256(sourceArchive) == sourcePackage.archiveSha256) {
            "Canonical source package checksum mismatch"
        }
        val sourceArchiveIndex = readArchiveIndex(sourceArchive, 200L * 1024 * 1024)
        val manifest = loadYaml(sourceArchiveIndex.manifest)
        val structure = manifest.mapValue("structure")
        val storage = manifest.mapValue("storage")
        val packageDataPath = structure.pathValue("package_data")
        val reservedPaths = sourceArchiveIndex.entries.keys.toMutableSet()
        val resultsPath = storage.optionalPathValue("inspection_results") ?: uniquePath(
            "inspection_results.yaml", reservedPaths
        ).also {
            storage["inspection_results"] = it
            reservedPaths += it
        }
        val integrityPath = storage.optionalPathValue("integrity_manifest") ?: uniquePath(
            "integrity.yaml", reservedPaths
        ).also { storage["integrity_manifest"] = it }
        val mediaDirectory = storage.pathValue("media_directory").removeSuffix("/")
        val checklist = Json.decodeFromString<ChecklistPackage>(sourcePackage.packageJson)
        val media = attachments.map { attachment ->
            val format = mediaFormat(attachment)
            val safeId = attachment.mediaId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
                .ifBlank { UUID.randomUUID().toString() }
            val path = "$mediaDirectory/captured_$safeId.${format.extension}"
            require(path !in sourceArchiveIndex.entries) { "Duplicate exported media path: $path" }
            ExportMedia(attachment, path, format)
        }
        val replaceablePaths = setOf(packageDataPath, resultsPath, integrityPath, "manifest.yaml")
        val retainedBytes = sourceArchiveIndex.entries.filterKeys { it !in replaceablePaths }
            .values.sumOf { it }
        val newMediaBytes = attachments.sumOf {
            File(it.localPath).takeIf(File::isFile)?.length()
                ?: error("Export media file is missing: ${it.fileName}")
        }
        require(retainedBytes + newMediaBytes <= 200L * 1024 * 1024) {
            "Sealed inspection package is too large"
        }
        val checksums = media.associateWith {
            validateAndHashMedia(it.entity, inspection.inspectionId, it.format)
        }
        require(
            attachments.sumOf {
                File(it.localPath).takeIf(File::isFile)?.length()
                    ?: error("Export media file is missing: ${it.fileName}")
            } <= 200L * 1024 * 1024
        ) { "Export media too large" }
        require(resultsPath.isNotBlank() && storage.containsKey("inspection_results")) {
            "inspection_results path could not be declared"
        }
        require(integrityPath.isNotBlank() && storage.containsKey("integrity_manifest")) {
            "integrity_manifest path could not be declared"
        }
        val generated = linkedMapOf<String, ByteArray>()
        generated["manifest.yaml"] = exportManifest(manifest, inspection, checklist)
        generated[packageDataPath] = packageDataSql(inspection, checklist, responses)
        generated[resultsPath] = inspectionResultsYaml(
            inspection, responses, findings, progress, media, checksums, followUps
        )
        generated.forEach { (path, bytes) ->
            require(bytes.size <= 2 * 1024 * 1024) {
                "Generated package text is too large: $path"
            }
        }
        require(
            retainedBytes + newMediaBytes +
                generated.values.sumOf { it.size.toLong() } <= 200L * 1024 * 1024
        ) {
            "Sealed inspection package is too large"
        }

        val staged = File.createTempFile("inspection-package-", ".zip", cacheDirectory())
        try {
            ZipOutputStream(staged.outputStream()).use { zip ->
                val checksumsByPath = linkedMapOf<String, String>()
                val replaced = replaceablePaths + media.map { it.name }
                copyRetainedEntries(
                    zip,
                    sourceArchive,
                    replaced,
                    checksumsByPath
                )
                generated.keys.sorted().forEach { path ->
                    currentCoroutineContext().ensureActive()
                    writeEntry(zip, path, generated.getValue(path), checksumsByPath)
                }
                media.forEach { item ->
                    currentCoroutineContext().ensureActive()
                    openMedia(item.entity.localPath, inspection.inspectionId).use { input ->
                        writeEntry(zip, item.name, input, checksumsByPath)
                    }
                }
                zip.putNextEntry(ZipEntry(integrityPath).apply { time = 0L })
                zip.write(integrityYaml(checksumsByPath))
                zip.closeEntry()
            }
            staged.inputStream().use { parser.readZip(it) }
            staged.inputStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) error("Cannot read staged inspection package")
                    output.write(buffer, 0, read)
                }
            }
            output.flush()
        } finally {
            staged.delete()
        }
    }

    private fun validateAndHashMedia(
        attachment: MediaAttachmentEntity,
        inspectionId: String,
        format: ExportMediaFormat
    ): String = openMedia(attachment.localPath, inspectionId).use { input ->
        val header = ByteArray(32)
        var headerSize = 0
        var size = 0L
        val sha = MessageDigest.getInstance("SHA-256")
        val text = if (format.extension in setOf("txt", "csv")) ExportTextValidator() else null
        while (headerSize < header.size) {
            val read = input.read(header, headerSize, header.size - headerSize)
            if (read < 0) break
            if (read == 0) error("Cannot read media")
            sha.update(header, headerSize, read)
            text?.accept(header.copyOfRange(headerSize, headerSize + read), read)
            headerSize += read
            size += read
        }
        require(headerSize > 0 && format.matches(header.copyOf(headerSize))) {
            "Invalid media content: ${attachment.fileName}"
        }
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) error("Cannot read media")
            size += read
            require(size <= 50L * 1024 * 1024) { "Export media too large" }
            sha.update(buffer, 0, read)
            text?.accept(buffer, read)
        }
        text?.finish()
        val checksum = sha.digest().hex()
        require(checksumMatches(attachment.checksum, checksum)) {
            "Media checksum mismatch: ${attachment.fileName}"
        }
        checksum
    }

    private fun openMedia(path: String, inspectionId: String): InputStream {
        val isWindowsPath = Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(path)
        val uri = if (!isWindowsPath && Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(path)) {
            URI(path)
        } else null
        require(uri == null || uri.scheme == "file") { "Unsupported media URI" }
        val root = File(filesDirectory(), "media").canonicalFile
        val directory = File(root, inspectionId).canonicalFile
        require(directory.parentFile == root && directory.name == inspectionId) {
            "Invalid inspection media directory"
        }
        val file = File(if (uri?.scheme == "file") requireNotNull(uri.path) else path).canonicalFile
        require(file.parentFile == directory) { "Media outside inspection directory" }
        return file.inputStream()
    }
}

private data class ArchiveIndex(
    val entries: Map<String, Long>,
    val manifest: ByteArray
)

private fun readArchiveIndex(file: File, maximumSize: Long): ArchiveIndex {
    val entries = mutableMapOf<String, Long>()
    var manifest: ByteArray? = null
    var total = 0L
    ZipInputStream(file.inputStream()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.isDirectory) {
                zip.closeEntry()
                continue
            }
            require(entry.name !in entries) { "Duplicate source package entry: ${entry.name}" }
            val output = if (entry.name == "manifest.yaml") ByteArrayOutputStream() else null
            val buffer = ByteArray(8192)
            var entrySize = 0L
            while (true) {
                val read = zip.read(buffer)
                if (read < 0) break
                if (read == 0) error("Cannot read source package entry")
                total += read
                entrySize += read
                require(entrySize <= 50L * 1024 * 1024) {
                    "Source package entry too large"
                }
                require(total <= maximumSize) { "Source package is too large" }
                output?.write(buffer, 0, read)
            }
            entries[entry.name] = entrySize
            if (output != null) manifest = output.toByteArray()
            zip.closeEntry()
        }
    }
    return ArchiveIndex(entries, manifest ?: error("Source manifest is missing"))
}

private fun copyRetainedEntries(
    zip: ZipOutputStream,
    archive: File,
    replaced: Set<String>,
    checksums: MutableMap<String, String>
) {
    ZipInputStream(archive.inputStream()).use { input ->
        while (true) {
            val entry = input.nextEntry ?: break
            if (!entry.isDirectory && entry.name !in replaced) {
                writeEntry(zip, entry.name, input, checksums)
            }
            input.closeEntry()
        }
    }
}

private fun writeEntry(
    zip: ZipOutputStream,
    path: String,
    bytes: ByteArray,
    checksums: MutableMap<String, String>
) {
    writeEntry(zip, path, bytes.inputStream(), checksums)
}

private fun writeEntry(
    zip: ZipOutputStream,
    path: String,
    input: InputStream,
    checksums: MutableMap<String, String>
) {
    val sha = MessageDigest.getInstance("SHA-256")
    zip.putNextEntry(ZipEntry(path).apply { time = 0L })
    val buffer = ByteArray(8192)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) error("Cannot write package entry '$path'")
        zip.write(buffer, 0, read)
        sha.update(buffer, 0, read)
    }
    zip.closeEntry()
    checksums[path] = sha.digest().hex()
}

private fun loadYaml(bytes: ByteArray): MutableMap<String, Any?> {
    val settings = LoadSettings.builder()
        .setAllowDuplicateKeys(false)
        .setMaxAliasesForCollections(0)
        .setCodePointLimit(2 * 1024 * 1024)
        .build()
    val value = Load(settings).loadFromString(bytes.toString(Charsets.UTF_8)) as? Map<*, *>
        ?: error("Manifest is not a YAML object")
    return deepMutableMap(value)
}

private fun deepMutableMap(value: Map<*, *>): MutableMap<String, Any?> = value.entries.associateTo(linkedMapOf()) {
    val key = it.key as? String ?: error("Manifest key is not text")
    key to deepMutableValue(it.value)
}

private fun deepMutableValue(value: Any?): Any? = when (value) {
    is Map<*, *> -> deepMutableMap(value)
    is List<*> -> value.map(::deepMutableValue).toMutableList()
    else -> value
}

private fun MutableMap<String, Any?>.mapValue(name: String): MutableMap<String, Any?> =
    this[name] as? MutableMap<String, Any?>
        ?: error("Manifest property '$name' must be an object")

private fun MutableMap<String, Any?>.pathValue(name: String): String =
    (this[name] as? String)?.takeIf(String::isNotBlank)
        ?: error("Manifest path '$name' is missing")

private fun MutableMap<String, Any?>.optionalPathValue(name: String): String? {
    if (!containsKey(name)) return null
    return (this[name] as? String)?.takeIf(String::isNotBlank)
        ?: error("Manifest path '$name' is invalid")
}

private fun exportManifest(
    manifest: MutableMap<String, Any?>,
    inspection: InspectionEntity,
    checklist: ChecklistPackage
): ByteArray {
    val inspectionPackage = manifest.getOrPut("inspection_package") { linkedMapOf<String, Any?>() }
        as? MutableMap<String, Any?> ?: error("Invalid inspection_package")
    val oldInspectionId = inspectionPackage["inspection_id"] as? String
    inspectionPackage["inspection_id"] = inspection.inspectionId
    inspectionPackage["facility_id"] = inspection.facilityId
    inspectionPackage["title"] = checklist.title
    inspectionPackage["status"] = "sealed"
    val reference = inspectionPackage.getOrPut("checklist_reference") { linkedMapOf<String, Any?>() }
        as? MutableMap<String, Any?> ?: error("Invalid checklist_reference")
    reference["checklist_id"] = inspection.checklistId
    reference["checklist_version"] = inspection.checklistVersion
    val lifecycle = inspectionPackage.getOrPut("lifecycle") { linkedMapOf<String, Any?>() }
        as? MutableMap<String, Any?> ?: error("Invalid lifecycle")
    lifecycle["completed_at"] = inspection.completedAt
    lifecycle["sealed_at"] = inspection.completedAt
    lifecycle["sealed_by"] = inspection.createdBy
    if (oldInspectionId != null && oldInspectionId != inspection.inspectionId) {
        val history = inspectionPackage.getOrPut("history") { linkedMapOf<String, Any?>() }
            as? MutableMap<String, Any?> ?: error("Invalid history")
        history["predecessor_inspection_id"] = oldInspectionId
        history["considered_inspection_ids"] = listOf(oldInspectionId)
    }
    return yamlBytes(manifest)
}

private fun packageDataSql(
    inspection: InspectionEntity,
    checklist: ChecklistPackage,
    responses: List<InspectionResponseEntity>
): ByteArray {
    val estimatedSize = 256L + listOf(
        inspection.inspectionId,
        inspection.packageVersion,
        checklist.title,
        checklist.facilityId,
        checklist.facilityName,
        checklist.location,
        checklist.permitNumber,
        inspection.checklistId,
        inspection.checklistVersion
    ).sumOf { 96L + utf8Size(it) * 2L } + responses.sumOf {
        160L +
            utf8Size(it.questionId) * 2L +
            utf8Size(it.fieldId) * 2L +
            utf8Size(it.valueJson) * 2L
    }
    require(estimatedSize <= 2 * 1024 * 1024) {
        "Generated package_data exceeds the 2 MiB text limit"
    }
    fun literal(value: String) = "'${value.replace("'", "''")}'"
    val out = StringBuilder()
    out.append("CREATE TABLE package_metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL);\n")
    out.append(
        "CREATE TABLE package_answers (question_id TEXT NOT NULL, field_id TEXT NOT NULL, " +
            "value_json TEXT NOT NULL, PRIMARY KEY (question_id, field_id));\n"
    )
    val metadata = linkedMapOf(
        "package_id" to inspection.inspectionId,
        "package_version" to inspection.packageVersion,
        "title" to checklist.title,
        "facility_id" to checklist.facilityId,
        "facility_name" to checklist.facilityName,
        "location" to checklist.location,
        "permit_number" to checklist.permitNumber,
        "checklist_id" to inspection.checklistId,
        "checklist_version" to inspection.checklistVersion
    )
    metadata.forEach { (key, value) ->
        out.append("INSERT INTO package_metadata (key, value) VALUES (${literal(key)}, ${literal(value)});\n")
    }
    responses.sortedWith(compareBy({ it.questionId }, { it.fieldId })).forEach {
        out.append(
            "INSERT INTO package_answers (question_id, field_id, value_json) VALUES (" +
                "${literal(it.questionId)}, ${literal(it.fieldId)}, ${literal(it.valueJson)});\n"
        )
    }
    return out.toString().toByteArray()
}

private fun inspectionResultsYaml(
    inspection: InspectionEntity,
    responses: List<InspectionResponseEntity>,
    findings: List<DynamicFindingEntity>,
    progress: List<SectionProgressEntity>,
    media: List<ExportMedia>,
    checksums: Map<ExportMedia, String>,
    followUps: List<FollowUpItemEntity>
): ByteArray = yamlBytes(
    linkedMapOf(
        "schema_version" to "1.0",
        "inspection" to linkedMapOf(
            "inspection_id" to inspection.inspectionId,
            "package_id" to inspection.inspectionId,
            "package_version" to inspection.packageVersion,
            "facility_id" to inspection.facilityId,
            "status" to "sealed",
            "started_at" to inspection.startedAt,
            "completed_at" to inspection.completedAt,
            "created_by" to inspection.createdBy,
            "device_id" to inspection.deviceId,
            "app_version" to inspection.appVersion,
            "file_number" to inspection.fileNumber,
            "reason" to inspection.reason,
            "organisation" to inspection.organisation,
            "operating_state" to inspection.operatingState,
            "operator_representative" to inspection.operatorRepresentative,
            "responsible_person" to inspection.responsiblePerson,
            "overall_assessment" to inspection.overallAssessment,
            "required_follow_up" to inspection.requiredFollowUp
        ),
        "responses" to responses.sortedBy { it.responseId }.map {
            linkedMapOf(
                "section_id" to it.sectionId,
                "group_id" to it.groupId,
                "question_id" to it.questionId,
                "field_id" to it.fieldId,
                "value_json" to it.valueJson,
                "created_at" to it.createdAt,
                "updated_at" to it.updatedAt
            )
        },
        "findings" to findings.sortedBy { it.findingId }.map {
            linkedMapOf(
                "finding_id" to it.findingId,
                "section_id" to it.sectionId,
                "category" to it.category,
                "location_json" to it.locationJson,
                "finding_text" to it.findingText,
                "operator_statement" to it.operatorStatement,
                "evidence" to it.evidence,
                "assessment" to it.assessment,
                "action_required_json" to it.actionRequiredJson,
                "responsible_person" to it.responsiblePerson,
                "due_date" to it.dueDate,
                "created_at" to it.createdAt,
                "created_by" to it.createdBy,
                "updated_at" to it.updatedAt
            )
        },
        "section_progress" to progress.sortedBy { it.sectionId }.map {
            linkedMapOf("section_id" to it.sectionId, "status" to it.status)
        },
        "media" to media.map { item ->
            linkedMapOf(
                "media_id" to item.entity.mediaId,
                "question_id" to item.entity.questionId,
                "finding_id" to item.entity.findingId,
                "media_type" to item.entity.mediaType,
                "file_name" to item.entity.fileName,
                "archive_path" to item.name,
                "captured_at" to item.entity.capturedAt,
                "captured_by" to item.entity.capturedBy,
                "device_id" to item.entity.deviceId,
                "checksum" to checksums.getValue(item),
                "storage_reference" to item.entity.storageReference
            )
        },
        "follow_ups" to followUps.sortedWith(compareBy({ it.createdAt }, { it.followUpId })).map {
            linkedMapOf(
                "follow_up_id" to it.followUpId,
                "kind" to it.kind,
                "title" to it.title,
                "description" to it.description,
                "question_id" to it.questionId,
                "finding_id" to it.findingId,
                "status" to it.status,
                "responsible_person" to it.responsiblePerson,
                "due_date" to it.dueDate,
                "evidence" to it.evidence,
                "created_at" to it.createdAt,
                "updated_at" to it.updatedAt,
                "created_by" to it.createdBy
            )
        }
    )
)

private fun integrityYaml(entries: Map<String, String>): ByteArray =
    yamlBytes(
        linkedMapOf(
            "schema_version" to "1.0",
            "files" to entries.keys.sorted().map {
                linkedMapOf(
                    "path" to it,
                    "sha256" to entries.getValue(it)
                )
            }
        )
    )

private fun yamlBytes(value: Any?): ByteArray {
    require(estimatedYamlSize(value) <= 2 * 1024 * 1024) {
        "Generated YAML exceeds the 2 MiB text limit"
    }
    val out = StringBuilder()
    appendYaml(out, value, 0)
    return out.toString().toByteArray()
}

private fun estimatedYamlSize(value: Any?): Long = when (value) {
    is Map<*, *> -> value.entries.sumOf { (key, child) ->
        8L +
            (if (key is String) utf8Size(key) else 64L) +
            estimatedYamlSize(child)
    }
    is List<*> -> value.sumOf {
        8L + estimatedYamlSize(it)
    }
    null -> 4L
    is String -> estimatedJsonStringSize(value)
    is Number, is Boolean -> 64L
    else -> 64L
}

private fun utf8Size(value: String): Long {
    var size = 0L
    value.forEach { char ->
        size += when (char.code) {
            in 0..0x7f -> 1L
            in 0x80..0x7ff -> 2L
            else -> if (char.isSurrogate()) 2L else 3L
        }
    }
    return size
}

private fun estimatedJsonStringSize(value: String): Long {
    var size = 2L
    value.forEach { char ->
        size += when (char) {
            '"' , '\\' -> 2L
            '\b', '\t', '\n', '\u000c', '\r' -> 2L
            else -> when (char.code) {
                in 0..0x1f -> 6L
                in 0x20..0x7f -> 1L
                in 0x80..0x7ff -> 2L
                else -> if (char.isSurrogate()) 2L else 3L
            }
        }
    }
    return size
}

private fun appendYaml(out: StringBuilder, value: Any?, indent: Int) {
    val prefix = " ".repeat(indent)
    when (value) {
        is Map<*, *> -> value.forEach { (rawKey, child) ->
            val key = rawKey as? String ?: error("YAML key must be text")
            if (child is Map<*, *> || child is List<*>) {
                val empty = (child is Map<*, *> && child.isEmpty()) ||
                    (child is List<*> && child.isEmpty())
                if (empty) out.append(prefix).append(key).append(if (child is Map<*, *>) ": {}\n" else ": []\n")
                else {
                    out.append(prefix).append(key).append(":\n")
                    appendYaml(out, child, indent + 2)
                }
            } else {
                out.append(prefix).append(key).append(": ").append(yamlScalar(child)).append('\n')
            }
        }
        is List<*> -> value.forEach { child ->
            if (child is Map<*, *> || child is List<*>) {
                out.append(prefix).append("-")
                if (child is Map<*, *> && child.isNotEmpty()) {
                    out.append('\n')
                    appendYaml(out, child, indent + 2)
                } else {
                    out.append(' ').append(if (child is Map<*, *>) "{}" else "[]").append('\n')
                }
            } else {
                out.append(prefix).append("- ").append(yamlScalar(child)).append('\n')
            }
        }
        else -> out.append(prefix).append(yamlScalar(value)).append('\n')
    }
}

private fun yamlScalar(value: Any?): String = when (value) {
    null -> "null"
    is String -> Json.encodeToString(value)
    else -> value.toString()
}

private fun sha256(file: File): String = file.inputStream().use { input ->
    val sha = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(8192)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) error("Cannot read source package")
        sha.update(buffer, 0, read)
    }
    sha.digest().hex()
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 0xff) }

private fun uniquePath(preferred: String, reserved: Set<String>): String {
    if (preferred !in reserved) return preferred
    val dot = preferred.lastIndexOf('.')
    val stem = if (dot > 0) preferred.substring(0, dot) else preferred
    val extension = if (dot > 0) preferred.substring(dot) else ""
    var index = 1
    while (true) {
        val candidate = "${stem}_${index++}$extension"
        if (candidate !in reserved) return candidate
    }
}
