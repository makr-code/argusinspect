package de.dataport.argus.installer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

data class PackageReleaseAsset(
    val releaseTag: String,
    val name: String,
    val url: String,
    val size: Long,
    val checksumUrl: String
)

sealed interface ReleasePackageResult {
    data class Available(val assets: List<PackageReleaseAsset>) : ReleasePackageResult
    data class Unavailable(val reason: String) : ReleasePackageResult
}

object ReleasePackagePlanParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(content: String): ReleasePackageResult {
        require(content.length <= 2 * 1024 * 1024) { "Release response is too large." }
        val releases = json.parseToJsonElement(content) as? JsonArray
            ?: return ReleasePackageResult.Unavailable("invalid_release_response")
        val stable = releases.mapNotNull { it as? JsonObject }.firstOrNull {
            it.boolean("draft") != true && it.boolean("prerelease") != true
        } ?: return ReleasePackageResult.Unavailable(
            if (releases.isEmpty()) "no_release" else "no_stable_release"
        )
        val tag = stable.text("tag_name") ?: return ReleasePackageResult.Unavailable("invalid_release_response")
        val assets = stable.array("assets").orEmpty().mapNotNull { it as? JsonObject }
        val packages = assets.filter { asset ->
            asset.text("name").orEmpty().let { name ->
                val lower = name.lowercase()
                name.endsWith(".arguspkg.zip", ignoreCase = true) &&
                    !lower.contains("source") &&
                    !lower.startsWith("app.") &&
                    !lower.contains("-app-") &&
                    !lower.contains("_app_") &&
                    !lower.contains(".apk") &&
                    !lower.contains("backup")
            }
        }
        val available = packages.sortedBy { it.text("name") }.mapNotNull { asset ->
            val name = asset.text("name") ?: return@mapNotNull null
            val checksum = assets.firstOrNull { it.text("name") == "$name.sha256" }
                ?: return@mapNotNull null
            val url = asset.text("browser_download_url") ?: return@mapNotNull null
            val checksumUrl = checksum.text("browser_download_url") ?: return@mapNotNull null
            if (!InstallerManifestParser.isAllowedHttpsUrl(url) ||
                !InstallerManifestParser.isAllowedHttpsUrl(checksumUrl)
            ) return@mapNotNull null
            val size = asset.long("size") ?: return@mapNotNull null
            if (size !in 1..MAX_PACKAGE_BYTES) return@mapNotNull null
            PackageReleaseAsset(tag, name, url, size, checksumUrl)
        }
        return if (available.isEmpty()) {
            ReleasePackageResult.Unavailable("no_package_asset")
        } else {
            ReleasePackageResult.Available(available)
        }
    }
}

private fun JsonObject.text(name: String): String? =
    (get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.long(name: String): Long? =
    (get(name) as? JsonPrimitive)?.longOrNull

private fun JsonObject.boolean(name: String): Boolean? =
    (get(name) as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.array(name: String): List<JsonElement>? =
    (get(name) as? JsonArray)

private const val MAX_PACKAGE_BYTES = 200L * 1024L * 1024L
