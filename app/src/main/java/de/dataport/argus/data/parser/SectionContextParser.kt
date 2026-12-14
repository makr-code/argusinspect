package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.HistoricalSectionContext
import de.dataport.argus.domain.model.HistoricalSourceInspection
import de.dataport.argus.domain.model.InspectionSectionContext
import de.dataport.argus.domain.model.PreAssignmentInstruction
import de.dataport.argus.domain.model.PriorFinding
import de.dataport.argus.domain.model.PriorMeasure
import de.dataport.argus.domain.model.SectionPreAssignment
import javax.inject.Inject
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class SectionContextParser @Inject constructor() {
    fun parse(
        sectionId: String,
        history: String?,
        preAssignment: String?
    ): InspectionSectionContext = InspectionSectionContext(
        history = history?.let { parseHistory(it, sectionId) },
        preAssignment = preAssignment?.let { parsePreAssignment(it, sectionId) }
    )

    private fun parseHistory(content: String, expectedSectionId: String): HistoricalSectionContext {
        val root = document(content)
        validateVersion(root)
        root.allowed("schema_version", "history")
        val history = root.objectValue("history", required = true)
        history.allowed(
            "section_id", "generated_at", "source_inspections",
            "prior_findings", "prior_measures"
        )
        validateSection(history.requiredString("section_id"), expectedSectionId)
        return HistoricalSectionContext(
            sectionId = expectedSectionId,
            generatedAt = history.requiredString("generated_at"),
            sourceInspections = history.objects("source_inspections").map { source ->
                source.allowed("inspection_id", "inspection_date", "inspection_type")
                HistoricalSourceInspection(
                    inspectionId = source.requiredString("inspection_id"),
                    inspectionDate = source.requiredString("inspection_date"),
                    inspectionType = source.requiredString("inspection_type")
                )
            },
            priorFindings = history.objects("prior_findings").map { finding ->
                finding.allowed(
                    "source_inspection_id", "related_item_id", "source_result_reference",
                    "finding_summary", "operator_statement_summary", "historical_only",
                    "status_at_last_inspection"
                )
                val historicalOnly = finding.optionalBoolean("historical_only", true)
                if (!historicalOnly) {
                    throw PackageImportException(
                        "Historische Feststellungen müssen 'historical_only: true' verwenden."
                    )
                }
                PriorFinding(
                    sourceInspectionId = finding.requiredString("source_inspection_id"),
                    relatedItemId = finding.requiredString("related_item_id"),
                    sourceResultReference = finding.requiredString("source_result_reference"),
                    findingSummary = finding.requiredString("finding_summary"),
                    operatorStatementSummary = finding.optionalString("operator_statement_summary"),
                    historicalOnly = true,
                    statusAtLastInspection = finding.optionalString("status_at_last_inspection")
                )
            },
            priorMeasures = history.objects("prior_measures").map { measure ->
                measure.allowed(
                    "measure_id", "source_inspection_id", "related_item_id", "title",
                    "status_at_export", "due_date", "responsible_party"
                )
                PriorMeasure(
                    measureId = measure.requiredString("measure_id"),
                    sourceInspectionId = measure.requiredString("source_inspection_id"),
                    relatedItemId = measure.requiredString("related_item_id"),
                    title = measure.requiredString("title"),
                    statusAtExport = measure.requiredString("status_at_export"),
                    dueDate = measure.optionalString("due_date"),
                    responsibleParty = measure.optionalString("responsible_party")
                )
            }
        )
    }

    private fun parsePreAssignment(content: String, expectedSectionId: String): SectionPreAssignment {
        val root = document(content)
        validateVersion(root)
        root.allowed("schema_version", "pre_assignment")
        val assignment = root.objectValue("pre_assignment", required = true)
        assignment.allowed("section_id", "inspection_id", "created_at", "instructions")
        validateSection(assignment.requiredString("section_id"), expectedSectionId)
        return SectionPreAssignment(
            sectionId = expectedSectionId,
            inspectionId = assignment.requiredString("inspection_id"),
            createdAt = assignment.requiredString("created_at"),
            instructions = assignment.objects("instructions").map { instruction ->
                instruction.allowed(
                    "priority", "related_item_id", "title", "instruction",
                    "historical_reference", "expected_evidence", "note"
                )
                val reference = instruction.objectValue("historical_reference")
                reference.allowed("source_inspection_id", "source_measure_id")
                PreAssignmentInstruction(
                    priority = instruction.requiredString("priority"),
                    relatedItemId = instruction.requiredString("related_item_id"),
                    title = instruction.requiredString("title"),
                    instruction = instruction.requiredString("instruction"),
                    sourceInspectionId = reference.optionalString("source_inspection_id"),
                    sourceMeasureId = reference.optionalString("source_measure_id"),
                    expectedEvidence = instruction.strings("expected_evidence"),
                    note = instruction.optionalString("note")
                )
            }
        )
    }

    private fun document(content: String): Map<*, *> {
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setMaxAliasesForCollections(0)
            .setCodePointLimit(2 * 1024 * 1024)
            .build()
        return Load(settings).loadFromString(content) as? Map<*, *>
            ?: throw PackageImportException("Abschnittskontext muss ein YAML-Objekt enthalten.")
    }

    private fun validateVersion(root: Map<*, *>) {
        if (root.requiredString("schema_version") != "1.0") {
            throw PackageImportException("Die Abschnittskontext-Schema-Version wird nicht unterstützt.")
        }
    }

    private fun validateSection(actual: String, expected: String) {
        if (actual != expected) {
            throw PackageImportException(
                "Abschnittskontext '$actual' stimmt nicht mit Manifest-Abschnitt '$expected' überein."
            )
        }
    }

    private fun Map<*, *>.allowed(vararg names: String) {
        val unknown = keys.filterNot { it is String && it in names }.map(Any?::toString)
        if (unknown.isNotEmpty()) {
            throw PackageImportException(
                "Unbekannte Abschnittskontext-Eigenschaft: ${unknown.sorted().joinToString()}"
            )
        }
    }

    private fun Map<*, *>.objectValue(name: String, required: Boolean = false): Map<*, *> {
        if (!containsKey(name)) {
            if (required) throw PackageImportException("Abschnittskontext-Eigenschaft '$name' fehlt.")
            return emptyMap<Any?, Any?>()
        }
        return this[name] as? Map<*, *>
            ?: throw PackageImportException("Abschnittskontext-Eigenschaft '$name' muss ein YAML-Objekt sein.")
    }

    private fun Map<*, *>.objects(name: String): List<Map<*, *>> {
        if (!containsKey(name)) return emptyList()
        val values = this[name] as? List<*>
            ?: throw PackageImportException("Abschnittskontext-Eigenschaft '$name' muss eine Liste sein.")
        return values.map {
            it as? Map<*, *>
                ?: throw PackageImportException("Abschnittskontext-Eigenschaft '$name' enthält einen ungültigen Eintrag.")
        }
    }

    private fun Map<*, *>.strings(name: String): List<String> {
        if (!containsKey(name)) return emptyList()
        val values = this[name] as? List<*>
            ?: throw PackageImportException("Abschnittskontext-Eigenschaft '$name' muss eine Liste sein.")
        return values.map {
            it as? String
                ?: throw PackageImportException("Abschnittskontext-Eigenschaft '$name' enthält keinen Text.")
        }
    }

    private fun Map<*, *>.requiredString(name: String): String =
        optionalStringOrNull(name)?.takeIf(String::isNotBlank)
            ?: throw PackageImportException("Abschnittskontext-Eigenschaft '$name' fehlt oder ist leer.")

    private fun Map<*, *>.optionalString(name: String): String = optionalStringOrNull(name).orEmpty()

    private fun Map<*, *>.optionalStringOrNull(name: String): String? {
        if (!containsKey(name)) return null
        return this[name] as? String
            ?: throw PackageImportException("Abschnittskontext-Eigenschaft '$name' muss Text sein.")
    }

    private fun Map<*, *>.optionalBoolean(name: String, default: Boolean): Boolean {
        if (!containsKey(name)) return default
        return this[name] as? Boolean
            ?: throw PackageImportException("Abschnittskontext-Eigenschaft '$name' muss Boolean sein.")
    }
}
