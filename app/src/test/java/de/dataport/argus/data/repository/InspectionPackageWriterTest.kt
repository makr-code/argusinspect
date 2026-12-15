package de.dataport.argus.data.repository

import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.DynamicFindingEntity
import de.dataport.argus.data.local.FollowUpItemEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.local.SectionProgressEntity
import de.dataport.argus.data.parser.PackageParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InspectionPackageWriterTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun completedInspectionRoundTripsReviewAndAnswersInSealedPackage() = runBlocking {
        val assets = File("src/main/assets/demo_working")
        check(assets.isDirectory)
        val archive = temporaryFolder.newFile("source.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            assets.walkTopDown().filter(File::isFile).forEach { file ->
                zip.putNextEntry(ZipEntry(file.relativeTo(assets).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        val parser = PackageParser()
        val source = archive.inputStream().use { parser.readZip(it) }
        val hash = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val pkg = ChecklistPackageEntity(
            source.packageId, source.packageVersion, source.title, "2026-01-01T10:00:00Z",
            Json.encodeToString(source), archive.absolutePath, hash
        )
        val inspection = InspectionEntity(
            "inspection-1", source.packageId, source.packageVersion, source.checklistId,
            source.checklistVersion, source.facilityId, "completed", "2026-01-01T10:00:00Z",
            "2026-01-01T11:00:00Z", "Max Mustermann", "device", "1.0", "pending",
            "2026-01-01T11:00:00Z",
            fileNumber = "AZ-42",
            reason = "Planmäßige Kontrolle",
            organisation = "Amt",
            operatingState = "In Betrieb",
            operatorRepresentative = "Erika Musterfrau",
            responsiblePerson = "Alex Beispiel"
        )
        fun response(questionId: String, field: String, value: String) = InspectionResponseEntity(
            "$questionId-$field", inspection.inspectionId, "organisation", "", questionId,
            field, value, "2026-01-01T10:00:00Z", "2026-01-01T10:30:00Z"
        )
        val responses = listOf(
            response("contact", "reviewed", "true"),
            response("contact", "answer", "\"Erfüllt\""),
            response("documents", "reviewed", "false"),
            response("documents", "answer", "\"Unterlagen geprüft\"")
        )
        val output = ByteArrayOutputStream()
        val finding = DynamicFindingEntity(
            "finding-1", inspection.inspectionId, "organisation", "Sonstiges", "\"\"",
            "Beobachtung", "", "", "", "\"\"", "", "", "2026-01-01T10:30:00Z", "",
            "2026-01-01T10:35:00Z"
        )
        val followUp = FollowUpItemEntity(
            "follow-up-1", inspection.inspectionId, "action", "", "Behebung nachreichen",
            null, finding.findingId, "submitted", "Max Mustermann", "2026-02-01", "",
            "2026-01-01T10:40:00Z", "2026-01-01T10:45:00Z", ""
        )
        InspectionPackageWriter(temporaryFolder.root, temporaryFolder.root, parser).write(
            inspection, pkg, responses, listOf(finding),
            listOf(SectionProgressEntity(inspection.inspectionId, "organisation", "in_bearbeitung")),
            emptyList(), output, listOf(followUp)
        )

        val imported = parser.readZip(ByteArrayInputStream(output.toByteArray()))
        assertEquals("sealed", imported.inspectionStatus)
        assertEquals(inspection.inspectionId, imported.packageId)
        assertNotEquals(source.packageId, imported.packageId)
        assertEquals("reviewed", imported.presentation.inspection.reviewFieldId)
        val expected = responses.associate { (it.questionId to it.fieldId) to it.valueJson }
        assertEquals(expected, imported.packageAnswers.associate { (it.questionId to it.fieldId) to it.valueJson })
        val results = requireNotNull(imported.inspectionResults)
        assertEquals("Max Mustermann", results.inspection.createdBy)
        assertEquals("AZ-42", results.inspection.fileNumber)
        assertEquals("Planmäßige Kontrolle", results.inspection.reason)
        assertEquals("Amt", results.inspection.organisation)
        assertEquals("In Betrieb", results.inspection.operatingState)
        assertEquals("Erika Musterfrau", results.inspection.operatorRepresentative)
        assertEquals("Alex Beispiel", results.inspection.responsiblePerson)
        assertEquals("", results.findings.single().createdBy)
        assertEquals(expected, results.responses.associate { (it.questionId to it.fieldId) to it.valueJson })
        assertEquals(finding.updatedAt, results.findings.single().updatedAt)
        assertEquals("in_bearbeitung", results.sectionProgress.single().status)
        val importedFollowUp = results.followUps.single()
        assertEquals(followUp.followUpId, importedFollowUp.followUpId)
        assertEquals(followUp.findingId, importedFollowUp.findingId)
        assertEquals(followUp.description, importedFollowUp.description)
        assertEquals(followUp.responsiblePerson, importedFollowUp.responsiblePerson)
        assertEquals(followUp.createdBy, importedFollowUp.createdBy)
        assertEquals(
            listOf("media/demo_overview.png"),
            imported.packagedMedia.map { it.archivePath }
        )
        assertEquals(hash, MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) })
    }

    @Test
    fun retargetedAttachmentKeepsFileAndChecksumDuringSealedRoundTrip() = runBlocking {
        val assets = File("src/main/assets/demo_working")
        val archive = temporaryFolder.newFile("retarget-source.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            assets.walkTopDown().filter(File::isFile).forEach { file ->
                zip.putNextEntry(ZipEntry(file.relativeTo(assets).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        val parser = PackageParser()
        val source = archive.inputStream().use { parser.readZip(it) }
        val sourceChecksum = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val pkg = ChecklistPackageEntity(
            source.packageId, source.packageVersion, source.title, "imported",
            Json.encodeToString(source), archive.absolutePath, sourceChecksum
        )
        val inspection = InspectionEntity(
            "retarget-inspection", source.packageId, source.packageVersion,
            source.checklistId, source.checklistVersion, source.facilityId,
            "completed", "started", "completed", "person", "device", "1",
            "sync_pending", "completed"
        )
        val mediaDirectory = File(temporaryFolder.root, "media/${inspection.inspectionId}").apply {
            check(isDirectory || mkdirs())
        }
        val bytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x01
        )
        val mediaFile = File(mediaDirectory, "capture.png").apply { writeBytes(bytes) }
        val checksum = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val retargeted = MediaAttachmentEntity(
            "media-1", inspection.inspectionId, "documents", null, "image/png",
            mediaFile.name, mediaFile.absolutePath, null, "captured",
            "person", "device", checksum, "pending"
        )
        val output = ByteArrayOutputStream()

        InspectionPackageWriter(temporaryFolder.root, temporaryFolder.root, parser).write(
            inspection, pkg, emptyList(), emptyList(), emptyList(), listOf(retargeted), output
        )

        val imported = parser.readZip(ByteArrayInputStream(output.toByteArray()))
        val exportedMedia = requireNotNull(imported.inspectionResults).media.single()
        assertEquals("documents", exportedMedia.questionId)
        assertEquals(null, exportedMedia.findingId)
        assertEquals(checksum, exportedMedia.checksum)
        assertEquals(bytes.toList(), mediaFile.readBytes().toList())
    }
}
