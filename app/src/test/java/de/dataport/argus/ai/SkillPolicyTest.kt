package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillPolicyTest {
    @Test
    fun `local overlay cannot expand global policy`() {
        val global = agentSkill(
            tools = listOf(SkillTool.SEARCH_KNOWLEDGE),
            calls = 2,
            claims = 3,
            mode = SkillOutputMode.GROUNDED_ANSWER
        )
        val local = localSkill().copy(
            allowedTools = SkillTool.entries,
            maxToolCalls = 8,
            maxClaims = 8,
            citationRequired = false
        )
        val effective = SkillPolicy.constrain(global, local)
        assertEquals(listOf(SkillTool.SEARCH_KNOWLEDGE), effective.allowedTools)
        assertEquals(2, effective.maxToolCalls)
        assertEquals(3, effective.maxClaims)
        assertTrue(effective.citationRequired)
        assertEquals(SkillOutputMode.GROUNDED_ANSWER, effective.outputMode)
    }

    @Test
    fun `grounded global blocks local proposal mode`() {
        assertThrows(IllegalArgumentException::class.java) {
            SkillPolicy.constrain(
                agentSkill(),
                localSkill().copy(outputMode = SkillOutputMode.PROPOSAL)
            )
        }
    }

    @Test
    fun `local unknown base is rejected during selection`() {
        val pkg = AgentSkillPackage(
            "1.0",
            "argus_global",
            "1.0",
            listOf(AgentSkillSummary("read-only-research", "Research", "skills/read-only-research/SKILL.md"))
        )
        assertThrows(IllegalArgumentException::class.java) {
            SkillPolicy.select(pkg, { error("not reached") }, listOf(localSkill("other")), "topic")
        }
    }

    private fun agentSkill(
        tools: List<SkillTool> = listOf(SkillTool.SEARCH_KNOWLEDGE),
        calls: Int = 2,
        claims: Int = 3,
        mode: SkillOutputMode = SkillOutputMode.GROUNDED_ANSWER
    ) = AgentSkill(
        "read-only-research", "Research", "MIT", "offline", "1.0", tools,
        "Global instruction", mode, calls, claims, true
    )

    private fun localSkill(base: String = "read-only-research") = SkillDefinition(
        id = "local",
        baseSkillId = base,
        label = "Local",
        description = "Local topic",
        intents = listOf("topic"),
        allowedTools = listOf(SkillTool.SEARCH_KNOWLEDGE),
        citationRequired = true,
        guidelines = listOf("Local constraint"),
        outputMode = SkillOutputMode.GROUNDED_ANSWER,
        maxToolCalls = 2,
        maxClaims = 2
    )
}
