package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.DisclosurePresentation
import de.dataport.argus.domain.model.FollowUpPresentation
import de.dataport.argus.domain.model.HistoricalNoticePlacement
import de.dataport.argus.domain.model.InspectionPresentationDefinition
import de.dataport.argus.domain.model.MediaActionPresentation
import de.dataport.argus.domain.model.PresentationContainer
import de.dataport.argus.domain.model.PresentationDefinition
import de.dataport.argus.domain.model.PresentationPriority
import de.dataport.argus.domain.model.QuestionBadge
import de.dataport.argus.domain.model.QuestionLayout
import de.dataport.argus.domain.model.QuestionPresentationRule
import de.dataport.argus.domain.model.SectionLayout
import de.dataport.argus.domain.model.SectionPresentationRule
import de.dataport.argus.domain.model.SectionSummaryField
import java.util.Locale
import javax.inject.Inject
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class PresentationParser @Inject constructor() {
    fun parse(content: String): PresentationDefinition {
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setMaxAliasesForCollections(0)
            .setCodePointLimit(2 * 1024 * 1024)
            .build()
        val root = Load(settings).loadFromString(content) as? Map<*, *>
            ?: throw PackageImportException("ui_definition.yaml muss ein YAML-Objekt enthalten.")
        root.allowed("schema_version", "inspection", "sections", "questions")
        val version = root.string("schema_version")
            ?: throw PackageImportException("Die Presentation-Schema-Version fehlt.")
        if (version != "1.0") {
            throw PackageImportException("Die Presentation-Schema-Version '$version' wird nicht unterstützt.")
        }
        val inspection = root.objectValue("inspection").apply {
            allowed("section_layout", "section_default_expanded", "review_field_id")
        }
        val sections = root.objectValue("sections").apply { allowed("defaults", "overrides") }
        val questions = root.objectValue("questions").apply { allowed("defaults", "overrides") }
        return PresentationDefinition(
            schemaVersion = version,
            inspection = InspectionPresentationDefinition(
                sectionLayout = inspection.enumValue(
                    "section_layout", SectionLayout::valueOf, SectionLayout.ACCORDION
                ),
                sectionDefaultExpanded = inspection.boolean("section_default_expanded", false),
                reviewFieldId = inspection.reviewFieldId()
            ),
            sectionDefaults = parseSectionRule(sections.objectValue("defaults")),
            sectionOverrides = parseOverrides(sections, ::parseSectionRule),
            questionDefaults = parseQuestionRule(questions.objectValue("defaults")),
            questionOverrides = parseOverrides(questions, ::parseQuestionRule)
        )
    }

    private fun Map<*, *>.reviewFieldId(): String? {
        val id = string("review_field_id") ?: return null
        val reserved = setOf(
            "answer", "free_text", "finding", "operator_statement", "evidence", "reason",
            "action_required", "responsible_person", "due_date", "assessment", "related_history"
        )
        if (!id.matches(Regex("[A-Za-z_][A-Za-z0-9_]{0,119}")) || id in reserved) {
            throw PackageImportException("Presentation-Eigenschaft 'review_field_id' ist ungültig oder bereits belegt.")
        }
        return id
    }

    private fun parseSectionRule(value: Map<*, *>): SectionPresentationRule {
        value.allowed(
            "container", "initially_expanded", "summary_fields",
            "historical_notice_placement", "historical_notice_collapsible",
            "historical_notice_initially_expanded"
        )
        return SectionPresentationRule(
            container = value.optionalEnum("container", PresentationContainer::valueOf),
            initiallyExpanded = value.optionalBoolean("initially_expanded"),
            summaryFields = value.optionalEnumList("summary_fields", SectionSummaryField::valueOf),
            historicalNoticePlacement = value.optionalEnum(
                "historical_notice_placement", HistoricalNoticePlacement::valueOf
            ),
            historicalNoticeCollapsible = value.optionalBoolean("historical_notice_collapsible"),
            historicalNoticeInitiallyExpanded =
                value.optionalBoolean("historical_notice_initially_expanded")
        )
    }

    private fun parseQuestionRule(value: Map<*, *>): QuestionPresentationRule {
        value.allowed(
            "container", "layout", "authority_data", "legal_references", "follow_up",
            "media_actions", "badge", "priority"
        )
        return QuestionPresentationRule(
            container = value.optionalEnum("container", PresentationContainer::valueOf),
            layout = value.optionalEnum("layout", QuestionLayout::valueOf),
            authorityData = value.optionalEnum("authority_data", DisclosurePresentation::valueOf),
            legalReferences = value.optionalEnum("legal_references", DisclosurePresentation::valueOf),
            followUp = value.optionalEnum("follow_up", FollowUpPresentation::valueOf),
            mediaActions = value.optionalEnumList("media_actions", MediaActionPresentation::valueOf),
            badge = value.optionalEnum("badge", QuestionBadge::valueOf),
            priority = value.optionalEnum("priority", PresentationPriority::valueOf)
        )
    }

    private fun <T> parseOverrides(value: Map<*, *>, parser: (Map<*, *>) -> T): Map<String, T> {
        if (!value.containsKey("overrides")) return emptyMap()
        val rawOverrides = value["overrides"]
        val overrides = rawOverrides as? Map<*, *>
            ?: throw PackageImportException("Presentation-Eigenschaft 'overrides' muss ein YAML-Objekt sein.")
        return overrides.map { (rawId, rawRule) ->
            val id = rawId as? String
                ?: throw PackageImportException("Eine Presentation-Override-ID ist ungültig.")
            val rule = rawRule as? Map<*, *>
                ?: throw PackageImportException("Presentation-Override '$id' muss ein YAML-Objekt sein.")
            id to parser(rule)
        }.toMap()
    }

    private fun Map<*, *>.allowed(vararg names: String) {
        val unknown = keys.filterNot { it is String && it in names }.map(Any?::toString)
        if (unknown.isNotEmpty()) {
            throw PackageImportException("Unbekannte Presentation-Eigenschaft: ${unknown.sorted().joinToString()}")
        }
    }

    private fun Map<*, *>.objectValue(name: String): Map<*, *> {
        if (!containsKey(name)) return emptyMap<Any?, Any?>()
        return this[name] as? Map<*, *>
            ?: throw PackageImportException("Presentation-Eigenschaft '$name' muss ein YAML-Objekt sein.")
    }

    private fun Map<*, *>.string(name: String): String? {
        if (!containsKey(name)) return null
        return this[name] as? String
            ?: throw PackageImportException("Presentation-Eigenschaft '$name' muss Text sein.")
    }

    private fun Map<*, *>.boolean(name: String, default: Boolean): Boolean {
        if (!containsKey(name)) return default
        return this[name] as? Boolean
            ?: throw PackageImportException("Presentation-Eigenschaft '$name' muss Boolean sein.")
    }

    private fun Map<*, *>.optionalBoolean(name: String): Boolean? {
        if (!containsKey(name)) return null
        return this[name] as? Boolean
            ?: throw PackageImportException("Presentation-Eigenschaft '$name' muss Boolean sein.")
    }

    private fun <T : Enum<T>> Map<*, *>.enumValue(
        name: String,
        factory: (String) -> T,
        default: T
    ): T = if (containsKey(name)) parseEnum(name, this[name], factory) else default

    private fun <T : Enum<T>> Map<*, *>.optionalEnum(
        name: String,
        factory: (String) -> T
    ): T? = if (containsKey(name)) parseEnum(name, this[name], factory) else null

    private fun <T : Enum<T>> Map<*, *>.optionalEnumList(
        name: String,
        factory: (String) -> T
    ): List<T>? {
        if (!containsKey(name)) return null
        val values = this[name]
        if (values !is List<*>) {
            throw PackageImportException("Presentation-Eigenschaft '$name' muss eine Liste sein.")
        }
        val parsed = values.map { parseEnum(name, it, factory) }
        if (parsed.distinct().size != parsed.size) {
            throw PackageImportException("Presentation-Eigenschaft '$name' enthält doppelte Werte.")
        }
        return parsed
    }

    private fun <T : Enum<T>> parseEnum(name: String, raw: Any?, factory: (String) -> T): T {
        val value = raw as? String
            ?: throw PackageImportException("Presentation-Eigenschaft '$name' muss Text sein.")
        return runCatching { factory(value.uppercase(Locale.ROOT).replace('-', '_')) }
            .getOrElse {
                throw PackageImportException("Presentation-Eigenschaft '$name' enthält einen unbekannten Wert '$value'.")
            }
    }
}
