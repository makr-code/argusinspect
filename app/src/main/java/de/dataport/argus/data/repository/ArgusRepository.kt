package de.dataport.argus.data.repository

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.ChecklistPackageAnswerEntity
import de.dataport.argus.data.local.ChecklistDefinitionEntity
import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.PackageMetadataEntity
import de.dataport.argus.data.parser.PackageParser
import de.dataport.argus.diagnostics.DiagnosticDetailValue
import de.dataport.argus.diagnostics.DiagnosticLogger
import de.dataport.argus.diagnostics.DiagnosticOperation
import de.dataport.argus.domain.model.ChecklistPackage
import de.dataport.argus.security.InspectionEnvelope
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ArgusRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ArgusDao,
    private val parser: PackageParser,
    private val diagnosticLogger: DiagnosticLogger
) {
    private val importMutex = Mutex()
    val packages = dao.packages()
    val inspections = dao.inspections()

    suspend fun isEncryptedPackage(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            InspectionEnvelope.isEnvelope(input)
        } ?: error("Die Datei kann nicht geöffnet werden.")
    }

    suspend fun importPackageFile(file: File): Unit = diagnosticLogger.track(
        DiagnosticOperation.PACKAGE_IMPORT,
        listOf(
            DiagnosticDetailValue.sourceFile(),
            DiagnosticDetailValue.packageFormatArgusZip()
        )
    ) {
        withContext(Dispatchers.IO) {
            require(file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath())) {
                "Das heruntergeladene Paketarchiv ist ungültig."
            }
            require(file.length() in 1..MAX_SOURCE_ARCHIVE_BYTES) {
                "Das ZIP-Paket ist leer oder zu groß."
            }
            importArchive(file)
        }
    }

    suspend fun importZip(uri: Uri, password: CharArray? = null): Unit = diagnosticLogger.track(
        DiagnosticOperation.PACKAGE_IMPORT,
        listOf(
            DiagnosticDetailValue.sourceFile(),
            DiagnosticDetailValue.packageFormatArgusZip()
        )
    ) {
        withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Die Datei kann nicht geöffnet werden.")
            val stagedArchive = File(context.cacheDir, "package-import-${UUID.randomUUID()}.zip")
            try {
                BufferedInputStream(input).use { source ->
                    source.mark(InspectionEnvelopeMagicLength)
                    val encrypted = InspectionEnvelope.isEnvelope(source)
                    source.reset()
                    if (encrypted && password == null) {
                        throw EncryptedPackagePasswordRequiredException()
                    }
                    stagedArchive.outputStream().use { staged ->
                        if (encrypted) {
                            InspectionEnvelope.decode(source, staged, requireNotNull(password))
                        } else {
                            copySourceArchive(source, staged)
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                importArchive(stagedArchive)
            } finally {
                stagedArchive.delete()
            }
        }
    }

    suspend fun importDemo(working: Boolean = false): Unit = diagnosticLogger.track(
        DiagnosticOperation.PACKAGE_IMPORT,
        listOf(
            DiagnosticDetailValue.sourceDemo(),
            DiagnosticDetailValue.packageFormatArgusZip()
        )
    ) {
        withContext(Dispatchers.IO) {
            val stagedArchive = File(context.cacheDir, "demo-package-${UUID.randomUUID()}.zip")
            try {
                val bytes = ByteArrayOutputStream().use { archive ->
                    ZipOutputStream(archive).use { zip ->
                        addAssetTree(zip, if (working) "demo_working" else "demo_package", "")
                    }
                    archive.toByteArray()
                }
                stagedArchive.writeBytes(bytes)
                importArchive(stagedArchive)
            } finally {
                stagedArchive.delete()
            }
        }
    }

    private fun addAssetTree(zip: ZipOutputStream, assetPath: String, archivePath: String) {
        val children = context.assets.list(assetPath).orEmpty().sorted()
        if (children.isEmpty()) {
            zip.putNextEntry(ZipEntry(archivePath))
            context.assets.open(assetPath).use { it.copyTo(zip) }
            zip.closeEntry()
            return
        }
        children.forEach { child ->
            addAssetTree(
                zip,
                "$assetPath/$child",
                if (archivePath.isEmpty()) child else "$archivePath/$child"
            )
        }
    }

    private suspend fun importArchive(archive: File) {
        val mediaDirectory = File(context.filesDir, "package_media/${UUID.randomUUID()}")
        var saved = false
        try {
            val pkg = archive.inputStream().use { parser.readZip(it, mediaDirectory) }
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                importMutex.withLock { savePackage(pkg, archive) }
                saved = true
            }
        } finally {
            if (!saved) mediaDirectory.deleteRecursively()
        }
    }

    private suspend fun savePackage(value: ChecklistPackage, sourceArchive: File) {
        val digest = sha256(sourceArchive)
        val existing = dao.getPackage(value.packageId, value.packageVersion)
        if (existing != null && (existing.archivePath.isNotBlank() || existing.archiveSha256.isNotBlank())) {
            if (existing.archiveSha256 == digest &&
                existing.archivePath.isNotBlank() &&
                File(existing.archivePath).isFile
            ) {
                return
            }
            error("Diese Paketversion wurde bereits importiert.")
        }
        val archiveDirectory = File(context.filesDir, "packages").apply {
            check(exists() || mkdirs()) { "Der Paketarchivordner kann nicht erstellt werden." }
        }
        val archive = File(archiveDirectory, "$digest.zip")
        if (archive.exists()) {
            check(sha256(archive) == digest) { "Das vorhandene Paketarchiv ist beschädigt." }
        } else {
            val temporary = File(archiveDirectory, "${digest}.${UUID.randomUUID()}.tmp")
            try {
                sourceArchive.copyTo(temporary)
                check(sha256(temporary) == digest) {
                    "Das Paketarchiv konnte nicht vollständig kopiert werden."
                }
                check(temporary.setReadOnly()) {
                    "Das Paketarchiv kann nicht unveränderbar abgelegt werden."
                }
                check(temporary.renameTo(archive)) {
                    "Das Paketarchiv kann nicht atomar veröffentlicht werden."
                }
            } finally {
                temporary.delete()
            }
        }
        val json = Json.encodeToString(value)
        val packageEntity = ChecklistPackageEntity(
            value.packageId,
            value.packageVersion,
            value.title,
            Instant.now().toString(),
            json,
            archive.absolutePath,
            digest
        )
        val definition = ChecklistDefinitionEntity(
            value.checklistId, value.checklistVersion, value.packageId, value.packageVersion, json
        )
        val metadata = mapOf(
            "package_id" to value.packageId,
            "package_version" to value.packageVersion,
            "title" to value.title,
            "facility_id" to value.facilityId,
            "facility_name" to value.facilityName,
            "location" to value.location,
            "permit_number" to value.permitNumber,
            "checklist_id" to value.checklistId,
            "checklist_version" to value.checklistVersion
        ).map { (key, metadataValue) ->
            PackageMetadataEntity(value.packageId, value.packageVersion, key, metadataValue)
        }
        val answers = value.packageAnswers.map { answer ->
            ChecklistPackageAnswerEntity(
                value.packageId, value.packageVersion, answer.questionId, answer.fieldId, answer.valueJson
            )
        }
        if (existing == null) {
            dao.insertPackageAndDefinition(packageEntity, definition, metadata, answers)
        } else {
            dao.attachV2Package(packageEntity, definition, metadata, answers)
        }
    }

    private fun sha256(file: File): String = file.inputStream().use { input ->
        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) error("Das Paketarchiv kann nicht gelesen werden.")
            sha.update(buffer, 0, read)
        }
        sha.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun copySourceArchive(source: java.io.InputStream, target: java.io.OutputStream) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var size = 0L
        while (true) {
            val read = source.read(buffer)
            if (read < 0) break
            if (read == 0) error("Das Paketarchiv kann nicht gelesen werden.")
            size += read
            require(size <= MAX_SOURCE_ARCHIVE_BYTES) { "Das ZIP-Paket ist zu groß." }
            target.write(buffer, 0, read)
        }
    }
}

private const val MAX_SOURCE_ARCHIVE_BYTES = 200L * 1024 * 1024
private const val InspectionEnvelopeMagicLength = 8

class EncryptedPackagePasswordRequiredException : Exception(
    "Für dieses Paket wird ein Passwort benötigt."
)
