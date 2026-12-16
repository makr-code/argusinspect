package de.dataport.argus.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.BuildConfig
import de.dataport.argus.installer.InstallerManifestParser
import java.io.File
import java.nio.file.Files
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
class AppUpdateRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient
) {
    suspend fun check(): AppUpdatePlan = withContext(Dispatchers.IO) {
        try {
            repeat(MAX_RELEASE_PAGES) { index ->
                val url = "$RELEASES_URL?per_page=100&page=${index + 1}"
                val result = client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@use AppUpdatePlan.Unavailable("network_unavailable")
                    }
                    val body = response.body?.string()
                        ?: return@use AppUpdatePlan.Unavailable("network_unavailable")
                    if (body.trim() == "[]") return@withContext AppUpdatePlan.Current
                    AppUpdateReleaseParser.parse(body, BuildConfig.VERSION_CODE)
                }
                when (result) {
                    is AppUpdatePlan.Available,
                    AppUpdatePlan.Current -> return@withContext result
                    is AppUpdatePlan.Unavailable -> Unit
                }
            }
            AppUpdatePlan.Unavailable("no_stable_app_release")
        } catch (_: Throwable) {
            AppUpdatePlan.Unavailable("network_unavailable")
        }
    }

    suspend fun prepare(
        asset: AppUpdateAsset,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): PreparedAppUpdate = withContext(Dispatchers.IO) {
        require(BuildConfig.VERSION_CODE < asset.versionCode) {
            "Das angebotene APK ist nicht neuer als die installierte App."
        }
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        check(!Files.isSymbolicLink(directory.toPath())) { "Der Update-Ordner ist ungültig." }
        val target = File(directory, safeFileName(asset.name))
        val part = File(directory, "${target.name}.part")
        check(!Files.isSymbolicLink(target.toPath()) && !Files.isSymbolicLink(part.toPath())) {
            "Update-Datei darf kein symbolischer Link sein."
        }
        val expectedSha = client.newCall(Request.Builder().url(asset.checksumUrl).build())
            .execute().use { response ->
                check(response.isSuccessful) { "Update-Prüfsumme konnte nicht geladen werden." }
                val declared = response.header("Content-Length")?.toLongOrNull()
                check(declared == null || declared <= 4096) {
                    "Update-Prüfsumme ist zu groß."
                }
                val body = response.body ?: error("Update-Prüfsumme fehlt.")
                val bytes = body.byteStream().use { input ->
                    val output = java.io.ByteArrayOutputStream(4096)
                    val buffer = ByteArray(1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        check(output.size() + count <= 4096) {
                            "Update-Prüfsumme ist zu groß."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                InstallerManifestParser.parseChecksum(
                    bytes.toString(Charsets.UTF_8),
                    asset.name
                )
            }
        client.newCall(
            Request.Builder()
                .url(asset.url)
                .header("Accept-Encoding", "identity")
                .build()
        ).execute().use { response ->
            check(response.isSuccessful) { "APK-Download fehlgeschlagen (${response.code})." }
            val declared = response.header("Content-Length")?.toLongOrNull()
            check(declared == null || declared == asset.size) {
                "APK-Größe stimmt nicht mit dem Release überein."
            }
            val body = response.body ?: error("APK-Download ist leer.")
            var written = 0L
            part.outputStream().use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        written += count
                        check(written <= asset.size) { "APK ist größer als im Release angegeben." }
                        output.write(buffer, 0, count)
                        onProgress(written, asset.size)
                    }
                }
                output.flush()
                output.fd.sync()
            }
            check(written == asset.size) { "APK-Download ist unvollständig." }
        }
        check(sha256(part).equals(expectedSha, ignoreCase = true)) {
            "APK-SHA-256 stimmt nicht mit dem Release überein."
        }
        validatePackage(part, asset)
        Files.deleteIfExists(target.toPath())
        try {
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(part.toPath(), target.toPath())
        }
        PreparedAppUpdate(asset, expectedSha, target.absolutePath)
    }

    fun discard(prepared: PreparedAppUpdate) {
        File(prepared.apkPath).takeIf { it.isFile }?.delete()
    }

    private fun validatePackage(apk: File, asset: AppUpdateAsset) {
        val packageInfo = packageManager().getPackageArchiveInfo(
            apk.absolutePath,
            PackageManager.GET_META_DATA or signingFlags()
        ) ?: error("APK ist kein lesbares Android-Paket.")
        check(packageInfo.packageName == context.packageName) {
            "Das APK gehört zu einer anderen Anwendung."
        }
        val longVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            packageInfo.versionCode.toLong()
        }
        check(longVersion == asset.versionCode.toLong()) {
            "APK-VersionCode weicht vom Release-Asset ab."
        }
        check(packageInfo.versionName == asset.versionName) {
            "APK-VersionName weicht vom Release-Tag ab."
        }
        val installed = installedPackageInfo()
        check(signatures(packageInfo).toSet() == signatures(installed).toSet()) {
            "Das APK wurde nicht mit dem ARGUS-Release-Schlüssel signiert."
        }
    }

    private fun installedPackageInfo(): PackageInfo = packageManager().getPackageInfo(
        context.packageName,
        signingFlags()
    )

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        }

    private fun signatures(info: PackageInfo): List<String> {
        val certificates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }.orEmpty()
        } else {
            @Suppress("DEPRECATION") info.signatures?.map { it.toByteArray() }.orEmpty()
        }
        return certificates.map {
            MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { byte ->
                "%02x".format(byte)
            }
        }
    }

    private fun packageManager(): PackageManager = context.packageManager

    private fun safeFileName(name: String): String =
        name.takeIf { it.matches(Regex("[A-Za-z0-9._-]+")) }
            ?: error("APK-Dateiname ist ungültig.")

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val RELEASES_URL =
            "https://api.github.com/repos/makr-code/argusinspect/releases"
        const val MAX_RELEASE_PAGES = 5
    }
}
