package de.dataport.argus.ai

import de.dataport.argus.ai.retrieval.ActiveQuestionContext
import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.ai.retrieval.KnowledgeCitation
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode

data class AiAnswer(
    val text: String,
    val citations: List<KnowledgeCitation>,
    val toolCalls: List<AiToolCall>,
    val abstained: Boolean,
    val skillId: String = "",
    val skillLabel: String = "",
    val outputMode: SkillOutputMode = SkillOutputMode.GROUNDED_ANSWER,
    val proposals: List<AiProposal> = emptyList()
)

data class AiAssistantRequest(
    val query: String,
    val packageData: ChecklistPackage,
    val inspectionContext: AiInspectionContext,
    val activeQuestion: ActiveQuestionContext? = null,
    val model: AiModelDescriptor,
    val skill: SkillDefinition,
    val requestId: String = java.util.UUID.randomUUID().toString()
)

interface AiAssistantRunner {
    suspend fun answer(request: AiAssistantRequest): AiAnswer
}
