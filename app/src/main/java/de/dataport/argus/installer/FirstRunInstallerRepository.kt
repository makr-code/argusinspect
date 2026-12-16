package de.dataport.argus.installer

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.ai.AiModelCatalog
import de.dataport.argus.data.local.ArgusDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class ModelInstallPlan(
    val available: Boolean,
    val installed: Boolean,
    val file: String,
    val url: String?,
    val size: Long,
    val sha256: String,
    val license: String,
    val cardUrl: String,
    val unavailableReason: String? = null
)

data class PackageInstallPlan(
    val available: Boolean,
    val installed: Boolean = false,
    val releaseTag: String? = null,
    val name: String = "",
    val url: String? = null,
    val size: Long = 0,
    val checksumUrl: String? = null,
    val sha256: String? = null,
    val unavailableReason: String? = null
)

data class FirstRunInstallerPlan(
    val model: ModelInstallPlan,
    val packages: List<PackageInstallPlan>,
    val packageUnavailableReason: String? = null
)

@Singleton
class FirstRunInstallerRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
    private val modelCatalog: AiModelCatalog,
    private val dao: ArgusDao
) {
    private val preferences by lazy {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    suspend fun check(): FirstRunInstallerPlan = withContext(Dispatchers.IO) {
        val manifest = context.assets.open("installers/manifest.yaml").bufferedReader().use {
            InstallerManifestParser.parse(it.readText())
        }
        coroutineScope {
            val model = async { checkModel(manifest.model) }
            val packages = async { checkPackages(manifest.packages) }
            val packageResult = packages.await()
            FirstRunInstallerPlan(
                model.await(),
                packageResult.packages,
                packageResult.unavailableReason
            )
        }
    }

    fun canAutoCheck(): Boolean =
        !preferences.getBoolean(KEY_DISMISSED, false) &&
            System.currentTimeMillis() - preferences.getLong(KEY_LAST_CHECK, 0) >= AUTO_CHECK_INTERVAL_MS

    fun markChecked() {
        preferences.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
    }

    fun isLicenseAccepted(): Boolean = preferences.getBoolean(KEY_LICENSE_ACCEPTED, false)

    fun setLicenseAccepted(accepted: Boolean) {
        preferences.edit().putBoolean(KEY_LICENSE_ACCEPTED, accepted).apply()
    }

    fun dismiss() {
        preferences.edit()
            .putBoolean(KEY_DISMISSED, true)
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            .apply()
    }

    fun resetDismissal() {
        preferences.edit().putBoolean(KEY_DISMISSED, false).apply()
    }

    private suspend fun checkModel(model: InstallerModelManifest): ModelInstallPlan {
        val installed = modelCatalog.listModels().any {
            it.trustedSha256 == model.sha256 && it.byteSize == model.size
        }
        if (installed) {
            return ModelInstallPlan(
                true,
                true,
                model.file,
                model.url,
                model.size,
                model.sha256,
                model.license,
                model.cardUrl
            )
        }
        return try {
            client.newCall(
                Request.Builder().url(model.url).head().header("Accept-Encoding", "identity").build()
            ).await().use { response ->
                if (!response.isSuccessful) {
                    unavailableModel(model, "network_unavailable")
                } else {
                    val size = response.header("Content-Length")?.toLongOrNull()
                    if (size != null && size != model.size) unavailableModel(model, "size_mismatch")
                    else ModelInstallPlan(
                        true,
                        false,
                        model.file,
                        model.url,
                        model.size,
                        model.sha256,
                        model.license,
                        model.cardUrl
                    )
                }
            }
        } catch (_: Throwable) {
            unavailableModel(model, "network_unavailable")
        }
    }

    private suspend fun checkPackages(packages: InstallerPackageManifest): PackageCheckResult =
        try {
            client.newCall(Request.Builder().url(packages.endpoint).build()).await().use { response ->
                if (!response.isSuccessful) return@use PackageCheckResult(
                    unavailableReason = "network_unavailable"
                )
                val body = response.body?.string()
                    ?: return@use PackageCheckResult(unavailableReason = "network_unavailable")
                when (val result = ReleasePackagePlanParser.parse(body)) {
                    is ReleasePackageResult.Available -> {
                        val plans = buildList {
                            result.assets.forEach { asset ->
                                val packagePlan = packagePlan(asset) ?: return@forEach
                                add(packagePlan)
                            }
                        }
                        PackageCheckResult(
                            packages = plans,
                            unavailableReason = "no_package_asset".takeIf { plans.isEmpty() }
                        )
                    }
                    is ReleasePackageResult.Unavailable -> PackageCheckResult(
                        unavailableReason = result.reason
                    )
                }
            }
        } catch (_: Throwable) {
            PackageCheckResult(unavailableReason = "network_unavailable")
        }

    private suspend fun packagePlan(asset: PackageReleaseAsset): PackageInstallPlan? = try {
        client.newCall(Request.Builder().url(asset.checksumUrl).build()).await().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.bytes()?.takeIf { it.size <= 4096 } ?: return@use null
            val sha = InstallerManifestParser.parseChecksum(body.toString(Charsets.UTF_8), asset.name)
            val installed = dao.getPackageByArchiveSha256(sha)?.let {
                it.archivePath.isNotBlank() && java.io.File(it.archivePath).isFile
            } == true
            PackageInstallPlan(
                available = true,
                installed = installed,
                releaseTag = asset.releaseTag,
                name = asset.name,
                url = asset.url,
                size = asset.size,
                checksumUrl = asset.checksumUrl,
                sha256 = sha
            )
        }
    } catch (_: Throwable) {
        null
    }

    private fun unavailableModel(
        model: InstallerModelManifest,
        reason: String
    ) = ModelInstallPlan(
        false,
        false,
        model.file,
        null,
        model.size,
        model.sha256,
        model.license,
        model.cardUrl,
        reason
    )

    companion object {
        private const val PREFERENCES_NAME = "argus_installer_no_backup"
        private const val KEY_DISMISSED = "dismissed"
        private const val KEY_LAST_CHECK = "last_auto_check"
        private const val KEY_LICENSE_ACCEPTED = "license_accepted"
        private const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }

    private data class PackageCheckResult(
        val packages: List<PackageInstallPlan> = emptyList(),
        val unavailableReason: String? = null
    )
}
