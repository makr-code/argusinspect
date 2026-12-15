package de.dataport.argus.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import de.dataport.argus.data.local.ArgusDatabase
import de.dataport.argus.diagnostics.DiagnosticLogger
import de.dataport.argus.diagnostics.LocalDiagnosticLogger
import de.dataport.argus.security.AppLockManager
import javax.inject.Singleton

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
    fun appLockManager(): AppLockManager = AppLockManager.unlockedForTests()
}
