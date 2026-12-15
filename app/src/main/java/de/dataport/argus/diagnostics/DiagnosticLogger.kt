package de.dataport.argus.diagnostics

import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

interface DiagnosticLogger {
    suspend fun record(event: DiagnosticEvent): Boolean
    suspend fun snapshot(): List<DiagnosticEvent>
    suspend fun clear(): Boolean

    suspend fun recordStarted(
        operation: DiagnosticOperation,
        correlationId: String = UUID.randomUUID().toString(),
        fields: List<DiagnosticFieldValue> = emptyList()
    ): Boolean = record(
        DiagnosticEvent(
            timestamp = Instant.now().toString(),
            event = operation,
            outcome = DiagnosticOutcome.STARTED,
            durationMs = null,
            errorType = null,
            correlationId = correlationId,
            details = diagnosticDetails(fields)
        )
    )

    suspend fun recordSuccess(
        operation: DiagnosticOperation,
        durationMs: Long = 0,
        correlationId: String = UUID.randomUUID().toString(),
        fields: List<DiagnosticFieldValue> = emptyList()
    ): Boolean = record(
        DiagnosticEvent(
            timestamp = Instant.now().toString(),
            event = operation,
            outcome = DiagnosticOutcome.SUCCEEDED,
            durationMs = durationMs.coerceAtLeast(0),
            errorType = null,
            correlationId = correlationId,
            details = diagnosticDetails(fields)
        )
    )

    suspend fun recordFailure(
        operation: DiagnosticOperation,
        failure: Throwable,
        durationMs: Long = 0,
        correlationId: String = UUID.randomUUID().toString(),
        fields: List<DiagnosticFieldValue> = emptyList()
    ): Boolean = record(
        DiagnosticEvent(
            timestamp = Instant.now().toString(),
            event = operation,
            outcome = DiagnosticOutcome.FAILED,
            durationMs = durationMs.coerceAtLeast(0),
            errorType = failure.diagnosticType(),
            correlationId = correlationId,
            details = diagnosticDetails(fields)
        )
    )

    suspend fun recordCancelled(
        operation: DiagnosticOperation,
        durationMs: Long = 0,
        correlationId: String = UUID.randomUUID().toString(),
        fields: List<DiagnosticFieldValue> = emptyList()
    ): Boolean = record(
        DiagnosticEvent(
            timestamp = Instant.now().toString(),
            event = operation,
            outcome = DiagnosticOutcome.CANCELLED,
            durationMs = durationMs.coerceAtLeast(0),
            errorType = null,
            correlationId = correlationId,
            details = diagnosticDetails(fields)
        )
    )

    suspend fun <T> track(
        operation: DiagnosticOperation,
        fields: List<DiagnosticFieldValue> = emptyList(),
        block: suspend () -> T
    ): T {
        val correlationId = UUID.randomUUID().toString()
        val startedAtNanos = System.nanoTime()
        safelyRecord {
            recordStarted(operation, correlationId, fields)
        }
        try {
            val result = block()
            safelyRecord {
                recordSuccess(
                    operation,
                    elapsedMillis(startedAtNanos),
                    correlationId,
                    fields
                )
            }
            return result
        } catch (cancellation: CancellationException) {
            safelyRecord {
                recordCancelled(
                    operation,
                    elapsedMillis(startedAtNanos),
                    correlationId,
                    fields
                )
            }
            throw cancellation
        } catch (failure: Throwable) {
            safelyRecord {
                recordFailure(
                    operation,
                    failure,
                    elapsedMillis(startedAtNanos),
                    correlationId,
                    fields
                )
            }
            throw failure
        }
    }
}

private suspend fun safelyRecord(record: suspend () -> Boolean) {
    try {
        record()
    } catch (_: Throwable) {
        // Diagnostics must never replace a business result or failure.
    }
}

private fun elapsedMillis(startedAtNanos: Long): Long =
    TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startedAtNanos).coerceAtLeast(0))
