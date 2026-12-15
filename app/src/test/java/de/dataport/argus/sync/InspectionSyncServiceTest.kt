package de.dataport.argus.sync

import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.ChecklistPackageEntity
import de.dataport.argus.data.local.InspectionEntity
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.local.SyncOutboxEntity
import de.dataport.argus.data.local.SyncOutboxStatus
import de.dataport.argus.domain.repository.INSPECTION_SYNC_CONTRACT_VERSION
import de.dataport.argus.domain.repository.InspectionSyncRepository
import de.dataport.argus.domain.repository.SyncCapabilities
import de.dataport.argus.domain.repository.SyncConflictKind
import de.dataport.argus.domain.repository.SyncResult
import de.dataport.argus.domain.repository.SyncUploadRequest
import java.io.ByteArrayInputStream
import java.lang.reflect.Proxy
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class InspectionSyncServiceTest {
    @Test
    fun uploadsCanonicalArchiveWithStableOperationAndSettlement() = runBlocking {
        val dao = ServiceDao()
        val repository = RecordingRepository()
        val service = InspectionSyncService(
            dao,
            repository,
            object : InspectionSyncArchiveStager {
                override suspend fun stage(inspectionId: String) = StagedInspectionSyncArchive(
                    sha256 = "0123456789abcdef",
                    bytes = 3,
                    open = { ByteArrayInputStream(byteArrayOf(1, 2, 3)) },
                    close = {}
                )
            }
        )

        val result = service.synchronize("operation", Instant.parse("2026-01-01T00:01:00Z"))

        assertSame(InspectionSynchronizeResult.Complete, result)
        assertEquals("operation", repository.request?.operationId)
        assertEquals("inspection", repository.request?.inspectionId)
        assertEquals("package", repository.request?.packageId)
        assertEquals("1", repository.request?.packageVersion)
        assertEquals("0123456789abcdef", repository.request?.archiveSha256)
        assertEquals(3L, repository.request?.archiveBytes)
        assertEquals(1, repository.request?.mediaCount)
        assertEquals(INSPECTION_SYNC_CONTRACT_VERSION, repository.request?.contractVersion)
        assertArrayEquals(byteArrayOf(1, 2, 3), repository.openedBytes)
        assertEquals(SyncOutboxStatus.ACCEPTED, dao.outbox.status)
        assertEquals("synced", dao.currentInspection.syncStatus)
    }

    @Test
    fun unconfiguredRepositoryDoesNotStageAnArchive() = runBlocking {
        var staged = false
        val dao = ServiceDao()
        val service = InspectionSyncService(
            dao,
            RecordingRepository(configured = false),
            object : InspectionSyncArchiveStager {
                override suspend fun stage(inspectionId: String): StagedInspectionSyncArchive {
                    staged = true
                    error("Must not stage")
                }
            }
        )

        service.synchronize("operation", Instant.parse("2026-01-01T00:01:00Z"))

        assertEquals(false, staged)
        assertEquals(SyncOutboxStatus.NOT_CONFIGURED, dao.outbox.status)
        assertEquals("sync_pending", dao.currentInspection.syncStatus)
    }

    @Test
    fun duplicateOperationIsSettledAsAccepted() = runBlocking {
        val dao = ServiceDao()
        val service = InspectionSyncService(
            dao,
            RecordingRepository(
                result = SyncResult.Conflict(SyncConflictKind.DUPLICATE_OPERATION)
            ),
            successfulStager()
        )

        service.synchronize("operation", Instant.parse("2026-01-01T00:01:00Z"))

        assertEquals(SyncOutboxStatus.ACCEPTED, dao.outbox.status)
        assertEquals("synced", dao.currentInspection.syncStatus)
    }

    @Test
    fun notYetDueOutstandingOperationRequestsAnotherWorkerAttempt() = runBlocking {
        val dao = ServiceDao()
        dao.outbox = dao.outbox.copy(
            status = SyncOutboxStatus.RETRY_WAIT,
            nextAttemptAt = "2026-01-01T01:00:00Z"
        )
        val service = InspectionSyncService(
            dao, RecordingRepository(), successfulStager()
        )

        val result = service.synchronize(
            "operation", Instant.parse("2026-01-01T00:10:00Z")
        )

        assertSame(InspectionSynchronizeResult.Retry, result)
    }

    private fun successfulStager() = object : InspectionSyncArchiveStager {
        override suspend fun stage(inspectionId: String) = StagedInspectionSyncArchive(
            sha256 = "0123456789abcdef",
            bytes = 3,
            open = { ByteArrayInputStream(byteArrayOf(1, 2, 3)) },
            close = {}
        )
    }

    private class RecordingRepository(
        private val configured: Boolean = true,
        private val result: SyncResult = SyncResult.Accepted("receipt")
    ) : InspectionSyncRepository {
        var request: SyncUploadRequest? = null
        var openedBytes: ByteArray? = null

        override suspend fun capabilities() = SyncCapabilities(
            configured = configured,
            upload = configured,
            protocolVersion = if (configured) "test-1" else null
        )

        override suspend fun upload(
            request: SyncUploadRequest,
            openArchive: () -> java.io.InputStream
        ): SyncResult {
            this.request = request
            openedBytes = openArchive().use { it.readBytes() }
            return result
        }
    }

    private class ServiceDao : ArgusDao by unsupportedServiceDao() {
        var currentInspection = InspectionEntity(
            "inspection", "package", "1", "checklist", "1", "facility", "completed",
            "2025-01-01T00:00:00Z", "2026-01-01T00:00:00Z", "person", "device", "1",
            "sync_pending", "2026-01-01T00:00:00Z"
        )
        var outbox = SyncOutboxEntity(
            "operation", "inspection", SyncOutboxStatus.QUEUED, 0, null,
            "2026-01-01T00:00:00Z", "2026-01-01T00:00:00Z", null
        )

        override suspend fun claimSyncOutbox(operationId: String, now: String): SyncOutboxEntity? {
            if (operationId != outbox.operationId || outbox.status != SyncOutboxStatus.QUEUED) {
                return null
            }
            outbox = outbox.copy(
                status = SyncOutboxStatus.RUNNING,
                attemptCount = outbox.attemptCount + 1,
                updatedAt = now
            )
            return outbox
        }

        override suspend fun getSyncOutbox(operationId: String) =
            outbox.takeIf { it.operationId == operationId }

        override suspend fun getInspection(id: String) =
            currentInspection.takeIf { it.inspectionId == id }

        override suspend fun getPackage(id: String, version: String) =
            ChecklistPackageEntity(id, version, "Package", "now", "{}")

        override suspend fun getMedia(id: String) = listOf(
            MediaAttachmentEntity(
                "media", id, null, null, "image/png", "image.png", "path", null,
                "now", "person", "device", null, "local"
            )
        )

        override suspend fun markSyncOutboxNotConfigured(
            operationId: String,
            expectedUpdatedAt: String,
            settledAt: String
        ): Boolean {
            outbox = outbox.copy(
                status = SyncOutboxStatus.NOT_CONFIGURED,
                updatedAt = settledAt,
                lastResultCode = SyncOutboxStatus.NOT_CONFIGURED
            )
            return true
        }

        override suspend fun markSyncOutboxAccepted(
            operationId: String,
            expectedUpdatedAt: String,
            settledAt: String,
            resultCode: String
        ): Boolean {
            outbox = outbox.copy(
                status = SyncOutboxStatus.ACCEPTED,
                updatedAt = settledAt,
                lastResultCode = resultCode
            )
            currentInspection = currentInspection.copy(syncStatus = "synced")
            return true
        }
    }
}

private fun unsupportedServiceDao(): ArgusDao = Proxy.newProxyInstance(
    ArgusDao::class.java.classLoader,
    arrayOf(ArgusDao::class.java)
) { _, method, _ -> error("Unexpected DAO call: ${method.name}") } as ArgusDao
