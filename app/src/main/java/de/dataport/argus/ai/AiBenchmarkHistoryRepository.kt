package de.dataport.argus.ai

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AiBenchmarkHistoryRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val store = BenchmarkHistoryJsonlStore(context.filesDir)

    suspend fun append(result: AiBenchmarkResult) = withContext(Dispatchers.IO) {
        store.append(result)
    }

    suspend fun load(): List<AiBenchmarkResult> = withContext(Dispatchers.IO) {
        store.load()
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        store.clear()
    }

    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        val content = store.exportJson()
        context.contentResolver.openOutputStream(uri, "wt")?.buffered()?.use { output ->
            output.write(content.toByteArray(StandardCharsets.UTF_8))
        } ?: error("Die Benchmark-Historie kann nicht exportiert werden.")
    }
}

internal class BenchmarkHistoryJsonlStore(private val filesDirectory: File) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    fun append(result: AiBenchmarkResult) {
        val entries = (load() + result)
            .takeLast(MAX_ENTRIES)
            .let(::boundBytes)
        write(entries)
    }

    @Synchronized
    fun load(): List<AiBenchmarkResult> {
        val file = historyFile()
        if (!file.isFile || Files.isSymbolicLink(file.toPath())) return emptyList()
        return file.bufferedReader().useLines { lines ->
            lines.take(MAX_ENTRIES * 2)
                .mapNotNull { line -> runCatching { json.decodeFromString<AiBenchmarkResult>(line) }.getOrNull() }
                .toList()
                .takeLast(MAX_ENTRIES)
        }
    }

    @Synchronized
    fun clear() {
        val file = historyFile()
        if (Files.exists(file.toPath())) {
            check(!Files.isSymbolicLink(file.toPath())) {
                "Die Benchmark-Historie darf kein symbolischer Link sein."
            }
            Files.delete(file.toPath())
        }
    }

    @Synchronized
    fun exportJson(): String =
        load().joinToString(separator = "\n", postfix = if (load().isEmpty()) "" else "\n") {
            json.encodeToString(it)
        }

    private fun write(entries: List<AiBenchmarkResult>) {
        val directory = directory()
        val target = File(directory, HISTORY_FILE)
        check(!Files.isSymbolicLink(target.toPath())) {
            "Die Benchmark-Historie darf kein symbolischer Link sein."
        }
        val temporary = Files.createTempFile(directory.toPath(), ".history-", ".jsonl").toFile()
        try {
            temporary.bufferedWriter().use { writer ->
                entries.forEach { result ->
                    writer.append(json.encodeToString(result))
                    writer.newLine()
                }
            }
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: Exception) {
                Files.deleteIfExists(target.toPath())
                Files.move(temporary.toPath(), target.toPath())
            }
        } finally {
            Files.deleteIfExists(temporary.toPath())
        }
    }

    private fun boundBytes(entries: List<AiBenchmarkResult>): List<AiBenchmarkResult> {
        var bytes = 0
        return entries.asReversed().takeWhile { entry ->
            val lineBytes = json.encodeToString(entry).toByteArray(StandardCharsets.UTF_8).size + 1
            if (bytes + lineBytes > MAX_BYTES) {
                false
            } else {
                bytes += lineBytes
                true
            }
        }.asReversed()
    }

    private fun historyFile() = File(directory(), HISTORY_FILE)

    private fun directory(): File {
        val canonicalRoot = filesDirectory.canonicalFile
        val directory = File(filesDirectory, DIRECTORY)
        if (Files.exists(directory.toPath())) {
            check(!Files.isSymbolicLink(directory.toPath())) {
                "Das Benchmark-Verzeichnis darf kein symbolischer Link sein."
            }
            check(directory.isDirectory) { "Das Benchmark-Verzeichnis ist ungültig." }
        } else {
            check(directory.mkdirs()) { "Das Benchmark-Verzeichnis konnte nicht erstellt werden." }
        }
        check(directory.canonicalFile.parentFile == canonicalRoot) {
            "Das Benchmark-Verzeichnis muss direkt im privaten App-Speicher liegen."
        }
        return directory.canonicalFile
    }

    companion object {
        private const val DIRECTORY = "ai-benchmarks"
        private const val HISTORY_FILE = "history.jsonl"
        internal const val MAX_ENTRIES = 100
        internal const val MAX_BYTES = 2 * 1024 * 1024
    }
}
