package de.dataport.argus.ai

import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.KnowledgeFact
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.Section
import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ProposalToolTest {
    @Test
    fun `proposal tools are registered as proposal only`() {
        val registry = AppToolRegistry()

        assertEquals(
            ToolSideEffectClass.PROPOSAL_ONLY,
            registry.get("draftFinding")?.sideEffectClass
        )
        assertFalse(registry.validate(
            draftFindingInput(),
            proposalSkill(SkillOutputMode.GROUNDED_ANSWER)
        ).ok)
    }

    @Test
    fun `draft tool only captures a grounded proposal in memory`() {
        val tools = tools()
        val citationId = tools.searchKnowledge("Emissionsmessung Norm", 1).single()["factId"] as String

        tools.draftFinding(
            category = "Nachweis",
            text = "Emissionsmessung gemäß Norm 1 ist nachweisbar.",
            evidence = "Emissionsmessung gemäß Norm 1 ist nachweisbar.",
            sectionId = "section-1",
            questionId = "question-1",
            citationIds = listOf(citationId)
        )

        val snapshot = tools.snapshot()
        assertEquals(1, snapshot.proposals.size)
        assertTrue(snapshot.proposals.single().proposal is FindingProposal)
        assertEquals("inspection-1", snapshot.proposals.single().proposal.inspectionId)
        assertFalse(snapshot.proposals.single().proposal.proposalId.isBlank())
        assertTrue(snapshot.toolCalls.all { it.name != "saveFinding" })
    }

    @Test
    fun `draft rejects unknown references and uncited evidence`() {
        val tools = tools()
        val citationId = tools.searchKnowledge("Emissionsmessung Norm", 1).single()["factId"] as String

        assertThrows(IllegalStateException::class.java) {
            tools.draftFinding(
                category = "Nachweis",
                text = "Text",
                evidence = "Emissionsmessung Norm 1 ist nachweisbar",
                sectionId = "unknown",
                citationIds = listOf(citationId)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            tools.draftFinding(
                category = "Nachweis",
                text = "Text",
                evidence = "Emissionsmessung Norm 1 ist nachweisbar",
                sectionId = "section-1",
                citationIds = listOf("invented")
            )
        }
        assertTrue(tools.snapshot().proposals.isEmpty())
    }

    @Test
    fun `proposal execution is rejected when skill does not allow tool`() {
        val tools = tools(allowed = listOf(SkillTool.SEARCH_KNOWLEDGE))
        tools.searchKnowledge("Emissionsmessung", 1)

        assertThrows(IllegalStateException::class.java) {
            tools.draftFinding(
                category = "Nachweis",
                text = "Emissionsmessung ist nachweisbar",
                evidence = "Emissionsmessung ist nachweisbar",
                sectionId = "section-1",
                citationIds = listOf("fact-1")
            )
        }
    }

    private fun tools(
        allowed: List<SkillTool> = listOf(
            SkillTool.SEARCH_KNOWLEDGE,
            SkillTool.DRAFT_FINDING,
            SkillTool.DRAFT_FOLLOW_UP
        )
    ) = ReadOnlyAgentToolSet(
        packageData(),
        AiInspectionContext(
            inspectionId = "inspection-1",
            status = "open",
            responseCount = 0,
            answeredQuestionCount = 0,
            sectionCount = 1,
            questionCount = 1,
            completedSectionCount = 0,
            findingIds = setOf("finding-1")
        ),
        skill = proposalSkill().copy(allowedTools = allowed),
        requestId = "request-1"
    )

    private fun packageData() = ChecklistPackage(
        packageId = "package",
        packageVersion = "1",
        title = "Package",
        facilityId = "facility",
        facilityName = "Facility",
        location = "",
        permitNumber = "",
        checklistId = "checklist",
        checklistVersion = "1",
        sections = listOf(Section(
            "section-1",
            "Abschnitt",
            listOf(Question("question-1", "Messung vorhanden?", responseSchema = "text"))
        )),
        schemas = emptyMap(),
        knowledgeFacts = listOf(KnowledgeFact(
            id = "fact-1",
            title = "Emissionsmessung",
            summary = "Emissionsmessung gemäß Norm 1 ist nachweisbar.",
            category = "Umwelt",
            sourceTitle = "Fachquelle",
            publisher = "Behörde",
            sourceType = "law",
            applicability = "general",
            authorityLevel = 4,
            confidence = "high",
            evidenceHints = emptyList(),
            questionIds = listOf("question-1")
        )),
        databaseContract = "",
        mediaContract = ""
    )

    private fun proposalSkill(mode: SkillOutputMode = SkillOutputMode.PROPOSAL) = SkillDefinition(
        id = "proposal-test",
        baseSkillId = "inspection-proposal",
        label = "Proposal",
        description = "Proposal",
        intents = emptyList(),
        allowedTools = listOf(SkillTool.DRAFT_FINDING, SkillTool.DRAFT_FOLLOW_UP),
        citationRequired = true,
        guidelines = emptyList(),
        outputMode = mode,
        maxToolCalls = 4,
        maxClaims = 2
    )

    private fun draftFindingInput() = RegisteredToolInput.DraftFinding(
        category = "Nachweis",
        location = "",
        text = "Messung",
        evidence = "Messung",
        sectionId = "section-1",
        citationIds = listOf("fact-1")
    )
}
