package de.dataport.argus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MeasureModelsTest {
    @Test
    fun resolvesMeasureHistoryWithoutChangingHistoricalStatus() {
        val model = ChecklistPackage(
            packageId = "package",
            packageVersion = "1",
            title = "Titel",
            facilityId = "facility",
            facilityName = "Anlage",
            location = "Ort",
            permitNumber = "123",
            checklistId = "checklist",
            checklistVersion = "1",
            sections = emptyList(),
            schemas = emptyMap(),
            sectionContexts = mapOf(
                "A" to InspectionSectionContext(
                    history = HistoricalSectionContext(
                        sectionId = "A",
                        generatedAt = "2026-12-14T12:00:00+01:00",
                        priorMeasures = listOf(
                            PriorMeasure(
                                "MEASURE_1",
                                "INSPECTION_1",
                                "q1",
                                "Nachweis nachreichen",
                                "open"
                            )
                        )
                    )
                )
            ),
            measureUpdates = listOf(
                MeasureUpdate(
                    "UPDATE_1",
                    "MEASURE_1",
                    "INSPECTION_2",
                    MeasureUpdateType.VERIFIED_CLOSED,
                    "2026-12-14T13:00:00+01:00",
                    "q1",
                    "package://media/evidence.png"
                )
            ),
            presentation = defaultPresentationDefinition(),
            databaseContract = "{}",
            mediaContract = "{}"
        )

        val resolved = model.resolvedMeasureStates("A").single()

        assertEquals("open", model.sectionContexts.getValue("A")
            .history!!.priorMeasures.single().statusAtExport)
        assertEquals("erledigt", resolved.effectiveStatus)
    }
}
