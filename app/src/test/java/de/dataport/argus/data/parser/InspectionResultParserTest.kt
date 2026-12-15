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
        assertEquals("now", results.findings.single().updatedAt)
        assertEquals("", results.media.single().capturedBy)
    }

    @Test
    fun parsesFindingUpdateTimestampWhenPresent() {
        val results = InspectionResultParser().parse(
            document.replace(
                "    created_at: now\n    created_by:",
                "    created_at: now\n    updated_at: changed\n    created_by:"
            )
        )
        assertEquals("changed", results.findings.single().updatedAt)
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

    @Test
    fun parsesFollowUpsAndPreservesBackwardsCompatibility() {
        val withoutFollowUps = InspectionResultParser().parse(document)
        assertEquals(emptyList<Any>(), withoutFollowUps.followUps)

        val withFollowUp = document + """

            follow_ups:
              - follow_up_id: fu-1
                kind: action
                title: ""
                description: Unterlagen nachreichen
                finding_id: f
                status: completed
                responsible_person: Prüferin
                due_date: "2026-12-20"
                evidence: Eingang dokumentiert
                created_at: created
                updated_at: updated
                created_by: ""
        """.trimIndent()
        val followUp = InspectionResultParser().parse(withFollowUp).followUps.single()
        assertEquals("fu-1", followUp.followUpId)
        assertEquals("", followUp.title)
        assertEquals("f", followUp.findingId)
    }

    @Test
    fun rejectsInvalidDuplicateAndUnknownFollowUpValues() {
        val template = document + """

            follow_ups:
              - follow_up_id: fu-1
                kind: action
                title: title
                description: ""
                status: open
                due_date: "2026-12-20"
                evidence: ""
                created_at: created
                updated_at: updated
                created_by: ""
        """.trimIndent()
        val duplicate = template + "\n" + """
            - follow_up_id: fu-1
              kind: action
              title: other
              description: ""
              status: open
              created_at: created
              updated_at: updated
              created_by: ""
        """.trimIndent().prependIndent("  ")
        val invalidDocuments = listOf(
            template.replace("kind: action", "kind: invalid"),
            template.replace("status: open", "status: invalid"),
            template.replace("2026-12-20", "20.12.2026"),
            template.replace("status: open", "status: completed"),
            template.replace(
                "due_date: \"2026-12-20\"",
                "due_date: \"2026-12-20\"\n    question_id: q\n    finding_id: f"
            ),
            template.replace("created_at: created", "unexpected: value\n    created_at: created"),
            template.replace("title: title", "title: title\n    finding_id: missing"),
            duplicate
        )
        invalidDocuments.forEach { invalid ->
            assertThrows(PackageImportException::class.java) {
                InspectionResultParser().parse(invalid)
            }
        }
    }
}
