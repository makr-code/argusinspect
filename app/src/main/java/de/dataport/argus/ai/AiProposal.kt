package de.dataport.argus.ai

sealed interface AiProposal {
    val proposalId: String
    val citationIds: List<String>
    val evidence: String
    val sourceSkillId: String
    val requestId: String
    val inspectionId: String
    val createdAt: String
}

data class FindingProposal(
    val category: String,
    val location: String,
    val text: String,
    val operatorStatement: String = "",
    override val evidence: String = "",
    val assessment: String = "",
    val actionRequired: String = "",
    val responsible: String = "",
    val dueDate: String = "",
    val sectionId: String,
    val questionId: String? = null,
    override val proposalId: String,
    override val citationIds: List<String>,
    override val sourceSkillId: String,
    override val requestId: String,
    override val inspectionId: String,
    override val createdAt: String
) : AiProposal

data class FollowUpProposal(
    val kind: String,
    val title: String,
    val description: String,
    val responsible: String,
    val dueDate: String = "",
    val questionId: String? = null,
    val findingId: String? = null,
    override val proposalId: String,
    override val citationIds: List<String>,
    override val evidence: String,
    override val sourceSkillId: String,
    override val requestId: String,
    override val inspectionId: String,
    override val createdAt: String
) : AiProposal

data class ProposalEnvelope(
    val id: String,
    val type: String,
    val proposal: AiProposal
) {
    fun serializable(): Map<String, Any?> = linkedMapOf(
        "proposalId" to id,
        "type" to type,
        "requestId" to proposal.requestId,
        "sourceSkillId" to proposal.sourceSkillId,
        "inspectionId" to proposal.inspectionId,
        "createdAt" to proposal.createdAt,
        "citationIds" to proposal.citationIds,
        "evidence" to proposal.evidence,
        "proposal" to when (val value = proposal) {
            is FindingProposal -> linkedMapOf(
                "category" to value.category,
                "location" to value.location,
                "text" to value.text,
                "operatorStatement" to value.operatorStatement,
                "evidence" to value.evidence,
                "assessment" to value.assessment,
                "actionRequired" to value.actionRequired,
                "responsible" to value.responsible,
                "dueDate" to value.dueDate,
                "sectionId" to value.sectionId,
                "questionId" to value.questionId
            )
            is FollowUpProposal -> linkedMapOf(
                "kind" to value.kind,
                "title" to value.title,
                "description" to value.description,
                "responsible" to value.responsible,
                "dueDate" to value.dueDate,
                "questionId" to value.questionId,
                "findingId" to value.findingId
            )
        }
    )
}
