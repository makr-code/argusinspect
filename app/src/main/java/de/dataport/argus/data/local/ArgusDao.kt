package de.dataport.argus.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.InspectionValidation
import de.dataport.argus.domain.model.Question
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

data class CompletionReview(
    val inspection: InspectionEntity,
    val packageJson: String,
    val responses: List<InspectionResponseEntity>,
    val media: List<MediaAttachmentEntity>,
    val findings: List<DynamicFindingEntity>,
    val progress: List<SectionProgressEntity>,
    val assessment: String,
    val followUp: String,
    val warnings: List<String>
)

@Dao
interface ArgusDao {
    @Query("""SELECT * FROM ChecklistPackageEntity
        WHERE archivePath != '' AND archiveSha256 != ''
        ORDER BY importedAt DESC""")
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

    @Query("""UPDATE ChecklistPackageEntity
        SET title = :title, importedAt = :importedAt, packageJson = :packageJson,
            archivePath = :archivePath, archiveSha256 = :archiveSha256
        WHERE packageId = :packageId AND packageVersion = :packageVersion
        AND archivePath = '' AND archiveSha256 = ''""")
    suspend fun attachV2PackageArchive(
        packageId: String,
        packageVersion: String,
        title: String,
        importedAt: String,
        packageJson: String,
        archivePath: String,
        archiveSha256: String
    ): Int

    @Update
    suspend fun updateDefinition(value: ChecklistDefinitionEntity): Int

    @Query("DELETE FROM PackageMetadataEntity WHERE packageId = :packageId AND packageVersion = :packageVersion")
    suspend fun deletePackageMetadata(packageId: String, packageVersion: String)

    @Query("DELETE FROM ChecklistPackageAnswerEntity WHERE packageId = :packageId AND packageVersion = :packageVersion")
    suspend fun deletePackageAnswers(packageId: String, packageVersion: String)

    @Transaction
    suspend fun attachV2Package(
        value: ChecklistPackageEntity,
        definition: ChecklistDefinitionEntity,
        metadata: List<PackageMetadataEntity>,
        answers: List<ChecklistPackageAnswerEntity>
    ) {
        check(
            attachV2PackageArchive(
                value.packageId,
                value.packageVersion,
                value.title,
                value.importedAt,
                value.packageJson,
                value.archivePath,
                value.archiveSha256
            ) == 1
        ) { "Das vorhandene Paket wurde bereits mit einem Original-ZIP verknüpft." }
        check(updateDefinition(definition) == 1) { "Die Paketdefinition wurde nicht gefunden." }
        deletePackageMetadata(value.packageId, value.packageVersion)
        deletePackageAnswers(value.packageId, value.packageVersion)
        insertPackageMetadata(metadata)
        insertPackageAnswers(answers)
    }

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

