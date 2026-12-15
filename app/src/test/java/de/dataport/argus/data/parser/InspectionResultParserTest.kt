package de.dataport.argus.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class InspectionResultParserTest {
    private val document = """
        schema_version: "1.0"
        inspection:
          inspection_id: i
          package_id: p
          package_version: "1"
          facility_id: f
          status: sealed
          started_at: start
          completed_at: end
          created_by: ""
          device_id: d
          app_version: "1"
        findings:
          - finding_id: f
            category: general
            location_json: '""'
            finding_text: observation
            created_at: now
            created_by: ""
        media:
          - media_id: m
            media_type: image/png
            file_name: photo.png
            archive_path: media/photo.png
            captured_at: now
            captured_by: ""
            device_id: d
            checksum: abc
    """.trimIndent()

    @Test
    fun acceptsRecordedEmptyActorNames() {
        val results = InspectionResultParser().parse(document)
        assertEquals("", results.inspection.createdBy)
        assertEquals("", results.findings.single().createdBy)
        assertEquals("", results.media.single().capturedBy)
    }

    @Test
    fun rejectsMissingNullOrNonTextActorNames() {
        listOf(
            document.replace(Regex("(?m)^  created_by: \"\"\\n"), ""),
            document.replace(Regex("(?m)^    created_by: \"\"$"), "    created_by: null"),
            document.replace(Regex("(?m)^    captured_by: \"\"$"), "    captured_by: 42")
        ).forEach { invalid ->
            assertThrows(PackageImportException::class.java) { InspectionResultParser().parse(invalid) }
        }
    }
}
