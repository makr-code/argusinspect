package de.dataport.argus.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
data class ChecklistPackage(
    val packageId: String,
    val packageVersion: String,
    val title: String,
    val facilityId: String,
    val facilityName: String,
    val location: String,
    val permitNumber: String,
    val checklistId: String,
    val checklistVersion: String,
    val sections: List<Section>,
    val schemas: Map<String, FieldSchema>,
    val tagCategories: List<TagCategory> = emptyList(),
    val knowledgeFacts: List<KnowledgeFact> = emptyList(),
    val skills: List<SkillDefinition> = emptyList(),
    val sectionContexts: Map<String, InspectionSectionContext> = emptyMap(),
    val measureUpdates: List<MeasureUpdate> = emptyList(),
    val packageAnswers: List<PackageAnswer> = emptyList(),
    val inspectionResults: InspectionResults? = null,
    val inspectionId: String = "",
    val inspectionStatus: String = "",
    val packagedMedia: List<PackageMedia> = emptyList(),
    val presentation: PresentationDefinition = defaultPresentationDefinition(),
    @Deprecated("Nur zur Deserialisierung bereits vorhandener Room-Arbeitskopien.")
    val uiDefinition: String = "",
    val databaseContract: String,
    val mediaContract: String
)

@Serializable
data class PackageAnswer(val questionId: String, val fieldId: String, val valueJson: String)

@Serializable
data class PackageMedia(
    val fileName: String,
    val mediaType: String,
    val localPath: String,
    val archivePath: String,
    val checksum: String = ""
)

@Serializable
data class Section(val id: String, val title: String, val questions: List<Question>)

@Serializable
data class Question(
    val id: String,
    val question: String,
    val authorityData: String = "",
    val legalReferences: List<String> = emptyList(),
    val tagRefs: List<String> = emptyList(),
    val responseSchema: String,
    val followUpSchema: String = "",
    val required: Boolean = false
)

@Serializable
data class TagCategory(
    val id: String,
    val label: String,
    val multiSelect: Boolean = true,
    val tags: List<TagDefinition>
)

@Serializable
data class TagDefinition(val id: String, val label: String)

@Serializable
data class FieldSchema(
    val type: String,
    val label: String = "",
    val options: List<String> = emptyList()
)

@Serializable
data class KnowledgeFact(
    val id: String,
    val title: String,
    val summary: String,
    val category: String,
    val sourceTitle: String,
    val publisher: String,
    val sourceUrl: String? = null,
    val normReference: String? = null,
    val sourceType: String,
    val retrievedAt: String? = null,
    val applicability: String,
    val authorityLevel: Int,
    val confidence: String,
    val evidenceHints: List<String>,
    val questionIds: List<String>
)

@Serializable
enum class SkillTool {
    @SerialName("searchKnowledge")
    SEARCH_KNOWLEDGE,
    @SerialName("searchQuestions")
    SEARCH_QUESTIONS,
    @SerialName("getInspectionContext")
    GET_INSPECTION_CONTEXT,
    @SerialName("listTags")
    LIST_TAGS,
    @SerialName("draftFinding")
    DRAFT_FINDING,
    @SerialName("draftFollowUp")
    DRAFT_FOLLOW_UP;

    val wireName: String
        get() = when (this) {
            SEARCH_KNOWLEDGE -> "searchKnowledge"
            SEARCH_QUESTIONS -> "searchQuestions"
            GET_INSPECTION_CONTEXT -> "getInspectionContext"
            LIST_TAGS -> "listTags"
            DRAFT_FINDING -> "draftFinding"
            DRAFT_FOLLOW_UP -> "draftFollowUp"
        }

    companion object {
        fun fromWireName(value: String): SkillTool =
            entries.firstOrNull { it.wireName == value }
                ?: throw IllegalArgumentException("Unknown tool '$value'.")
    }
}

@Serializable
enum class SkillOutputMode {
    @SerialName("grounded_answer")
    GROUNDED_ANSWER,
    @SerialName("proposal")
    PROPOSAL
}

@Serializable
data class SkillDefinition(
    val id: String,
    val baseSkillId: String = "",
    val label: String,
    val description: String,
    val intents: List<String>,
    val allowedTools: List<SkillTool>,
    val citationRequired: Boolean,
    val requiredCitationCategories: List<String> = emptyList(),
    val requiredCitationSourceTypes: List<String> = emptyList(),
    val globalGuidelines: List<String> = emptyList(),
    val guidelines: List<String>,
    val outputMode: SkillOutputMode,
    val maxToolCalls: Int,
    val maxClaims: Int
)
