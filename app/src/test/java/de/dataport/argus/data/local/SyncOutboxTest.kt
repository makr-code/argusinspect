package de.dataport.argus.data.local

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncOutboxTest {
    @Test
    fun enqueuesOneOperationClaimsAtomicallyAndAcceptsCompletedInspection() = runBlocking {
        val dao = FakeOutboxDao()
        val first = dao.enqueueCompletedInspectionSync("inspection", "operation", "2026-01-01T00:00:00Z")
        val duplicate = dao.enqueueCompletedInspectionSync("inspection", "other", "2026-01-01T00:00:01Z")

        assertEquals(first, duplicate)
        assertEquals("operation", duplicate.operationId)
        assertEquals(SyncOutboxStatus.QUEUED, duplicate.status)

        val claim = dao.claimSyncOutbox("operation", "2026-01-01T00:01:00Z")
        assertEquals(SyncOutboxStatus.RUNNING, claim?.status)
        assertEquals(1, claim?.attemptCount)
        assertNull(dao.claimSyncOutbox("operation", "2026-01-01T00:01:01Z"))

        assertTrue(
            dao.markSyncOutboxAccepted(
                "operation",
                claim!!.updatedAt,
                "2026-01-01T00:02:00Z"
            )
        )
        assertEquals(SyncOutboxStatus.ACCEPTED, dao.getSyncOutbox("operation")?.status)
        assertEquals("synced", dao.currentInspection.syncStatus)
    }

    @Test
    fun retryIsUnavailableUntilItsDueTime() = runBlocking {
        val dao = FakeOutboxDao()
        dao.enqueueCompletedInspectionSync("inspection", "operation", "2026-01-01T00:00:00Z")
        val claim = requireNotNull(dao.claimSyncOutbox("operation", "2026-01-01T00:01:00Z"))

        assertTrue(
            dao.markSyncOutboxRetry(
                "operation",
                claim.updatedAt,
                "2026-01-01T00:10:00Z",
                "2026-01-01T00:02:00Z",
                "backend_busy"
            )
        )
        assertNull(dao.claimSyncOutbox("operation", "2026-01-01T00:09:59Z"))
        assertEquals(
            2,
            dao.claimSyncOutbox("operation", "2026-01-01T00:10:00Z")?.attemptCount
        )
    }

    @Test
    fun staleRunningAndNotConfiguredRowsCanBeReclaimed() = runBlocking {
        val dao = FakeOutboxDao()
        dao.enqueueCompletedInspectionSync("inspection", "operation", "2026-01-01T00:00:00Z")
        val first = requireNotNull(
            dao.claimSyncOutbox("operation", "2026-01-01T00:01:00Z")
        )
        assertNull(dao.claimSyncOutbox("operation", "2026-01-01T00:10:00Z"))

        val reclaimed = dao.claimSyncOutbox("operation", "2026-01-01T00:16:01Z")
        assertEquals(2, reclaimed?.attemptCount)
        assertTrue(reclaimed?.updatedAt == "2026-01-01T00:16:01Z")

        dao.forceStatus(SyncOutboxStatus.NOT_CONFIGURED)
        assertEquals(
            3,
            dao.claimSyncOutbox("operation", "2026-01-01T00:17:00Z")?.attemptCount
        )
    }

    private class FakeOutboxDao : ArgusDao by unsupportedOutboxDao() {
        var currentInspection = InspectionEntity(
            "inspection", "package", "1", "checklist", "1", "facility", "completed",
            "2025-01-01T00:00:00Z", "2026-01-01T00:00:00Z", "person", "device", "1",
            "sync_pending", "2026-01-01T00:00:00Z"
        )
        private var outbox: SyncOutboxEntity? = null

        override suspend fun getInspection(id: String) =
            currentInspection.takeIf { it.inspectionId == id }

        override suspend fun insertSyncOutbox(value: SyncOutboxEntity): Long {
            if (outbox?.inspectionId == value.inspectionId) return -1
            outbox = value
            return 1
        }

        override suspend fun getSyncOutbox(operationId: String) =
            outbox?.takeIf { it.operationId == operationId }

        override suspend fun getSyncOutboxForInspection(inspectionId: String) =
            outbox?.takeIf { it.inspectionId == inspectionId }

        override suspend fun claimSyncOutboxRow(
            operationId: String,
            now: String,
            leaseExpiredBefore: String
        ): Int {
            val current = getSyncOutbox(operationId) ?: return 0
            val claimable = when {
                current.status in listOf(
                    SyncOutboxStatus.QUEUED,
                    SyncOutboxStatus.RETRY_WAIT,
                    SyncOutboxStatus.NOT_CONFIGURED
                ) -> current.nextAttemptAt == null || current.nextAttemptAt <= now
                current.status == SyncOutboxStatus.RUNNING ->
                    current.updatedAt <= leaseExpiredBefore
                else -> false
            }
            if (!claimable) return 0
            outbox = current.copy(
                status = SyncOutboxStatus.RUNNING,
                attemptCount = current.attemptCount + 1,
                updatedAt = now
            )
            return 1
        }

        override suspend fun claimSyncOutbox(
            operationId: String,
            now: String
        ): SyncOutboxEntity? {
            val leaseExpiredBefore =
                java.time.Instant.parse(now).minusSeconds(15L * 60L).toString()
            if (claimSyncOutboxRow(operationId, now, leaseExpiredBefore) != 1) return null
            return getSyncOutbox(operationId)
        }

        override suspend fun enqueueCompletedInspectionSync(
            inspectionId: String,
            operationId: String,
            completedAt: String
        ) = super<ArgusDao>.enqueueCompletedInspectionSync(
            inspectionId, operationId, completedAt
        )

        override suspend fun updateRunningSyncOutbox(
            operationId: String,
            expectedUpdatedAt: String,
            status: String,
            nextAttemptAt: String?,
            settledAt: String,
            resultCode: String
        ): Int {
            val current = getSyncOutbox(operationId) ?: return 0
            if (current.status != SyncOutboxStatus.RUNNING ||
                current.updatedAt != expectedUpdatedAt
            ) return 0
            outbox = current.copy(
                status = status,
                nextAttemptAt = nextAttemptAt,
                updatedAt = settledAt,
                lastResultCode = resultCode
            )
            return 1
        }

        override suspend fun markInspectionSynced(inspectionId: String): Int {
            if (currentInspection.inspectionId != inspectionId ||
                currentInspection.status != "completed"
            ) return 0
            currentInspection = currentInspection.copy(
                syncStatus = "synced"
            )
            return 1
        }

        override suspend fun markSyncOutboxAccepted(
            operationId: String,
            expectedUpdatedAt: String,
            settledAt: String,
            resultCode: String
        ) = super<ArgusDao>.markSyncOutboxAccepted(
            operationId, expectedUpdatedAt, settledAt, resultCode
        )

        override suspend fun markSyncOutboxRetry(
            operationId: String,
            expectedUpdatedAt: String,
            nextAttemptAt: String,
            settledAt: String,
            resultCode: String
        ) = super<ArgusDao>.markSyncOutboxRetry(
            operationId, expectedUpdatedAt, nextAttemptAt, settledAt, resultCode
        )

        fun forceStatus(status: String) {
            outbox = requireNotNull(outbox).copy(status = status, nextAttemptAt = null)
        }
    }
}

private fun unsupportedOutboxDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader,
    arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
