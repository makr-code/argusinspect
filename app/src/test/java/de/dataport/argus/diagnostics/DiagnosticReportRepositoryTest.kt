package de.dataport.argus.diagnostics

import java.io.ByteArrayOutputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticReportRepositoryTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun reportContainsOnlyFixedEntriesAndSafeJson() = runBlocking {
        val secret = "inspection-private-42"
        val event = DiagnosticEvent(
            timestamp = "2026-12-15T12:00:00Z",
            event = DiagnosticOperation.MEDIA_IMPORT,
            outcome = DiagnosticOutcome.FAILED,
            durationMs = 15,
            errorType = "IllegalArgumentException",
            correlationId = "d9428888-122b-11e1-b85c-61cd3cbb3210",
            details = mapOf("media_kind" to "IMAGE")
        )
        val report = createReport(listOf(event))
        val archive = temporary.newFile("report.zip")
        archive.writeBytes(report)

        ZipFile(archive).use { zip ->
            assertEquals(
                listOf("diagnostics/events.jsonl", "diagnostics/device.json"),
                zip.entries().toList().map { it.name }
            )
            val events = zip.getInputStream(
                zip.getEntry("diagnostics/events.jsonl")
            ).bufferedReader().use { it.readText() }
            val device = zip.getInputStream(
                zip.getEntry("diagnostics/device.json")
            ).bufferedReader().use { it.readText() }
            assertTrue(events.contains("\"event\":\"MEDIA_IMPORT\""))
            assertTrue(events.contains("\"outcome\":\"FAILED\""))
            assertTrue(device.contains("\"generatedAt\":\"2026-12-15T12:30:00Z\""))
            assertTrue(device.contains("\"eventCount\":1"))
            assertFalse((events + device).contains(secret))
        }
    }

    @Test
    fun deviceSectionContainsOnlyNonIdentifyingGeneralValues() = runBlocking {
        val report = createReport(emptyList())
        val device = entry(report, "diagnostics/device.json")
        assertTrue(device.contains("\"appVersion\":\"9.9-test\""))
        assertTrue(device, device.contains("\"databaseSchema\":8"))
        assertTrue(device.contains("\"androidApi\":36"))
        assertTrue(device.contains("\"abi\":\"x86_64\""))
        assertFalse(device.contains("serial", ignoreCase = true))
        assertFalse(device.contains("androidId", ignoreCase = true))
        assertFalse(device.contains("packageId", ignoreCase = true))
        assertFalse(device.contains("inspectionId", ignoreCase = true))
        assertFalse(device.contains("path", ignoreCase = true))
    }

    @Test
    fun archiveEventsAreBounded() = runBlocking {
        val events = List(300) { index ->
            DiagnosticEvent(
                timestamp = "2026-12-15T12:${String.format("%02d", index % 60)}:00Z",
                event = DiagnosticOperation.ANSWER_SAVE,
                outcome = DiagnosticOutcome.SUCCEEDED,
                durationMs = index.toLong(),
                errorType = null,
                correlationId = "d9428888-122b-11e1-b85c-${String.format("%012d", index)}",
                details = mapOf("count" to index.toString())
            )
        }
        val report = createReport(events)
        assertEquals(
            250,
            entry(report, "diagnostics/events.jsonl").lineSequence().filter { it.isNotEmpty() }.count()
        )
        assertTrue(entry(report, "diagnostics/device.json").contains("\"eventCount\":250"))
        assertFalse(entry(report, "diagnostics/events.jsonl").contains("\"count\":\"49\""))
        assertTrue(entry(report, "diagnostics/events.jsonl").contains("\"count\":\"299\""))
    }

    private suspend fun createReport(events: List<DiagnosticEvent>): ByteArray {
        val output = ByteArrayOutputStream()
        DiagnosticReportRepository(
            temporary.newFolder(),
            FakeDiagnosticLogger(events),
            ReportDeviceInfo("9.9-test", 8, 36, "x86_64"),
            "2026-12-15T12:30:00Z"
        ).export(output)
        return output.toByteArray()
    }

    private fun entry(report: ByteArray, name: String): String =
        ZipInputStream(report.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && entry.name != name) entry = zip.nextEntry
            check(entry != null) { "Missing $name" }
            zip.readBytes().toString(Charsets.UTF_8)
        }

    private class FakeDiagnosticLogger(
        private val events: List<DiagnosticEvent>
    ) : DiagnosticLogger {
        override suspend fun record(event: DiagnosticEvent) = true
        override suspend fun snapshot(): List<DiagnosticEvent> = events
        override suspend fun clear() = true
    }
}
