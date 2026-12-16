package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.SkillOutputMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SkillDefinitionParserTest {
    private val parser = SkillDefinitionParser()
    private val valid = """
        schema_version: "1.0"
        skills:
          - id: research
            label: Recherche
            description: Paketgebundene Recherche
            intents:
              - genehmigung
            allowed_tools:
              - searchKnowledge
            citation_required: true
            required_citation_source_types:
              - law
            guidelines:
              - Keine Rechtsberatung
            output_mode: grounded_answer
            max_tool_calls: 3
            max_claims: 2
    """.trimIndent()

    @Test
    fun `parses strict skill definition`() {
        val skill = parser.parse(valid).single()
        assertEquals("research", skill.id)
        assertEquals("read-only-research", skill.baseSkillId)
        assertEquals(SkillOutputMode.GROUNDED_ANSWER, skill.outputMode)
        assertEquals(listOf("law"), skill.requiredCitationSourceTypes)
    }

    @Test
    fun `rejects duplicate ids unknown tools and excessive budgets`() {
        assertThrows(PackageImportException::class.java) {
            parser.parse(valid + "\n" + valid.substringAfter("skills:\n").trimEnd())
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(valid.replace("searchKnowledge", "saveInspection"))
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(valid.replace("max_tool_calls: 3", "max_tool_calls: 9"))
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(valid.replace(
                "label: Recherche",
                "base_skill: external-skill\n    label: Recherche"
            ))
        }
    }
}
