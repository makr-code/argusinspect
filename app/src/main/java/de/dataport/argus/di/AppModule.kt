package de.dataport.argus.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import de.dataport.argus.data.local.ArgusDatabase
import de.dataport.argus.data.remote.FakeInspectionSyncRepository
import de.dataport.argus.diagnostics.DiagnosticLogger
import de.dataport.argus.diagnostics.LocalDiagnosticLogger
import de.dataport.argus.domain.repository.InspectionSyncRepository
import de.dataport.argus.installer.InstallerManifestParser
import de.dataport.argus.security.AppLockManager
import de.dataport.argus.sync.CanonicalInspectionSyncArchiveStager
import de.dataport.argus.sync.InspectionSyncArchiveStager
import javax.inject.Singleton
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): ArgusDatabase =
        Room.databaseBuilder(context, ArgusDatabase::class.java, "argus.db")
            .addMigrations(
                ArgusDatabase.MIGRATION_1_2,
                ArgusDatabase.MIGRATION_2_3,
                ArgusDatabase.MIGRATION_3_4,
                ArgusDatabase.MIGRATION_4_5,
                ArgusDatabase.MIGRATION_5_6,
                ArgusDatabase.MIGRATION_6_7,
                ArgusDatabase.MIGRATION_7_8
            )
            .build()

    @Provides
    fun dao(database: ArgusDatabase) = database.dao()

    @Provides
    @Singleton
    fun diagnosticLogger(logger: LocalDiagnosticLogger): DiagnosticLogger = logger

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
    fun appLockManager(@ApplicationContext context: Context): AppLockManager =
        AppLockManager.production(context)

    @Provides
    @Singleton
    fun okHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .addNetworkInterceptor { chain ->
            check(InstallerManifestParser.isAllowedHttpsUrl(chain.request().url.toString())) {
                "Installer network host is not permitted."
            }
            chain.proceed(chain.request())
        }
        .build()
}
