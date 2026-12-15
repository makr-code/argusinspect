package de.dataport.argus.data.remote

import de.dataport.argus.domain.repository.INSPECTION_SYNC_CONTRACT_VERSION
import de.dataport.argus.domain.repository.SyncResult
import de.dataport.argus.domain.repository.SyncUploadRequest
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class FakeInspectionSyncRepositoryTest {
    @Test
    fun isUnconfiguredAndNeverOpensArchive() = runBlocking {
        val repository = FakeInspectionSyncRepository()
        var opened = false
        val result = repository.upload(
            SyncUploadRequest(
                operationId = "operation",
                inspectionId = "inspection",
                packageId = "package",
                packageVersion = "1",
                archiveSha256 = "sha",
                archiveBytes = 3,
                mediaCount = 0,
                contractVersion = INSPECTION_SYNC_CONTRACT_VERSION
            )
        ) {
            opened = true
            ByteArrayInputStream(byteArrayOf(1))
        }

        assertSame(SyncResult.NotConfigured, result)
        assertFalse(opened)
        val capabilities = repository.capabilities()
        assertFalse(capabilities.configured)
        assertFalse(capabilities.upload)
        assertNull(capabilities.protocolVersion)
    }
}
