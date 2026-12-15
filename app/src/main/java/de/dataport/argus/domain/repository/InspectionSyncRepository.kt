package de.dataport.argus.domain.repository

import java.io.InputStream

const val INSPECTION_SYNC_CONTRACT_VERSION = "1.0"

data class SyncCapabilities(
    val configured: Boolean,
    val upload: Boolean,
    val protocolVersion: String?
)

data class SyncUploadRequest(
    val operationId: String,
    val inspectionId: String,
    val packageId: String,
    val packageVersion: String,
    val archiveSha256: String,
    val archiveBytes: Long,
    val mediaCount: Int,
    val contractVersion: String = INSPECTION_SYNC_CONTRACT_VERSION
)

enum class SyncConflictKind(val code: String) {
    SEALED_REVISION_CONFLICT("sealed_revision_conflict"),
    DUPLICATE_OPERATION("duplicate_operation"),
    UNKNOWN_INSPECTION("unknown_inspection")
}

interface InspectionSyncRepository {
    suspend fun capabilities(): SyncCapabilities

    suspend fun upload(
        request: SyncUploadRequest,
        openArchive: () -> InputStream
    ): SyncResult
}

sealed interface SyncResult {
    data object NotConfigured : SyncResult
    data class Accepted(val receiptId: String) : SyncResult
    data class Conflict(
        val kind: SyncConflictKind,
        val code: String = kind.code
    ) : SyncResult {
        init {
            requireStableSyncCode(code)
        }
    }
    data class RetryLater(val reasonCode: String) : SyncResult {
        init {
            requireStableSyncCode(reasonCode)
        }
    }
    data class Rejected(val reasonCode: String) : SyncResult {
        init {
            requireStableSyncCode(reasonCode)
        }
    }
}

private val STABLE_SYNC_CODE = Regex("[a-z][a-z0-9_.-]{0,63}")

private fun requireStableSyncCode(code: String) {
    require(STABLE_SYNC_CODE.matches(code)) { "Sync codes must be stable machine-readable identifiers" }
}
