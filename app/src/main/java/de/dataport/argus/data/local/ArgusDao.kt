package de.dataport.argus.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ArgusDao {
    @Query("SELECT * FROM ChecklistPackageEntity ORDER BY importedAt DESC")
    fun packages(): Flow<List<ChecklistPackageEntity>>

    @Query("SELECT * FROM ChecklistPackageEntity WHERE packageId = :id AND packageVersion = :version")
    suspend fun getPackage(id: String, version: String): ChecklistPackageEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPackage(value: ChecklistPackageEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDefinition(value: ChecklistDefinitionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPackageMetadata(values: List<PackageMetadataEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPackageAnswers(values: List<ChecklistPackageAnswerEntity>)

    @Transaction
    suspend fun insertPackageAndDefinition(
        value: ChecklistPackageEntity,
        definition: ChecklistDefinitionEntity,
        metadata: List<PackageMetadataEntity>,
        answers: List<ChecklistPackageAnswerEntity>
    ) {
        insertPackage(value)
        insertDefinition(definition)
        insertPackageMetadata(metadata)
        insertPackageAnswers(answers)
    }

    @Query("SELECT * FROM InspectionEntity ORDER BY lastModifiedAt DESC")
    fun inspections(): Flow<List<InspectionEntity>>

    @Query("SELECT * FROM InspectionEntity WHERE inspectionId = :id")
    fun inspection(id: String): Flow<InspectionEntity?>

    @Query("SELECT * FROM InspectionEntity WHERE inspectionId = :id")
    suspend fun getInspection(id: String): InspectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveInspection(value: InspectionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertInspection(value: InspectionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertResponses(values: List<InspectionResponseEntity>)

    @Transaction
    suspend fun startInspection(value: InspectionEntity, responses: List<InspectionResponseEntity>) {
        insertInspection(value)
        insertResponses(responses)
    }

    @Query("SELECT * FROM InspectionResponseEntity WHERE inspectionId = :id")
    fun responses(id: String): Flow<List<InspectionResponseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveResponse(value: InspectionResponseEntity)

    @Query("SELECT * FROM InspectionResponseEntity WHERE inspectionId = :inspectionId AND questionId = :questionId AND fieldId = :fieldId")
    suspend fun getResponse(inspectionId: String, questionId: String, fieldId: String): InspectionResponseEntity?

    @Query("UPDATE InspectionEntity SET status = 'in_progress', syncStatus = 'sync_pending', lastModifiedAt = :modifiedAt WHERE inspectionId = :id AND status != 'completed'")
    suspend fun markInspectionModified(id: String, modifiedAt: String): Int

    @Transaction
    suspend fun saveAnswer(value: InspectionResponseEntity) {
        check(markInspectionModified(value.inspectionId, value.updatedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        val previous = getResponse(value.inspectionId, value.questionId, value.fieldId)
        saveResponse(value.copy(
            responseId = previous?.responseId ?: value.responseId,
            createdAt = previous?.createdAt ?: value.createdAt
        ))
        saveProgress(SectionProgressEntity(value.inspectionId, value.sectionId, "in_bearbeitung"))
    }

    @Transaction
    suspend fun saveInspectionFinding(value: DynamicFindingEntity) {
        check(markInspectionModified(value.inspectionId, value.createdAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        saveFinding(value)
    }

    @Transaction
    suspend fun confirmInspectionSection(value: SectionProgressEntity, modifiedAt: String) {
        check(markInspectionModified(value.inspectionId, modifiedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        saveProgress(value)
    }

    @Query("UPDATE InspectionEntity SET status = 'completed', completedAt = :completedAt, lastModifiedAt = :completedAt, overallAssessment = :assessment, requiredFollowUp = :followUp, syncStatus = 'sync_pending' WHERE inspectionId = :id AND status != 'completed'")
    suspend fun completeInspection(id: String, assessment: String, followUp: String, completedAt: String): Int

    @Query("SELECT * FROM DynamicFindingEntity WHERE inspectionId = :id ORDER BY createdAt")
    fun findings(id: String): Flow<List<DynamicFindingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFinding(value: DynamicFindingEntity)

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id")
    fun media(id: String): Flow<List<MediaAttachmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMedia(value: MediaAttachmentEntity)

    @Transaction
    suspend fun saveInspectionMedia(value: MediaAttachmentEntity) {
        check(markInspectionModified(value.inspectionId, value.capturedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        saveMedia(value)
    }

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id ORDER BY capturedAt")
    fun mediaForInspection(id: String): Flow<List<MediaAttachmentEntity>>

    @Query("SELECT * FROM SectionProgressEntity WHERE inspectionId = :id")
    fun progress(id: String): Flow<List<SectionProgressEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProgress(value: SectionProgressEntity)
}