    @Query("SELECT * FROM InspectionResponseEntity WHERE inspectionId = :id ORDER BY questionId, fieldId")
    suspend fun getResponses(id: String): List<InspectionResponseEntity>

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
        val existing = getFinding(value.findingId)
        check(existing == null || existing.inspectionId == value.inspectionId) {
            "Die Feststellung gehört nicht zu dieser Kontrolle."
        }
        check(markInspectionModified(value.inspectionId, value.createdAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        if (existing == null) {
            insertFinding(value)
        } else {
            check(updateFinding(value) == 1) { "Die Feststellung wurde nicht gefunden." }
        }
    }

    @Transaction
    suspend fun confirmInspectionSection(
        value: SectionProgressEntity, modifiedAt: String, expectedWarnings: List<String>
    ) {
        require(value.status in setOf("bearbeitet", "unvollstaendig"))
        val inspection = getInspection(value.inspectionId) ?: error("Die Kontrolle wurde nicht gefunden.")
        val pkg = getPackage(inspection.packageId, inspection.packageVersion)
            ?: error("Das Checklistenpaket wurde nicht gefunden.")
        val checklist = Json.decodeFromString<ChecklistPackage>(pkg.packageJson)
        val section = checklist.sections.firstOrNull { it.id == value.sectionId }
            ?: error("Der Abschnitt wurde nicht gefunden.")
        val warnings = sectionWarnings(section.questions, getResponses(value.inspectionId), getMedia(value.inspectionId), checklist)
        check(warnings == expectedWarnings && (value.status == "unvollstaendig" || warnings.isEmpty())) {
            "Der Abschnitt hat sich geändert. Bitte den Abschnitt erneut prüfen.\n" + warnings.joinToString("\n")
        }
        check(markInspectionModified(value.inspectionId, modifiedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        saveProgress(value)
    }

    @Query("UPDATE InspectionEntity SET status = 'completed', completedAt = :completedAt, lastModifiedAt = :completedAt, overallAssessment = :assessment, requiredFollowUp = :followUp, syncStatus = 'sync_pending' WHERE inspectionId = :id AND status != 'completed'")
    suspend fun updateCompletedInspection(id: String, assessment: String, followUp: String, completedAt: String): Int

    @Query("""UPDATE InspectionEntity SET overallAssessment = :assessment, requiredFollowUp = :followUp,
        status = 'in_progress', syncStatus = 'sync_pending', lastModifiedAt = :modifiedAt
        WHERE inspectionId = :id AND status != 'completed'
        AND overallAssessment = :expectedAssessment AND requiredFollowUp = :expectedFollowUp""")
    suspend fun updateSummaryDraft(
        id: String, assessment: String, followUp: String, expectedAssessment: String,
        expectedFollowUp: String, modifiedAt: String
    ): Int

    @Transaction
    suspend fun saveSummaryDraft(
        id: String, assessment: String, followUp: String, expectedAssessment: String,
        expectedFollowUp: String, modifiedAt: String
    ) {
        check(updateSummaryDraft(id, assessment, followUp, expectedAssessment, expectedFollowUp, modifiedAt) == 1) {
            "Der Entwurf wurde geändert oder die Kontrolle abgeschlossen. Bitte die Kontrolle erneut öffnen."
        }
    }

    @Transaction
    suspend fun reviewCompletion(id: String, assessment: String, followUp: String): CompletionReview {
        val inspection = getInspection(id) ?: error("Die Kontrolle wurde nicht gefunden.")
        check(inspection.status != "completed") { "Die Kontrolle wurde bereits abgeschlossen." }
        check(inspection.overallAssessment == assessment && inspection.requiredFollowUp == followUp) {
            "Der Entwurf wurde geändert. Bitte die Kontrolle erneut öffnen."
        }
        val pkg = getPackage(inspection.packageId, inspection.packageVersion)
            ?: error("Das Checklistenpaket wurde nicht gefunden.")
        val checklist = Json.decodeFromString<ChecklistPackage>(pkg.packageJson)
        val responses = getResponses(id)
        val media = getMedia(id)
        val findings = getFindings(id)
        val progress = getProgress(id)
        val warnings = checklist.sections.flatMap { section ->
            val sectionWarnings = sectionWarnings(section.questions, responses, media, checklist)
            val status = progress.firstOrNull { it.sectionId == section.id }?.status
            sectionWarnings + if (status != "bearbeitet") {
                listOf("${section.title}: Abschnitt ist nicht als bearbeitet bestätigt.")
            } else emptyList()
        } + findings.flatMap { finding ->
            InspectionValidation.findingWarnings(
                finding.category, finding.assessment, finding.evidence, finding.operatorStatement,
                media.any { it.findingId == finding.findingId }
            )
        }
        return CompletionReview(inspection, pkg.packageJson, responses, media, findings, progress, assessment, followUp, warnings)
    }

    @Transaction
    suspend fun completeInspection(
        id: String, assessment: String, followUp: String, completedAt: String, review: CompletionReview
    ) {
        require(assessment.isNotBlank()) { "Bitte eine Gesamtbewertung auswählen." }
        check(review.inspection.inspectionId == id && reviewCompletion(id, assessment, followUp) == review) {
            "Die Kontrolle wurde seit der Bestätigung geändert. Bitte den Abschluss erneut prüfen."
        }
        check(updateCompletedInspection(id, assessment, followUp, completedAt) == 1) {
            "Die Kontrolle wurde bereits abgeschlossen oder nicht gefunden."
        }
    }

    @Query("SELECT * FROM DynamicFindingEntity WHERE inspectionId = :id ORDER BY createdAt")
    fun findings(id: String): Flow<List<DynamicFindingEntity>>

    @Query("SELECT * FROM DynamicFindingEntity WHERE inspectionId = :id ORDER BY findingId")
    suspend fun getFindings(id: String): List<DynamicFindingEntity>

    @Query("SELECT * FROM DynamicFindingEntity WHERE findingId = :id")
    suspend fun getFinding(id: String): DynamicFindingEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFinding(value: DynamicFindingEntity)

    @Update
    suspend fun updateFinding(value: DynamicFindingEntity): Int

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id")
    fun media(id: String): Flow<List<MediaAttachmentEntity>>

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id ORDER BY mediaId")
    suspend fun getMedia(id: String): List<MediaAttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMedia(value: MediaAttachmentEntity)

    @Transaction
    suspend fun saveInspectionMedia(value: MediaAttachmentEntity) {
        validateMediaTarget(value.inspectionId, value.questionId, value.findingId)
        check(markInspectionModified(value.inspectionId, value.capturedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        saveMedia(value)
    }

    @Transaction
    suspend fun validateMediaTarget(id: String, questionId: String?, findingId: String?): InspectionEntity {
        val inspection = getInspection(id) ?: error("Die Kontrolle wurde nicht gefunden.")
        check(inspection.status != "completed") { "Abgeschlossene Kontrollen können nicht bearbeitet werden." }
        require((questionId != null) xor (findingId != null)) { "Ein eindeutiges Medienziel ist erforderlich." }
        if (findingId != null) {
            check(getFinding(findingId)?.inspectionId == id) { "Die Feststellung gehört nicht zu dieser Kontrolle." }
        }
        if (questionId != null) {
            val pkg = getPackage(inspection.packageId, inspection.packageVersion)
                ?: error("Das Checklistenpaket wurde nicht gefunden.")
            val checklist = Json.decodeFromString<ChecklistPackage>(pkg.packageJson)
            check(checklist.sections.any { section -> section.questions.any { it.id == questionId } }) {
                "Der Prüfpunkt gehört nicht zu dieser Kontrolle."
            }
        }
        return inspection
    }

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id ORDER BY capturedAt")
    fun mediaForInspection(id: String): Flow<List<MediaAttachmentEntity>>

    @Query("SELECT * FROM SectionProgressEntity WHERE inspectionId = :id")
    fun progress(id: String): Flow<List<SectionProgressEntity>>

    @Query("SELECT * FROM SectionProgressEntity WHERE inspectionId = :id ORDER BY sectionId")
    suspend fun getProgress(id: String): List<SectionProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProgress(value: SectionProgressEntity)
}

private fun sectionWarnings(
    questions: List<Question>,
    responses: List<InspectionResponseEntity>,
    media: List<MediaAttachmentEntity>,
    checklist: ChecklistPackage
): List<String> = InspectionValidation.persistedSectionWarnings(
    questions,
    responses.groupBy { it.questionId }.mapValues { (_, fields) ->
        fields.associate { it.fieldId to it.valueJson }
    },
    media.mapNotNull { it.questionId }.toSet(),
    checklist.schemas
)
