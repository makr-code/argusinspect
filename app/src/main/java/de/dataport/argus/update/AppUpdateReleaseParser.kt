package de.dataport.argus.update

import de.dataport.argus.installer.InstallerManifestParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

object AppUpdateReleaseParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val apkName = Regex(
        "argus-(\\d+(?:\\.\\d+){1,2})-(\\d+)\\.apk",
        RegexOption.IGNORE_CASE
    )

    fun parse(content: String, currentVersionCode: Int): AppUpdatePlan {
        require(content.length <= 2 * 1024 * 1024) { "Release response is too large." }
        val element = json.parseToJsonElement(content)
        val releases = (element as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?: (element as? JsonObject)?.let(::listOf)
            ?: return AppUpdatePlan.Unavailable("invalid_release_response")
        val candidateReleases = releases.filter {
            it.boolean("draft") != true &&
                it.boolean("prerelease") != true &&
                it.text("tag_name")?.startsWith("v") == true
        }
        if (candidateReleases.isEmpty()) return AppUpdatePlan.Unavailable(
            if (releases.isEmpty()) "no_release" else "no_stable_app_release"
        )
        candidateReleases.forEach { release ->
            val tag = release.text("tag_name") ?: return@forEach
            val versionName = tag.removePrefix("v")
            val assets = release.array("assets").orEmpty().mapNotNull { it as? JsonObject }
            val candidates = assets.mapNotNull { apk ->
            val name = apk.text("name") ?: return@mapNotNull null
            val match = apkName.matchEntire(name) ?: return@mapNotNull null
            if (match.groupValues[1] != versionName) return@mapNotNull null
            val versionCode = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val checksum = assets.firstOrNull { it.text("name") == "$name.sha256" }
                ?: return@mapNotNull null
            val url = apk.text("browser_download_url") ?: return@mapNotNull null
            val checksumUrl = checksum.text("browser_download_url") ?: return@mapNotNull null
            if (!InstallerManifestParser.isAllowedHttpsUrl(url) ||
                !InstallerManifestParser.isAllowedHttpsUrl(checksumUrl)
            ) return@mapNotNull null
            val size = apk.long("size") ?: return@mapNotNull null
            if (size !in 1..MAX_APK_BYTES) return@mapNotNull null
            AppUpdateAsset(
                tag,
                versionName,
                versionCode,
                name,
                url,
                size,
                checksumUrl,
                release.text("html_url").orEmpty()
            )
            }.sortedWith(compareByDescending<AppUpdateAsset> { it.versionCode }.thenBy { it.name })
            if (candidates.isNotEmpty()) {
                return candidates.first()
                    .takeIf { it.versionCode > currentVersionCode }
                    ?.let(AppUpdatePlan::Available)
                    ?: AppUpdatePlan.Current
            }
        }
        return AppUpdatePlan.Unavailable("no_stable_app_release")
    }
}

private fun JsonObject.text(name: String): String? =
    (get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.long(name: String): Long? =
    (get(name) as? JsonPrimitive)?.longOrNull

private fun JsonObject.boolean(name: String): Boolean? =
    (get(name) as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.array(name: String): List<kotlinx.serialization.json.JsonElement>? =
    (get(name) as? JsonArray)?.toList()

private const val MAX_APK_BYTES = 500L * 1024L * 1024L
