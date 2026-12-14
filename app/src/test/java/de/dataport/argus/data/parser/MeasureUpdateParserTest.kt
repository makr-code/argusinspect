package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.MeasureUpdateType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MeasureUpdateParserTest {
    private val parser = MeasureUpdateParser()

    @Test
    fun parsesTypedMeasureEvents() {
        val updates = parser.parse(
            """
            schema_version: "1.0"
            measure_updates:
              - measure_update_id: UPDATE_1
                measure_id: MEASURE_1
                inspection_id: INSPECTION_2
                update_type: VERIFIED_CLOSED
                updated_at: "2026-12-14T10:20:00+01:00"
                related_item_id: q1
                evidence_reference: package://media/evidence.png
                note: Nachweis geprüft.
            """.trimIndent()
        )

        assertEquals(MeasureUpdateType.VERIFIED_CLOSED, updates.single().updateType)
        assertEquals("MEASURE_1", updates.single().measureId)
    }

    @Test
    fun rejectsUnknownTypesInvalidTimestampsAndDuplicateIds() {
        val valid = """
            schema_version: "1.0"
            measure_updates:
              - measure_update_id: UPDATE_1
                measure_id: MEASURE_1
                inspection_id: INSPECTION_2
                update_type: CONTINUED
                updated_at: "2026-12-14T10:20:00+01:00"
                related_item_id: q1
        """.trimIndent()
        listOf(
            valid.replace("CONTINUED", "UNKNOWN"),
            valid.replace("2026-12-14T10:20:00+01:00", "gestern"),
            valid + "\n" + valid.lines().drop(2).joinToString("\n  ")
        ).forEach {
            assertThrows(PackageImportException::class.java) { parser.parse(it) }
        }
    }
}
