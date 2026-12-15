package de.dataport.argus.domain.model

import kotlinx.serialization.Serializable

fun defaultPresentationDefinition() = PresentationDefinition(
    schemaVersion = "1.0",
    inspection = InspectionPresentationDefinition()
)

@Serializable
enum class SectionLayout {
    ACCORDION,
    SEQUENTIAL
}

@Serializable
enum class PresentationContainer {
    CARD,
    PLAIN
}

@Serializable
enum class QuestionLayout {
    EXPANDED,
    COMPACT
}

@Serializable
enum class DisclosurePresentation {
    HIDDEN,
    COLLAPSIBLE,
    EXPANDED
}

@Serializable
enum class FollowUpPresentation {
    HIDDEN,
    INLINE,
    INLINE_WHEN_DEVIATION
}

@Serializable
enum class SectionSummaryField {
    STATUS,
    PROGRESS,
    DEVIATIONS,
    NOT_CHECKABLE,
    FINDINGS
}

@Serializable
enum class MediaActionPresentation {
    PHOTO,
    VIDEO,
    DOCUMENT,
    VOICE
}

@Serializable
enum class QuestionBadge {
    NONE,
    FOLLOW_UP
}

@Serializable
enum class PresentationPriority {
    NORMAL,
    HIGH
}

@Serializable
enum class HistoricalNoticePlacement {
    BEFORE_QUESTIONS,
    AFTER_QUESTIONS
}

@Serializable
data class PresentationDefinition(
    val schemaVersion: String,
    val inspection: InspectionPresentationDefinition,
    val sectionDefaults: SectionPresentationRule = SectionPresentationRule(),
    val sectionOverrides: Map<String, SectionPresentationRule> = emptyMap(),
    val questionDefaults: QuestionPresentationRule = QuestionPresentationRule(),
    val questionOverrides: Map<String, QuestionPresentationRule> = emptyMap()
)

@Serializable
data class InspectionPresentationDefinition(
    val sectionLayout: SectionLayout = SectionLayout.ACCORDION,
    val sectionDefaultExpanded: Boolean = false,
    val reviewFieldId: String? = null
)

@Serializable
data class SectionPresentationRule(
    val container: PresentationContainer? = null,
    val initiallyExpanded: Boolean? = null,
    val summaryFields: List<SectionSummaryField>? = null,
    val historicalNoticePlacement: HistoricalNoticePlacement? = null,
    val historicalNoticeCollapsible: Boolean? = null,
    val historicalNoticeInitiallyExpanded: Boolean? = null
)

@Serializable
data class QuestionPresentationRule(
    val container: PresentationContainer? = null,
    val layout: QuestionLayout? = null,
    val authorityData: DisclosurePresentation? = null,
    val legalReferences: DisclosurePresentation? = null,
    val followUp: FollowUpPresentation? = null,
    val mediaActions: List<MediaActionPresentation>? = null,
    val badge: QuestionBadge? = null,
    val priority: PresentationPriority? = null
)

data class InspectionPresentationPlan(
    val sectionLayout: SectionLayout,
    val sections: Map<String, ResolvedSectionPresentation>,
    val questions: Map<String, ResolvedQuestionPresentation>
)

data class ResolvedSectionPresentation(
    val container: PresentationContainer,
    val initiallyExpanded: Boolean,
    val summaryFields: List<SectionSummaryField>,
    val historicalNoticePlacement: HistoricalNoticePlacement,
    val historicalNoticeCollapsible: Boolean,
    val historicalNoticeInitiallyExpanded: Boolean
)

data class ResolvedQuestionPresentation(
    val container: PresentationContainer,
    val layout: QuestionLayout = QuestionLayout.EXPANDED,
    val authorityData: DisclosurePresentation,
    val legalReferences: DisclosurePresentation,
    val followUp: FollowUpPresentation,
    val mediaActions: Set<MediaActionPresentation>,
    val badge: QuestionBadge,
    val priority: PresentationPriority
)

fun ChecklistPackage.presentationPlan(): InspectionPresentationPlan {
    val sectionDefaults = ResolvedSectionPresentation(
        container = presentation.sectionDefaults.container ?: PresentationContainer.PLAIN,
        initiallyExpanded = presentation.sectionDefaults.initiallyExpanded
            ?: presentation.inspection.sectionDefaultExpanded,
        summaryFields = presentation.sectionDefaults.summaryFields
            ?: listOf(
                SectionSummaryField.STATUS,
                SectionSummaryField.PROGRESS,
                SectionSummaryField.DEVIATIONS,
                SectionSummaryField.NOT_CHECKABLE,
                SectionSummaryField.FINDINGS
            ),
        historicalNoticePlacement = presentation.sectionDefaults.historicalNoticePlacement
            ?: HistoricalNoticePlacement.BEFORE_QUESTIONS,
        historicalNoticeCollapsible = presentation.sectionDefaults.historicalNoticeCollapsible ?: true,
        historicalNoticeInitiallyExpanded =
            presentation.sectionDefaults.historicalNoticeInitiallyExpanded ?: false
    )
    val questionDefaults = ResolvedQuestionPresentation(
        container = presentation.questionDefaults.container ?: PresentationContainer.CARD,
        layout = presentation.questionDefaults.layout ?: QuestionLayout.EXPANDED,
        authorityData = presentation.questionDefaults.authorityData ?: DisclosurePresentation.COLLAPSIBLE,
        legalReferences = presentation.questionDefaults.legalReferences ?: DisclosurePresentation.COLLAPSIBLE,
        followUp = presentation.questionDefaults.followUp ?: FollowUpPresentation.INLINE_WHEN_DEVIATION,
        mediaActions = presentation.questionDefaults.mediaActions?.toSet()
            ?: MediaActionPresentation.entries.toSet(),
        badge = presentation.questionDefaults.badge ?: QuestionBadge.NONE,
        priority = presentation.questionDefaults.priority ?: PresentationPriority.NORMAL
    )
    return InspectionPresentationPlan(
        sectionLayout = presentation.inspection.sectionLayout,
        sections = sections.associate { section ->
            val override = presentation.sectionOverrides[section.id]
            section.id to ResolvedSectionPresentation(
                container = override?.container ?: sectionDefaults.container,
                initiallyExpanded = override?.initiallyExpanded ?: sectionDefaults.initiallyExpanded,
                summaryFields = override?.summaryFields ?: sectionDefaults.summaryFields,
                historicalNoticePlacement = override?.historicalNoticePlacement
                    ?: sectionDefaults.historicalNoticePlacement,
                historicalNoticeCollapsible = override?.historicalNoticeCollapsible
                    ?: sectionDefaults.historicalNoticeCollapsible,
                historicalNoticeInitiallyExpanded = override?.historicalNoticeInitiallyExpanded
                    ?: sectionDefaults.historicalNoticeInitiallyExpanded
            )
        },
        questions = sections.flatMap { it.questions }.associate { question ->
            val override = presentation.questionOverrides[question.id]
            question.id to ResolvedQuestionPresentation(
                container = override?.container ?: questionDefaults.container,
                layout = override?.layout ?: questionDefaults.layout,
                authorityData = override?.authorityData ?: questionDefaults.authorityData,
                legalReferences = override?.legalReferences ?: questionDefaults.legalReferences,
                followUp = override?.followUp ?: questionDefaults.followUp,
                mediaActions = override?.mediaActions?.toSet() ?: questionDefaults.mediaActions,
                badge = override?.badge ?: questionDefaults.badge,
                priority = override?.priority ?: questionDefaults.priority
            )
        }
    )
}
