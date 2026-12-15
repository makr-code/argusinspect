package de.dataport.argus.backup

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object BackupRestoreBootstrap {
    const val PENDING_FILE = "argus-restore-pending"

    private val managedRoots = listOf("packages", "package_media", "media")
    private val installedNames = listOf("database") + managedRoots.map { "files-$it" }
    private val managedNames = installedNames + listOf(
        "database-wal",
        "database-shm",
        "database-journal"
    )
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
    }

    fun prepare(context: Context, operationRoot: File, extracted: ExtractedBackup) {
        require(operationRoot.name.matches(OPERATION_PATTERN)) { "Restore operation ID is invalid" }
        val database = context.getDatabasePath("argus.db").canonicalFile
        val files = context.filesDir.canonicalFile
        val markerDir = context.noBackupFilesDir.canonicalFile
        prepare(operationRoot.name, extracted, database, files, markerDir)
    }

    internal fun prepare(
        operationId: String,
        extracted: ExtractedBackup,
        database: File,
        filesDir: File,
        markerDir: File
    ) {
        require(operationId.matches(OPERATION_PATTERN)) { "Restore operation ID is invalid" }
        val databaseDir = requireNotNull(database.parentFile)
        require(databaseDir.isDirectory && !Files.isSymbolicLink(databaseDir.toPath())) {
            "Database directory cannot be a symbolic link"
        }
        require(filesDir.isDirectory && !Files.isSymbolicLink(filesDir.toPath())) {
            "Application files directory is invalid"
        }
        require(markerDir.isDirectory && !Files.isSymbolicLink(markerDir.toPath())) {
            "Restore marker directory is invalid"
        }

        val marker = File(markerDir, PENDING_FILE)
        check(!marker.exists()) { "Another restore is already pending" }
        val targets = restoreTargets(operationId, database, filesDir)
        val temporaryMarker = File(markerDir, "$PENDING_FILE-${UUID.randomUUID()}.tmp")
        cleanup(targets)
        try {
            check(extracted.database.isFile && !Files.isSymbolicLink(extracted.database.toPath())) {
                "Restored database is missing"
            }
            val stagedDatabase = requireNotNull(
                targets.single { it.name == "database" }.staged
            )
            copyFile(extracted.database, stagedDatabase)
            managedRoots.forEach { root ->
                val source = File(extracted.filesDirectory, root)
                val target = targets.single { it.name == "files-$root" }
                check(source.exists() == source.isDirectory) { "Restored file root is invalid" }
                val staged = requireNotNull(target.staged)
                if (source.exists()) copyDirectory(source, staged)
                else check(staged.mkdir()) { "Restored file root cannot be prepared" }
            }

            val targetState = targets.map { TargetState(it.name, it.destination.exists()) }
            val markerData = RestoreMarker(
                schema = MARKER_SCHEMA,
                operationId = operationId,
                targets = targetState,
                phase = RestorePhase.PREPARED
            )
            val encoded = json.encodeToString(markerData).toByteArray(Charsets.UTF_8)
            check(encoded.size <= MAX_MARKER_BYTES) { "Restore marker is too large" }
            FileOutputStream(temporaryMarker).use { output ->
                output.write(encoded)
                output.fd.sync()
            }
            Files.move(
                temporaryMarker.toPath(),
                marker.toPath(),
                StandardCopyOption.ATOMIC_MOVE
            )
            syncDirectory(markerDir)
        } catch (failure: Exception) {
            temporaryMarker.delete()
            val cleanupFailure = cleanupPreservingFailure(targets)
            if (cleanupFailure != null) failure.addSuppressed(cleanupFailure)
            throw failure
        }
    }

    fun applyPending(context: Context) {
        val marker = File(context.noBackupFilesDir, PENDING_FILE)
        if (!marker.exists()) {
            cleanupOrphanedStaging(
                context.filesDir,
                context.getDatabasePath("argus.db")
            )
        }
        applyPending(
            context.filesDir,
            context.getDatabasePath("argus.db"),
            context.noBackupFilesDir
        )
    }

    internal fun applyPending(filesDir: File, database: File, markerDir: File) {
        val marker = File(markerDir, PENDING_FILE)
        if (!marker.exists()) return
        var markerData = readMarker(marker)
        val targets = restoreTargets(markerData.operationId, database, filesDir)
        if (markerData.phase == RestorePhase.ROLLED_BACK) {
            cleanupFailedOperation(targets)
            Files.delete(marker.toPath())
            return
        }
        if (markerData.phase == RestorePhase.PREPARED) {
            check(targets.filter { it.staged != null }.all { it.staged!!.exists() }) {
                "Restore staging is incomplete"
            }
        }
        if (markerData.phase == RestorePhase.PREPARED) {
            markerData = markerData.copy(phase = RestorePhase.INSTALLING)
            writeMarker(marker, markerData)
        }
        val byName = markerData.targets.associateBy(TargetState::name)
        targets.forEach { it.hadOriginal = byName.getValue(it.name).hadOriginal }

        try {
            val installTargets = targets.filter { it.staged != null }
            installTargets.forEach { installTarget(it, markerData.installing) }
            val installationComplete = installTargets.all {
                !it.staged!!.exists() && it.destination.exists()
            }
            targets.filter { it.staged == null }.forEach { removeCompanion(it, installationComplete) }
        } catch (failure: Exception) {
            val rollbackFailure = rollback(targets)
            if (rollbackFailure != null) {
                failure.addSuppressed(rollbackFailure)
            } else {
                writeMarker(marker, markerData.copy(phase = RestorePhase.ROLLED_BACK))
            }
            throw failure
        }

        targets.forEach { target ->
            check(remove(target.rollback)) { "Restore rollback cannot be removed: ${target.name}" }
            check(target.staged == null || !target.staged.exists()) {
                "Restore staging remains after commit: ${target.name}"
            }
        }
        Files.delete(marker.toPath())
    }

    private fun installTarget(target: RestoreTarget, installing: Boolean) {
        val staged = target.staged ?: error("Restore target has no staged data")
        if (!staged.exists()) {
            check(installing) { "Restore staging was not published: ${target.name}" }
            check(!target.rollback.exists() || target.destination.exists()) {
                "Restore staged data is missing: ${target.name}"
            }
            check(target.destination.exists()) { "Restored target is missing: ${target.name}" }
            return
        }
        if (target.rollback.exists()) {
            check(!target.destination.exists()) { "Restore state is inconsistent: ${target.name}" }
        } else if (target.destination.exists()) {
            check(target.hadOriginal) { "Unexpected existing target: ${target.name}" }
            atomicMove(target.destination, target.rollback)
        } else {
            check(!target.hadOriginal) { "Original target is missing: ${target.name}" }
        }
        atomicMove(staged, target.destination)
    }

    private fun removeCompanion(target: RestoreTarget, installationComplete: Boolean) {
        if (target.rollback.exists()) {
            check(!target.destination.exists()) {
                "Restore companion state is inconsistent: ${target.name}"
            }
            return
        }
        if (target.hadOriginal && target.destination.exists()) {
            atomicMove(target.destination, target.rollback)
        } else {
            check(!target.destination.exists() || installationComplete) {
                "Unexpected database companion appeared: ${target.name}"
            }
            check(!target.hadOriginal || installationComplete) {
                "Original database companion is missing: ${target.name}"
            }
        }
    }

    private fun rollback(targets: List<RestoreTarget>): Exception? {
        var failure: Exception? = null
        targets.asReversed().forEach { target ->
            try {
                if (target.hadOriginal) {
                    if (target.rollback.exists()) {
                        check(remove(target.destination)) {
                            "Restored data cannot be removed: ${target.name}"
                        }
                        check(atomicMove(target.rollback, target.destination)) {
                            "Original data cannot be restored: ${target.name}"
                        }
                    } else {
                        check(target.destination.exists()) {
                            "Original data and rollback are missing: ${target.name}"
                        }
                    }
                } else {
                    check(remove(target.destination)) {
                        "New restore data cannot be removed: ${target.name}"
                    }
                }
            } catch (cause: Exception) {
                if (failure == null) failure = cause else failure.addSuppressed(cause)
            }
        }
        return failure
    }

    private fun cleanupFailedOperation(targets: List<RestoreTarget>) {
        targets.forEach {
            check(remove(it.staged)) {
                "Restore staging cannot be removed after rollback: ${it.name}"
            }
            check(remove(it.rollback)) {
                "Restore rollback cannot be removed after rollback: ${it.name}"
            }
        }
    }

    private fun readMarker(marker: File): RestoreMarker {
        check(marker.isFile && Files.isRegularFile(marker.toPath()) &&
            !Files.isSymbolicLink(marker.toPath())) {
            "Restore marker is invalid"
        }
        check(marker.length() in 1..MAX_MARKER_BYTES) {
            "Restore marker is invalid or too large"
        }
        val bytes = marker.readBytes()
        val decoded = try {
            json.decodeFromString<RestoreMarker>(bytes.toString(Charsets.UTF_8))
        } catch (failure: SerializationException) {
            throw IllegalStateException("Restore marker JSON is invalid", failure)
        }
        check(decoded.schema == MARKER_SCHEMA) { "Restore marker schema is unsupported" }
        check(decoded.operationId.matches(OPERATION_PATTERN)) { "Restore operation ID is invalid" }
        check(decoded.targets.size == managedNames.size &&
            decoded.targets.map { it.name }.toSet() == managedNames.toSet()) {
            "Restore marker target inventory is invalid"
        }
        return decoded
    }

    private fun restoreTargets(
        operationId: String,
        database: File,
        filesDir: File
    ): List<RestoreTarget> {
        val databaseTarget = RestoreTarget(
            "database",
            databaseSibling(database, operationId, "database", "staged"),
            database,
            databaseSibling(database, operationId, "database", "rollback")
        )
        val fileTargets = managedRoots.map { root ->
            RestoreTarget(
                "files-$root",
                File(filesDir, ".$operationId-files-$root-staged"),
                File(filesDir, root),
                File(filesDir, ".$operationId-files-$root-rollback")
            )
        }
        val companions = listOf("-wal", "-shm", "-journal").map { suffix ->
            val name = "database${suffix.removePrefix("-").let { "-$it" }}"
            RestoreTarget(
                name,
                null,
                File(database.path + suffix),
                databaseSibling(database, operationId, name, "rollback")
            )
        }
        return listOf(databaseTarget) + fileTargets + companions
    }

    private fun databaseSibling(
        database: File,
        operationId: String,
        target: String,
        phase: String
    ) = File(database.parentFile, ".$operationId-$target-$phase")

    private fun copyDirectory(source: File, target: File) {
        check(target.mkdirs()) { "Restore directory cannot be staged" }
        check(!Files.isSymbolicLink(source.toPath()) && source.isDirectory) {
            "Restored directory is invalid"
        }
        source.listFiles()?.sortedBy { it.name }?.forEach { child ->
            check(!Files.isSymbolicLink(child.toPath())) { "Restore contains a symbolic link" }
            val destination = File(target, child.name)
            if (child.isDirectory) copyDirectory(child, destination) else copyFile(child, destination)
        } ?: error("Restore directory cannot be listed")
        syncDirectory(target)
    }

    private fun copyFile(source: File, target: File) {
        check(source.isFile && !Files.isSymbolicLink(source.toPath())) {
            "Restored file is invalid"
        }
        check(target.parentFile?.exists() == true || target.parentFile?.mkdirs() == true) {
            "Restore parent directory cannot be created"
        }
        check(!target.exists()) { "Restore staging already exists" }
        FileInputStream(source).channel.use { input ->
            FileChannel.open(target.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
                var position = 0L
                while (position < input.size()) {
                    position += input.transferTo(position, input.size() - position, output)
                }
                output.force(true)
            }
        }
        syncDirectory(requireNotNull(target.parentFile))
    }

    private fun atomicMove(source: File, destination: File): Boolean {
        check(source.exists()) { "Atomic move source is missing" }
        check(!destination.exists()) { "Atomic move destination already exists" }
        check(destination.parentFile?.isDirectory == true) {
            "Atomic move destination directory is missing"
        }
        Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
        syncDirectory(requireNotNull(destination.parentFile))
        return true
    }

    private fun writeMarker(marker: File, value: RestoreMarker) {
        val encoded = json.encodeToString(value).toByteArray(Charsets.UTF_8)
        check(encoded.size <= MAX_MARKER_BYTES) { "Restore marker is too large" }
        val temporary = File(marker.parentFile, "$PENDING_FILE-${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temporary).use {
                it.write(encoded)
                it.fd.sync()
            }
            Files.move(
                temporary.toPath(),
                marker.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            syncDirectory(requireNotNull(marker.parentFile))
        } finally {
            temporary.delete()
        }
    }

    private fun syncDirectory(directory: File) {
        if (File.separatorChar == '\\') return
        FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }

    private fun cleanupOrphanedStaging(filesDir: File, database: File) {
        filesDir.listFiles()?.filter {
            ORPHAN_STAGE_PATTERN.matches(it.name) || ORPHAN_DATABASE_STAGE_PATTERN.matches(it.name)
        }?.forEach {
            if (it.exists()) it.deleteRecursively()
        }
        database.parentFile?.listFiles()?.filter {
            ORPHAN_DATABASE_STAGE_PATTERN.matches(it.name)
        }?.forEach {
            if (it.exists()) it.deleteRecursively()
        }
    }

    private fun cleanup(targets: List<RestoreTarget>) {
        targets.forEach {
            check(remove(it.staged)) { "Restore staging cannot be cleaned: ${it.name}" }
            check(remove(it.rollback)) { "Restore rollback cannot be cleaned: ${it.name}" }
        }
    }

    private fun cleanupPreservingFailure(targets: List<RestoreTarget>): Exception? {
        var failure: Exception? = null
        targets.forEach {
            listOf(it.staged, it.rollback).forEach { path ->
                if (path != null && !remove(path)) {
                    val error = IllegalStateException("Restore staging cannot be cleaned: $path")
                    if (failure == null) failure = error else failure.addSuppressed(error)
                }
            }
        }
        return failure
    }

    private fun remove(file: File?): Boolean =
        file == null || !file.exists() || file.deleteRecursively() && !file.exists()

    @Serializable
    private data class RestoreMarker(
        val schema: Int,
        val operationId: String,
        val targets: List<TargetState>,
        val phase: RestorePhase = RestorePhase.PREPARED
    ) {
        val installing: Boolean get() = phase == RestorePhase.INSTALLING
    }

    @Serializable
    private enum class RestorePhase { PREPARED, INSTALLING, ROLLED_BACK }

    @Serializable
    private data class TargetState(val name: String, val hadOriginal: Boolean)

    private data class RestoreTarget(
        val name: String,
        val staged: File?,
        val destination: File,
        val rollback: File,
        var hadOriginal: Boolean = false
    )

    private const val MARKER_SCHEMA = 1
    private const val MAX_MARKER_BYTES = 64 * 1024
    private val OPERATION_PATTERN = Regex("restore-[0-9a-f-]{36}")
    private val ORPHAN_STAGE_PATTERN =
        Regex("""\.(restore-[0-9a-f-]{36})-files-(packages|package_media|media)-staged""")
    private val ORPHAN_DATABASE_STAGE_PATTERN =
        Regex("""\.(restore-[0-9a-f-]{36})-database-staged""")
}
