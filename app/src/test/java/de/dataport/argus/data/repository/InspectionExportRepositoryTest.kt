package de.dataport.argus.data.repository

import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InspectionExportRepositoryTest {
    private val inspection = InspectionEntity(
        "i", "p", "1", "c", "1", "f", "in_progress", "start", null,
        "user", "device", "version", "pending", "modified"
    )
    private val pkg = ChecklistPackageEntity("p", "1", "Title", "now", "{}")

    @Test
    fun sqlTreatsQuotesNullsAndSqlAsDataAndSortsResponses() {
        val attack = "a'); DROP TABLE inspection;--\u0000ä"
        fun response(id: String) = InspectionResponseEntity(id, "i", "s", "g", "q", "f", attack, "c", "u")
        val sql = inspectionExportSql(inspection, pkg, listOf(response("z"), response("a")),
            emptyList(), emptyList(), emptyList()).toString(Charsets.UTF_8)

        assertFalse(sql.contains(attack))
        assertTrue(sql.contains("CAST(X'6127293B2044524F50205441424C4520696E7370656374696F6E3B2D2D00C3A4' AS TEXT)"))
        assertTrue(sql.indexOf("CAST(X'61' AS TEXT)") < sql.indexOf("CAST(X'7A' AS TEXT)"))
        assertTrue(sql.contains(",NULL,"))
        assertTrue(sql.endsWith("COMMIT;\n"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedSqlValue() {
        inspectionExportSql(inspection, pkg.copy(packageJson = "a".repeat(9 * 1024 * 1024)),
            emptyList(), emptyList(), emptyList(), emptyList())
    }

    @Test
    fun acceptsOnlyMatchingMediaTypesAndSignatures() {
        val media = MediaAttachmentEntity("m", "i", null, null, "image/png", "photo.png",
            "unused", null, "now", "user", "device", null, "pending")
        val format = mediaFormat(media)
        assertEquals("png", format.extension)
        assertTrue(format.matches(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)))
        assertFalse(format.matches("MZ executable".toByteArray()))
        assertTrue(runCatching { mediaFormat(media.copy(fileName = "payload.exe")) }.isFailure)
        assertTrue(runCatching { mediaFormat(media.copy(mediaType = "image/jpeg")) }.isFailure)
        val pdf = mediaFormat(media.copy(fileName = "document.pdf", mediaType = "application/pdf"))
        assertTrue(pdf.matches("%PDF-1.7".toByteArray()))
        assertFalse(pdf.matches("MZ executable".toByteArray()))
        val text = mediaFormat(media.copy(fileName = "notes.txt", mediaType = "text/plain"))
        assertFalse(text.matches("MZ payload".toByteArray()))
    }

    @Test
    fun validatesTextAcrossChunksAndRejectsMalformedOrControlBytes() {
        val valid = ExportTextValidator()
        val utf8 = "ä\n".toByteArray()
        valid.accept(utf8, 1)
        valid.accept(utf8.copyOfRange(1, utf8.size), utf8.size - 1)
        valid.finish()
        assertTrue(runCatching { ExportTextValidator().accept(byteArrayOf(0), 1) }.isFailure)
        assertTrue(runCatching { ExportTextValidator().accept(byteArrayOf(0xc0.toByte(), 0x80.toByte()), 2) }.isFailure)
        assertTrue(runCatching {
            ExportTextValidator().apply { accept(byteArrayOf(0xc3.toByte()), 1); finish() }
        }.isFailure)
        assertTrue(runCatching { ExportTextValidator().accept(byteArrayOf(0xc2.toByte(), 0x85.toByte()), 2) }.isFailure)
    }

    @Test
    fun verifiesStoredMediaChecksumsWhenPresent() {
        val checksum = "a".repeat(64)
        assertTrue(checksumMatches(null, checksum))
        assertTrue(checksumMatches(checksum.uppercase(), checksum))
        assertFalse(checksumMatches("invalid", checksum))
        assertFalse(checksumMatches("b".repeat(64), checksum))
    }
}
