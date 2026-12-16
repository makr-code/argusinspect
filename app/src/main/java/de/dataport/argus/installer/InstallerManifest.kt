package de.dataport.argus.installer

import java.net.URI
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

data class InstallerManifest(
    val model: InstallerModelManifest,
    val packages: InstallerPackageManifest
)

data class InstallerModelManifest(
    val repository: String,
    val file: String,
    val revision: String,
    val url: String,
    val size: Long,
    val sha256: String,
    val license: String,
    val cardUrl: String
)

data class InstallerPackageManifest(
    val endpoint: String,
    val assetFilter: String,
    val validatePackage: Boolean
)

object InstallerManifestParser {
    fun parse(content: String): InstallerManifest {
        require(content.length <= 64 * 1024) { "Installer manifest is too large." }
        val root = Load(
            LoadSettings.builder()
                .setAllowDuplicateKeys(false)
                .setMaxAliasesForCollections(0)
                .build()
        ).loadFromString(content) as? Map<*, *> ?: error("Installer manifest must be a mapping.")
        keys(root, setOf("schema", "model", "packages"))
        require(number(root["schema"]) == 1L) { "Unsupported installer manifest schema." }

        val model = mapping(root["model"], "model")
        keys(model, setOf("source", "repository", "file", "revision", "url", "size", "sha256", "license", "card_url"))
        require(text(model["source"]) == "huggingface") { "Unsupported model source." }
        val revision = text(model["revision"])
        require(Regex("[0-9a-f]{40}").matches(revision)) { "Model revision must be a full Git commit." }
        val repository = text(model["repository"])
        val file = text(model["file"])
        val url = text(model["url"])
        val cardUrl = text(model["card_url"])
        validateHttps(url, setOf("huggingface.co"))
        validateHttps(cardUrl, setOf("huggingface.co"))
        require(URI(url).path.contains("/resolve/$revision/")) { "Model URL is not pinned to its revision." }
        require(URI(url).path.endsWith("/$file")) { "Model URL does not name the manifest file." }
        require(URI(cardUrl).path == "/$repository") { "Model card URL does not match the repository." }
        require(file.endsWith(".litertlm") && !file.contains('/') && !file.contains('\\')) {
            "Model file is invalid."
        }
        val size = number(model["size"])
        require(size in 1..MAX_INSTALL_SIZE) { "Model size is invalid." }
        val sha256 = text(model["sha256"]).lowercase()
        require(Regex("[0-9a-f]{64}").matches(sha256)) { "Model SHA-256 is invalid." }

        val packages = mapping(root["packages"], "packages")
        keys(
            packages,
            setOf(
                "source",
                "endpoint",
                "asset_filter",
                "require_companion_sha256",
                "validate_package"
            )
        )
        require(text(packages["source"]) == "github-releases") { "Unsupported package source." }
        require(packages["require_companion_sha256"] == true) {
            "Package SHA-256 companions are required."
        }
        require(packages["validate_package"] == true) { "Package validation is required." }
        val endpoint = text(packages["endpoint"])
        validateHttps(endpoint, setOf("api.github.com"))
        require(endpoint.removeSuffix("/").matches(Regex("https://api\\.github\\.com/repos/makr-code/argusinspect/releases"))) {
            "Package release endpoint is not permitted."
        }
        require(text(packages["asset_filter"]) == "*.arguspkg.zip") {
            "Unsupported package asset filter."
        }
        return InstallerManifest(
            InstallerModelManifest(
                repository,
                file,
                revision,
                url,
                size,
                sha256,
                text(model["license"]),
                cardUrl
            ),
            InstallerPackageManifest(endpoint, "*.arguspkg.zip", true)
        )
    }

    fun isAllowedHttpsUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && (uri.port == -1 || uri.port == 443) &&
            isAllowedHost(uri.host.orEmpty())
    }.getOrDefault(false)

    fun parseChecksum(content: String, expectedName: String): String {
        require(content.length <= 4096) { "Checksum sidecar is too large." }
        val line = content.lineSequence().map(String::trim).firstOrNull { it.isNotEmpty() }
            ?: error("Checksum sidecar is empty.")
        val hash = line.substringBefore(' ').substringBefore('\t').lowercase()
        require(Regex("[0-9a-f]{64}").matches(hash)) { "Checksum sidecar has no valid SHA-256." }
        val remainder = line.substring(hash.length).trim().removePrefix("*")
        require(remainder.isEmpty() || remainder == expectedName) {
            "Checksum sidecar names a different asset."
        }
        return hash
    }

    private fun validateHttps(value: String, hosts: Set<String>) {
        val uri = runCatching { URI(value) }.getOrElse { error("Invalid installer URL.") }
        require(uri.scheme == "https" && !uri.isOpaque && uri.userInfo == null) {
            "Installer URLs must use HTTPS."
        }
        require(uri.host in hosts) { "Installer URL host is not permitted." }
    }

    internal fun isAllowedHost(host: String): Boolean =
        host == "huggingface.co" ||
            host == "api.github.com" ||
            host == "github.com" ||
            host.endsWith(".hf.co") ||
            host.endsWith(".githubusercontent.com") ||
            host.endsWith(".amazonaws.com")

    private fun keys(value: Map<*, *>, expected: Set<String>) {
        require(value.keys.map { it as? String ?: error("Mapping key is not text.") }.toSet() == expected) {
            "Installer manifest has unknown or missing fields."
        }
    }

    private fun mapping(value: Any?, name: String): Map<*, *> =
        value as? Map<*, *> ?: error("Installer manifest $name must be a mapping.")

    private fun text(value: Any?): String =
        (value as? String)?.takeIf { it.isNotBlank() } ?: error("Installer manifest value must be text.")

    private fun number(value: Any?): Long = when (value) {
        is Int -> value.toLong()
        is Long -> value
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: error("Installer manifest number is invalid.")
        else -> error("Installer manifest number is invalid.")
    }
}

private const val MAX_INSTALL_SIZE = 8L * 1024L * 1024L * 1024L
