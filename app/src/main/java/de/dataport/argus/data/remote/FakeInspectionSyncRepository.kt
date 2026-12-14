package de.dataport.argus.data.remote

import de.dataport.argus.domain.repository.InspectionSyncRepository
import de.dataport.argus.domain.repository.SyncResult
import javax.inject.Inject

class FakeInspectionSyncRepository @Inject constructor() : InspectionSyncRepository {
    override suspend fun sync(inspectionId: String): SyncResult = SyncResult.NotConfigured
}
