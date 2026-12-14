package de.dataport.argus.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.MediaAttachmentEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class MediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ArgusDao
) {
    private val allowedTypes = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp",
        "heic" to "image/heic", "mp4" to "video/mp4", "mov" to "video/quicktime",
        "pdf" to "application/pdf", "txt" to "text/plain", "csv" to "text/csv",
        "m4a" to "audio/mp4", "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg"
    )

    fun createCaptureFile(inspectionId: String, extension: String): Pair<File, Uri> {
        require(extension in setOf("jpg", "mp4", "m4a")) { "Dieses Aufnahmeformat ist nicht zugelassen." }
        val directory = mediaDirectory(inspectionId, create = true)
        val file = File(directory, "${UUID.randomUUID()}.$extension")
        return file to FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    suspend fun importFromUri(
        inspectionId: String,
        uri: Uri,
        questionId: String?,
        findingId: String?,
        capturedBy: String,
        deviceId: String
    ) = withContext(Dispatchers.IO) {
        val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?: "Anlage"
        val extension = displayName.substringAfterLast('.', "").lowercase()
        val mime = allowedTypes[extension] ?: error("Dieses Dateiformat ist nicht zugelassen.")
        val directory = mediaDirectory(inspectionId, create = true)
        val file = File(directory, "${UUID.randomUUID()}.$extension")
        var persisted = false
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("Die Datei kann nicht gelesen werden.")
            val digest = MessageDigest.getInstance("SHA-256")
            val header = ByteArrayOutputStream()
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
                        if (header.size() < 32) header.write(buffer, 0, minOf(read, 32 - header.size()))
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (size == 0L) error("Leere Dateien sind nicht zulässig.")
            if (!isSafeMedia(extension, header.toByteArray())) error("Der Dateiinhalt stimmt nicht mit dem Format überein.")
            if (extension in setOf("txt", "csv")) {
                val coroutineContext = currentCoroutineContext()
                if (!file.inputStream().use { TextMediaValidator.isValid(it) { coroutineContext.ensureActive() } }) {
                    error("Die Textdatei enthält ungültige oder nicht zugelassene Daten.")
                }
            }
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                persist(inspectionId, file, mime, questionId, findingId, capturedBy, deviceId, digest.digest().toHex())
                persisted = true
            }
        } finally {
            if (!persisted) file.delete()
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
    ) = withContext(Dispatchers.IO) {
        val mime = allowedTypes[extension] ?: error("Dieses Aufnahmeformat ist nicht zugelassen.")
        val directory = mediaDirectory(inspectionId, create = true)
        require(file.canonicalFile.parentFile == directory) {
            "Die Aufnahme gehört nicht zur ausgewählten Kontrolle."
        }
        var persisted = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val header = ByteArray(32)
            var headerSize = 0
            var size = 0L
            file.inputStream().use { stream ->
                val buffer = ByteArray(8192)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (read == 0) error("Die Aufnahme kann nicht gelesen werden.")
                    size += read
                    if (size > MAX_FILE_SIZE) error("Die Aufnahme ist leer oder größer als 50 MB.")
                    if (headerSize < header.size) {
                        val count = minOf(read, header.size - headerSize)
                        buffer.copyInto(header, headerSize, 0, count)
                        headerSize += count
                    }
                    digest.update(buffer, 0, read)
                }
            }
            if (size == 0L) error("Die Aufnahme ist leer oder größer als 50 MB.")
            if (!isSafeMedia(extension, header.copyOf(headerSize))) {
                error("Die Aufnahme hat kein gültiges Dateiformat.")
            }
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                persist(inspectionId, file, mime, questionId, findingId, capturedBy, deviceId, digest.digest().toHex())
                persisted = true
            }
        } finally {
            if (!persisted) file.delete()
        }
    }

    private fun mediaDirectory(inspectionId: String, create: Boolean): File {
        val mediaPath = File(context.filesDir, "media")
        if (create && !mediaPath.exists() && !mediaPath.mkdirs()) {
            error("Der Medienordner kann nicht erstellt werden.")
        }
        val root = mediaPath.canonicalFile
        require(root.isDirectory || create) { "Der Medienordner kann nicht erstellt werden." }
        val directory = File(root, inspectionId).canonicalFile
        require(directory.parentFile == root && directory.name == inspectionId) { "Ungültiger Kontrollordner." }
        if (create && !directory.exists() && !directory.mkdirs()) {
            error("Der Medienordner kann nicht erstellt werden.")
        }
        require(directory.isDirectory) { "Der Medienordner kann nicht erstellt werden." }
        return directory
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

    private fun isSafeMedia(extension: String, header: ByteArray): Boolean {
        fun starts(vararg bytes: Int) =
            header.size >= bytes.size && bytes.indices.all { (header[it].toInt() and 0xff) == bytes[it] }
        return when (extension) {
            "jpg", "jpeg" -> starts(0xff, 0xd8, 0xff)
            "png" -> starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
            "webp" -> header.size >= 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP"
            "heic", "mp4", "mov", "m4a" ->
                header.size >= 12 && header.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp"
            "pdf" -> header.size >= 5 && header.copyOfRange(0, 5).toString(Charsets.US_ASCII) == "%PDF-"
            "txt", "csv" -> header.none { it == 0.toByte() }
            "mp3" -> starts(0x49, 0x44, 0x33) || header.size >= 2 && header[0] == 0xff.toByte() &&
                (header[1].toInt() and 0xe0) == 0xe0
            "wav" -> header.size >= 12 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                header.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WAVE"
            "ogg" -> header.size >= 4 && header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "OggS"
            else -> false
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        private const val MAX_FILE_SIZE = 50L * 1024 * 1024
    }
}
