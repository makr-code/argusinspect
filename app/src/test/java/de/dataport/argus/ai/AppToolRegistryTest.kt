package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppToolRegistryTest {
    private val registry = AppToolRegistry()
    private val skill = SkillDefinition(
        id = "test",
        baseSkillId = "read-only-research",
        label = "Test",
        description = "Test",
        intents = emptyList(),
        allowedTools = listOf(SkillTool.SEARCH_KNOWLEDGE),
        citationRequired = true,
        guidelines = emptyList(),
        outputMode = SkillOutputMode.GROUNDED_ANSWER,
        maxToolCalls = 1,
        maxClaims = 1
    )

    @Test
    fun `validates typed input and effective skill allowlist`() {
        assertTrue(registry.validate(
            RegisteredToolInput.Search("searchKnowledge", "query", 2),
            skill
        ).ok)
        val forbidden = registry.validate(
            RegisteredToolInput.None("listTags"),
            skill
        )
        assertFalse(forbidden.ok)
        assertEquals("TOOL_FORBIDDEN", forbidden.error?.code)
    }

    @Test
    fun `rejects scripts unknown tools and invalid schemas`() {
        assertFalse(registry.validate(
            RegisteredToolInput.None("executeScript"),
            skill
        ).ok)
        assertEquals("INVALID_INPUT", registry.validate(
            RegisteredToolInput.Search("searchKnowledge", "", 2),
            skill
        ).error?.code)
    }
}
