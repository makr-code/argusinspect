package de.dataport.argus.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.dataport.argus.backup.BackupRepository
import de.dataport.argus.data.local.ArgusDatabase
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupDatabaseValidationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val files = mutableListOf<File>()
    private val live = Room.inMemoryDatabaseBuilder(context, ArgusDatabase::class.java).build()
    private val repository = BackupRepository(context, live)

    @After
    fun cleanup() {
        live.close()
        files.forEach { file ->
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
            File(file.path + "-journal").delete()
        }
    }

    @Test
    fun acceptsCurrentRoomSchema() {
        val file = createValidDatabase()

        repository.validateDatabaseSchema(file)
    }

    @Test
    fun rejectsCurrentIdentityWithMissingRequiredTable() {
        val file = createValidDatabase()
        val editor = Room.databaseBuilder(context, ArgusDatabase::class.java, file.absolutePath).build()
        try {
            editor.openHelper.writableDatabase.execSQL("DROP TABLE SectionProgressEntity")
        } finally {
            editor.close()
        }

        assertThrows(IllegalArgumentException::class.java) {
            repository.validateDatabaseSchema(file)
        }
    }

    @Test
    fun rejectsTheLiveApplicationDatabase() {
        assertThrows(IllegalArgumentException::class.java) {
            repository.validateDatabaseSchema(context.getDatabasePath("argus.db"))
        }
    }

    private fun createValidDatabase(): File {
        val file = File(context.cacheDir, "validation-${UUID.randomUUID()}.db")
        files += file
        val database = Room.databaseBuilder(context, ArgusDatabase::class.java, file.absolutePath)
            .build()
        try {
            require(database.openHelper.writableDatabase.version == 7)
        } finally {
            database.close()
        }
        return file
    }
}
