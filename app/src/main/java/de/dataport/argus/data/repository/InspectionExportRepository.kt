package de.dataport.argus.data.repository

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.DynamicFindingEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.local.SectionProgressEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Writes a data export, not an importable Argus package. The ZIP contains inspection.sql
 * (a SQLite script creating export tables) and numbered media/ entries. Original YAML,
 * package media and files outside the selected inspection are not exported.
 *
 * DAO reads are separate snapshots, not a transaction: callers should prevent concurrent
 * edits while exporting. The archive is staged before copying to [output], so source,
 * validation and cancellation failures during archive construction leave it untouched.
 * A failure while copying to the caller-owned stream can still leave partial output, which
 * the caller must discard.
 *
 * JPEG, PNG, WebP, HEIC, MP4, MOV, M4A, MP3, WAV, OGG, PDF, TXT and CSV are accepted;
 * an unsupported, unreadable, empty, oversized or mismatched attachment fails the whole
 * export. No executable file extensions are emitted. Signature/text checks are not a
 * malware scan: PDF can contain active content, CSV can contain spreadsheet formulas,
 * and other formats can be polyglots. Treat exported content as untrusted.
 */
class InspectionExportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ArgusDao
) {
    suspend fun exportInspection(inspectionId: String, output: OutputStream): Unit =
        withContext(Dispatchers.IO) {
            val inspection = requireNotNull(dao.inspection(inspectionId).first()) {
                "Inspection not found"
            }
            val pkg = requireNotNull(dao.getPackage(inspection.packageId, inspection.packageVersion)) {
                "Inspection package not found"
            }
            val responses = dao.responses(inspectionId).first()
            val findings = dao.findings(inspectionId).first()
            val progress = dao.progress(inspectionId).first()
            val attachments = dao.media(inspectionId).first().sortedBy { it.mediaId }
            require(attachments.size <= MAX_MEDIA && responses.size <= MAX_ROWS &&
                findings.size <= MAX_ROWS && progress.size <= MAX_ROWS) { "Export has too many records" }
            require(inspection.inspectionId == inspectionId &&
                responses.all { it.inspectionId == inspectionId } &&
                findings.all { it.inspectionId == inspectionId } &&
                progress.all { it.inspectionId == inspectionId } &&
                attachments.all { it.inspectionId == inspectionId }) { "Mismatched inspection data" }
            val media = attachments.mapIndexed { index, attachment ->
                val format = mediaFormat(attachment)
                ExportMedia(attachment, "media/${(index + 1).toString().padStart(4, '0')}.${format.extension}", format)
            }
            val sql = inspectionExportSql(inspection, pkg, responses, findings, progress, media)
            val staged = File.createTempFile("inspection-export-", ".zip", context.cacheDir)
            try {
                var total = 0L
                ZipOutputStream(staged.outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry("inspection.sql").apply { time = 0L })
                    zip.write(sql)
                    zip.closeEntry()
                    for (item in media) {
                        currentCoroutineContext().ensureActive()
                        openMedia(item.entity.localPath, inspectionId).use { input ->
                            val header = ByteArray(32)
                            var headerSize = 0
                            while (headerSize < header.size) {
                                val n = input.read(header, headerSize, header.size - headerSize)
                                if (n < 0) break
                                if (n == 0) error("Cannot read media")
                                headerSize += n
                            }
                            require(headerSize > 0 && item.format.matches(header.copyOf(headerSize))) {
                                "Invalid media content: ${item.name}"
                            }
                            val text = if (item.format.extension in setOf("txt", "csv")) ExportTextValidator() else null
                            text?.accept(header, headerSize)
                            zip.putNextEntry(ZipEntry(item.name).apply { time = 0L })
                            var size = headerSize.toLong()
                            total += size
                            require(total <= MAX_TOTAL_MEDIA_BYTES) { "Export media too large" }
                            val digest = MessageDigest.getInstance("SHA-256")
                            digest.update(header, 0, headerSize)
                            zip.write(header, 0, headerSize)
                            val buffer = ByteArray(8192)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (n == 0) error("Cannot read media")
                                size += n
                                total += n
                                require(size <= MAX_MEDIA_BYTES && total <= MAX_TOTAL_MEDIA_BYTES) {
                                    "Export media too large"
                                }
                                text?.accept(buffer, n)
                                digest.update(buffer, 0, n)
                                zip.write(buffer, 0, n)
                            }
                            text?.finish()
                            val checksum = digest.digest().toHex()
                            require(checksumMatches(item.entity.checksum, checksum)) {
                                "Media checksum mismatch: ${item.name}"
                            }
                            zip.closeEntry()
                        }
                    }
                }
                staged.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) error("Cannot read staged export")
                        output.write(buffer, 0, read)
                    }
                }
                output.flush()
            } finally {
                staged.delete()
            }
        }

    private fun openMedia(path: String, inspectionId: String): InputStream {
        val uri = Uri.parse(path)
        require(uri.scheme == null || uri.scheme == "file") { "Unsupported media URI" }
        val root = File(context.filesDir, "media").canonicalFile
        val directory = File(root, inspectionId).canonicalFile
        require(directory.parentFile == root && directory.name == inspectionId) {
            "Invalid inspection media directory"
        }
        val file = File(if (uri.scheme == "file") requireNotNull(uri.path) else path).canonicalFile
        require(file.parentFile == directory) { "Media outside inspection directory" }
        return file.inputStream()
    }
}

