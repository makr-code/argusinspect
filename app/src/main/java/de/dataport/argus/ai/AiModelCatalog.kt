package de.dataport.argus.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

const val MAX_AI_MODEL_BYTES = 8L * 1024L * 1024L * 1024L

@Singleton
class AiModelCatalog @Inject constructor(
    @ApplicationContext context: Context
) {
    private val filesDirectory = context.filesDir

    fun listModels(): List<AiModelDescriptor> =
        scanModels(directory())

    fun findModel(id: String): AiModelDescriptor? =
        listModels().firstOrNull { it.id == id }

    internal fun directory(): File = prepareDirectory(filesDirectory)

    companion object {
        internal fun prepareDirectory(filesDirectory: File): File {
            val canonicalFilesDirectory = filesDirectory.canonicalFile
            val directory = File(filesDirectory, "models")
            check(!Files.isSymbolicLink(directory.toPath())) {
                "Das Modellverzeichnis darf kein symbolischer Link sein."
            }
            if (!directory.exists()) {
                check(directory.mkdirs()) { "Das Modellverzeichnis konnte nicht erstellt werden." }
            }
            check(directory.isDirectory) { "Das Modellverzeichnis ist ungültig." }
            check(!Files.isSymbolicLink(directory.toPath())) {
                "Das Modellverzeichnis darf kein symbolischer Link sein."
            }
            val canonicalDirectory = directory.canonicalFile
            check(canonicalDirectory.parentFile == canonicalFilesDirectory) {
                "Das Modellverzeichnis muss direkt im privaten App-Speicher liegen."
            }
            canonicalDirectory.listFiles()
                .orEmpty()
                .filter {
                    it.isFile &&
                        it.name.endsWith(".litertlm.sha256", ignoreCase = true) &&
                        !Files.isSymbolicLink(it.toPath()) &&
                        !File(
                            canonicalDirectory,
                            it.name.removeSuffix(".sha256")
                        ).exists()
                }
                .forEach { runCatching { it.delete() } }
            return canonicalDirectory
        }

        fun scanModels(directory: File): List<AiModelDescriptor> {
            if (Files.isSymbolicLink(directory.toPath())) return emptyList()
            if (!directory.isDirectory) return emptyList()
            return directory.listFiles()
                .orEmpty()
                .asSequence()
                .filter(::isEligibleModelFile)
                .sortedBy { it.name.lowercase() }
                .map { file ->
                    AiModelDescriptor(
                        id = file.name,
                        displayName = file.nameWithoutExtension,
                        path = file.absolutePath,
                        fileName = file.name,
                        byteSize = file.length(),
                        source = "private-files-directory",
                        trustedSha256 = readTrustedSha256(file)
                    )
                }
                .toList()
        }

        internal fun sidecarFile(modelFile: File): File =
            File(modelFile.parentFile, "${modelFile.name}.sha256")

        internal fun readTrustedSha256(modelFile: File): String? {
            val sidecar = sidecarFile(modelFile)
            if (!sidecar.isFile || Files.isSymbolicLink(sidecar.toPath())) return null
            val value = runCatching { sidecar.readText().trim().lowercase() }.getOrNull()
            return value?.takeIf(ModelImportRepository::isValidSha256)
        }

        private fun isEligibleModelFile(file: File): Boolean =
            file.isFile &&
                file.canRead() &&
                file.name.endsWith(".litertlm", ignoreCase = true) &&
                !Files.isSymbolicLink(file.toPath())
    }
}
