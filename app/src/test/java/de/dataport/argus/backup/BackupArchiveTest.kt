package de.dataport.argus.backup

import de.dataport.argus.security.InspectionEnvelope
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupArchiveTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun createsExactEntriesAndManifestChecksums() {
        val files = temporary.newFolder("files")
        File(files, "packages/nested").apply { mkdirs() }.resolve("canonical.zip").writeBytes(byteArrayOf(1, 2, 3))
        File(files, "package_media").apply { mkdirs() }.resolve("image.png").writeText("package image")
        File(files, "media/inspection").apply { mkdirs() }.resolve("photo.jpg").writeText("local media")
        File(files, "diagnostics").apply { mkdirs() }.resolve("events.jsonl").writeText("excluded")
        File(files, "inspection_exports").apply { mkdirs() }.resolve("export.zip").writeText("excluded")
        File(files, "cache").apply { mkdirs() }.resolve("scratch").writeText("excluded")
        val database = temporary.newFile("snapshot.db").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val archive = temporary.newFile("backup.zip")
        val createdAt = Instant.parse("2026-12-15T15:00:00Z")

        BackupArchive.create(files, database, archive, "1.0", createdAt)
        BackupArchive.validate(archive, temporary.root) { extracted ->
            assertArrayEquals(database.readBytes(), extracted.readBytes())
        }

        ZipFile(archive).use { zip ->
            val paths = zip.entries().toList().map { it.name }
            assertEquals(
                listOf(
                    BackupArchive.DATABASE_ENTRY,
                    "files/media/inspection/photo.jpg",
                    "files/package_media/image.png",
                    "files/packages/nested/canonical.zip",
                    BackupArchive.MANIFEST_ENTRY
                ),
                paths
            )
            val manifest: BackupManifest = Json.decodeFromString(
                zip.getInputStream(zip.getEntry(BackupArchive.MANIFEST_ENTRY)).reader().readText()
            )
            assertEquals(BackupArchive.FORMAT_VERSION, manifest.formatVersion)
            assertEquals(BackupArchive.DATABASE_SCHEMA, manifest.databaseSchema)
            assertEquals("1.0", manifest.appVersion)
            assertEquals(createdAt.toString(), manifest.createdAt)
            assertEquals(paths.dropLast(1).toSet(), manifest.entries.map { it.path }.toSet())
            assertTrue(manifest.entries.all { it.sha256.matches(Regex("[0-9a-f]{64}")) && it.size > 0 })
        }
    }

    @Test
    fun rejectsMissingOrTamperedPayload() {
        val files = temporary.newFolder("tamper-files")
        File(files, "packages").apply { mkdirs() }.resolve("source.zip").writeText("source")
        val database = temporary.newFile("tamper.db").apply { writeText("database") }
        val archive = temporary.newFile("valid.zip")
        BackupArchive.create(files, database, archive, "1.0")
        val tampered = temporary.newFile("tampered.zip")
        rewriteArchive(archive, tampered, "files/packages/source.zip", "changed")

        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.validate(tampered, temporary.root) {}
        }
    }

    @Test
    fun rejectsUnexpectedZipEntries() {
        val files = temporary.newFolder("extra-files")
        val database = temporary.newFile("extra.db").apply { writeText("database") }
        val archive = temporary.newFile("expected.zip")
        BackupArchive.create(files, database, archive, "1.0")
        val withExtra = temporary.newFile("unexpected.zip")
        rewriteArchive(archive, withExtra, "diagnostics/events.jsonl", "not allowed")

        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.validate(withExtra, temporary.root) {}
        }
    }

    @Test
    fun backupArchiveRoundTripsThroughEnvelope() {
        val files = temporary.newFolder("encrypted-files")
        File(files, "media").apply { mkdirs() }.resolve("evidence.txt").writeText("evidence")
        val database = temporary.newFile("encrypted.db").apply { writeText("database") }
        val archive = temporary.newFile("plaintext.zip")
        BackupArchive.create(files, database, archive, "1.0")
        val password = "correct horse battery staple".toCharArray()
        val encrypted = ByteArrayOutputStream()
        InspectionEnvelope.encode(archive.inputStream(), encrypted, archive.length(), password.copyOf())
        val decrypted = temporary.newFile("decrypted.zip")
        decrypted.outputStream().use { output ->
            InspectionEnvelope.decode(ByteArrayInputStream(encrypted.toByteArray()), output, password.copyOf())
        }

        BackupArchive.validate(decrypted, temporary.root) {}
        assertArrayEquals(archive.readBytes(), decrypted.readBytes())
    }

    @Test
    fun extractsOnlyValidatedPayloadIntoStaging() {
        val files = temporary.newFolder("extract-files")
        File(files, "packages").apply { mkdirs() }.resolve("source.zip").writeText("source")
        val database = temporary.newFile("extract.db").apply { writeText("database") }
        val archive = temporary.newFile("extract.zip")
        BackupArchive.create(files, database, archive, "1.0")
        val destination = temporary.newFolder("extracted")

        val extracted = BackupArchive.extractAndValidate(archive, destination) { restored ->
            assertArrayEquals(database.readBytes(), restored.readBytes())
        }

        assertArrayEquals(database.readBytes(), extracted.database.readBytes())
        assertEquals(
            "source",
            File(extracted.filesDirectory, "packages/source.zip").readText()
        )
        assertTrue(File(destination, BackupArchive.MANIFEST_ENTRY).let { !it.exists() })
    }

    private fun rewriteArchive(source: File, target: File, changedEntry: String, content: String) {
        ZipFile(source).use { input ->
            ZipOutputStream(target.outputStream()).use { output ->
                var replaced = false
                input.entries().asSequence().forEach { entry ->
                    val bytes = if (entry.name == changedEntry) {
                        replaced = true
                        content.toByteArray()
                    } else {
                        input.getInputStream(entry).readBytes()
                    }
                    output.putNextEntry(ZipEntry(entry.name))
                    output.write(bytes)
                    output.closeEntry()
                }
                if (!replaced) {
                    output.putNextEntry(ZipEntry(changedEntry))
                    output.write(content.toByteArray())
                    output.closeEntry()
                }
            }
        }
    }
}