private fun ByteArray.toHex() = joinToString("") { "%02x".format(it.toInt() and 0xff) }

internal fun checksumMatches(expected: String?, actual: String): Boolean =
    expected == null || (expected.length == 64 &&
        expected.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } &&
        expected.equals(actual, ignoreCase = true))

private const val MAX_MEDIA = 500
private const val MAX_ROWS = 10000
private const val MAX_MEDIA_BYTES = 50L * 1024 * 1024
private const val MAX_TOTAL_MEDIA_BYTES = 200L * 1024 * 1024
private const val MAX_SQL_BYTES = 16 * 1024 * 1024

internal data class ExportMedia(val entity: MediaAttachmentEntity, val name: String, val format: ExportMediaFormat)

internal data class ExportMediaFormat(val extension: String, val mime: String) {
    fun matches(header: ByteArray): Boolean {
        fun starts(vararg bytes: Int) = header.size >= bytes.size &&
            bytes.indices.all { (header[it].toInt() and 255) == bytes[it] }
        fun ascii(offset: Int, value: String) = header.size >= offset + value.length &&
            value.indices.all { header[offset + it].toInt() == value[it].code }
        return when (extension) {
            "jpg", "jpeg" -> starts(0xff, 0xd8, 0xff)
            "png" -> starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
            "webp" -> ascii(0, "RIFF") && ascii(8, "WEBP")
            "heic", "mp4", "mov", "m4a" -> ascii(4, "ftyp")
            "mp3" -> ascii(0, "ID3") || header.size >= 2 &&
                header[0] == 0xff.toByte() && (header[1].toInt() and 0xe0) == 0xe0
            "wav" -> ascii(0, "RIFF") && ascii(8, "WAVE")
            "ogg" -> ascii(0, "OggS")
            "pdf" -> ascii(0, "%PDF-")
            "txt", "csv" -> !ascii(0, "MZ")
            else -> false
        }
    }
}

internal fun mediaFormat(media: MediaAttachmentEntity): ExportMediaFormat {
    val extension = media.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val mime = when (extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "mp4" -> "video/mp4"
        "mov" -> "video/quicktime"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "csv" -> "text/csv"
        else -> throw IllegalArgumentException("Unsupported media format")
    }
    require(media.mediaType == mime) { "Media type does not match extension" }
    return ExportMediaFormat(extension, mime)
}

/** Strict streaming UTF-8 validation, including characters split across reads. */
internal class ExportTextValidator {
    private var remaining = 0
    private var codePoint = 0
    private var minimum = 0

    fun accept(bytes: ByteArray, length: Int) {
        for (i in 0 until length) {
            val byte = bytes[i].toInt() and 255
            if (remaining == 0) {
                when (byte) {
                    in 0..0x7f -> validateCodePoint(byte)
                    in 0xc2..0xdf -> { remaining = 1; codePoint = byte and 0x1f; minimum = 0x80 }
                    in 0xe0..0xef -> { remaining = 2; codePoint = byte and 0x0f; minimum = 0x800 }
                    in 0xf0..0xf4 -> { remaining = 3; codePoint = byte and 0x07; minimum = 0x10000 }
                    else -> throw IllegalArgumentException("Invalid UTF-8 media")
                }
            } else {
                require(byte in 0x80..0xbf) { "Invalid UTF-8 media" }
                codePoint = (codePoint shl 6) or (byte and 0x3f)
                remaining--
                if (remaining == 0) {
                    require(codePoint >= minimum && codePoint <= 0x10ffff && codePoint !in 0xd800..0xdfff) {
                        "Invalid UTF-8 media"
                    }
                    validateCodePoint(codePoint)
                }
            }
        }
    }

    fun finish() {
        require(remaining == 0) { "Incomplete UTF-8 media" }
    }

    private fun validateCodePoint(value: Int) {
        require((value >= 0x20 && value !in 0x7f..0x9f) || value == 9 || value == 10 || value == 13) {
            "Text media contains control characters"
        }
    }
}

