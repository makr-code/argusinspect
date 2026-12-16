package de.dataport.argus.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.FollowUpKind
import de.dataport.argus.domain.model.FollowUpStatus
import de.dataport.argus.domain.model.InspectionValidation
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.followUpTitle
import de.dataport.argus.domain.model.validateFollowUp
import de.dataport.argus.domain.model.validateFollowUpTransition
import java.time.Instant
import java.util.UUID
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
    val warnings: List<String>,
    val followUps: List<FollowUpItemEntity> = emptyList()
)

@Dao
interface ArgusDao {
    @Query("""SELECT * FROM ChecklistPackageEntity
        WHERE archivePath != '' AND archiveSha256 != ''
        ORDER BY importedAt DESC""")
    fun packages(): Flow<List<ChecklistPackageEntity>>

    @Query("SELECT * FROM ChecklistPackageEntity WHERE packageId = :id AND packageVersion = :version")
    suspend fun getPackage(id: String, version: String): ChecklistPackageEntity?

    @Query("SELECT * FROM ChecklistPackageEntity WHERE archiveSha256 = :sha256 LIMIT 1")
    suspend fun getPackageByArchiveSha256(sha256: String): ChecklistPackageEntity?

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

    @Query("""UPDATE InspectionEntity SET fileNumber = :fileNumber, reason = :reason,
        createdBy = :person, organisation = :organisation, operatingState = :operatingState,
        operatorRepresentative = :operatorRepresentative, responsiblePerson = :responsiblePerson,
        lastModifiedAt = :modifiedAt
        WHERE inspectionId = :id AND status != 'completed'
        AND lastModifiedAt = :expectedLastModifiedAt""")
    suspend fun updateInspectionMetadataRow(
        id: String,
        fileNumber: String,
        reason: String,
        person: String,
        organisation: String,
        operatingState: String,
        operatorRepresentative: String,
        responsiblePerson: String,
        expectedLastModifiedAt: String,
        modifiedAt: String
    ): Int

    @Transaction
    suspend fun updateInspectionMetadata(
        id: String,
        fileNumber: String,
        reason: String,
        person: String,
        organisation: String,
        operatingState: String,
        operatorRepresentative: String,
        responsiblePerson: String,
        expectedLastModifiedAt: String,
        modifiedAt: String
    ): Int {
        val updated = updateInspectionMetadataRow(
            id, fileNumber, reason, person, organisation, operatingState,
            operatorRepresentative, responsiblePerson, expectedLastModifiedAt, modifiedAt
        )
        if (updated == 1) return updated
        check(updated == 0) { "Mehr als eine Kontrolle wurde aktualisiert." }
        val current = getInspection(id)
        check(current != null) { "Die Kontrolle wurde nicht gefunden." }
        check(current.status != "completed") {
            "Die Kontrolldaten einer abgeschlossenen Kontrolle können nicht bearbeitet werden."
        }
        error("Die Kontrolldaten sind veraltet. Bitte die Kontrolle erneut öffnen und die Eingabe wiederholen.")
    }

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

    @Query("SELECT * FROM AnswerDraftEntity WHERE inspectionId = :id ORDER BY questionId, fieldId")
    fun answerDrafts(id: String): Flow<List<AnswerDraftEntity>>

    @Query("SELECT * FROM AnswerDraftEntity WHERE inspectionId = :id ORDER BY questionId, fieldId")
    suspend fun getAnswerDrafts(id: String): List<AnswerDraftEntity>

    @Query("""SELECT * FROM AnswerDraftEntity
        WHERE inspectionId = :inspectionId AND questionId = :questionId AND fieldId = :fieldId""")
    suspend fun getAnswerDraft(
        inspectionId: String, questionId: String, fieldId: String
    ): AnswerDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnswerDraft(value: AnswerDraftEntity)

