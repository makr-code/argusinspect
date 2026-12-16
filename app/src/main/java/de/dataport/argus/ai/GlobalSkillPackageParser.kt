package de.dataport.argus.ai

import de.dataport.argus.domain.model.SkillOutputMode
import de.dataport.argus.domain.model.SkillTool
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import javax.inject.Inject

class GlobalSkillPackageParser @Inject constructor(
    private val toolRegistry: AppToolRegistry
) {
    constructor() : this(AppToolRegistry())

    fun parse(manifest: String, skillDocs: Map<String, String>): AgentSkillPackage {
        val pkg = parseManifest(manifest)
        if (skillDocs.keys != pkg.skills.mapTo(mutableSetOf()) { it.path }) {
            throw IllegalArgumentException("Global skill documents do not match the manifest.")
        }
        pkg.skills.forEach { summary ->
            parseSkill(summary, skillDocs.getValue(summary.path))
        }
        return pkg
    }

    fun parseManifest(content: String): AgentSkillPackage {
        val root = yaml(content)
        exactKeys(root, "schema_version", "package_id", "version", "skills")
        val items = root.list("skills").takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Manifest must contain skills.")
        val skills = items.mapIndexed { index, value ->
            val item = value as? Map<*, *> ?: throw IllegalArgumentException("Invalid skill entry ${index + 1}.")
            exactKeys(item, "name", "description", "path")
            val name = item.string("name")
            require(NAME.matches(name) && name.length <= 64) { "Invalid Agent Skill name '$name'." }
            val description = item.string("description").also {
                require(it.length <= 1024) { "Skill description exceeds 1024 characters." }
            }
            val path = item.string("path")
            require(path == "skills/$name/SKILL.md") {
                "Skill '$name' must use the canonical path skills/$name/SKILL.md."
            }
            AgentSkillSummary(name, description, path)
        }
        require(skills.map { it.name }.distinct().size == skills.size) {
            "Duplicate Agent Skill name."
        }
        require(root.string("schema_version") == "1.0") { "Unsupported skill manifest schema." }
        require(root.string("package_id") == "argus_global") { "Unexpected global package id." }
        return AgentSkillPackage(
            root.string("schema_version"),
            root.string("package_id"),
            root.string("version"),
            skills
        )
    }

    fun parseSkill(summary: AgentSkillSummary, document: String): AgentSkill {
        val normalized = document.replace("\r\n", "\n")
        require(normalized.startsWith("---\n")) { "SKILL.md requires YAML frontmatter." }
        val end = normalized.indexOf("\n---", 4)
        require(end >= 0) { "SKILL.md requires YAML frontmatter." }
        val metadata = yaml(normalized.substring(4, end))
        val body = normalized.substring(end + 4).trim()
        exactKeys(
            metadata, "name", "description", "license", "compatibility",
            "allowed-tools", "metadata"
        )
        require(metadata.string("name") == summary.name) { "Frontmatter name does not match manifest." }
        require(metadata.string("description") == summary.description) {
            "Frontmatter description does not match manifest."
        }
        require(metadata.string("license") == "MIT") { "App skills must use the MIT license." }
        require(metadata.string("compatibility") == "ARGUS Android offline; no network") {
            "Global skills must remain offline and app-owned."
        }
        require(body.isNotBlank() && body.lineSequence().count() <= 500) {
            "SKILL.md body must contain 1-500 lines."
        }
        val extra = metadata["metadata"] as? Map<*, *>
            ?: throw IllegalArgumentException("Agent Skill metadata is required.")
        exactKeys(extra, "version", "output-mode", "max-tool-calls", "max-claims", "citation-required")
        val tools = metadata.string("allowed-tools").split(WHITESPACE)
            .filter { it.isNotBlank() }
            .map { toolId ->
                require(toolRegistry.contains(toolId)) { "Unknown registered tool '$toolId'." }
                SkillTool.fromWireName(toolId)
            }
        require(tools.isNotEmpty() && tools.distinct().size == tools.size) {
            "allowed-tools must contain unique registered tool ids."
        }
        val outputMode = when (extra.string("output-mode")) {
            "grounded_answer" -> SkillOutputMode.GROUNDED_ANSWER
            "proposal" -> SkillOutputMode.PROPOSAL
            else -> throw IllegalArgumentException("Invalid output-mode.")
        }
        val maxCalls = extra.int("max-tool-calls", 1, 8)
        val maxClaims = extra.int("max-claims", 1, 8)
        val citationRequired = when (extra.string("citation-required")) {
            "true" -> true
            "false" -> false
            else -> throw IllegalArgumentException("citation-required must be true or false.")
        }
        return AgentSkill(
            summary.name,
            summary.description,
            metadata.string("license"),
            metadata.string("compatibility"),
            extra.string("version"),
            tools,
            body,
            outputMode,
            maxCalls,
            maxClaims,
            citationRequired
        )
    }

    private fun yaml(content: String): Map<*, *> =
        (Load(
            LoadSettings.builder()
                .setAllowDuplicateKeys(false)
                .setMaxAliasesForCollections(0)
                .setCodePointLimit(2 * 1024 * 1024)
                .build()
        ).loadFromString(content) as? Map<*, *>)
            ?: throw IllegalArgumentException("YAML must contain an object.")

    private fun exactKeys(map: Map<*, *>, vararg keys: String) {
        require(map.keys.all { it in keys }) { "Unknown global skill property." }
    }

    private fun Map<*, *>.string(key: String): String =
        (this[key] as? String)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Field '$key' is required.")

    private fun Map<*, *>.list(key: String): List<*> =
        this[key] as? List<*> ?: throw IllegalArgumentException("Field '$key' must be a list.")

    private fun Map<*, *>.int(key: String, min: Int, max: Int): Int {
        val value = string(key).toIntOrNull() ?: throw IllegalArgumentException("Field '$key' must be an integer.")
        require(value in min..max) { "Field '$key' is outside $min..$max." }
        return value
    }

    private companion object {
        val NAME = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
        val WHITESPACE = Regex("\\s+")
    }
}
