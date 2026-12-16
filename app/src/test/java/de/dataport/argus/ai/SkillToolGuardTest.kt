package de.dataport.argus.ai

import de.dataport.argus.ai.retrieval.AiInspectionContext
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool
import org.junit.Assert.assertThrows
import org.junit.Test

class SkillToolGuardTest {
    private val packageData = ChecklistPackage(
        packageId = "package",
        packageVersion = "1",
        title = "Package",
        facilityId = "facility",
        facilityName = "Facility",
        location = "",
        permitNumber = "",
        checklistId = "checklist",
        checklistVersion = "1",
        sections = emptyList(),
        schemas = emptyMap(),
        databaseContract = "",
        mediaContract = ""
    )
    private val context = AiInspectionContext(
        status = "completed",
        responseCount = 0,
        answeredQuestionCount = 0,
        sectionCount = 0,
        questionCount = 0,
        completedSectionCount = 0
    )

    @Test
    fun rejectsToolNotAllowedBySkillBeforeReturningData() {
        val tools = toolSet(listOf(SkillTool.SEARCH_QUESTIONS), maxCalls = 2)

        assertThrows(IllegalStateException::class.java) {
            tools.searchKnowledge("genehmigung")
        }
    }

    @Test
    fun rejectsCallsAfterSkillBudgetIsExhausted() {
        val tools = toolSet(listOf(SkillTool.SEARCH_QUESTIONS), maxCalls = 1)
        tools.searchQuestions("anlage")

        assertThrows(IllegalStateException::class.java) {
            tools.searchQuestions("genehmigung")
        }
    }

    private fun toolSet(
        allowed: List<SkillTool>,
        maxCalls: Int
    ) = ReadOnlyAgentToolSet(
        packageData,
        context,
        skill = SkillDefinition(
            id = "test",
            label = "Test",
            description = "Test",
            intents = emptyList(),
            allowedTools = allowed,
            citationRequired = true,
            guidelines = emptyList(),
            outputMode = SkillOutputMode.GROUNDED_ANSWER,
            maxToolCalls = maxCalls,
            maxClaims = 2
        )
    )
}
