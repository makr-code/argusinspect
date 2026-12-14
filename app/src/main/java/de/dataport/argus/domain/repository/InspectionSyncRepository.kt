package de.dataport.argus.domain.repository

interface InspectionSyncRepository {
    suspend fun sync(inspectionId: String): SyncResult
}

sealed interface SyncResult {
    data object NotConfigured : SyncResult
}
