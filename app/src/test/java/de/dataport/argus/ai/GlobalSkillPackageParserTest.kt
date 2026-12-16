package de.dataport.argus.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class GlobalSkillPackageParserTest {
    private val parser = GlobalSkillPackageParser()
    private val manifest = """
        schema_version: "1.0"
        package_id: argus_global
        version: "1.0"
        skills:
          - name: knowledge-grounding
            description: Ground local evidence.
            path: skills/knowledge-grounding/SKILL.md
    """.trimIndent()
    private val skill = """
        ---
        name: knowledge-grounding
        description: Ground local evidence.
        license: MIT
        compatibility: ARGUS Android offline; no network
        allowed-tools: searchKnowledge getInspectionContext
        metadata:
          version: "1.0"
          output-mode: grounded_answer
          max-tool-calls: "3"
          max-claims: "2"
          citation-required: "true"
        ---

        # Grounding

        Cite every claim.
    """.trimIndent()

    @Test
    fun `parses manifest frontmatter and bounded policy`() {
        val pkg = parser.parse(manifest, mapOf("skills/knowledge-grounding/SKILL.md" to skill))
        val parsed = parser.parseSkill(pkg.skills.single(), skill)
        assertEquals("knowledge-grounding", parsed.name)
        assertEquals(3, parsed.maxToolCalls)
        assertEquals(2, parsed.allowedTools.size)
    }

    @Test
    fun `rejects traversal unknown tools and mismatched frontmatter`() {
        assertThrows(IllegalArgumentException::class.java) {
            parser.parseManifest(manifest.replace(
                "skills/knowledge-grounding/SKILL.md",
                "../knowledge-grounding/SKILL.md"
            ))
        }
        assertThrows(IllegalArgumentException::class.java) {
            parser.parseSkill(
                parser.parseManifest(manifest).skills.single(),
                skill.replace("searchKnowledge", "executeScript")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            parser.parseSkill(
                parser.parseManifest(manifest).skills.single(),
                skill.replace("Ground local evidence.", "Different description.")
            )
        }
    }

    @Test
    fun `packaged global skills and registered tools are valid`() {
        val root = File("src/main/assets/skills")
        val manifestFile = File(root, "manifest.yaml")
        val pkg = parser.parseManifest(manifestFile.readText())
        val docs = pkg.skills.associate { it.path to File(root, it.path).readText() }
        assertEquals(3, parser.parse(manifestFile.readText(), docs).skills.size)
        AppToolRegistry().validateManifest(File(root, "tool-manifest.yaml").readText())
    }
}
