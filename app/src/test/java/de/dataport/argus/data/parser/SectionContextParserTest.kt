package de.dataport.argus.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SectionContextParserTest {
    private val parser = SectionContextParser()

    @Test
    fun omittedHistoricalReferenceUsesEmptyValues() {
        val context = parser.parse(
            "B",
            null,
            """
            schema_version: "1.0"
            pre_assignment:
              section_id: B
              inspection_id: CURRENT
              created_at: "2026-12-14"
              instructions:
                - priority: high
                  related_item_id: q1
                  title: Check
                  instruction: Inspect
            """.trimIndent()
        )

        val instruction = context.preAssignment!!.instructions.single()
        assertEquals("", instruction.sourceInspectionId)
        assertEquals("", instruction.sourceMeasureId)
    }

    @Test
    fun parsesHistoricalFindingsMeasuresAndPreAssignment() {
        val context = parser.parse(
            "B",
            """
            schema_version: "1.0"
            history:
              section_id: B
              generated_at: "2026-12-14T12:58:13+01:00"
              source_inspections:
                - inspection_id: ARGUS_INS_2025_0011
                  inspection_date: "2025-06-18"
                  inspection_type: Routinekontrolle
              prior_findings:
                - source_inspection_id: ARGUS_INS_2025_0011
                  related_item_id: b03_registerauszug
                  source_result_reference: old/results.yaml#b03_registerauszug
                  finding_summary: Nachweis fehlte.
                  historical_only: true
                  status_at_last_inspection: open
              prior_measures:
                - measure_id: MEAS_1
                  source_inspection_id: ARGUS_INS_2025_0011
                  related_item_id: b03_registerauszug
                  title: Nachweis nachreichen
                  status_at_export: open
            """.trimIndent(),
            """
            schema_version: "1.0"
            pre_assignment:
              section_id: B
              inspection_id: ARGUS_INS_2026_0042
              created_at: "2026-12-14T12:58:13+01:00"
              instructions:
                - priority: high
                  related_item_id: b03_registerauszug
                  title: Nachkontrolle
                  instruction: Aktuellen Auszug prüfen.
                  historical_reference:
                    source_inspection_id: ARGUS_INS_2025_0011
                    source_measure_id: MEAS_1
                  expected_evidence: [Registerauszug]
            """.trimIndent()
        )

        assertEquals("ARGUS_INS_2025_0011", context.history?.priorFindings?.single()?.sourceInspectionId)
        assertEquals("Aktuellen Auszug prüfen.", context.preAssignment?.instructions?.single()?.instruction)
    }

    @Test
    fun rejectsCurrentFactsAndWrongSections() {
        val history = """
            schema_version: "1.0"
            history:
              section_id: B
              generated_at: "2026-12-14T12:58:13+01:00"
              prior_findings:
                - source_inspection_id: OLD
                  related_item_id: q1
                  source_result_reference: old/results.yaml#q1
                  finding_summary: Tatsache
                  historical_only: false
        """.trimIndent()
        assertThrows(PackageImportException::class.java) {
            parser.parse("B", history, null)
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse("A", history.replace("historical_only: false", "historical_only: true"), null)
        }
    }
}
