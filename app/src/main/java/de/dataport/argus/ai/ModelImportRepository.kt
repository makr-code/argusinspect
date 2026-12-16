package de.dataport.argus.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class ImportedModel(
    val descriptor: AiModelDescriptor,
    val sha256: String
)

@Singleton
class ModelImportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AiModelCatalog
) {
    suspend fun importModel(
        uri: Uri,
        expectedSha256: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): ImportedModel = withContext(Dispatchers.IO) {
        val normalizedExpectedSha256 = normalizeSha256(expectedSha256)
        val requestedName = displayName(uri)
        require(requestedName.endsWith(".litertlm", ignoreCase = true)) {
            "Nur Dateien mit der Endung .litertlm sind zulässig."
        }
        val resolver = context.contentResolver
        val expectedSize = resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        require(expectedSize < 0 || expectedSize in 1..MAX_AI_MODEL_BYTES) {
            "Das Modell ist größer als 8 GiB."
        }

        val directory = catalog.directory()
        val targetName = uniqueTargetName(directory, sanitizeFileName(requestedName))
        val target = File(directory, targetName)
        val temporary = Files.createTempFile(
            directory.toPath(),
            ".$targetName.",
            ".importing"
        ).toFile()
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        try {
            resolver.openInputStream(uri)?.use { input ->
                Files.newOutputStream(
                    temporary.toPath(),
                    StandardOpenOption.TRUNCATE_EXISTING
                ).buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        copied += read
                        check(copied <= MAX_AI_MODEL_BYTES) { "Das Modell ist größer als 8 GiB." }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        onProgress(copied, expectedSize.coerceAtLeast(copied))
                    }
                }
            } ?: error("Die ausgewählte Datei kann nicht gelesen werden.")

            check(copied > 0) { "Das Modell ist leer." }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualSha256 == normalizedExpectedSha256) {
                "Die SHA-256-Prüfsumme des Modells stimmt nicht überein."
            }
            moveAtomically(temporary, target)
            val descriptor = catalog.findModel(target.name)
                ?: error("Das importierte Modell konnte nicht indiziert werden.")
            ImportedModel(
                descriptor.copy(source = "saf-import"),
                actualSha256
            )
        } catch (failure: Throwable) {
            Files.deleteIfExists(temporary.toPath())
            throw failure
        }
    }

    suspend fun deleteModel(modelId: String) = withContext(Dispatchers.IO) {
        val model = catalog.findModel(modelId) ?: return@withContext
        val file = File(model.path)
        val directory = catalog.directory()
        check(
            file.canonicalFile.parentFile == directory.canonicalFile
        ) { "Das Modell liegt außerhalb des privaten Modellverzeichnisses." }
        check(!Files.isSymbolicLink(file.toPath())) { "Symbolische Links werden nicht gelöscht." }
        check(file.delete()) { "Das Modell konnte nicht gelöscht werden." }
    }

    private fun displayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0).orEmpty()
            }
        return uri.lastPathSegment.orEmpty()
    }

    private fun sanitizeFileName(value: String): String =
        value.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_', '.')
            .ifBlank { "model.litertlm" }
            .take(120)
            .let { if (it.endsWith(".litertlm", true)) it else "$it.litertlm" }

    private fun uniqueTargetName(directory: File, original: String): String {
        var candidate = original
        var counter = 1
        while (File(directory, candidate).exists()) {
            val base = original.removeSuffix(".litertlm")
            candidate = "${base}_${counter++}.litertlm"
        }
        return candidate
    }

    private fun moveAtomically(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath())
        }
    }

    companion object {
        private val SHA256_PATTERN = Regex("[0-9a-f]{64}")

        internal fun isValidSha256(value: String): Boolean =
            SHA256_PATTERN.matches(value.trim().lowercase())

        internal fun normalizeSha256(value: String): String =
            value.trim().lowercase().also {
                require(SHA256_PATTERN.matches(it)) {
                    "Die erwartete SHA-256-Prüfsumme muss aus 64 Hexadezimalzeichen bestehen."
                }
            }
    }
}
