package de.dataport.argus.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.data.local.ArgusDao
import de.dataport.argus.data.local.SyncOutboxEntity
import de.dataport.argus.data.repository.InspectionExportRepository
import de.dataport.argus.domain.repository.INSPECTION_SYNC_CONTRACT_VERSION
import de.dataport.argus.domain.repository.InspectionSyncRepository
import de.dataport.argus.domain.repository.SyncConflictKind
import de.dataport.argus.domain.repository.SyncResult
import de.dataport.argus.domain.repository.SyncUploadRequest
import java.io.File
import java.io.InputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

object SyncReasonCode {
    const val NOT_CONFIGURED = "not_configured"
    const val RETRYABLE_ERROR = "local_retryable_error"
    const val INSPECTION_NOT_FOUND = "inspection_not_found"
    const val INSPECTION_NOT_COMPLETED = "inspection_not_completed"
}

data class StagedInspectionSyncArchive(
    val sha256: String,
    val bytes: Long,
    val open: () -> InputStream,
    val close: () -> Unit
)

interface InspectionSyncArchiveStager {
    suspend fun stage(inspectionId: String): StagedInspectionSyncArchive
}

class CanonicalInspectionSyncArchiveStager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val exportRepository: InspectionExportRepository
) : InspectionSyncArchiveStager {
    override suspend fun stage(inspectionId: String): StagedInspectionSyncArchive {
        val directory = File(context.cacheDir, "sync").apply {
            check(isDirectory || mkdirs()) { "Sync staging directory could not be created" }
        }
        val file = File(directory, "inspection-${UUID.randomUUID()}.zip")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            DigestOutputStream(file.outputStream().buffered(), digest).use { output ->
                exportRepository.exportInspection(inspectionId, output)
            }
            val bytes = file.length()
            return StagedInspectionSyncArchive(
                sha256 = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) },
                bytes = bytes,
                open = { file.inputStream() },
                close = { file.delete() }
            )
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
    }
}

sealed interface InspectionSynchronizeResult {
    data object Complete : InspectionSynchronizeResult
    data object Retry : InspectionSynchronizeResult
}

class InspectionSyncService @Inject constructor(
    private val dao: ArgusDao,
    private val syncRepository: InspectionSyncRepository,
    private val archiveStager: InspectionSyncArchiveStager
) {
    suspend fun synchronize(
        operationId: String,
        now: Instant = Instant.now()
    ): InspectionSynchronizeResult {
        val claimed = dao.claimSyncOutbox(operationId, now.toString()) ?: run {
            val existing = dao.getSyncOutbox(operationId)
            return if (existing?.status in de.dataport.argus.data.local.SyncOutboxStatus.outstanding) {
                InspectionSynchronizeResult.Retry
            } else {
                InspectionSynchronizeResult.Complete
            }
        }
        try {
            val capabilities = syncRepository.capabilities()
            if (!capabilities.configured || !capabilities.upload) {
                dao.markSyncOutboxNotConfigured(operationId, claimed.updatedAt, now.toString())
                return InspectionSynchronizeResult.Complete
            }

            val inspection = dao.getInspection(claimed.inspectionId)
            if (inspection == null) {
                dao.markSyncOutboxRejected(
                    operationId, claimed.updatedAt, now.toString(), SyncReasonCode.INSPECTION_NOT_FOUND
                )
                return InspectionSynchronizeResult.Complete
            }
            if (inspection.status != "completed") {
                dao.markSyncOutboxRejected(
                    operationId, claimed.updatedAt, now.toString(), SyncReasonCode.INSPECTION_NOT_COMPLETED
                )
                return InspectionSynchronizeResult.Complete
            }
            requireNotNull(dao.getPackage(inspection.packageId, inspection.packageVersion)) {
                "Inspection package not found"
            }

            val archive = withContext(Dispatchers.IO) {
                archiveStager.stage(inspection.inspectionId)
            }
            try {
                val request = SyncUploadRequest(
                    operationId = claimed.operationId,
                    inspectionId = inspection.inspectionId,
                    packageId = inspection.packageId,
                    packageVersion = inspection.packageVersion,
                    archiveSha256 = archive.sha256,
                    archiveBytes = archive.bytes,
                    mediaCount = dao.getMedia(inspection.inspectionId).size,
                    contractVersion = INSPECTION_SYNC_CONTRACT_VERSION
                )
                return settle(claimed, syncRepository.upload(request, archive.open), now)
            } finally {
                archive.close()
            }
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                dao.markSyncOutboxRetry(
                    operationId,
                    claimed.updatedAt,
                    now.plusSeconds(DEFAULT_RETRY_SECONDS).toString(),
                    now.toString(),
                    SyncReasonCode.RETRYABLE_ERROR
                )
            }
            throw error
        } catch (error: Exception) {
            dao.markSyncOutboxRetry(
                operationId,
                claimed.updatedAt,
                now.plusSeconds(DEFAULT_RETRY_SECONDS).toString(),
                now.toString(),
                SyncReasonCode.RETRYABLE_ERROR
            )
            throw error
        }
    }

    private suspend fun settle(
        claimed: SyncOutboxEntity,
        result: SyncResult,
        now: Instant
    ): InspectionSynchronizeResult {
        val settledAt = now.toString()
        when (result) {
            SyncResult.NotConfigured -> dao.markSyncOutboxNotConfigured(
                claimed.operationId, claimed.updatedAt, settledAt
            )
            is SyncResult.Accepted -> {
                require(result.receiptId.isNotBlank()) { "Accepted result requires a receipt id" }
                dao.markSyncOutboxAccepted(
                    claimed.operationId, claimed.updatedAt, settledAt
                )
            }
            is SyncResult.Conflict -> {
                if (result.kind == SyncConflictKind.DUPLICATE_OPERATION) {
                    dao.markSyncOutboxAccepted(
                        claimed.operationId, claimed.updatedAt, settledAt, result.code
                    )
                } else {
                    dao.markSyncOutboxConflict(
                        claimed.operationId, claimed.updatedAt, settledAt, result.code
                    )
                }
            }
            is SyncResult.Rejected -> dao.markSyncOutboxRejected(
                claimed.operationId, claimed.updatedAt, settledAt, result.reasonCode
            )
            is SyncResult.RetryLater -> {
                dao.markSyncOutboxRetry(
                    claimed.operationId,
                    claimed.updatedAt,
                    now.plusSeconds(TYPED_RETRY_SECONDS).toString(),
                    settledAt,
                    result.reasonCode
                )
                return InspectionSynchronizeResult.Retry
            }
        }
        return InspectionSynchronizeResult.Complete
    }

    companion object {
        private const val DEFAULT_RETRY_SECONDS = 5L * 60L
        private const val TYPED_RETRY_SECONDS = 24L * 60L * 60L
    }
}
