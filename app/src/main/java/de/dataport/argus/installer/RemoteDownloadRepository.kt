package de.dataport.argus.installer

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.ai.ModelImportRepository
import de.dataport.argus.data.repository.ArgusRepository
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class RemoteDownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
    private val modelImportRepository: ModelImportRepository,
    private val argusRepository: ArgusRepository
) {
    suspend fun downloadModel(
        plan: ModelInstallPlan,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        require(plan.available && plan.url != null) { plan.unavailableReason ?: "Model is unavailable." }
        val directory = File(context.cacheDir, "installer").apply { mkdirs() }
        val part = File(directory, "${plan.sha256}.part")
        try {
            downloadToPart(plan.url, part, plan.size, onProgress)
            check(sha256(part) == plan.sha256) { "The downloaded model checksum is invalid." }
            modelImportRepository.installFromFile(part, plan.sha256, plan.file, onProgress)
            part.delete()
            offsetFile(part).delete()
        } catch (failure: Throwable) {
            if (part.exists()) runCatching { writeOffset(part, part.length()) }
            if (failure !is kotlinx.coroutines.CancellationException && !part.exists()) {
                offsetFile(part).delete()
            }
            if (failure !is kotlinx.coroutines.CancellationException &&
                part.exists() && part.length() == plan.size
            ) {
                part.delete()
                offsetFile(part).delete()
            }
            throw failure
        }
    }

    suspend fun downloadPackage(
        asset: PackageInstallPlan,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        require(asset.available && asset.url != null && asset.checksumUrl != null) {
            asset.unavailableReason ?: "Package is unavailable."
        }
        val directory = File(context.cacheDir, "installer").apply { mkdirs() }
        val safeName = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val part = File(directory, "$safeName.part")
        try {
            val checksumBody = requestSmall(asset.checksumUrl)
            val expectedChecksum = asset.sha256
                ?: InstallerManifestParser.parseChecksum(checksumBody, asset.name)
            check(expectedChecksum == InstallerManifestParser.parseChecksum(checksumBody, asset.name)) {
                "The package checksum changed since the release was checked."
            }
            downloadToPart(asset.url, part, asset.size, onProgress)
            check(sha256(part) == expectedChecksum) { "The downloaded package checksum is invalid." }
            argusRepository.importPackageFile(part)
            part.delete()
            offsetFile(part).delete()
        } catch (failure: Throwable) {
            if (part.exists()) runCatching { writeOffset(part, part.length()) }
            if (failure !is kotlinx.coroutines.CancellationException &&
                part.exists() && part.length() == asset.size
            ) {
                part.delete()
                offsetFile(part).delete()
            }
            throw failure
        }
    }

    private suspend fun downloadToPart(
        url: String,
        part: File,
        expectedSize: Long,
        onProgress: (Long, Long) -> Unit
    ) {
        require(InstallerManifestParser.isAllowedHttpsUrl(url)) { "Download URL is not permitted." }
        var offset = readResumeOffset(part, expectedSize)
        if (offset == expectedSize) {
            onProgress(expectedSize, expectedSize)
            return
        }
        val request = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .apply { if (offset > 0) header("Range", "bytes=$offset-") }
            .build()
        client.newCall(request).await().use { response ->
            check(response.isSuccessful) { "Download failed with HTTP ${response.code}." }
            val mode = response.code
            when (mode) {
                206 -> {
                    val contentRange = response.header("Content-Range")
                        ?: error("A partial download is missing Content-Range.")
                    val match = Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(contentRange)
                        ?: error("Invalid Content-Range.")
                    val start = match.groupValues[1].toLong()
                    val end = match.groupValues[2].toLong()
                    val total = match.groupValues[3].toLong()
                    check(start == offset && total == expectedSize && end >= start && end < total) {
                        "The server returned an invalid resume range."
                    }
                }
                200 -> {
                    if (offset > 0) {
                        part.delete()
                        offset = 0
                    }
                    val declared = response.header("Content-Length")?.toLongOrNull()
                    if (declared != null) check(declared == expectedSize) {
                        "The download size does not match the installer manifest."
                    }
                }
                else -> error("The server returned an unsupported download response.")
            }
            val body = response.body ?: error("The download response is empty.")
            RandomAccessFile(part, "rw").use { output ->
                output.seek(offset)
                var written = offset
                var lastRecorded = written
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        check(written <= expectedSize) { "The server exceeded the expected download size." }
                        output.write(buffer, 0, read)
                        onProgress(written, expectedSize)
                        if (written - lastRecorded >= 1024 * 1024) {
                            writeOffset(part, written)
                            lastRecorded = written
                        }
                    }
                }
                output.fd.sync()
                check(written == expectedSize) { "The download ended before the expected size." }
            }
            onProgress(expectedSize, expectedSize)
            writeOffset(part, expectedSize)
        }
    }

    private suspend fun requestSmall(url: String): String {
        require(InstallerManifestParser.isAllowedHttpsUrl(url)) { "Checksum URL is not permitted." }
        client.newCall(Request.Builder().url(url).build()).await().use { response ->
            check(response.isSuccessful) { "Checksum download failed with HTTP ${response.code}." }
            val body = response.body ?: error("Checksum response is empty.")
            val declared = response.header("Content-Length")?.toLongOrNull()
            check(declared == null || declared <= 4096) { "Checksum response is too large." }
            return body.bytes().also { check(it.size <= 4096) { "Checksum response is too large." } }
                .toString(Charsets.UTF_8)
        }
    }

    private fun readResumeOffset(part: File, expectedSize: Long): Long {
        if (!part.exists()) return 0
        require(!java.nio.file.Files.isSymbolicLink(part.toPath())) { "Download temporary file is a symlink." }
        val actual = part.length()
        require(actual in 0..expectedSize) { "Download temporary file has an invalid size." }
        val recorded = runCatching { offsetFile(part).readText().trim().toLong() }.getOrNull()
        check(recorded == null || recorded <= actual) {
            "Download resume metadata does not match the partial file."
        }
        return actual
    }

    private fun writeOffset(part: File, offset: Long) {
        val file = offsetFile(part)
        check(!java.nio.file.Files.isSymbolicLink(file.toPath())) {
            "Download resume metadata is a symlink."
        }
        file.writeText(offset.toString())
    }

    private fun offsetFile(part: File) = File(part.parentFile, "${part.name}.offset")

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response) else response.close()
        }
    })
}
