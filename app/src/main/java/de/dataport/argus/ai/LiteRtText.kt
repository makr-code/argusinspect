package de.dataport.argus.ai

import android.os.Build
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Message

internal fun Message.argusText(): String {
    val content = contents.contents
        .filterIsInstance<Content.Text>()
        .joinToString("") { it.text }
    if (content.isNotEmpty()) return content
    return channels.asSequence()
        .filterNot { (name, _) -> name in INTERNAL_CHANNELS }
        .sortedBy { (name, _) ->
            when (name.lowercase()) {
                "final" -> 0
                "answer" -> 1
                "response" -> 2
                else -> 3
            }
        }
        .mapNotNull { (_, value) -> value.takeIf { it.isNotBlank() } }
        .firstOrNull()
        .orEmpty()
}

internal fun liteRtCpuThreadCount(): Int =
    if (Build.FINGERPRINT.contains("emulator", ignoreCase = true) ||
        Build.FINGERPRINT.contains("generic", ignoreCase = true) ||
        Build.MODEL.contains("sdk_gphone", ignoreCase = true)
    ) 2
    else Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

private val INTERNAL_CHANNELS = setOf(
    "analysis",
    "reasoning",
    "reasoning_content",
    "thought",
    "thinking"
)
