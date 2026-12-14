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
import de.dataport.argus.domain.model.ChecklistPackage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ArgusRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ArgusDao,
    private val parser: PackageParser
) {
    val packages = dao.packages()
    val inspections = dao.inspections()

    suspend fun importZip(uri: Uri) = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri)
            ?: error("Die Datei kann nicht geöffnet werden.")
        val mediaDirectory = File(context.filesDir, "package_media/${UUID.randomUUID()}")
        var saved = false
        try {
            val pkg = input.use { parser.readZip(it, mediaDirectory) }
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                savePackage(pkg)
                saved = true
            }
        } finally {
            if (!saved) mediaDirectory.deleteRecursively()
        }
    }

    suspend fun importDemo() = withContext(Dispatchers.IO) {
        val mediaDirectory = File(context.filesDir, "package_media/${UUID.randomUUID()}")
        var saved = false
        try {
            val pkg = ByteArrayOutputStream().use { archive ->
                ZipOutputStream(archive).use { zip ->
                    PackageParser.requiredFiles.sorted().forEach { name ->
                        zip.putNextEntry(ZipEntry(name))
                        context.assets.open("demo_package/$name").use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                    context.assets.list("demo_package/media").orEmpty().sorted().forEach { name ->
                        zip.putNextEntry(ZipEntry("media/$name"))
                        context.assets.open("demo_package/media/$name").use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                parser.readZip(ByteArrayInputStream(archive.toByteArray()), mediaDirectory)
            }
            savePackage(pkg)
            saved = true
        } finally {
            if (!saved) mediaDirectory.deleteRecursively()
        }
    }

    private suspend fun savePackage(value: ChecklistPackage) {
        if (dao.getPackage(value.packageId, value.packageVersion) != null) {
            error("Diese Paketversion wurde bereits importiert.")
        }
        val json = Json.encodeToString(value)
        dao.insertPackageAndDefinition(
            ChecklistPackageEntity(value.packageId, value.packageVersion, value.title, Instant.now().toString(), json),
            ChecklistDefinitionEntity(value.checklistId, value.checklistVersion, value.packageId, value.packageVersion, json),
            mapOf(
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
            },
            value.packageAnswers.map { answer ->
                ChecklistPackageAnswerEntity(
                    value.packageId, value.packageVersion, answer.questionId, answer.fieldId, answer.valueJson
                )
            }
        )
    }
}