/**
 * Schema version 1. Every data value is encoded as UTF-8 hex in a SQLite text expression,
 * including embedded NULs; no stored text is interpreted as SQL.
 */
internal fun inspectionExportSql(
    inspection: InspectionEntity,
    pkg: ChecklistPackageEntity,
    responses: List<InspectionResponseEntity>,
    findings: List<DynamicFindingEntity>,
    progress: List<SectionProgressEntity>,
    media: List<ExportMedia>
): ByteArray {
    val out = ByteArrayOutputStream()
    fun append(value: String) {
        require(value.length <= MAX_SQL_BYTES) { "Export SQL too large" }
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_SQL_BYTES - out.size()) { "Export SQL too large" }
        out.write(bytes)
    }
    fun table(name: String, columns: List<String>) {
        append("CREATE TABLE $name (${columns.joinToString(", ") { "$it TEXT" }});\n")
    }
    fun row(name: String, values: List<String?>) {
        append("INSERT INTO $name VALUES (")
        values.forEachIndexed { index, value ->
            if (index > 0) append(",")
            if (value == null) append("NULL") else {
                require(value.length <= MAX_SQL_BYTES / 2) { "Export SQL too large" }
                val bytes = value.toByteArray(Charsets.UTF_8)
                require(bytes.size <= (MAX_SQL_BYTES - out.size()) / 2) { "Export SQL too large" }
                append("CAST(X'")
                val digits = "0123456789ABCDEF"
                for (b in bytes) {
                    val n = b.toInt() and 255
                    out.write(digits[n shr 4].code)
                    out.write(digits[n and 15].code)
                }
                append("' AS TEXT)")
            }
        }
        append(");\n")
    }
    append("-- Argus inspection data export, schema version 1; not an importable package.\nBEGIN;\n")
    table("package", listOf("package_id", "package_version", "title", "imported_at", "package_json"))
    row("package", listOf(pkg.packageId, pkg.packageVersion, pkg.title, pkg.importedAt, pkg.packageJson))
    table("inspection", listOf("inspection_id", "package_id", "package_version", "checklist_id", "checklist_version",
        "facility_id", "status", "started_at", "completed_at", "created_by", "device_id", "app_version",
        "sync_status", "last_modified_at", "file_number", "reason", "organisation", "operating_state",
        "operator_representative", "responsible_person", "overall_assessment", "required_follow_up"))
    row("inspection", listOf(inspection.inspectionId, inspection.packageId, inspection.packageVersion,
        inspection.checklistId, inspection.checklistVersion, inspection.facilityId, inspection.status,
        inspection.startedAt, inspection.completedAt, inspection.createdBy, inspection.deviceId, inspection.appVersion,
        inspection.syncStatus, inspection.lastModifiedAt, inspection.fileNumber, inspection.reason,
        inspection.organisation, inspection.operatingState, inspection.operatorRepresentative,
        inspection.responsiblePerson, inspection.overallAssessment, inspection.requiredFollowUp))
    table("response", listOf("response_id", "inspection_id", "section_id", "group_id", "question_id",
        "field_id", "value_json", "created_at", "updated_at"))
    responses.sortedBy { it.responseId }.forEach {
        row("response", listOf(it.responseId, it.inspectionId, it.sectionId, it.groupId, it.questionId,
            it.fieldId, it.valueJson, it.createdAt, it.updatedAt))
    }
    table("finding", listOf("finding_id", "inspection_id", "section_id", "category", "location_json",
        "finding_text", "operator_statement", "evidence", "assessment", "action_required_json",
        "responsible_person", "due_date", "created_at", "created_by"))
    findings.sortedBy { it.findingId }.forEach {
        row("finding", listOf(it.findingId, it.inspectionId, it.sectionId, it.category, it.locationJson,
            it.findingText, it.operatorStatement, it.evidence, it.assessment, it.actionRequiredJson,
            it.responsiblePerson, it.dueDate, it.createdAt, it.createdBy))
    }
    table("section_progress", listOf("inspection_id", "section_id", "status"))
    progress.sortedBy { it.sectionId }.forEach { row("section_progress", listOf(it.inspectionId, it.sectionId, it.status)) }
    table("media", listOf("media_id", "inspection_id", "question_id", "finding_id", "media_type",
        "original_file_name", "archive_path", "captured_at", "captured_by", "device_id", "checksum", "sync_status"))
    media.forEach {
        val m = it.entity
        row("media", listOf(m.mediaId, m.inspectionId, m.questionId, m.findingId, m.mediaType,
            m.fileName, it.name, m.capturedAt, m.capturedBy, m.deviceId, m.checksum, m.syncStatus))
    }
    append("COMMIT;\n")
    return out.toByteArray()
}
