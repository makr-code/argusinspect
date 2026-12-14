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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveInspection(value: InspectionEntity)

    @Query("SELECT * FROM InspectionResponseEntity WHERE inspectionId = :id")
    fun responses(id: String): Flow<List<InspectionResponseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveResponse(value: InspectionResponseEntity)

    @Query("SELECT * FROM DynamicFindingEntity WHERE inspectionId = :id ORDER BY createdAt")
    fun findings(id: String): Flow<List<DynamicFindingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFinding(value: DynamicFindingEntity)

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id")
    fun media(id: String): Flow<List<MediaAttachmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMedia(value: MediaAttachmentEntity)

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id ORDER BY capturedAt")
    fun mediaForInspection(id: String): Flow<List<MediaAttachmentEntity>>

    @Query("SELECT * FROM SectionProgressEntity WHERE inspectionId = :id")
    fun progress(id: String): Flow<List<SectionProgressEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProgress(value: SectionProgressEntity)
}
