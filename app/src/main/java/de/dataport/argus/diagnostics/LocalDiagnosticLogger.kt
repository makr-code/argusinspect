package de.dataport.argus.diagnostics

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.logging.Logger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
class LocalDiagnosticLogger private constructor(
    filesDirectory: File,
    @Suppress("UNUSED_PARAMETER") marker: Unit
) : DiagnosticLogger {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.filesDir, Unit)

    internal constructor(filesDirectory: File) : this(filesDirectory, Unit)

    private val eventsFile = File(filesDirectory, "diagnostics/events.jsonl")
    private val mutex = Mutex()
    private var initialized = false
    private var events = mutableListOf<DiagnosticEvent>()

    override suspend fun record(event: DiagnosticEvent): Boolean = try {
        withContext(NonCancellable) {
            mutex.withLock {
                initialize()
                events.add(event.copy(details = event.details.toMap()))
                trim()
                persist()
            }
        }
    } catch (_: Throwable) {
        logStorageFailure()
        false
    }

    override suspend fun snapshot(): List<DiagnosticEvent> = withContext(NonCancellable) {
        mutex.withLock {
            initialize()
            events.map { it.copy(details = it.details.toMap()) }
        }
    }

    override suspend fun clear(): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            initialize()
            events.clear()
            persist(empty = true)
        }
    }

    private fun initialize() {
        if (initialized) return
        initialized = true
        if (!eventsFile.isFile) return
        try {
            eventsFile.forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                try {
                    events.add(json.decodeFromString<DiagnosticEvent>(line))
                } catch (_: SerializationException) {
                    logStorageFailure()
                } catch (_: IllegalArgumentException) {
                    logStorageFailure()
                }
            }
            trim()
        } catch (_: Throwable) {
            events.clear()
            logStorageFailure()
        }
    }

    private fun persist(empty: Boolean = false): Boolean {
        val directory = eventsFile.parentFile
        if (directory == null || (!directory.exists() && !directory.mkdirs())) {
            logStorageFailure()
            return false
        }
        val temporary = File(directory, "${eventsFile.name}.tmp")
        try {
            temporary.bufferedWriter(Charsets.UTF_8).use { writer ->
                if (!empty) {
                    events.forEach {
                        writer.write(json.encodeToString(it))
                        writer.newLine()
                    }
                }
            }
            try {
                Files.move(
                    temporary.toPath(),
                    eventsFile.toPath(),
                    ATOMIC_MOVE,
                    REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                logStorageFailure()
                return false
            }
            return true
        } catch (_: Throwable) {
            logStorageFailure()
            return false
        } finally {
            temporary.delete()
        }
    }

    private fun trim() {
        while (events.size > MAX_EVENTS) events.removeAt(0)
        while (serializedSize(events) > MAX_BYTES && events.isNotEmpty()) {
            events.removeAt(0)
        }
    }

    private fun serializedSize(values: List<DiagnosticEvent>): Int {
        var bytes = 0
        values.forEach {
            bytes += json.encodeToString(it).toByteArray(Charsets.UTF_8).size + 1
            if (bytes > MAX_BYTES) return bytes
        }
        return bytes
    }

    private fun logStorageFailure() {
        diagnosticLog.warning("Diagnostics storage unavailable")
    }

    companion object {
        internal const val MAX_EVENTS = 250
        internal const val MAX_BYTES = 250 * 1024
        private val diagnosticLog = Logger.getLogger(LocalDiagnosticLogger::class.java.name)
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = true
        }
    }
}
