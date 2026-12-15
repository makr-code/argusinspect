package de.dataport.argus.diagnostics

import java.io.File
import de.dataport.argus.security.InspectionEnvelopeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalDiagnosticLoggerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun recordsAndReadsEventsFromJsonLines() = runBlocking {
        val filesDirectory = temporary.newFolder("files")
        val logger = LocalDiagnosticLogger(filesDirectory)

        assertTrue(
            logger.recordSuccess(
                DiagnosticOperation.PACKAGE_IMPORT,
                fields = listOf(
                    DiagnosticDetailValue.sourceDemo(),
                    DiagnosticDetailValue.count(3),
                    DiagnosticDetailValue.packageFormatArgusZip()
                )
            )
        )

        val reloaded = LocalDiagnosticLogger(filesDirectory)
        val events = reloaded.snapshot()
        assertEquals(1, events.size)
        assertEquals(DiagnosticOperation.PACKAGE_IMPORT, events.single().event)
        assertEquals(DiagnosticOutcome.SUCCEEDED, events.single().outcome)
        assertEquals(
            mapOf(
                "source" to "DEMO",
                "count" to "3",
                "package_format" to "ARGUS_ZIP"
            ),
            events.single().details
        )
        assertTrue(File(filesDirectory, "diagnostics/events.jsonl").isFile)
    }

    @Test
    fun failureContainsOnlyThrowableSimpleName() = runBlocking {
        val logger = LocalDiagnosticLogger(temporary.newFolder("failure"))
        val failure = IllegalStateException(
            "/private/user/inspection-123 should never be persisted"
        )

        logger.recordFailure(DiagnosticOperation.ANSWER_SAVE, failure)

        val event = logger.snapshot().single()
        assertEquals("IllegalStateException", event.errorType)
        assertFalse(event.toString().contains(failure.message!!))
        assertFalse(event.toString().contains("inspection-123"))
    }

    @Test
    fun snapshotsAreBoundedToNewestTwoHundredFiftyEvents() = runBlocking {
        val logger = LocalDiagnosticLogger(temporary.newFolder("bounded"))
        repeat(300) { index ->
            assertTrue(
                logger.recordSuccess(
                    DiagnosticOperation.MEDIA_IMPORT,
                    fields = listOf(DiagnosticDetailValue.count(index))
                )
            )
        }

        val events = logger.snapshot()
        assertEquals(250, events.size)
        assertEquals("50", events.first().details["count"])
        assertEquals("299", events.last().details["count"])
        assertTrue(File(temporary.root, "bounded/diagnostics/events.jsonl").length() <= 250 * 1024)
    }

    @Test
    fun clearRemovesMemoryAndPersistedEvents() = runBlocking {
        val filesDirectory = temporary.newFolder("clear")
        val logger = LocalDiagnosticLogger(filesDirectory)
        logger.recordSuccess(DiagnosticOperation.INSPECTION_EXPORT)

        assertTrue(logger.clear())
        assertTrue(logger.snapshot().isEmpty())
        assertTrue(LocalDiagnosticLogger(filesDirectory).snapshot().isEmpty())
        assertEquals(0, File(filesDirectory, "diagnostics/events.jsonl").length())
    }

    @Test
    fun trackingPreservesOriginalFailureWhenStorageFails() = runBlocking {
        val blockingFile = temporary.newFile("not-a-directory")
        val logger = LocalDiagnosticLogger(blockingFile)
        val original = IllegalArgumentException("business failure")

        val thrown = runCatching {
            logger.track<Int>(DiagnosticOperation.MEDIA_RECOVERY) { throw original }
        }.exceptionOrNull()

        assertSame(original, thrown)
        assertEquals(
            listOf(DiagnosticOutcome.STARTED, DiagnosticOutcome.FAILED),
            logger.snapshot().map { it.outcome }
        )
    }

    @Test
    fun trackingReturnsBusinessResultWhenStorageFails() = runBlocking {
        val logger = LocalDiagnosticLogger(temporary.newFile("blocked"))

        assertEquals(
            42,
            logger.track(DiagnosticOperation.DATABASE_MIGRATION) { 42 }
        )
        assertTrue(logger.snapshot().all { it.errorType == null })
    }

    @Test
    fun trackingPreservesCancellationAndRecordsIt() = runBlocking {
        val logger = LocalDiagnosticLogger(temporary.newFolder("cancel"))
        val cancellation = CancellationException("cancelled by caller")

        val thrown = runCatching {
            logger.track<Unit>(DiagnosticOperation.MEDIA_CAPTURE) { throw cancellation }
        }.exceptionOrNull()

        assertSame(cancellation, thrown)
        val events = logger.snapshot()
        assertEquals(listOf(DiagnosticOutcome.STARTED, DiagnosticOutcome.CANCELLED), events.map { it.outcome })
        assertNull(events.last().errorType)
        assertEquals(events[0].correlationId, events[1].correlationId)
    }

    @Test
    fun unsafeDetailsAreRejected() {
        val rejected = runCatching {
            DiagnosticFieldValue(DiagnosticField.SOURCE, "/home/private/archive.zip")
        }
        assertTrue(rejected.isFailure)
    }

    @Test
    fun trackedSnapshotsContainOnlyPredefinedDetailsAndErrorClass() = runBlocking {
        val filesDirectory = temporary.newFolder("privacy")
        val logger = LocalDiagnosticLogger(filesDirectory)
        val inspectionId = "inspection-123-sensitive"
        val userPath = "/home/user/private/photo.jpg"

        runCatching {
            logger.track<Unit>(
                DiagnosticOperation.MEDIA_IMPORT,
                listOf(DiagnosticDetailValue.mediaKind(DiagnosticMediaKind.IMAGE))
            ) {
                throw IllegalArgumentException("$inspectionId: $userPath")
            }
        }

        val snapshot = logger.snapshot()
        val serialized = snapshot.toString() + File(
            filesDirectory,
            "diagnostics/events.jsonl"
        ).readText()
        assertEquals(listOf(DiagnosticOutcome.STARTED, DiagnosticOutcome.FAILED), snapshot.map { it.outcome })
        assertEquals("IllegalArgumentException", snapshot.last().errorType)
        assertFalse(serialized.contains(inspectionId))
        assertFalse(serialized.contains(userPath))
        assertTrue(serialized.contains("IMAGE"))
    }

    @Test
    fun protectedImportFailureDoesNotLeakPassphraseToDiagnostics() = runBlocking {
        val filesDirectory = temporary.newFolder("protected-import")
        val logger = LocalDiagnosticLogger(filesDirectory)
        val passphrase = "very-secret-passphrase"

        runCatching {
            logger.track<Unit>(DiagnosticOperation.PACKAGE_IMPORT) {
                throw InspectionEnvelopeException("Unable to decrypt $passphrase")
            }
        }

        val serialized = logger.snapshot().toString() +
            File(filesDirectory, "diagnostics/events.jsonl").readText()
        assertFalse(serialized.contains(passphrase))
        assertTrue(serialized.contains("InspectionEnvelopeException"))
    }

    @Test
    fun malformedPersistedEventIsIgnoredWithoutHidingValidEvents() = runBlocking {
        val filesDirectory = temporary.newFolder("malformed")
        val directory = File(filesDirectory, "diagnostics").apply { mkdirs() }
        val source = LocalDiagnosticLogger(filesDirectory)
        source.recordSuccess(DiagnosticOperation.PACKAGE_IMPORT)
        val valid = source.snapshot().single()
        val eventsFile = File(directory, "events.jsonl")
        eventsFile.writeText(
            "{\"event\":\"invalid\",\"unsafe\":\"/home/private/file\"}\n" +
                Json.encodeToString(valid) + "\n" +
                "not-json\n"
        )

        assertEquals(listOf(valid), LocalDiagnosticLogger(filesDirectory).snapshot())
    }
}
