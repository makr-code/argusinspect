package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillDefinition
import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SkillMatcherTest {
    private val permit = skill("permit", listOf("genehmigung", "bescheid"))
    private val safety = skill("safety", listOf("sicherheit", "emission"))

    @Test
    fun `matches highest bounded keyword score deterministically`() {
        assertEquals(permit, SkillMatcher.match(listOf(safety, permit), "Welche Auflagen stehen im Bescheid?"))
        assertEquals(safety, SkillMatcher.match(listOf(safety, permit), "Emission und Sicherheit prüfen"))
        assertNull(SkillMatcher.match(listOf(safety, permit), "Nur eine allgemeine Frage"))
    }

    @Test
    fun `uses stable id order for ties`() {
        val a = skill("a", listOf("anlage"))
        val b = skill("b", listOf("anlage"))
        assertEquals(a, SkillMatcher.match(listOf(b, a), "Anlage"))
    }

    private fun skill(id: String, intents: List<String>) = SkillDefinition(
        id = id,
        label = id,
        description = id,
        intents = intents,
        allowedTools = listOf(SkillTool.SEARCH_KNOWLEDGE),
        citationRequired = true,
        guidelines = listOf("Keine Annahmen"),
        outputMode = SkillOutputMode.GROUNDED_ANSWER,
        maxToolCalls = 2,
        maxClaims = 2
    )
}
