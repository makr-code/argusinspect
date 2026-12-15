package de.dataport.argus.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.ColumnInfo

@Entity(primaryKeys = ["packageId", "packageVersion"])
data class ChecklistPackageEntity(
    val packageId: String,
    val packageVersion: String,
    val title: String,
    val importedAt: String,
    val packageJson: String,
    @ColumnInfo(defaultValue = "''") val archivePath: String = "",
    @ColumnInfo(defaultValue = "''") val archiveSha256: String = ""
)

@Entity(primaryKeys = ["packageId", "packageVersion", "metadataKey"])
data class PackageMetadataEntity(
    val packageId: String,
    val packageVersion: String,
    val metadataKey: String,
    val metadataValue: String
)

@Entity(primaryKeys = ["packageId", "packageVersion", "questionId", "fieldId"])
data class ChecklistPackageAnswerEntity(
    val packageId: String,
    val packageVersion: String,
    val questionId: String,
    val fieldId: String,
    val valueJson: String
)

@Entity(primaryKeys = ["checklistId", "checklistVersion", "packageId", "packageVersion"])
data class ChecklistDefinitionEntity(
    val checklistId: String,
    val checklistVersion: String,
    val packageId: String,
    val packageVersion: String,
    val definitionJson: String
)

@Entity
data class InspectionEntity(
    @PrimaryKey val inspectionId: String,
    val packageId: String,
    val packageVersion: String,
    val checklistId: String,
    val checklistVersion: String,
    val facilityId: String,
    val status: String,
    val startedAt: String,
    val completedAt: String?,
    val createdBy: String,
    val deviceId: String,
    val appVersion: String,
    val syncStatus: String,
    val lastModifiedAt: String,
    val fileNumber: String = "",
    val reason: String = "",
    val organisation: String = "",
    val operatingState: String = "",
    val operatorRepresentative: String = "",
    val responsiblePerson: String = "",
    @ColumnInfo(defaultValue = "''") val overallAssessment: String = "",
    @ColumnInfo(defaultValue = "''") val requiredFollowUp: String = ""
)

object SyncOutboxStatus {
    const val QUEUED = "queued"
    const val RUNNING = "running"
    const val RETRY_WAIT = "retry_wait"
    const val NOT_CONFIGURED = "not_configured"
    const val ACCEPTED = "accepted"
    const val CONFLICT = "conflict"
    const val REJECTED = "rejected"

    val outstanding = listOf(QUEUED, RUNNING, RETRY_WAIT, NOT_CONFIGURED)
}

@Entity(
    indices = [
        Index(value = ["inspectionId"], unique = true)
    ]
)
data class SyncOutboxEntity(
    @PrimaryKey val operationId: String,
    val inspectionId: String,
    val status: String,
    val attemptCount: Int,
    val nextAttemptAt: String?,
    val createdAt: String,
    val updatedAt: String,
    val lastResultCode: String?
)

@Entity(indices = [Index(value = ["inspectionId", "questionId", "fieldId"], unique = true)])
data class InspectionResponseEntity(
    @PrimaryKey val responseId: String,
    val inspectionId: String,
    val sectionId: String,
    val groupId: String,
    val questionId: String,
    val fieldId: String,
    val valueJson: String,
    val createdAt: String,
    val updatedAt: String
)

@Entity(
    primaryKeys = ["inspectionId", "questionId", "fieldId"],
    indices = [Index(value = ["inspectionId"])]
)
data class AnswerDraftEntity(
    val inspectionId: String,
    val questionId: String,
    val fieldId: String,
    val sectionId: String,
    val valueJson: String,
    val revision: Long,
    val updatedAt: String
)

@Entity
data class DynamicFindingEntity(
    @PrimaryKey val findingId: String,
    val inspectionId: String,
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
    @ColumnInfo(defaultValue = "''") val updatedAt: String = createdAt
)

@Entity
data class MediaAttachmentEntity(
    @PrimaryKey val mediaId: String,
    val inspectionId: String,
    val questionId: String?,
    val findingId: String?,
    val mediaType: String,
    val fileName: String,
    val localPath: String,
    val storageReference: String?,
    val capturedAt: String,
    val capturedBy: String,
    val deviceId: String,
    val checksum: String?,
    val syncStatus: String
)

@Entity(
    indices = [
        Index(value = ["localPath"], unique = true),
        Index(value = ["inspectionId"])
    ]
)
data class PendingMediaEntity(
    @PrimaryKey val pendingId: String,
    val inspectionId: String,
    val localPath: String,
    val fileName: String,
    val mediaType: String,
    val extension: String,
    val questionId: String?,
    val findingId: String?,
    val capturedAt: String,
    val capturedBy: String,
    val deviceId: String,
    val failureReason: String?,
    val status: String
)

@Entity(indices = [Index(value = ["inspectionId"])])
data class FollowUpItemEntity(
    @PrimaryKey val followUpId: String,
    val inspectionId: String,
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

@Entity(primaryKeys = ["inspectionId", "sectionId"])
data class SectionProgressEntity(
    val inspectionId: String,
    val sectionId: String,
    val status: String
)
