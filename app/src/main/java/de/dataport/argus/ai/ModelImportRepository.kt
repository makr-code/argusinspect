package de.dataport.argus.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    suspend fun installFromFile(
        source: File,
        expectedSha256: String,
        name: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): ImportedModel = withContext(Dispatchers.IO) {
        require(source.isFile && !Files.isSymbolicLink(source.toPath())) {
            "Die heruntergeladene Modelldatei ist ungültig."
        }
        val normalizedExpectedSha256 = normalizeSha256(expectedSha256)
        val requestedName = sanitizeFileName(name)
        require(requestedName.endsWith(".litertlm", ignoreCase = true)) {
            "Nur Dateien mit der Endung .litertlm sind zulässig."
        }
        val expectedSize = source.length()
        require(expectedSize in 1..MAX_AI_MODEL_BYTES) {
            "Das Modell ist leer oder größer als 8 GiB."
        }
        catalog.listModels().firstOrNull { it.trustedSha256 == normalizedExpectedSha256 }?.let {
            return@withContext ImportedModel(it, normalizedExpectedSha256)
        }

        val directory = catalog.directory()
        val targetName = uniqueTargetName(directory, requestedName)
        val target = File(directory, targetName)
        val sidecarTarget = AiModelCatalog.sidecarFile(target)
        val sidecarTemporary = Files.createTempFile(
            directory.toPath(),
            ".$targetName.",
            ".sha256.importing"
        ).toFile()
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        var modelMoved = false
        try {
            source.inputStream().buffered().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    copied += read
                    check(copied <= expectedSize) { "Die Modelldatei wurde während der Installation verändert." }
                    digest.update(buffer, 0, read)
                    onProgress(copied, expectedSize)
                }
            }
            check(copied == expectedSize && copied > 0) {
                "Die Modelldatei konnte nicht vollständig gelesen werden."
            }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualSha256 == normalizedExpectedSha256) {
                "Die SHA-256-Prüfsumme des Modells stimmt nicht überein."
            }
            writeTrustedSidecar(sidecarTemporary, actualSha256)
            moveAtomically(sidecarTemporary, sidecarTarget)
            moveAtomically(source, target)
            modelMoved = true
            val descriptor = checkNotNull(catalog.findModel(target.name)) {
                "Das installierte Modell konnte nicht indiziert werden."
            }
            ImportedModel(descriptor.copy(source = "installer"), actualSha256)
        } catch (failure: Throwable) {
            Files.deleteIfExists(sidecarTemporary.toPath())
            Files.deleteIfExists(sidecarTarget.toPath())
            if (modelMoved) Files.deleteIfExists(target.toPath())
            if (!target.exists()) Files.deleteIfExists(sidecarTarget.toPath())
            throw failure
        }
    }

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
        val sidecarTarget = AiModelCatalog.sidecarFile(target)
        val temporary = Files.createTempFile(
            directory.toPath(),
            ".$targetName.",
            ".importing"
        ).toFile()
        val sidecarTemporary = Files.createTempFile(
            directory.toPath(),
            ".$targetName.",
            ".sha256.importing"
        ).toFile()
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        var modelMoved = false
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
            writeTrustedSidecar(sidecarTemporary, actualSha256)
            moveAtomically(temporary, target)
            modelMoved = true
            moveAtomically(sidecarTemporary, sidecarTarget)
            val descriptor = catalog.findModel(target.name)
                ?: error("Das importierte Modell konnte nicht indiziert werden.")
            check(descriptor.trustedSha256 == actualSha256) {
                "Die vertrauenswürdige Modellprüfsumme konnte nicht gespeichert werden."
            }
            ImportedModel(
                descriptor.copy(source = "saf-import"),
                actualSha256
            )
        } catch (failure: Throwable) {
            Files.deleteIfExists(temporary.toPath())
            Files.deleteIfExists(sidecarTemporary.toPath())
            Files.deleteIfExists(sidecarTarget.toPath())
            if (modelMoved) Files.deleteIfExists(target.toPath())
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
        deleteModelFiles(file)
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
        while (File(directory, candidate).exists() ||
            AiModelCatalog.sidecarFile(File(directory, candidate)).exists()
        ) {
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

        internal fun writeTrustedSidecar(sidecar: File, sha256: String) {
            sidecar.writeText("${normalizeSha256(sha256)}\n")
        }

        internal fun deleteModelFiles(modelFile: File) {
            val sidecar = AiModelCatalog.sidecarFile(modelFile)
            check(!Files.isSymbolicLink(modelFile.toPath())) {
                "Symbolische Links werden nicht gelöscht."
            }
            if (Files.exists(sidecar.toPath())) {
                check(!Files.isSymbolicLink(sidecar.toPath())) {
                    "Die Modellprüfsumme darf kein symbolischer Link sein."
                }
            }
            check(modelFile.delete()) { "Das Modell konnte nicht gelöscht werden." }
            if (Files.exists(sidecar.toPath())) {
                check(sidecar.delete()) { "Die Modellprüfsumme konnte nicht gelöscht werden." }
            }
        }
    }
}
