package de.dataport.argus.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.local.PendingMediaEntity
import de.dataport.argus.diagnostics.DiagnosticDetailValue
import de.dataport.argus.diagnostics.DiagnosticLogger
import de.dataport.argus.diagnostics.DiagnosticMediaKind
import de.dataport.argus.diagnostics.DiagnosticOperation
import java.io.File
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal val allowedMediaTypes = mapOf(
    "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp",
    "heic" to "image/heic", "mp4" to "video/mp4", "mov" to "video/quicktime",
    "pdf" to "application/pdf", "txt" to "text/plain", "csv" to "text/csv",
    "m4a" to "audio/mp4", "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg"
)

internal data class VerifiedMediaFile(val checksum: String)

class MediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ArgusDao,
    private val diagnosticLogger: DiagnosticLogger
) {
    suspend fun createPendingCapture(
        inspectionId: String,
        extension: String,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String
    ): Pair<File, Uri> = reserveCapture(
        inspectionId, extension, questionId, findingId, capturedBy, deviceId
    )

    suspend fun reserveCapture(
        inspectionId: String,
        extension: String,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String
    ): Pair<File, Uri> = diagnosticLogger.track(
        DiagnosticOperation.MEDIA_CAPTURE,
        listOf(DiagnosticDetailValue.mediaKind(diagnosticMediaKind(extension)))
    ) {
        val format = extension.lowercase()
        requireCaptureExtension(format)
        dao.validateMediaTarget(inspectionId, questionId, findingId)
        withContext(Dispatchers.IO) {
            val directory = mediaDirectory(inspectionId, create = true)
            val file = File(directory, "${UUID.randomUUID()}.$format")
            check(file.createNewFile()) { "Die Aufnahmedatei kann nicht erstellt werden." }
            val pending = pendingFor(
                pendingId = UUID.randomUUID().toString(),
                inspectionId = inspectionId,
                file = file,
                extension = format,
                questionId = questionId,
                findingId = findingId,
                capturedBy = capturedBy,
                deviceId = deviceId,
                capturedAt = Instant.now().toString()
            )
            try {
                withContext(NonCancellable) { dao.upsertPendingMedia(pending) }
            } catch (failure: Throwable) {
                file.delete()
                throw failure
            }
            file to FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }
    }

    @Deprecated("reserveCapture verwenden, damit die Aufnahme vor dem Öffnen der Kamera dauerhaft vorgemerkt wird")
    fun createCaptureFile(inspectionId: String, extension: String): Pair<File, Uri> {
        val format = extension.lowercase()
        requireCaptureExtension(format)
        val directory = mediaDirectory(inspectionId, create = true)
        val file = File(directory, "${UUID.randomUUID()}.$format")
        return file to FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    suspend fun importFromUri(
        inspectionId: String,
        uri: Uri,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String
    ) {
        val extension = try {
            withContext(Dispatchers.IO) {
                val displayName = context.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: "Anlage"
                displayName.substringAfterLast('.', "").lowercase()
            }
        } catch (failure: Throwable) {
            return diagnosticLogger.track(
                DiagnosticOperation.MEDIA_IMPORT,
                listOf(DiagnosticDetailValue.mediaKind(DiagnosticMediaKind.OTHER))
            ) {
                throw failure
            }
        }
        diagnosticLogger.track(
            DiagnosticOperation.MEDIA_IMPORT,
            listOf(DiagnosticDetailValue.mediaKind(diagnosticMediaKind(extension)))
        ) {
            withContext(Dispatchers.IO) {
                allowedMediaTypes[extension] ?: error("Dieses Dateiformat ist nicht zugelassen.")
                dao.validateMediaTarget(inspectionId, questionId, findingId)
                val directory = mediaDirectory(inspectionId, create = true)
                val file = File(directory, "${UUID.randomUUID()}.$extension")
                var persisted = false
                try {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: error("Die Datei kann nicht gelesen werden.")
                    var size = 0L
                    input.use { stream ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = stream.read(buffer)
                                if (read == -1) break
                                if (read == 0) error("Die Datei kann nicht gelesen werden.")
                                size += read
                                if (size > MAX_FILE_SIZE) error("Die Datei ist größer als 50 MB.")
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    val verificationContext = currentCoroutineContext()
                    val verified = verifyMediaFile(file, extension) {
                        verificationContext.ensureActive()
                    }
                    currentCoroutineContext().ensureActive()
                    withContext(NonCancellable) {
                        persist(
                            inspectionId, file, allowedMediaTypes.getValue(extension),
                            questionId, findingId, capturedBy, deviceId, verified.checksum
                        )
                        persisted = true
                    }
                } finally {
                    if (!persisted) file.delete()
                }
            }
        }
    }

    suspend fun registerCapturedFile(
        inspectionId: String,
        file: File,
        extension: String,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String
    ) = registerCapturedFile(
        inspectionId, file, extension, questionId, findingId, capturedBy, deviceId, null
    )

    suspend fun registerPendingCapturedFile(
        pendingId: String,
        inspectionId: String,
        file: File,
        extension: String,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String
    ) = registerCapturedFile(
        inspectionId, file, extension, questionId, findingId, capturedBy, deviceId, pendingId
    )

    private suspend fun registerCapturedFile(
        inspectionId: String,
        file: File,
        extension: String,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String,
        requiredPendingId: String?
    ) = diagnosticLogger.track(
        DiagnosticOperation.MEDIA_CAPTURE,
        listOf(DiagnosticDetailValue.mediaKind(diagnosticMediaKind(extension)))
    ) {
        withContext(Dispatchers.IO) {
            val format = extension.lowercase()
            val mime = allowedMediaTypes[format] ?: error("Dieses Aufnahmeformat ist nicht zugelassen.")
            val canonicalFile = requireInspectionMediaFile(inspectionId, file)
            dao.validateMediaTarget(inspectionId, questionId, findingId)
            val existing = dao.getPendingMediaByPath(canonicalFile.absolutePath)
            if (requiredPendingId != null) {
                check(existing?.pendingId == requiredPendingId) {
                    "Die Aufnahme wurde bereits zugeordnet oder ist nicht mehr wiederherstellbar."
                }
            }
            val pending = pendingFor(
                pendingId = existing?.pendingId ?: UUID.randomUUID().toString(),
                inspectionId = inspectionId,
                file = canonicalFile,
                extension = format,
                questionId = questionId,
                findingId = findingId,
                capturedBy = capturedBy,
                deviceId = deviceId,
                capturedAt = existing?.capturedAt ?: Instant.now().toString()
            )
            dao.upsertPendingMedia(pending)
            try {
                val verificationContext = currentCoroutineContext()
                val verified = verifyMediaFile(canonicalFile, format) {
                    verificationContext.ensureActive()
                }
                val attachment = MediaAttachmentEntity(
                    UUID.randomUUID().toString(), inspectionId, questionId, findingId, mime,
                    canonicalFile.name, canonicalFile.absolutePath, null, pending.capturedAt,
                    capturedBy, deviceId, verified.checksum, "pending"
                )
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    dao.promotePendingMedia(pending.pendingId, attachment)
                }
            } catch (failure: Throwable) {
                withContext(NonCancellable) {
                    runCatching {
                        dao.updatePendingMediaFailure(
                            pending.pendingId,
                            failure.message ?: "Die Aufnahme konnte nicht gespeichert werden.",
                            "failed"
                        )
                    }
                }
                throw failure
            }
        }
    }

    suspend fun reconcilePendingMedia(
        capturedBy: String = "",
        deviceId: String = ""
    ) = diagnosticLogger.track(DiagnosticOperation.MEDIA_RECOVERY) {
        withContext(Dispatchers.IO) {
        val root = mediaRoot(create = false)
        val pending = dao.getPendingMedia()
        val attachedPaths = dao.getAllMedia().mapNotNull(::canonicalAttachmentPath).toSet()
        val representedPaths = pending.mapNotNull { canonicalPathOrNull(File(it.localPath)) }.toMutableSet()

        for (value in pending) {
            val file = File(value.localPath).canonicalFile
            val canonicalPath = file.absolutePath
            if (!file.exists() || !file.isFile || canonicalPath in attachedPaths) {
                dao.deletePendingMedia(value.pendingId)
                representedPaths.remove(canonicalPath)
                continue
            }
            if (!isInsideMediaRoot(root, file)) {
                dao.updatePendingMediaFailure(
                    value.pendingId, "Die Aufnahme liegt außerhalb des Medienordners.", "failed"
                )
                continue
            }
            if (file.length() == 0L) {
                if (file.delete()) {
                    dao.deletePendingMedia(value.pendingId)
                    representedPaths.remove(canonicalPath)
                } else {
                    dao.updatePendingMediaFailure(
                        value.pendingId, "Die leere Aufnahme kann nicht bereinigt werden.", "failed"
                    )
                }
                continue
            }
            verifyForReconciliation(value, file)
        }

        if (!root.isDirectory) return@withContext
        root.walkTopDown().filter { it.isFile }.forEach { discovered ->
            currentCoroutineContext().ensureActive()
            val file = discovered.canonicalFile
            if (!isInsideMediaRoot(root, file) || file.absolutePath in attachedPaths ||
                file.absolutePath in representedPaths
            ) return@forEach
            val relative = root.toPath().relativize(file.toPath())
            val inspectionId = relative.firstOrNull()?.toString() ?: return@forEach
            if (file.length() == 0L) {
                file.delete()
                return@forEach
            }
            val extension = file.extension.lowercase()
            val inspection = dao.getInspection(inspectionId)
            val value = pendingFor(
                pendingId = UUID.randomUUID().toString(),
                inspectionId = inspectionId,
                file = file,
                extension = extension,
                questionId = null,
                findingId = null,
                capturedBy = capturedBy.ifBlank { inspection?.createdBy.orEmpty() },
                deviceId = deviceId.ifBlank { inspection?.deviceId.orEmpty() },
                capturedAt = Instant.ofEpochMilli(file.lastModified()).toString()
            )
            dao.upsertPendingMedia(value)
            representedPaths += file.absolutePath
            verifyForReconciliation(value, file)
        }
        }
    }

    suspend fun discardPending(pendingId: String) = withContext(Dispatchers.IO) {
        val pending = dao.getPendingMedia(pendingId)
            ?: error("Die vorgemerkte Aufnahme wurde nicht gefunden.")
        val root = mediaRoot(create = false).canonicalFile
        val file = File(pending.localPath).canonicalFile
        require(isInsideMediaRoot(root, file)) {
            "Die vorgemerkte Aufnahme liegt außerhalb des Medienordners."
        }
        require(dao.getAllMedia().none {
            canonicalAttachmentPath(it) == file.absolutePath
        }) { "Die Datei ist bereits als Medienanhang gespeichert." }
        if (file.exists() && !file.delete()) {
            error("Die vorgemerkte Aufnahme kann nicht gelöscht werden.")
        }
        dao.deletePendingMedia(pending.pendingId)
    }

    private suspend fun verifyForReconciliation(value: PendingMediaEntity, file: File) {
        val verificationContext = currentCoroutineContext()
        val reason = runCatching {
            verifyMediaFile(file, value.extension) { verificationContext.ensureActive() }
            null
        }.exceptionOrNull()?.message ?: if (allowedMediaTypes.containsKey(value.extension)) {
            null
        } else {
            "Dieses Dateiformat ist nicht zugelassen."
        }
        dao.updatePendingMediaFailure(
            value.pendingId, reason, if (reason == null) "pending" else "failed"
        )
    }

    private fun pendingFor(
        pendingId: String,
        inspectionId: String,
        file: File,
        extension: String,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String,
        capturedAt: String
    ) = PendingMediaEntity(
        pendingId = pendingId,
        inspectionId = inspectionId,
        localPath = file.canonicalFile.absolutePath,
        fileName = file.name,
        mediaType = allowedMediaTypes[extension] ?: "application/octet-stream",
        extension = extension,
        questionId = questionId,
        findingId = findingId,
        capturedAt = capturedAt,
        capturedBy = capturedBy,
        deviceId = deviceId,
        failureReason = if (extension in allowedMediaTypes) null else "Dieses Dateiformat ist nicht zugelassen.",
        status = if (extension in allowedMediaTypes) "pending" else "failed"
    )

    private fun requireCaptureExtension(extension: String) {
        require(extension in setOf("jpg", "mp4", "m4a")) {
            "Dieses Aufnahmeformat ist nicht zugelassen."
        }
    }

    private fun requireInspectionMediaFile(inspectionId: String, source: File): File {
        val file = source.canonicalFile
        val directory = mediaDirectory(inspectionId, create = false).canonicalFile
        require(file.parentFile == directory) {
            "Die Aufnahme gehört nicht zur ausgewählten Kontrolle."
        }
        return file
    }

    private fun mediaRoot(create: Boolean): File {
        val root = File(context.filesDir, "media").canonicalFile
        if (create && !root.exists() && !root.mkdirs()) {
            error("Der Medienordner kann nicht erstellt werden.")
        }
        return root
    }

    private fun mediaDirectory(inspectionId: String, create: Boolean): File {
        val root = mediaRoot(create)
        require(root.isDirectory || create) { "Der Medienordner kann nicht erstellt werden." }
        val directory = File(root, inspectionId).canonicalFile
        require(directory.parentFile == root && directory.name == inspectionId) {
            "Ungültiger Kontrollordner."
        }
        if (create && !directory.exists() && !directory.mkdirs()) {
            error("Der Medienordner kann nicht erstellt werden.")
        }
        require(directory.isDirectory) { "Der Medienordner kann nicht erstellt werden." }
        return directory
    }

    private fun canonicalAttachmentPath(media: MediaAttachmentEntity): String? {
        val path = media.localPath
        val file = if (path.startsWith("file:")) {
            runCatching { File(Uri.parse(path).path ?: return null) }.getOrNull()
        } else File(path)
        return file?.let(::canonicalPathOrNull)
    }

    private fun canonicalPathOrNull(file: File): String? =
        runCatching { file.canonicalFile.absolutePath }.getOrNull()

    private fun isInsideMediaRoot(root: File, file: File): Boolean {
        val rootPath: Path = root.canonicalFile.toPath()
        val filePath: Path = file.canonicalFile.toPath()
        return filePath != rootPath && filePath.startsWith(rootPath)
    }

    private suspend fun persist(
        inspectionId: String,
        file: File,
        mime: String,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String,
        checksum: String
    ) {
        dao.saveInspectionMedia(
            MediaAttachmentEntity(
                UUID.randomUUID().toString(), inspectionId, questionId, findingId, mime,
                file.name, file.absolutePath, null, Instant.now().toString(), capturedBy,
                deviceId, checksum, "pending"
            )
        )
    }

    companion object {
        private const val MAX_FILE_SIZE = 50L * 1024 * 1024
    }
}

internal fun diagnosticMediaKind(extension: String): DiagnosticMediaKind =
    when (allowedMediaTypes[extension.lowercase()]?.substringBefore('/')) {
        "image" -> DiagnosticMediaKind.IMAGE
        "video" -> DiagnosticMediaKind.VIDEO
        "audio" -> DiagnosticMediaKind.AUDIO
        "application", "text" -> DiagnosticMediaKind.DOCUMENT
        else -> DiagnosticMediaKind.OTHER
    }

internal fun verifyMediaFile(
    file: File,
    extension: String,
    ensureActive: () -> Unit = {}
): VerifiedMediaFile {
    allowedMediaTypes[extension] ?: error("Dieses Aufnahmeformat ist nicht zugelassen.")
    require(file.isFile) { "Die Datei wurde nicht gefunden." }
    val digest = MessageDigest.getInstance("SHA-256")
    val header = ByteArray(32)
    var headerSize = 0
    var size = 0L
    file.inputStream().use { stream ->
        val buffer = ByteArray(8192)
        while (true) {
            ensureActive()
            val read = stream.read(buffer)
            if (read < 0) break
            if (read == 0) error("Die Datei kann nicht gelesen werden.")
            size += read
            if (size > MAX_FILE_SIZE) error("Die Datei ist größer als 50 MB.")
            if (headerSize < header.size) {
                val count = minOf(read, header.size - headerSize)
                buffer.copyInto(header, headerSize, 0, count)
                headerSize += count
            }
            digest.update(buffer, 0, read)
        }
    }
    if (size == 0L) error("Die Datei ist leer.")
    if (!isSafeMedia(extension, header.copyOf(headerSize))) {
        error("Der Dateiinhalt stimmt nicht mit dem Format überein.")
    }
    if (extension in setOf("txt", "csv") &&
        !file.inputStream().use { TextMediaValidator.isValid(it, ensureActive) }
    ) {
        error("Die Textdatei enthält ungültige oder nicht zugelassene Daten.")
    }
    return VerifiedMediaFile(digest.digest().joinToString("") {
        "%02x".format(it.toInt() and 0xff)
    })
}

internal fun isSafeMedia(extension: String, header: ByteArray): Boolean {
    fun starts(vararg bytes: Int) =
        header.size >= bytes.size && bytes.indices.all {
            (header[it].toInt() and 0xff) == bytes[it]
        }
    return when (extension) {
        "jpg", "jpeg" -> starts(0xff, 0xd8, 0xff)
        "png" -> starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        "webp" -> header.size >= 12 &&
            header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
            header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP"
        "heic", "mp4", "mov", "m4a" ->
            header.size >= 12 && header.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp"
        "pdf" -> header.size >= 5 &&
            header.copyOfRange(0, 5).toString(Charsets.US_ASCII) == "%PDF-"
        "txt", "csv" -> header.none { it == 0.toByte() }
        "mp3" -> starts(0x49, 0x44, 0x33) ||
            header.size >= 2 && header[0] == 0xff.toByte() &&
            (header[1].toInt() and 0xe0) == 0xe0
        "wav" -> header.size >= 12 &&
            header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
            header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WAVE"
        "ogg" -> header.size >= 4 &&
            header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "OggS"
        else -> false
    }
}

private const val MAX_FILE_SIZE = 50L * 1024 * 1024
