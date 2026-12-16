package de.dataport.argus.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import de.dataport.argus.data.local.ArgusDatabase
import de.dataport.argus.data.remote.FakeInspectionSyncRepository
import de.dataport.argus.diagnostics.DiagnosticLogger
import de.dataport.argus.diagnostics.LocalDiagnosticLogger
import de.dataport.argus.domain.repository.InspectionSyncRepository
import de.dataport.argus.security.AppLockManager
import de.dataport.argus.sync.CanonicalInspectionSyncArchiveStager
import de.dataport.argus.sync.InspectionSyncArchiveStager
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@TestInstallIn(
    components = [SingletonComponent::class],
    replaces = [AppModule::class]
)
object TestAppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): ArgusDatabase =
        Room.inMemoryDatabaseBuilder(context, ArgusDatabase::class.java)
            .build()

    @Provides
    fun dao(database: ArgusDatabase) = database.dao()

    @Provides
    @Singleton
    fun diagnostics(@ApplicationContext context: Context): DiagnosticLogger =
        LocalDiagnosticLogger(context)

    @Provides
    @Singleton
    fun inspectionSyncRepository(repository: FakeInspectionSyncRepository): InspectionSyncRepository =
        repository

    @Provides
    @Singleton
    fun inspectionSyncArchiveStager(
        stager: CanonicalInspectionSyncArchiveStager
    ): InspectionSyncArchiveStager = stager

    @Provides
    @Singleton
    fun appLockManager(): AppLockManager = AppLockManager.unlockedForTests()

    @Provides
    @Singleton
    fun okHttpClient(): OkHttpClient = OkHttpClient.Builder().build()
}
