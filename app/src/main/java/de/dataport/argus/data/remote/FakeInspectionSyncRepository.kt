package de.dataport.argus.data.remote

import de.dataport.argus.domain.repository.InspectionSyncRepository
import de.dataport.argus.domain.repository.SyncResult
import de.dataport.argus.domain.repository.SyncCapabilities
import de.dataport.argus.domain.repository.SyncUploadRequest
import java.io.InputStream
import javax.inject.Inject

class FakeInspectionSyncRepository @Inject constructor() : InspectionSyncRepository {
    override suspend fun capabilities() = SyncCapabilities(
        configured = false,
        upload = false,
        protocolVersion = null
    )

    override suspend fun upload(
        request: SyncUploadRequest,
        openArchive: () -> InputStream
    ): SyncResult = SyncResult.NotConfigured
}
