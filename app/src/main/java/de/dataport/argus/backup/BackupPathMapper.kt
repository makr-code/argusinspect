package de.dataport.argus.backup

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class BackupPathMapper(
    private val destinationFiles: File,
    private val stagedFiles: File
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val destinationRoot = destinationFiles.canonicalFile
    private val stagedRoot = stagedFiles.canonicalFile

    fun rewriteDatabase(databaseFile: File) {
        SQLiteDatabase.openDatabase(
            databaseFile.path,
            null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        ).use { database ->
            database.beginTransaction()
            try {
                rewriteColumn(database, "ChecklistPackageEntity", "archivePath") { mapRequired(it, allowBlank = true) }
                rewriteJsonColumn(database, "ChecklistPackageEntity", "packageJson")
                rewriteJsonColumn(database, "ChecklistDefinitionEntity", "definitionJson")
                rewriteColumn(database, "MediaAttachmentEntity", "localPath") { mapRequired(it) }
                rewriteColumn(database, "PendingMediaEntity", "localPath") { mapRequired(it) }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }
    }

    internal fun rewriteJson(value: String): String {
        fun rewrite(element: JsonElement, key: String? = null): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.mapValues { (childKey, child) -> rewrite(child, childKey) })
            is JsonArray -> JsonArray(element.map { rewrite(it) })
            is JsonPrimitive -> if (key == "localPath" && element.isString) {
                JsonPrimitive(mapRequired(element.content))
            } else element
        }
        return json.encodeToString(JsonElement.serializer(), rewrite(json.parseToJsonElement(value)))
    }

    internal fun mapRequired(value: String, allowBlank: Boolean = false): String {
        if (allowBlank && value.isBlank()) return value
        require(value.isNotBlank()) { "Restore contains an empty canonical path" }
        val isFileUri = value.startsWith("file:")
        val rawPath = if (isFileUri) {
            runCatching { File(URI(value)).path }.getOrElse {
                throw IllegalArgumentException("Restore contains an invalid canonical path")
            }
        } else value
        val normalized = rawPath.replace('\\', '/')
        val root = roots.firstOrNull { normalized.contains("/${it}/") }
            ?: throw IllegalArgumentException("Restore contains a path outside canonical storage")
        val relative = normalized.substringAfter("/$root/")
        require(relative.isNotBlank() && relative.split('/').none { it.isEmpty() || it == "." || it == ".." }) {
            "Restore contains an unsafe canonical path"
        }
        val staged = File(stagedRoot, "$root/$relative").canonicalFile
        require(staged.path.startsWith(stagedRoot.path + File.separator) && staged.isFile) {
            "Restore is missing a referenced file"
        }
        val target = File(destinationRoot, "$root/$relative").canonicalFile
        require(target.path.startsWith(destinationRoot.path + File.separator)) {
            "Restore reference escapes canonical storage"
        }
        val absolute = target.absolutePath
        return if (isFileUri) target.toURI().toString() else absolute
    }

    private fun rewriteColumn(
        database: SQLiteDatabase,
        table: String,
        column: String,
        transform: (String) -> String
    ) {
        val updates = mutableListOf<Pair<List<String>, String>>()
        database.rawQuery("SELECT rowid, $column FROM $table WHERE $column IS NOT NULL", null).use { cursor ->
            val valueIndex = cursor.getColumnIndexOrThrow(column)
            val rowIdIndex = cursor.getColumnIndexOrThrow("rowid")
            while (cursor.moveToNext()) {
                updates += listOf(transform(cursor.getString(valueIndex)), cursor.getLong(rowIdIndex).toString()) to column
            }
        }
        updates.forEach { (arguments, name) ->
            database.execSQL("UPDATE $table SET $name = ? WHERE rowid = ?", arguments.toTypedArray())
        }
    }

    private fun rewriteJsonColumn(database: SQLiteDatabase, table: String, column: String) =
        rewriteColumn(database, table, column, ::rewriteJson)

    private companion object {
        val roots = listOf("package_media", "packages", "media")
    }
}
