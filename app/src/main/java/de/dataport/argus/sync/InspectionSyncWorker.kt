package de.dataport.argus.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class InspectionSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = Result.failure()
}
