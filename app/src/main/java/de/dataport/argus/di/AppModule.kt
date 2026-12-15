package de.dataport.argus.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import de.dataport.argus.data.local.ArgusDatabase
import de.dataport.argus.diagnostics.DiagnosticLogger
import de.dataport.argus.diagnostics.LocalDiagnosticLogger
import de.dataport.argus.security.AppLockManager
import javax.inject.Singleton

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
                ArgusDatabase.MIGRATION_6_7
            )
            .build()

    @Provides
    fun dao(database: ArgusDatabase) = database.dao()

    @Provides
    @Singleton
    fun diagnosticLogger(logger: LocalDiagnosticLogger): DiagnosticLogger = logger

    @Provides
    @Singleton
    fun appLockManager(): AppLockManager = AppLockManager.production()
}
