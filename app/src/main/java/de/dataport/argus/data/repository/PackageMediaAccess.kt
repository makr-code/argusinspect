package de.dataport.argus.data.repository

import de.dataport.argus.domain.model.PackageMedia
import de.dataport.argus.data.local.MediaAttachmentEntity
import java.io.File
import java.net.URI
import java.security.MessageDigest

internal fun verifiedPackageMedia(root: File, media: PackageMedia, ensureActive: () -> Unit = {}): File {
    require(media.localPath.isNotBlank()) { "Die Mediendatei wurde nicht lokal abgelegt." }
    val directory = root.canonicalFile
    val file = File(media.localPath).canonicalFile
    require(file.parentFile?.parentFile == directory && file.isFile) {
        "Die Mediendatei ist nicht im Paketmedienordner verfügbar."
    }
    return verifyMediaChecksum(file, media.checksum, ensureActive)
}

internal fun verifiedInspectionMedia(
    root: File,
    media: MediaAttachmentEntity,
    ensureActive: () -> Unit = {}
): File {
    val directory = root.canonicalFile
    val inspectionDirectory = File(directory, media.inspectionId).canonicalFile
    require(inspectionDirectory.parentFile == directory && inspectionDirectory.name == media.inspectionId) {
        "Der Kontrollordner ist ungültig."
    }
    val file = if (media.localPath.startsWith("file:")) File(URI(media.localPath)).canonicalFile
        else File(media.localPath).canonicalFile
    require(media.localPath.isNotBlank() && file.parentFile == inspectionDirectory && file.isFile) {
        "Die Mediendatei ist nicht im Kontrollordner verfügbar."
    }
    return verifyMediaChecksum(file, media.checksum, ensureActive)
}

private fun verifyMediaChecksum(file: File, checksum: String?, ensureActive: () -> Unit): File {
    require(checksum != null && checksum.matches(Regex("[0-9a-fA-F]{64}"))) {
        "Die Medienprüfsumme fehlt oder ist ungültig."
    }
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            check(read != 0) { "Die Mediendatei konnte nicht vollständig gelesen werden." }
            digest.update(buffer, 0, read)
        }
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    check(actual.equals(checksum, ignoreCase = true)) { "Die Mediendatei wurde verändert oder ist beschädigt." }
    return file
}
