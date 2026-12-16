package de.dataport.argus.ai

import de.dataport.argus.ai.retrieval.ActiveQuestionContext
import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.ai.retrieval.KnowledgeCitation
import de.dataport.argus.domain.model.ChecklistPackage

data class AiAnswer(
    val text: String,
    val citations: List<KnowledgeCitation>,
    val toolCalls: List<AiToolCall>,
    val abstained: Boolean
)

data class AiAssistantRequest(
    val query: String,
    val packageData: ChecklistPackage,
    val inspectionContext: AiInspectionContext,
    val activeQuestion: ActiveQuestionContext? = null,
    val model: AiModelDescriptor
)

interface AiAssistantRunner {
    suspend fun answer(request: AiAssistantRequest): AiAnswer
}
