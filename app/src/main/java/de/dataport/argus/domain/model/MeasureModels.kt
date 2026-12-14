package de.dataport.argus.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class MeasureUpdateType {
    VERIFIED_OPEN,
    VERIFIED_CLOSED,
    CONTINUED,
    REOPENED
}

@Serializable
data class MeasureUpdate(
    val updateId: String,
    val measureId: String,
    val inspectionId: String,
    val updateType: MeasureUpdateType,
    val updatedAt: String,
    val relatedItemId: String,
    val evidenceReference: String = "",
    val note: String = ""
)

data class ResolvedMeasureState(
    val measure: PriorMeasure,
    val update: MeasureUpdate?,
    val effectiveStatus: String
)

fun ChecklistPackage.resolvedMeasureStates(sectionId: String): List<ResolvedMeasureState> {
    val measures = sectionContexts[sectionId]?.history?.priorMeasures.orEmpty()
    val updates = measureUpdates.associateBy { it.measureId }
    return measures.map { measure ->
        val update = updates[measure.measureId]
        val status = when (update?.updateType) {
            MeasureUpdateType.VERIFIED_CLOSED -> "erledigt"
            MeasureUpdateType.VERIFIED_OPEN -> "weiter offen"
            MeasureUpdateType.CONTINUED -> "fortgeführt"
            MeasureUpdateType.REOPENED -> "wieder offen"
            null -> measure.statusAtExport
        }
        ResolvedMeasureState(measure, update, status)
    }
}
