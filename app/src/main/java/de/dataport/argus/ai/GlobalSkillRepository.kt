package de.dataport.argus.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GlobalSkillRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val parser: GlobalSkillPackageParser,
    private val toolRegistry: AppToolRegistry
) {
    private val packageCache by lazy {
        toolRegistry.validateManifest(read(TOOL_MANIFEST))
        parser.parseManifest(read(MANIFEST))
    }
    private val skills = mutableMapOf<String, AgentSkill>()

    fun discover(): AgentSkillPackage = packageCache

    @Synchronized
    fun load(name: String): AgentSkill {
        skills[name]?.let { return it }
        val summary = packageCache.skills.singleOrNull { it.name == name }
            ?: throw IllegalArgumentException("Unknown global skill '$name'.")
        return parser.parseSkill(summary, read(summary.path)).also { skills[name] = it }
    }

    private fun read(path: String): String {
        require(path == path.removePrefix("/") && !path.contains("..")) { "Unsafe asset path." }
        return context.assets.open("skills/$path").bufferedReader().use { it.readText() }
    }

    private companion object {
        const val MANIFEST = "manifest.yaml"
        const val TOOL_MANIFEST = "tool-manifest.yaml"
    }
}
