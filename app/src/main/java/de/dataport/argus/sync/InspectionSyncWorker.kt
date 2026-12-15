package de.dataport.argus.sync

import android.content.Context
import androidx.work.Data
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

class InspectionSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val operationId = inputData.getString(OPERATION_ID_KEY)?.takeIf { it.isNotBlank() }
            ?: return Result.failure()
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            InspectionSyncWorkerEntryPoint::class.java
        )
        return try {
            when (entryPoint.inspectionSyncService().synchronize(operationId)) {
                InspectionSynchronizeResult.Complete -> Result.success()
                InspectionSynchronizeResult.Retry -> Result.retry()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val OPERATION_ID_KEY = "operationId"

        fun inputData(operationId: String): Data = Data.Builder()
            .putString(OPERATION_ID_KEY, operationId)
            .build()
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface InspectionSyncWorkerEntryPoint {
    fun inspectionSyncService(): InspectionSyncService
}
