package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.CompletedInspection
import de.dataport.argus.domain.model.InspectionResultFinding
import de.dataport.argus.domain.model.InspectionResultFollowUp
import de.dataport.argus.domain.model.InspectionResultMedia
import de.dataport.argus.domain.model.InspectionResultProgress
import de.dataport.argus.domain.model.InspectionResultResponse
import de.dataport.argus.domain.model.InspectionResults
import de.dataport.argus.domain.model.validateFollowUp
import javax.inject.Inject
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class InspectionResultParser @Inject constructor() {
    fun parse(content: String): InspectionResults {
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setMaxAliasesForCollections(0)
            .setCodePointLimit(8 * 1024 * 1024)
            .build()
        val root = Load(settings).loadFromString(content) as? Map<*, *>
            ?: throw PackageImportException("inspection_results muss ein YAML-Objekt enthalten.")
        root.allowed(
            "schema_version", "inspection", "responses", "findings", "section_progress",
            "media", "follow_ups"
        )
        val version = root.requiredString("schema_version")
        if (version != "1.0") {
            throw PackageImportException("Die Inspection-Results-Schema-Version wird nicht unterstützt.")
        }
        val inspection = root.objectValue("inspection", required = true)
        return InspectionResults(
            schemaVersion = version,
            inspection = CompletedInspection(
                inspectionId = inspection.requiredString("inspection_id"),
                packageId = inspection.requiredString("package_id"),
                packageVersion = inspection.requiredString("package_version"),
                facilityId = inspection.requiredString("facility_id"),
                status = inspection.requiredString("status"),
                startedAt = inspection.requiredString("started_at"),
                completedAt = inspection.requiredString("completed_at"),
                createdBy = inspection.requiredText("created_by"),
                deviceId = inspection.requiredString("device_id"),
                appVersion = inspection.requiredString("app_version"),
                fileNumber = inspection.optionalString("file_number"),
                reason = inspection.optionalString("reason"),
                organisation = inspection.optionalString("organisation"),
                operatingState = inspection.optionalString("operating_state"),
                operatorRepresentative = inspection.optionalString("operator_representative"),
                responsiblePerson = inspection.optionalString("responsible_person"),
                overallAssessment = inspection.optionalString("overall_assessment"),
                requiredFollowUp = inspection.optionalString("required_follow_up")
            ),
            responses = root.objects("responses").map {
                it.allowed(
                    "section_id", "group_id", "question_id", "field_id",
                    "value_json", "created_at", "updated_at"
                )
                InspectionResultResponse(
                    sectionId = it.requiredString("section_id"),
                    groupId = it.optionalString("group_id"),
                    questionId = it.requiredString("question_id"),
                    fieldId = it.requiredString("field_id"),
                    valueJson = it.requiredString("value_json"),
                    createdAt = it.requiredString("created_at"),
                    updatedAt = it.requiredString("updated_at")
                )
            },
            findings = root.objects("findings").map {
                it.allowed(
                    "finding_id", "section_id", "category", "location_json", "finding_text",
                    "operator_statement", "evidence", "assessment", "action_required_json",
                    "responsible_person", "due_date", "created_at", "created_by", "updated_at"
                )
                val createdAt = it.requiredString("created_at")
                InspectionResultFinding(
                    findingId = it.requiredString("finding_id"),
                    sectionId = it.optionalNullableString("section_id"),
                    category = it.requiredString("category"),
                    locationJson = it.requiredString("location_json"),
                    findingText = it.requiredString("finding_text"),
                    operatorStatement = it.optionalString("operator_statement"),
                    evidence = it.optionalString("evidence"),
                    assessment = it.optionalString("assessment"),
                    actionRequiredJson = it.optionalString("action_required_json"),
                    responsiblePerson = it.optionalString("responsible_person"),
                    dueDate = it.optionalString("due_date"),
                    createdAt = createdAt,
                    createdBy = it.requiredText("created_by"),
                    updatedAt = it.optionalString("updated_at").ifBlank { createdAt }
                )
            },
            sectionProgress = root.objects("section_progress").map {
                it.allowed("section_id", "status")
                InspectionResultProgress(
                    sectionId = it.requiredString("section_id"),
                    status = it.requiredString("status")
                )
            },
            media = root.objects("media").map {
                it.allowed(
                    "media_id", "question_id", "finding_id", "media_type", "file_name",
                    "archive_path", "captured_at", "captured_by", "device_id",
                    "checksum", "storage_reference"
                )
                InspectionResultMedia(
                    mediaId = it.requiredString("media_id"),
                    questionId = it.optionalNullableString("question_id"),
                    findingId = it.optionalNullableString("finding_id"),
                    mediaType = it.requiredString("media_type"),
                    fileName = it.requiredString("file_name"),
                    archivePath = it.requiredString("archive_path"),
                    capturedAt = it.requiredString("captured_at"),
                    capturedBy = it.requiredText("captured_by"),
                    deviceId = it.requiredString("device_id"),
                    checksum = it.requiredString("checksum"),
                    storageReference = it.optionalString("storage_reference")
                )
            },
            followUps = root.objects("follow_ups").map {
                it.allowed(
                    "follow_up_id", "kind", "title", "description", "question_id",
                    "finding_id", "status", "responsible_person", "due_date", "evidence",
                    "created_at", "updated_at", "created_by"
                )
                val followUp = InspectionResultFollowUp(
                    followUpId = it.requiredString("follow_up_id"),
                    kind = it.requiredString("kind"),
                    title = it.requiredText("title"),
                    description = it.optionalString("description"),
                    questionId = it.optionalNullableString("question_id"),
                    findingId = it.optionalNullableString("finding_id"),
                    status = it.requiredString("status"),
                    responsiblePerson = it.optionalString("responsible_person"),
                    dueDate = it.optionalString("due_date"),
                    evidence = it.optionalString("evidence"),
                    createdAt = it.requiredString("created_at"),
                    updatedAt = it.requiredString("updated_at"),
                    createdBy = it.requiredText("created_by")
                )
                try {
                    validateFollowUp(
                        followUp.kind, followUp.title, followUp.description, followUp.questionId,
                        followUp.findingId, followUp.status, followUp.dueDate, followUp.evidence
                    )
                } catch (error: IllegalArgumentException) {
                    throw PackageImportException(
                        "inspection_results enthält eine ungültige Nachbearbeitung '${followUp.followUpId}': " +
                            error.message
                    )
                }
                followUp
            }
        ).also { validateFollowUpReferences(it) }
    }

    private fun validateFollowUpReferences(results: InspectionResults) {
        val followUpIds = results.followUps.map { it.followUpId }
        if (followUpIds.toSet().size != followUpIds.size) {
            throw PackageImportException("inspection_results enthält doppelte Nachbearbeitungs-IDs.")
        }
        val findingIds = results.findings.map { it.findingId }.toSet()
        if (results.followUps.any { it.findingId != null && it.findingId !in findingIds }) {
            throw PackageImportException(
                "inspection_results referenziert eine unbekannte Feststellung in einer Nachbearbeitung."
            )
        }
    }

    private fun Map<*, *>.allowed(vararg names: String) {
        val unknown = keys.filterNot { it is String && it in names }.map(Any?::toString)
        if (unknown.isNotEmpty()) {
            throw PackageImportException("Unbekannte Inspection-Results-Eigenschaft: ${unknown.sorted().joinToString()}")
        }
    }

    private fun Map<*, *>.objectValue(name: String, required: Boolean = false): Map<*, *> {
        if (!containsKey(name)) {
            if (required) throw PackageImportException("Inspection-Results-Eigenschaft '$name' fehlt.")
            return emptyMap<Any?, Any?>()
        }
        return this[name] as? Map<*, *>
            ?: throw PackageImportException("Inspection-Results-Eigenschaft '$name' muss ein YAML-Objekt sein.")
    }

    private fun Map<*, *>.objects(name: String): List<Map<*, *>> {
        if (!containsKey(name)) return emptyList()
        return (this[name] as? List<*>)?.map {
            it as? Map<*, *> ?: throw PackageImportException("Inspection-Results-Eintrag '$name' ist ungültig.")
        } ?: throw PackageImportException("Inspection-Results-Eigenschaft '$name' muss eine Liste sein.")
    }

    private fun Map<*, *>.requiredString(name: String): String =
        optionalNullableString(name)?.takeIf(String::isNotBlank)
            ?: throw PackageImportException("Inspection-Results-Eigenschaft '$name' fehlt oder ist leer.")

    private fun Map<*, *>.requiredText(name: String): String =
        optionalNullableString(name)
            ?: throw PackageImportException("Inspection-Results-Eigenschaft '$name' fehlt oder ist null.")

    private fun Map<*, *>.optionalString(name: String): String = optionalNullableString(name).orEmpty()

    private fun Map<*, *>.optionalNullableString(name: String): String? {
        if (!containsKey(name)) return null
        val value = this[name]
        if (value == null) return null
        return value as? String
            ?: throw PackageImportException("Inspection-Results-Eigenschaft '$name' muss Text sein.")
    }
}
