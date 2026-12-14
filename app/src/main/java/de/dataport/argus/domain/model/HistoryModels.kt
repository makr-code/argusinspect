package de.dataport.argus.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class InspectionSectionContext(
    val history: HistoricalSectionContext? = null,
    val preAssignment: SectionPreAssignment? = null
)

@Serializable
data class HistoricalSectionContext(
    val sectionId: String,
    val generatedAt: String,
    val sourceInspections: List<HistoricalSourceInspection> = emptyList(),
    val priorFindings: List<PriorFinding> = emptyList(),
    val priorMeasures: List<PriorMeasure> = emptyList()
)

@Serializable
data class HistoricalSourceInspection(
    val inspectionId: String,
    val inspectionDate: String,
    val inspectionType: String
)

@Serializable
data class PriorFinding(
    val sourceInspectionId: String,
    val relatedItemId: String,
    val sourceResultReference: String,
    val findingSummary: String,
    val operatorStatementSummary: String = "",
    val historicalOnly: Boolean = true,
    val statusAtLastInspection: String = ""
)

@Serializable
data class PriorMeasure(
    val measureId: String,
    val sourceInspectionId: String,
    val relatedItemId: String,
    val title: String,
    val statusAtExport: String,
    val dueDate: String = "",
    val responsibleParty: String = ""
)

@Serializable
data class SectionPreAssignment(
    val sectionId: String,
    val inspectionId: String,
    val createdAt: String,
    val instructions: List<PreAssignmentInstruction> = emptyList()
)

@Serializable
data class PreAssignmentInstruction(
    val priority: String,
    val relatedItemId: String,
    val title: String,
    val instruction: String,
    val sourceInspectionId: String = "",
    val sourceMeasureId: String = "",
    val expectedEvidence: List<String> = emptyList(),
    val note: String = ""
)