    @Query("""DELETE FROM AnswerDraftEntity
        WHERE inspectionId = :inspectionId AND questionId = :questionId AND fieldId = :fieldId
        AND revision = :revision""")
    suspend fun deleteAnswerDraft(
        inspectionId: String, questionId: String, fieldId: String, revision: Long
    ): Int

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
    suspend fun saveAnswerDraft(value: AnswerDraftEntity) {
        require(isWellFormedJson(value.valueJson)) {
            "Der Antwortwert ist kein gültiges JSON."
        }
        validateAnswerTarget(
            value.inspectionId, value.sectionId, value.questionId
        )
        val existing = getAnswerDraft(value.inspectionId, value.questionId, value.fieldId)
        if (existing != null) {
            check(value.revision >= existing.revision) {
                "Der Antwortentwurf ist veraltet. Bitte die Antwort erneut öffnen."
            }
            check(
                value.revision != existing.revision ||
                    (value.valueJson == existing.valueJson && value.sectionId == existing.sectionId)
            ) {
                "Der Antwortentwurf wurde mit derselben Revision bereits anders gespeichert."
            }
        }
        check(markInspectionModified(value.inspectionId, value.updatedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        upsertAnswerDraft(value)
    }

    @Transaction
    suspend fun commitAnswerDraft(value: AnswerDraftEntity, response: InspectionResponseEntity) {
        val persisted = getAnswerDraft(value.inspectionId, value.questionId, value.fieldId)
        check(persisted == value) {
            "Der Antwortentwurf wurde geändert. Bitte die Antwort erneut öffnen und speichern."
        }
        check(
            response.inspectionId == value.inspectionId &&
                response.sectionId == value.sectionId &&
                response.questionId == value.questionId &&
                response.fieldId == value.fieldId &&
                response.valueJson == value.valueJson
        ) { "Die zu speichernde Antwort stimmt nicht mit dem Antwortentwurf überein." }
        validateAnswerTarget(value.inspectionId, value.sectionId, value.questionId)
        saveAnswer(response)
        check(
            deleteAnswerDraft(
                value.inspectionId, value.questionId, value.fieldId, value.revision
            ) == 1
        ) { "Der Antwortentwurf wurde gleichzeitig geändert. Bitte die Antwort erneut speichern." }
    }

    @Transaction
    suspend fun validateAnswerTarget(
        inspectionId: String, sectionId: String, questionId: String
    ): InspectionEntity {
        val inspection = getInspection(inspectionId)
            ?: error("Die Kontrolle wurde nicht gefunden.")
        check(inspection.status != "completed") {
            "Abgeschlossene Kontrollen können nicht bearbeitet werden."
        }
        val pkg = getPackage(inspection.packageId, inspection.packageVersion)
            ?: error("Das Checklistenpaket wurde nicht gefunden.")
        val checklist = Json.decodeFromString<ChecklistPackage>(pkg.packageJson)
        check(checklist.sections.any { section ->
            section.id == sectionId && section.questions.any { it.id == questionId }
        }) {
            "Der Prüfpunkt und Abschnitt gehören nicht zur Kontrolle."
        }
        return inspection
    }

    @Transaction
    suspend fun saveInspectionFinding(value: DynamicFindingEntity) {
        require(value.category.isNotBlank()) { "Eine Kategorie ist erforderlich." }
        require(value.findingText.isNotBlank()) { "Eine Feststellung ist erforderlich." }
        require(value.updatedAt.isNotBlank()) { "Der Änderungszeitpunkt ist erforderlich." }
        val existing = getFinding(value.findingId)
        check(existing == null || existing.inspectionId == value.inspectionId) {
            "Die Feststellung gehört nicht zu dieser Kontrolle."
        }
        check(
            existing == null ||
                (existing.createdAt == value.createdAt && existing.createdBy == value.createdBy)
        ) { "Die Erstellungsdaten einer Feststellung können nicht geändert werden." }
        val inspection = getInspection(value.inspectionId)
            ?: error("Die Kontrolle wurde nicht gefunden.")
        check(inspection.status != "completed") {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        val pkg = getPackage(inspection.packageId, inspection.packageVersion)
            ?: error("Das Checklistenpaket wurde nicht gefunden.")
        val checklist = Json.decodeFromString<ChecklistPackage>(pkg.packageJson)
        if (value.sectionId == null) {
            require(existing != null && existing.sectionId == null) {
                "Ein Abschnitt ist für neue Feststellungen erforderlich."
            }
        } else {
            require(value.sectionId.isNotBlank() && checklist.sections.any { it.id == value.sectionId }) {
                "Der Abschnitt gehört nicht zur Kontrolle."
            }
        }
        check(markInspectionModified(value.inspectionId, value.updatedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        setOfNotNull(existing?.sectionId, value.sectionId).forEach { sectionId ->
            saveProgress(
                SectionProgressEntity(value.inspectionId, sectionId, "in_bearbeitung")
            )
        }
        if (existing == null) {
            insertFinding(value)
        } else {
            check(updateFinding(value) == 1) { "Die Feststellung wurde nicht gefunden." }
        }
    }

    @Transaction
    suspend fun deleteInspectionFinding(inspectionId: String, findingId: String) {
        val finding = getFinding(findingId) ?: error("Die Feststellung wurde nicht gefunden.")
        check(finding.inspectionId == inspectionId) {
            "Die Feststellung gehört nicht zu dieser Kontrolle."
        }
        val inspection = getInspection(inspectionId)
            ?: error("Die Kontrolle wurde nicht gefunden.")
        check(inspection.status != "completed") {
            "Abgeschlossene Kontrollen können nicht bearbeitet werden."
        }
        check(countMediaForFinding(findingId) == 0) {
            "Eine Feststellung mit verknüpften Aufnahmen kann nicht gelöscht werden."
        }
        check(countPendingMediaForFinding(findingId) == 0) {
            "Eine Feststellung mit nicht zugeordneten Aufnahmen kann nicht gelöscht werden."
        }
        check(countFollowUpsForFinding(findingId) == 0) {
            "Eine Feststellung mit verknüpften Nachbearbeitungen kann nicht gelöscht werden."
        }
        check(markInspectionModified(inspectionId, Instant.now().toString()) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        finding.sectionId?.let { sectionId ->
            saveProgress(SectionProgressEntity(inspectionId, sectionId, "in_bearbeitung"))
        }
        check(removeFinding(findingId) == 1) { "Die Feststellung wurde nicht gelöscht." }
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
        check(getAnswerDrafts(id).isEmpty()) {
            "Es gibt noch gespeicherte Antwortentwürfe. Bitte die Antworten erneut öffnen und speichern."
        }
        val pkg = getPackage(inspection.packageId, inspection.packageVersion)
            ?: error("Das Checklistenpaket wurde nicht gefunden.")
        val checklist = Json.decodeFromString<ChecklistPackage>(pkg.packageJson)
        val responses = getResponses(id)
        val media = getMedia(id)
        val findings = getFindings(id)
        val progress = getProgress(id)
        val followUps = getFollowUpItems(id)
        check(getPendingMediaForInspection(id).isEmpty()) {
            "Nicht zugeordnete Aufnahmen müssen vor dem Abschluss zugeordnet oder verworfen werden."
        }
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
        } + followUps.filter { FollowUpStatus.fromValue(it.status).isOutstanding }.map { item ->
            "Nachbearbeitung (${FollowUpKind.fromValue(item.kind).label}): ${followUpTitle(item.title, item.description)} ist offen."
        }
        return CompletionReview(
            inspection, pkg.packageJson, responses, media, findings, progress,
            assessment, followUp, warnings, followUps
        )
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
        enqueueCompletedInspectionSync(id, UUID.randomUUID().toString(), completedAt)
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSyncOutbox(value: SyncOutboxEntity): Long

    @Query("SELECT * FROM SyncOutboxEntity WHERE operationId = :operationId")
    suspend fun getSyncOutbox(operationId: String): SyncOutboxEntity?

    @Query("SELECT * FROM SyncOutboxEntity WHERE inspectionId = :inspectionId")
    suspend fun getSyncOutboxForInspection(inspectionId: String): SyncOutboxEntity?

    suspend fun getOutboxForInspection(inspectionId: String): SyncOutboxEntity? =
        getSyncOutboxForInspection(inspectionId)

    @Query("SELECT * FROM SyncOutboxEntity ORDER BY createdAt")
    fun syncOutbox(): Flow<List<SyncOutboxEntity>>

    @Query("SELECT * FROM SyncOutboxEntity ORDER BY createdAt")
    suspend fun listSyncOutbox(): List<SyncOutboxEntity>

    @Query(
        """SELECT * FROM SyncOutboxEntity
        WHERE status IN ('queued', 'running', 'retry_wait', 'not_configured')
        ORDER BY COALESCE(nextAttemptAt, createdAt), createdAt"""
    )
    suspend fun getOutstandingSyncOutbox(): List<SyncOutboxEntity>

    suspend fun getOutstandingOutbox(): List<SyncOutboxEntity> = getOutstandingSyncOutbox()

    @Query(
        """SELECT * FROM SyncOutboxEntity
        WHERE (status IN ('queued', 'retry_wait', 'not_configured')
          AND (nextAttemptAt IS NULL OR nextAttemptAt <= :now))
        OR (status = 'running' AND updatedAt <= :leaseExpiredBefore)
        ORDER BY COALESCE(nextAttemptAt, createdAt), createdAt
        LIMIT 1"""
    )
    suspend fun getNextSyncOutbox(now: String, leaseExpiredBefore: String): SyncOutboxEntity?

    @Query(
        """UPDATE SyncOutboxEntity
        SET status = 'running', attemptCount = attemptCount + 1, updatedAt = :now
        WHERE operationId = :operationId
        AND ((status IN ('queued', 'retry_wait', 'not_configured')
          AND (nextAttemptAt IS NULL OR nextAttemptAt <= :now))
          OR (status = 'running' AND updatedAt <= :leaseExpiredBefore))"""
    )
    suspend fun claimSyncOutboxRow(
        operationId: String,
        now: String,
        leaseExpiredBefore: String
    ): Int

    @Transaction
    suspend fun claimSyncOutbox(
        operationId: String,
        now: String
    ): SyncOutboxEntity? = claimSyncOutboxWithLease(
        operationId,
        now,
        Instant.parse(now).minusSeconds(15L * 60L).toString()
    )

    @Transaction
    suspend fun claimSyncOutboxWithLease(
        operationId: String,
        now: String,
        leaseExpiredBefore: String
    ): SyncOutboxEntity? {
        if (claimSyncOutboxRow(operationId, now, leaseExpiredBefore) != 1) return null
        return getSyncOutbox(operationId)
    }

    @Transaction
    suspend fun enqueueCompletedInspectionSync(
        inspectionId: String,
        operationId: String,
        completedAt: String
    ): SyncOutboxEntity {
        val existing = getSyncOutboxForInspection(inspectionId)
        if (existing != null) return existing
        check(getInspection(inspectionId)?.status == "completed") {
            "Nur abgeschlossene Kontrollen können in die lokale Synchronisationswarteschlange."
        }
        insertSyncOutbox(
            SyncOutboxEntity(
                operationId = operationId,
                inspectionId = inspectionId,
                status = SyncOutboxStatus.QUEUED,
                attemptCount = 0,
                nextAttemptAt = null,
                createdAt = completedAt,
                updatedAt = completedAt,
                lastResultCode = null
            )
        )
        return requireNotNull(getSyncOutboxForInspection(inspectionId))
    }

    @Query(
        """UPDATE SyncOutboxEntity
        SET status = :status, nextAttemptAt = :nextAttemptAt,
            updatedAt = :settledAt, lastResultCode = :resultCode
        WHERE operationId = :operationId AND status = 'running' AND updatedAt = :expectedUpdatedAt"""
    )
    suspend fun updateRunningSyncOutbox(
        operationId: String,
        expectedUpdatedAt: String,
        status: String,
        nextAttemptAt: String?,
        settledAt: String,
        resultCode: String
    ): Int

    @Query(
        """UPDATE InspectionEntity SET syncStatus = 'synced'
        WHERE inspectionId = :inspectionId AND status = 'completed'"""
    )
    suspend fun markInspectionSynced(inspectionId: String): Int

    @Transaction
    suspend fun markSyncOutboxAccepted(
        operationId: String,
        expectedUpdatedAt: String,
        settledAt: String,
        resultCode: String = "accepted"
    ): Boolean {
        val inspectionId = getSyncOutbox(operationId)?.inspectionId ?: return false
        if (updateRunningSyncOutbox(
                operationId, expectedUpdatedAt, SyncOutboxStatus.ACCEPTED, null, settledAt, resultCode
            ) != 1
        ) return false
        check(markInspectionSynced(inspectionId) == 1) {
            "Die abgeschlossene Kontrolle wurde nicht gefunden."
        }
        return true
    }

    @Transaction
    suspend fun markSyncOutboxRetry(
        operationId: String,
        expectedUpdatedAt: String,
        nextAttemptAt: String,
        settledAt: String,
        resultCode: String
    ): Boolean = updateRunningSyncOutbox(
        operationId,
        expectedUpdatedAt,
        SyncOutboxStatus.RETRY_WAIT,
        nextAttemptAt,
        settledAt,
        resultCode
    ) == 1

    @Transaction
    suspend fun markSyncOutboxNotConfigured(
        operationId: String,
        expectedUpdatedAt: String,
        settledAt: String
    ): Boolean = updateRunningSyncOutbox(
        operationId,
        expectedUpdatedAt,
        SyncOutboxStatus.NOT_CONFIGURED,
        null,
        settledAt,
        SyncOutboxStatus.NOT_CONFIGURED
    ) == 1

    @Transaction
    suspend fun markSyncOutboxConflict(
        operationId: String,
        expectedUpdatedAt: String,
        settledAt: String,
        resultCode: String
    ): Boolean = updateRunningSyncOutbox(
        operationId,
        expectedUpdatedAt,
        SyncOutboxStatus.CONFLICT,
        null,
        settledAt,
        resultCode
    ) == 1

    @Transaction
    suspend fun markSyncOutboxRejected(
        operationId: String,
        expectedUpdatedAt: String,
        settledAt: String,
        resultCode: String
    ): Boolean = updateRunningSyncOutbox(
        operationId,
        expectedUpdatedAt,
        SyncOutboxStatus.REJECTED,
        null,
        settledAt,
        resultCode
    ) == 1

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

    @Query("DELETE FROM DynamicFindingEntity WHERE findingId = :findingId")
    suspend fun removeFinding(findingId: String): Int

    @Query("SELECT COUNT(*) FROM MediaAttachmentEntity WHERE findingId = :findingId")
    suspend fun countMediaForFinding(findingId: String): Int

    @Query("SELECT COUNT(*) FROM PendingMediaEntity WHERE findingId = :findingId")
    suspend fun countPendingMediaForFinding(findingId: String): Int

    @Query("SELECT COUNT(*) FROM FollowUpItemEntity WHERE findingId = :findingId")
    suspend fun countFollowUpsForFinding(findingId: String): Int

    @Query("SELECT * FROM FollowUpItemEntity WHERE inspectionId = :id ORDER BY createdAt, followUpId")
    fun followUpItems(id: String): Flow<List<FollowUpItemEntity>>

    @Query("SELECT * FROM FollowUpItemEntity WHERE inspectionId = :id ORDER BY createdAt, followUpId")
    suspend fun getFollowUpItems(id: String): List<FollowUpItemEntity>

    @Query("SELECT * FROM FollowUpItemEntity WHERE followUpId = :itemId")
    suspend fun getFollowUpItem(itemId: String): FollowUpItemEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFollowUpItem(value: FollowUpItemEntity)

    @Update
    suspend fun updateFollowUpItem(value: FollowUpItemEntity): Int

    @Query("DELETE FROM FollowUpItemEntity WHERE followUpId = :itemId")
    suspend fun removeFollowUpItem(itemId: String): Int

    @Transaction
    suspend fun saveFollowUpItem(value: FollowUpItemEntity) {
        validateFollowUp(
            value.kind, value.title, value.description, value.questionId, value.findingId,
            value.status, value.dueDate, value.evidence
        )
        if (value.questionId != null || value.findingId != null) {
            validateMediaTarget(value.inspectionId, value.questionId, value.findingId)
        } else {
            val inspection = getInspection(value.inspectionId)
                ?: error("Die Kontrolle wurde nicht gefunden.")
            check(inspection.status != "completed") {
                "Abgeschlossene Kontrollen können nicht bearbeitet werden."
            }
        }

        val existing = getFollowUpItem(value.followUpId)
        if (existing == null) {
            check(value.status == FollowUpStatus.OPEN.value) {
                "Neue Nachbearbeitungen müssen den Status offen haben."
            }
            check(markInspectionModified(value.inspectionId, value.updatedAt) == 1) {
                "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
            }
            insertFollowUpItem(value)
        } else {
            check(existing.inspectionId == value.inspectionId) {
                "Die Nachbearbeitung gehört nicht zu dieser Kontrolle."
            }
            check(!FollowUpStatus.fromValue(existing.status).isTerminal) {
                "Abgeschlossene oder abgebrochene Nachbearbeitungen können nicht geändert werden."
            }
            check(
                existing.kind == value.kind &&
                    existing.questionId == value.questionId &&
                    existing.findingId == value.findingId &&
                    existing.createdAt == value.createdAt &&
                    existing.createdBy == value.createdBy
            ) { "Art, Quelle und Erstellungsdaten einer Nachbearbeitung können nicht geändert werden." }
            validateFollowUpTransition(existing.status, value.status, value.evidence)
            check(markInspectionModified(value.inspectionId, value.updatedAt) == 1) {
                "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
            }
            check(updateFollowUpItem(value) == 1) { "Die Nachbearbeitung wurde nicht gefunden." }
        }
    }

    @Transaction
    suspend fun deleteFollowUpItem(inspectionId: String, itemId: String) {
        val item = getFollowUpItem(itemId) ?: error("Die Nachbearbeitung wurde nicht gefunden.")
        check(item.inspectionId == inspectionId) {
            "Die Nachbearbeitung gehört nicht zu dieser Kontrolle."
        }
        val inspection = getInspection(inspectionId) ?: error("Die Kontrolle wurde nicht gefunden.")
        check(inspection.status != "completed") {
            "Abgeschlossene Kontrollen können nicht bearbeitet werden."
        }
        check(FollowUpStatus.fromValue(item.status).isOutstanding) {
            "Abgeschlossene oder abgebrochene Nachbearbeitungen können nicht gelöscht werden."
        }
        check(markInspectionModified(inspectionId, Instant.now().toString()) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        check(removeFollowUpItem(itemId) == 1) { "Die Nachbearbeitung wurde nicht gelöscht." }
    }

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id")
    fun media(id: String): Flow<List<MediaAttachmentEntity>>

    @Query("SELECT * FROM MediaAttachmentEntity WHERE inspectionId = :id ORDER BY mediaId")
    suspend fun getMedia(id: String): List<MediaAttachmentEntity>

    @Query("SELECT * FROM MediaAttachmentEntity WHERE mediaId = :id")
    suspend fun getMediaById(id: String): MediaAttachmentEntity?

    @Query("SELECT * FROM MediaAttachmentEntity ORDER BY capturedAt, mediaId")
    suspend fun getAllMedia(): List<MediaAttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMedia(value: MediaAttachmentEntity)

    @Query("SELECT * FROM PendingMediaEntity ORDER BY capturedAt")
    fun pendingMedia(): Flow<List<PendingMediaEntity>>

    @Query("SELECT * FROM PendingMediaEntity WHERE pendingId = :pendingId")
    fun pendingMedia(pendingId: String): Flow<PendingMediaEntity?>

    @Query("SELECT * FROM PendingMediaEntity ORDER BY capturedAt")
    suspend fun getPendingMedia(): List<PendingMediaEntity>

    @Query("SELECT * FROM PendingMediaEntity WHERE inspectionId = :inspectionId ORDER BY capturedAt")
    suspend fun getPendingMediaForInspection(inspectionId: String): List<PendingMediaEntity>

    @Query("SELECT * FROM PendingMediaEntity WHERE pendingId = :pendingId")
    suspend fun getPendingMedia(pendingId: String): PendingMediaEntity?

    @Query("SELECT * FROM PendingMediaEntity WHERE localPath = :localPath")
    suspend fun getPendingMediaByPath(localPath: String): PendingMediaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingMedia(value: PendingMediaEntity)

    suspend fun insertPendingMedia(value: PendingMediaEntity) = upsertPendingMedia(value)

    @Query("DELETE FROM PendingMediaEntity WHERE pendingId = :pendingId")
    suspend fun deletePendingMedia(pendingId: String)

    @Query(
        """UPDATE PendingMediaEntity SET failureReason = :failureReason, status = :status
        WHERE pendingId = :pendingId"""
    )
    suspend fun updatePendingMediaFailure(pendingId: String, failureReason: String?, status: String): Int

    @Transaction
    suspend fun promotePendingMedia(pendingId: String, value: MediaAttachmentEntity) {
        val pending = getPendingMedia(pendingId)
            ?: error("Die vorgemerkte Aufnahme wurde nicht gefunden.")
        check(
            pending.inspectionId == value.inspectionId &&
                pending.localPath == value.localPath &&
                pending.questionId == value.questionId &&
                pending.findingId == value.findingId
        ) { "Die vorgemerkte Aufnahme stimmt nicht mit dem Speicherziel überein." }
        val inspection = validateMediaTarget(
            pending.inspectionId, pending.questionId, pending.findingId
        )
        check(markInspectionModified(value.inspectionId, Instant.now().toString()) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        saveMedia(value)
        findMediaTargetSectionId(inspection, value.questionId, value.findingId)?.let { sectionId ->
            saveProgress(SectionProgressEntity(value.inspectionId, sectionId, "in_bearbeitung"))
        }
        deletePendingMedia(pendingId)
    }

    @Transaction
    suspend fun saveInspectionMedia(value: MediaAttachmentEntity) {
        val inspection = validateMediaTarget(
            value.inspectionId, value.questionId, value.findingId
        )
        check(markInspectionModified(value.inspectionId, value.capturedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        saveMedia(value)
        findMediaTargetSectionId(inspection, value.questionId, value.findingId)?.let { sectionId ->
            saveProgress(SectionProgressEntity(value.inspectionId, sectionId, "in_bearbeitung"))
        }
    }

    @Transaction
    suspend fun retargetInspectionMedia(
        mediaId: String,
        inspectionId: String,
        questionId: String?,
        findingId: String?,
        modifiedAt: String
    ) {
        val existing = getMediaById(mediaId) ?: error("Die Aufnahme wurde nicht gefunden.")
        check(existing.inspectionId == inspectionId) {
            "Die Aufnahme gehört nicht zu dieser Kontrolle."
        }
        val inspection = validateMediaTarget(inspectionId, questionId, findingId)
        if (existing.questionId == questionId && existing.findingId == findingId) return

        val oldSectionId = findMediaTargetSectionId(
            inspection, existing.questionId, existing.findingId
        )
        val newSectionId = findMediaTargetSectionId(inspection, questionId, findingId)
        check(markInspectionModified(inspectionId, modifiedAt) == 1) {
            "Abgeschlossene oder nicht vorhandene Kontrollen können nicht bearbeitet werden."
        }
        saveMedia(existing.copy(questionId = questionId, findingId = findingId))
        setOfNotNull(oldSectionId, newSectionId).forEach { sectionId ->
            saveProgress(
                SectionProgressEntity(inspectionId, sectionId, "in_bearbeitung")
            )
        }
    }

    suspend fun findMediaTargetSectionId(
        inspection: InspectionEntity,
        questionId: String?,
        findingId: String?
    ): String? {
        if (findingId != null) {
            return getFinding(findingId)
                ?.takeIf { it.inspectionId == inspection.inspectionId }
                ?.sectionId
        }
        if (questionId != null) {
            val pkg = getPackage(inspection.packageId, inspection.packageVersion) ?: return null
            val checklist = runCatching {
                Json.decodeFromString<ChecklistPackage>(pkg.packageJson)
            }.getOrNull() ?: return null
            return checklist.sections.firstOrNull { section ->
                section.questions.any { it.id == questionId }
            }?.id
        }
        return null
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

private fun isWellFormedJson(value: String): Boolean {
    val parser = StrictJsonParser(value)
    return runCatching { parser.parse() }.isSuccess
}

private class StrictJsonParser(private val value: String) {
    private var offset = 0

    fun parse() {
        whitespace()
        element()
        whitespace()
        check(offset == value.length)
    }

    private fun element() {
        whitespace()
        check(offset < value.length)
        when (value[offset]) {
            '{' -> obj()
            '[' -> array()
            '"' -> string()
            't' -> literal("true")
            'f' -> literal("false")
            'n' -> literal("null")
            '-', in '0'..'9' -> number()
            else -> error("Expected JSON value")
        }
    }

    private fun obj() {
        expect('{')
        whitespace()
        if (consume('}')) return
        while (true) {
            string()
            whitespace()
            expect(':')
            element()
            whitespace()
            if (consume('}')) return
            expect(',')
            whitespace()
        }
    }

    private fun array() {
        expect('[')
        whitespace()
        if (consume(']')) return
        while (true) {
            element()
            whitespace()
            if (consume(']')) return
            expect(',')
        }
    }

    private fun string() {
        expect('"')
        while (offset < value.length) {
            val char = value[offset++]
            if (char == '"') return
            check(char.code >= 0x20)
            if (char == '\\') escape()
        }
        error("Unterminated JSON string")
    }

    private fun escape() {
        check(offset < value.length)
        val char = value[offset++]
        if (char == 'u') {
            repeat(4) {
                check(offset < value.length && value[offset++] in HEX_DIGITS)
            }
        } else {
            check(char in "\"\\/bfnrt")
        }
    }

    private fun number() {
        consume('-')
        if (!consume('0')) {
            check(offset < value.length && value[offset] in '1'..'9')
            while (offset < value.length && value[offset] in '0'..'9') offset++
        }
        if (consume('.')) {
            check(offset < value.length && value[offset] in '0'..'9')
            while (offset < value.length && value[offset] in '0'..'9') offset++
        }
        if (offset < value.length && value[offset] in "eE") {
            offset++
            if (offset < value.length && value[offset] in "+-") offset++
            check(offset < value.length && value[offset] in '0'..'9')
            while (offset < value.length && value[offset] in '0'..'9') offset++
        }
    }

    private fun literal(expected: String) {
        check(value.startsWith(expected, offset))
        offset += expected.length
    }

    private fun whitespace() {
        while (offset < value.length && value[offset] in " \t\r\n") offset++
    }

    private fun expect(expected: Char) {
        check(offset < value.length && value[offset] == expected)
        offset++
    }

    private fun consume(expected: Char): Boolean {
        if (offset >= value.length || value[offset] != expected) return false
        offset++
        return true
    }

    companion object {
        private const val HEX_DIGITS = "0123456789abcdefABCDEF"
    }
}
