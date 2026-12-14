package de.dataport.argus.data.parser

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PackageParserTest {
    private val parser = PackageParser()
    private val files = mapOf(
        "manifest.yaml" to """
            package_id: test
            package_version: "1"
            title: Test
            facility_id: facility
            facility_name: Anlage
            location: Ort
            permit_number: G1
        """.trimIndent(),
        "checklist_definition.yaml" to """
            checklist_id: checklist
            checklist_version: "1"
            sections:
              - id: a
                title: A
                questions:
                  - id: q1
                    question: Frage?
                    response_schema: text
        """.trimIndent(),
        "form_schema.yaml" to "schemas:\n  text:\n    type: text",
        "ui_definition.yaml" to "layout: card",
        "database_contract.yaml" to "version: '1'",
        "media_contract.yaml" to "version: '1'"
    )

    @Test
    fun parsesPackage() {
        val result = parser.parse(files)
        assertEquals("test", result.packageId)
        assertEquals("q1", result.sections.single().questions.single().id)
    }

    @Test
    fun rejectsMissingFile() {
        assertThrows(PackageImportException::class.java) {
            parser.parse(files - "media_contract.yaml")
        }
    }

    @Test
    fun rejectsDuplicateIds() {
        val duplicate = files.getValue("checklist_definition.yaml").replace("id: q1", "id: a")
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("checklist_definition.yaml" to duplicate))
        }
    }

    @Test
    fun rejectsUnknownSchema() {
        val invalid = files.getValue("checklist_definition.yaml").replace("response_schema: text", "response_schema: missing")
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("checklist_definition.yaml" to invalid))
        }
    }

    @Test
    fun rejectsZipTraversal() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("../manifest.yaml"))
            zip.write("invalid".toByteArray())
            zip.closeEntry()
        }
        assertThrows(PackageImportException::class.java) {
            parser.readZip(ByteArrayInputStream(bytes.toByteArray()))
        }
    }
}
