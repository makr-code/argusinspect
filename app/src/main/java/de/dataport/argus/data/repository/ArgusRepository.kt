package de.dataport.argus.data.repository

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.ChecklistDefinitionEntity
import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.parser.PackageParser
import de.dataport.argus.domain.model.ChecklistPackage
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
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
        savePackage(input.use(parser::readZip))
    }

    suspend fun importDemo() = withContext(Dispatchers.IO) {
        val files = PackageParser.requiredFiles.associateWith { name ->
            context.assets.open("demo_package/$name").bufferedReader().use { it.readText() }
        }
        savePackage(parser.parse(files))
    }

    private suspend fun savePackage(value: ChecklistPackage) {
        if (dao.getPackage(value.packageId, value.packageVersion) != null) {
            error("Diese Paketversion wurde bereits importiert.")
        }
        val json = Json.encodeToString(value)
        dao.insertPackageAndDefinition(
            ChecklistPackageEntity(value.packageId, value.packageVersion, value.title, Instant.now().toString(), json),
            ChecklistDefinitionEntity(value.checklistId, value.checklistVersion, value.packageId, value.packageVersion, json)
        )
    }
}
