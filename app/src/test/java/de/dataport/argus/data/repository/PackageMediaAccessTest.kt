package de.dataport.argus.data.repository

import de.dataport.argus.domain.model.PackageMedia
import de.dataport.argus.data.local.MediaAttachmentEntity
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackageMediaAccessTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun verifiesFileLocationAndIntegrityBeforeOpening() {
        val root = temporary.newFolder("package_media")
        val directory = File(root, "import-1").apply { mkdir() }
        val file = File(directory, "image.png").apply { writeText("image") }
        val checksum = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val media = PackageMedia("image.png", "image/png", file.path, "media/image.png", checksum)
        assertEquals(file.canonicalFile, verifiedPackageMedia(root, media))
        assertThrows(IllegalArgumentException::class.java) {
            verifiedPackageMedia(root, media.copy(localPath = temporary.newFile("outside.png").path))
        }
        assertThrows(IllegalArgumentException::class.java) { verifiedPackageMedia(root, media.copy(checksum = "")) }
        file.writeText("modified")
        assertThrows(IllegalStateException::class.java) { verifiedPackageMedia(root, media) }
        file.delete()
        assertThrows(IllegalArgumentException::class.java) { verifiedPackageMedia(root, media) }
    }

    @Test
    fun inspectionMediaMustBelongToSelectedInspectionAndMatchChecksum() {
        val root = temporary.newFolder("media")
        val folder = File(root, "inspection-1").apply { mkdir() }
        val file = File(folder, "photo.png").apply { writeText("image") }
        val checksum = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val media = MediaAttachmentEntity(
            "m", "inspection-1", "q", null, "image/png", "photo.png",
            file.path, null, "now", "", "device", checksum, "pending"
        )
        assertEquals(file.canonicalFile, verifiedInspectionMedia(root, media))
        assertEquals(file.canonicalFile, verifiedInspectionMedia(root, media.copy(localPath = file.toURI().toString())))
        assertEquals(file.canonicalFile, verifiedInspectionMedia(root, media.copy(checksum = checksum.uppercase())))
        assertThrows(IllegalArgumentException::class.java) {
            verifiedInspectionMedia(root, media.copy(inspectionId = "other"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            verifiedInspectionMedia(root, media.copy(inspectionId = ".."))
        }
        assertThrows(IllegalArgumentException::class.java) {
            verifiedInspectionMedia(root, media.copy(checksum = null))
        }
        file.writeText("modified")
        assertThrows(IllegalStateException::class.java) { verifiedInspectionMedia(root, media) }
    }
}
