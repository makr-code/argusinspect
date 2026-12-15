package de.dataport.argus.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class InspectionResults(
    val schemaVersion: String,
    val inspection: CompletedInspection,
    val responses: List<InspectionResultResponse> = emptyList(),
    val findings: List<InspectionResultFinding> = emptyList(),
    val sectionProgress: List<InspectionResultProgress> = emptyList(),
    val media: List<InspectionResultMedia> = emptyList(),
    val followUps: List<InspectionResultFollowUp> = emptyList()
)

@Serializable
data class CompletedInspection(
    val inspectionId: String,
    val packageId: String,
    val packageVersion: String,
    val facilityId: String,
    val status: String,
    val startedAt: String,
    val completedAt: String,
    val createdBy: String,
    val deviceId: String,
    val appVersion: String,
    val fileNumber: String = "",
    val reason: String = "",
    val organisation: String = "",
    val operatingState: String = "",
    val operatorRepresentative: String = "",
    val responsiblePerson: String = "",
    val overallAssessment: String = "",
    val requiredFollowUp: String = ""
)

@Serializable
data class InspectionResultResponse(
    val sectionId: String,
    val groupId: String,
    val questionId: String,
    val fieldId: String,
    val valueJson: String,
    val createdAt: String,
    val updatedAt: String
)

@Serializable
data class InspectionResultFinding(
    val findingId: String,
    val sectionId: String?,
    val category: String,
    val locationJson: String,
    val findingText: String,
    val operatorStatement: String,
    val evidence: String,
    val assessment: String,
    val actionRequiredJson: String,
    val responsiblePerson: String,
    val dueDate: String,
    val createdAt: String,
    val createdBy: String,
    val updatedAt: String = createdAt
)

@Serializable
data class InspectionResultProgress(
    val sectionId: String,
    val status: String
)

@Serializable
data class InspectionResultMedia(
    val mediaId: String,
    val questionId: String?,
    val findingId: String?,
    val mediaType: String,
    val fileName: String,
    val archivePath: String,
    val capturedAt: String,
    val capturedBy: String,
    val deviceId: String,
    val checksum: String,
    val storageReference: String = ""
)

@Serializable
data class InspectionResultFollowUp(
    val followUpId: String,
    val kind: String,
    val title: String,
    val description: String,
    val questionId: String?,
    val findingId: String?,
    val status: String,
    val responsiblePerson: String,
    val dueDate: String,
    val evidence: String,
    val createdAt: String,
    val updatedAt: String,
    val createdBy: String
)
