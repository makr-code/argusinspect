package de.dataport.argus.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object BackupArchive {
    const val FORMAT_VERSION = 1
    const val DATABASE_SCHEMA = 8
    const val DATABASE_ENTRY = "backup/argus.db"
    const val MANIFEST_ENTRY = "backup/manifest.json"
    const val MAX_TOTAL_BYTES = InspectionBackupSize
    const val MAX_ENTRIES = 10_000

    private val roots = listOf("packages", "package_media", "media")
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
    }

    fun create(
        filesDirectory: File,
        databaseSnapshot: File,
        output: File,
        appVersion: String,
        createdAt: Instant = Instant.now()
    ) {
        val filesRoot = canonicalDirectory(filesDirectory)
        val database = canonicalFile(databaseSnapshot)
        require(database.isFile) { "Database snapshot is missing" }
        val sources = collectSources(filesRoot)
        require(sources.size + 2 <= MAX_ENTRIES) { "Backup has too many files" }
        require(!sources.any { it.archivePath == DATABASE_ENTRY || it.archivePath == MANIFEST_ENTRY }) {
            "Duplicate backup entry"
        }

        val entries = mutableListOf<BackupEntry>()
        var totalBytes = 0L
        output.outputStream().buffered().use { raw ->
            ZipOutputStream(raw).use { zip ->
                addEntry(zip, DATABASE_ENTRY, database).also {
                    entries += it
                    totalBytes += it.size
                    require(totalBytes <= MAX_TOTAL_BYTES) { "Backup is too large" }
                }
                sources.forEach { source ->
                    val file = canonicalFile(source.file)
                    require(file.isFile && !Files.isSymbolicLink(file.toPath())) {
                        "Backup source is not a regular file"
                    }
                    require(file.canonicalPath.startsWith(filesRoot.path + File.separator)) {
                        "Backup source is outside the application files directory"
                    }
                    addEntry(zip, source.archivePath, file).also {
                        entries += it
                        totalBytes += it.size
                        require(totalBytes <= MAX_TOTAL_BYTES) { "Backup is too large" }
                    }
                }
                val manifest = BackupManifest(
                    formatVersion = FORMAT_VERSION,
                    appVersion = appVersion,
                    databaseSchema = DATABASE_SCHEMA,
                    createdAt = createdAt.toString(),
                    entries = entries
                )
                writeEntry(zip, MANIFEST_ENTRY, json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            }
        }
        require(output.length() <= MAX_TOTAL_BYTES) { "Backup archive is too large" }
    }

    fun validate(
        archive: File,
        workingDirectory: File,
        databaseValidator: (File) -> Unit
    ) {
        require(archive.isFile && archive.length() <= MAX_TOTAL_BYTES) { "Backup archive is invalid or too large" }
        ZipFile(archive).use { zip ->
            val zipEntries = zip.entries().asSequence().toList()
            require(zipEntries.size in 2..MAX_ENTRIES) { "Backup has invalid entry count" }
            require(zipEntries.none { it.isDirectory }) { "Backup contains directory entries" }
            require(zipEntries.map { it.name }.toSet().size == zipEntries.size) {
                "Backup contains duplicate entries"
            }

            val manifestZipEntry = singleEntry(zipEntries, MANIFEST_ENTRY)
            require(manifestZipEntry.size in 1..MAX_MANIFEST_BYTES) { "Backup manifest is invalid or too large" }
            val manifest = readManifest(zip.getInputStream(manifestZipEntry))
            require(manifest.formatVersion == FORMAT_VERSION) { "Unsupported backup format" }
            require(manifest.databaseSchema == DATABASE_SCHEMA) { "Unsupported database schema" }
            require(manifest.appVersion.isNotBlank()) { "Backup app version is missing" }
            Instant.parse(manifest.createdAt)
            require(manifest.entries.size <= MAX_ENTRIES - 1) { "Backup has too many files" }

            val entryByName = manifest.entries.associateBy { it.path }
            require(entryByName.size == manifest.entries.size) { "Backup manifest contains duplicate entries" }
            require(entryByName.containsKey(DATABASE_ENTRY)) { "Backup database entry is missing" }
            require(entryByName.keys.all(::allowedPayloadPath)) { "Backup contains an unexpected path" }
            require(zipEntries.map { it.name }.toSet() == entryByName.keys + MANIFEST_ENTRY) {
                "Backup entries do not match the manifest"
            }

            var actualTotal = 0L
            manifest.entries.sortedBy { it.path }.forEach { expected ->
                require(expected.size >= 0 && expected.sha256.matches(Regex("[0-9a-f]{64}"))) {
                    "Backup manifest entry is invalid"
                }
                actualTotal = Math.addExact(actualTotal, expected.size)
                require(actualTotal <= MAX_TOTAL_BYTES) { "Backup is too large" }
                val entry = singleEntry(zipEntries, expected.path)
                require(entry.size == expected.size) { "Backup entry size does not match the manifest" }
                val actual = digest(zip.getInputStream(entry), expected.size)
                require(actual == expected.sha256) { "Backup entry checksum does not match the manifest" }
            }

            val databaseOutput = File(
                workingDirectory,
                "backup-database-validation-${java.util.UUID.randomUUID()}.db"
            )
            try {
                zip.getInputStream(singleEntry(zipEntries, DATABASE_ENTRY)).use { input ->
                    databaseOutput.outputStream().use { output -> input.copyTo(output) }
                }
                databaseValidator(databaseOutput)
            } finally {
                databaseOutput.delete()
                File(databaseOutput.path + "-wal").delete()
                File(databaseOutput.path + "-shm").delete()
                File(databaseOutput.path + "-journal").delete()
            }
        }
    }

    fun extractAndValidate(
        archive: File,
        destination: File,
        databaseValidator: (File) -> Unit
    ): ExtractedBackup {
        require(!destination.exists() || (destination.isDirectory && destination.listFiles().orEmpty().isEmpty())) {
            "Restore staging directory is not empty"
        }
        destination.mkdirs()
        val destinationRoot = canonicalDirectory(destination)
        validate(archive, destinationRoot, {})

        ZipFile(archive).use { zip ->
            zip.entries().asSequence().filterNot { it.isDirectory }.forEach { entry ->
                val relative = entry.name
                require(relative == DATABASE_ENTRY || relative == MANIFEST_ENTRY || allowedPayloadPath(relative)) {
                    "Backup contains an unexpected path"
                }
                if (relative == MANIFEST_ENTRY) return@forEach
                val target = safeDestination(destinationRoot, relative)
                require(target.parentFile?.exists() == true || target.parentFile?.mkdirs() == true) {
                    "Restore staging directory cannot be created"
                }
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }

        val database = File(destinationRoot, DATABASE_ENTRY)
        require(database.isFile) { "Restored database is missing" }
        databaseValidator(database)
        val filesDirectory = File(destinationRoot, "files").apply {
            if (!exists()) check(mkdir()) { "Restored files directory cannot be created" }
        }
        return ExtractedBackup(database, filesDirectory)
    }

    private fun collectSources(filesRoot: File): List<BackupSource> {
        val result = mutableListOf<BackupSource>()
        roots.forEach { rootName ->
            val root = File(filesRoot, rootName)
            require(!Files.isSymbolicLink(root.toPath())) { "Backup directory is a symbolic link" }
            if (root.exists()) {
                require(root.isDirectory) { "Backup root is not a directory" }
                collectDirectory(root, filesRoot, result)
            }
        }
        result.sortBy { it.archivePath }
        require(result.map { it.archivePath }.toSet().size == result.size) { "Duplicate backup source" }
        return result
    }

    private fun collectDirectory(directory: File, filesRoot: File, result: MutableList<BackupSource>) {
        require(!Files.isSymbolicLink(directory.toPath())) { "Backup source contains a symbolic link" }
        directory.listFiles()?.sortedBy { it.name }?.forEach { child ->
            require(!Files.isSymbolicLink(child.toPath())) { "Backup source contains a symbolic link" }
            if (child.isDirectory) {
                collectDirectory(child, filesRoot, result)
            } else {
                require(child.isFile) { "Backup source is not a regular file" }
                val canonical = child.canonicalFile
                require(canonical.path.startsWith(filesRoot.path + File.separator)) {
                    "Backup source is outside the application files directory"
                }
                val relative = canonical.relativeTo(filesRoot).invariantSeparatorsPath
                require(allowedPayloadPath(relativePathToArchive(relative))) {
                    "Backup source has an unsafe path"
                }
                result += BackupSource(canonical, relativePathToArchive(relative))
            }
        } ?: error("Backup directory cannot be listed")
    }

    private fun relativePathToArchive(path: String): String = "files/$path"

    private fun allowedPayloadPath(path: String): Boolean {
        if (path == DATABASE_ENTRY) return true
        if (path.contains('\\') || path.startsWith('/') || path.split('/').any { it.isEmpty() || it == "." || it == ".." }) {
            return false
        }
        return roots.any { root -> path.startsWith("files/$root/") }
    }

    private fun safeDestination(root: File, relative: String): File {
        require(!relative.contains('\\') && !relative.startsWith('/')) { "Backup contains an unsafe path" }
        val target = File(root, relative).canonicalFile
        require(target.path.startsWith(root.path + File.separator)) { "Backup entry escapes staging" }
        return target
    }

    private fun addEntry(zip: ZipOutputStream, name: String, file: File): BackupEntry {
        val entry = ZipEntry(name)
        entry.time = 0
        zip.putNextEntry(entry)
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                size = Math.addExact(size, count.toLong())
                require(size <= MAX_TOTAL_BYTES) { "Backup is too large" }
                digest.update(buffer, 0, count)
                zip.write(buffer, 0, count)
            }
        }
        zip.closeEntry()
        return BackupEntry(name, digest.digest().hex(), size)
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        val entry = ZipEntry(name)
        entry.time = 0
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun digest(input: java.io.InputStream, expectedSize: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        input.use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                size = Math.addExact(size, count.toLong())
                require(size <= expectedSize) { "Backup entry is longer than declared" }
                digest.update(buffer, 0, count)
            }
        }
        require(size == expectedSize) { "Backup entry is shorter than declared" }
        return digest.digest().hex()
    }

    private fun readManifest(input: java.io.InputStream): BackupManifest {
        val bytes = ByteArrayOutputStream()
        input.use { source ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                if (bytes.size() + count > MAX_MANIFEST_BYTES) error("Backup manifest is too large")
                bytes.write(buffer, 0, count)
            }
        }
        return json.decodeFromString(BackupManifest.serializer(), bytes.toString(Charsets.UTF_8.name()))
    }

    private fun singleEntry(entries: List<ZipEntry>, path: String): ZipEntry =
        entries.singleOrNull { it.name == path } ?: throw IllegalArgumentException("Required backup entry is missing")

    private fun canonicalDirectory(file: File): File {
        val result = file.canonicalFile
        require(result.isDirectory) { "Application files directory is missing" }
        require(!Files.isSymbolicLink(file.toPath())) { "Application files directory is a symbolic link" }
        return result
    }

    private fun canonicalFile(file: File): File = file.canonicalFile
}

@Serializable
internal data class BackupManifest(
    val formatVersion: Int,
    val appVersion: String,
    val databaseSchema: Int,
    val createdAt: String,
    val entries: List<BackupEntry>
)

@Serializable
internal data class BackupEntry(
    val path: String,
    val sha256: String,
    val size: Long
)

internal data class ExtractedBackup(val database: File, val filesDirectory: File)

private data class BackupSource(val file: File, val archivePath: String)

private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 0xff) }

private const val InspectionBackupSize = 250L * 1024L * 1024L
private const val MAX_MANIFEST_BYTES = 2L * 1024L * 1024L
