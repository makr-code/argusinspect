package de.dataport.argus.backup

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.Room
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.BuildConfig
import de.dataport.argus.data.local.ArgusDatabase
import de.dataport.argus.security.InspectionEnvelope
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Creates an encrypted logical backup. The database and files are staged in app-private
 * storage before the final envelope is copied to [output]. Restore validates and stages
 * all data while the live Room database remains open; the startup bootstrap atomically
 * swaps the staged data into place after the process is terminated.
 *
 * A process-local lock serializes snapshots. The Room connection remains open; VACUUM INTO
 * creates a committed, standalone SQLite snapshot of the current database contents.
 */
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: ArgusDatabase
) {
    suspend fun createBackup(password: CharArray, output: Uri) = withContext(Dispatchers.IO) {
        require(password.size >= InspectionEnvelope.PASSWORD_MIN_LENGTH) {
            "Das Passwort muss mindestens ${InspectionEnvelope.PASSWORD_MIN_LENGTH} Zeichen lang sein."
        }
        val stage = File(context.cacheDir, "backup-${UUID.randomUUID()}").apply {
            check(mkdir()) { "Backup staging directory cannot be created" }
        }
        val operationContext = currentCoroutineContext()
        try {
            synchronized(processLock) {
                operationContext.ensureActive()
                val databaseSnapshot = File(stage, "argus.db")
                vacuumSnapshot(databaseSnapshot)
                val archive = File(stage, "backup.zip")
                BackupArchive.create(context.filesDir, databaseSnapshot, archive, BuildConfig.VERSION_NAME)
                operationContext.ensureActive()
                BackupArchive.validate(archive, stage, ::validateDatabaseSchema)
                operationContext.ensureActive()

                val encrypted = File(stage, "backup.argusenc")
                archive.inputStream().buffered().use { input ->
                    encrypted.outputStream().buffered().use { target ->
                        InspectionEnvelope.encode(input, target, archive.length(), password)
                    }
                }
                encrypted.inputStream().buffered().use { input ->
                    val target = context.contentResolver.openOutputStream(output, "wt")
                        ?: error("Backup output cannot be opened")
                    target.use { destination ->
                        input.copyTo(destination)
                    }
                }
            }
        } finally {
            password.fill(0.toChar())
            stage.deleteRecursively()
        }
    }

    suspend fun restore(uri: Uri, password: CharArray) = withContext(Dispatchers.IO) {
        require(password.size >= InspectionEnvelope.PASSWORD_MIN_LENGTH) {
            "Das Passwort muss mindestens ${InspectionEnvelope.PASSWORD_MIN_LENGTH} Zeichen lang sein."
        }
        require(resolveDisplayName(uri)?.endsWith(BACKUP_SUFFIX, ignoreCase = true) == true) {
            "Bitte eine .$BACKUP_SUFFIX-Datei auswählen."
        }
        val operation = File(context.cacheDir, "restore-${UUID.randomUUID()}").apply {
            check(mkdir()) { "Restore staging directory cannot be created" }
        }
        val operationContext = currentCoroutineContext()
        try {
            synchronized(processLock) {
                operationContext.ensureActive()
                val archive = File(operation, "decrypted.zip")
                val input = context.contentResolver.openInputStream(uri)
                    ?: error("Sicherungsdatei kann nicht geöffnet werden")
                input.buffered().use { source ->
                    archive.outputStream().buffered().use { output ->
                        InspectionEnvelope.decode(source, output, password)
                    }
                }
                password.fill(0.toChar())
                operationContext.ensureActive()
                val extracted = BackupArchive.extractAndValidate(
                    archive,
                    File(operation, "extracted"),
                    ::validateDatabaseSchema
                )
                operationContext.ensureActive()
                BackupPathMapper(context.filesDir, extracted.filesDirectory)
                    .rewriteDatabase(extracted.database)
                validateDatabaseSchema(extracted.database)
                operationContext.ensureActive()
                archive.delete()
                BackupRestoreBootstrap.prepare(context, operation, extracted)
            }
        } finally {
            password.fill(0.toChar())
            operation.deleteRecursively()
        }
    }

    private fun vacuumSnapshot(target: File) {
        require(!target.exists()) { "Backup database snapshot already exists" }
        val path = target.canonicalPath.replace("'", "''")
        database.openHelper.writableDatabase.query("VACUUM INTO '$path'").use { }
        require(target.isFile && target.length() > 0) { "Database snapshot was not created" }
    }

    internal fun validateDatabaseSchema(file: File) {
        require(file.canonicalFile != context.getDatabasePath("argus.db").canonicalFile) {
            "The live application database cannot be validated as a backup"
        }
        require(file.isFile) { "Backup database is missing" }
        val validation = Room.databaseBuilder(
            context.applicationContext,
            ArgusDatabase::class.java,
            file.absolutePath
        ).build()
        try {
            val db = validation.openHelper.writableDatabase
            require(db.version == BackupArchive.DATABASE_SCHEMA) {
                "Backup database schema is unsupported"
            }
            db.query("PRAGMA integrity_check").use { cursor ->
                require(
                    cursor.moveToFirst() &&
                        cursor.getString(0) == "ok" &&
                        !cursor.moveToNext()
                ) { "Backup database is corrupt" }
            }
            db.query("PRAGMA foreign_key_check").use { cursor ->
                require(!cursor.moveToFirst()) { "Backup database violates a foreign key" }
            }
            db.query(
                "SELECT name FROM sqlite_master WHERE type = 'table'"
            ).use { cursor ->
                val tables = buildSet {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
                require(EXPECTED_TABLES.all(tables::contains)) {
                    "Backup database is missing required tables"
                }
            }
        } finally {
            validation.close()
        }
    }

    private fun resolveDisplayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }

    private companion object {
        val processLock = Any()
        const val BACKUP_SUFFIX = "argusbackup"
        val EXPECTED_TABLES = setOf(
            "ChecklistPackageEntity",
            "ChecklistDefinitionEntity",
            "InspectionEntity",
            "PackageMetadataEntity",
            "ChecklistPackageAnswerEntity",
            "InspectionResponseEntity",
            "AnswerDraftEntity",
            "DynamicFindingEntity",
            "MediaAttachmentEntity",
            "PendingMediaEntity",
            "FollowUpItemEntity",
            "SectionProgressEntity"
        )
    }
}
