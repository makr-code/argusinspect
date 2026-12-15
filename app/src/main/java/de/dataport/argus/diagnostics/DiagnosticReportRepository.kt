package de.dataport.argus.diagnostics

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.BuildConfig
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
class DiagnosticReportRepository private constructor(
    private val cacheDirectory: () -> File,
    private val logger: DiagnosticLogger,
    private val deviceInfo: () -> ReportDeviceInfo,
    private val generatedAt: () -> String
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        logger: DiagnosticLogger
    ) : this(
        { context.cacheDir },
        logger,
        {
            ReportDeviceInfo(
                appVersion = BuildConfig.VERSION_NAME,
                databaseSchema = DATABASE_SCHEMA,
                androidApi = Build.VERSION.SDK_INT,
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
            )
        },
        { Instant.now().toString() }
    )

    internal constructor(
        cacheDirectory: File,
        logger: DiagnosticLogger,
        deviceInfo: ReportDeviceInfo,
        generatedAt: String = Instant.now().toString()
    ) : this({ cacheDirectory }, logger, { deviceInfo }, { generatedAt })

    suspend fun export(output: OutputStream) = withContext(Dispatchers.IO) {
        val staged = createStagedReport()
        try {
            copyToOutput(staged, output)
        } finally {
            staged.delete()
        }
    }

    suspend fun createStagedReport(): File = withContext(Dispatchers.IO) {
        val cache = cacheDirectory()
        check(cache.isDirectory || cache.mkdirs()) { "Das Diagnose-Cacheverzeichnis kann nicht erstellt werden." }
        val staged = File.createTempFile("argus-diagnostics-", ".zip", cache)
        try {
            val events = bounded(logger.snapshot())
            val device = deviceInfo()
            ZipOutputStream(staged.outputStream()).use { zip ->
                addEntry(zip, EVENTS_ENTRY, eventBytes(events))
                addEntry(
                    zip,
                    DEVICE_ENTRY,
                    json.encodeToString(
                        DiagnosticDeviceReport(
                            generatedAt = generatedAt(),
                            eventCount = events.size,
                            appVersion = device.appVersion,
                            databaseSchema = device.databaseSchema,
                            androidApi = device.androidApi,
                            abi = device.abi
                        )
                    ).toByteArray(Charsets.UTF_8)
                )
            }
            validate(staged)
            currentCoroutineContext().ensureActive()
            staged
        } catch (failure: Throwable) {
            staged.delete()
            throw failure
        }
    }

    private suspend fun copyToOutput(staged: File, output: OutputStream) {
        staged.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
            }
        }
        output.flush()
    }

    private fun bounded(events: List<DiagnosticEvent>): List<DiagnosticEvent> {
        val result = mutableListOf<DiagnosticEvent>()
        var bytes = 0
        for (event in events.takeLast(LocalDiagnosticLogger.MAX_EVENTS).asReversed()) {
            val eventBytes = json.encodeToString(event).toByteArray(Charsets.UTF_8).size + 1
            if (result.isNotEmpty() && bytes + eventBytes > LocalDiagnosticLogger.MAX_BYTES) break
            result.add(event)
            bytes += eventBytes
        }
        return result.asReversed()
    }

    private fun eventBytes(events: List<DiagnosticEvent>): ByteArray = buildString {
        events.forEach {
            append(json.encodeToString(it))
            append('\n')
        }
    }.toByteArray(Charsets.UTF_8)

    private fun addEntry(zip: ZipOutputStream, name: String, content: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content)
        zip.closeEntry()
    }

    private fun validate(file: File) {
        ZipFile(file).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toList()
            check(names == listOf(EVENTS_ENTRY, DEVICE_ENTRY)) {
                "Diagnosebericht enthält unerwartete Einträge."
            }
            check(names.distinct().size == names.size) {
                "Diagnosebericht enthält doppelte Einträge."
            }
            val eventsEntry = zip.getEntry(EVENTS_ENTRY)
            check(eventsEntry != null && !eventsEntry.isDirectory && eventsEntry.size <= LocalDiagnosticLogger.MAX_BYTES) {
                "Diagnoseereignisse sind ungültig."
            }
            zip.getInputStream(eventsEntry).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter(String::isNotBlank).forEach {
                    json.decodeFromString<DiagnosticEvent>(it)
                }
            }
            val deviceEntry = zip.getEntry(DEVICE_ENTRY)
            check(deviceEntry != null && !deviceEntry.isDirectory) {
                "Geräteinformationen fehlen."
            }
            zip.getInputStream(deviceEntry).bufferedReader(Charsets.UTF_8).use {
                json.decodeFromString<DiagnosticDeviceReport>(it.readText())
            }
        }
    }

    companion object {
        internal const val EVENTS_ENTRY = "diagnostics/events.jsonl"
        internal const val DEVICE_ENTRY = "diagnostics/device.json"
        internal const val DATABASE_SCHEMA = 7
        private val json = Json {
            encodeDefaults = true
            explicitNulls = true
        }
    }
}

internal data class ReportDeviceInfo(
    val appVersion: String,
    val databaseSchema: Int,
    val androidApi: Int,
    val abi: String
)

@Serializable
internal data class DiagnosticDeviceReport(
    val generatedAt: String,
    val eventCount: Int,
    val appVersion: String,
    val databaseSchema: Int,
    val androidApi: Int,
    val abi: String
)
