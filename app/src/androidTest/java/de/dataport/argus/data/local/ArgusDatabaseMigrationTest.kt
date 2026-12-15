package de.dataport.argus.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArgusDatabaseMigrationTest {
    @get:Rule
    val migrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ArgusDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseNames = mutableListOf<String>()

    @After
    fun cleanUpDatabases() {
        databaseNames.forEach(context::deleteDatabase)
    }

    @Test
    fun exportedCurrentSchemaCanCreateVersionEightDatabase() {
        val name = "schema-version-eight.db"
        databaseNames += name
        migrationTestHelper.createDatabase(name, 8).close()
    }

    @Test
    fun everyHistoricalVersionMigratesToVersionEightWithoutLosingRows() {
        for (startVersion in 1..7) {
            val name = "migration-start-$startVersion.db"
            databaseNames += name
            context.deleteDatabase(name)

            val openHelper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(name)
                    .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int
                        ) = Unit
                    })
                    .build()
            )
            val db = openHelper.writableDatabase
            createVersionOneSchema(db)
            insertVersionOneRows(db, startVersion)

            allMigrations()
                .filter { it.startVersion >= 1 && it.endVersion <= startVersion }
                .forEach { migration ->
                    migration.migrate(db)
                    db.version = migration.endVersion
                }

            insertRowsForVersion(db, startVersion)

            allMigrations()
                .filter { it.startVersion >= startVersion }
                .forEach { migration ->
                    migration.migrate(db)
                    db.version = migration.endVersion
                }

            assertEquals(8, db.version)
            assertMigratedValues(db, startVersion)
            assertEquals(0, scalarCount(db, "SELECT COUNT(*) FROM SyncOutboxEntity"))
            db.close()

            val room = Room.databaseBuilder(context, ArgusDatabase::class.java, name)
                .build()
            try {
                runBlocking {
                    val packageRow = room.dao().getPackage("package-$startVersion", "1.0")
                    assertNotNull(packageRow)
                    assertEquals(
                        if (startVersion >= 3) "archive.zip" else "",
                        packageRow!!.archivePath
                    )
                    assertEquals("inspection-$startVersion", room.dao().getInspection(
                        "inspection-$startVersion"
                    )?.inspectionId)
                }
            } finally {
                room.close()
                openHelper.close()
            }
        }
    }

    private fun allMigrations(): List<Migration> = listOf(
        ArgusDatabase.MIGRATION_1_2,
        ArgusDatabase.MIGRATION_2_3,
        ArgusDatabase.MIGRATION_3_4,
        ArgusDatabase.MIGRATION_4_5,
        ArgusDatabase.MIGRATION_5_6,
        ArgusDatabase.MIGRATION_6_7,
        ArgusDatabase.MIGRATION_7_8
    )

    private fun createVersionOneSchema(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE ChecklistPackageEntity (
                packageId TEXT NOT NULL,
                packageVersion TEXT NOT NULL,
                title TEXT NOT NULL,
                importedAt TEXT NOT NULL,
                packageJson TEXT NOT NULL,
                PRIMARY KEY(packageId, packageVersion)
            )"""
        )
        db.execSQL(
            """CREATE TABLE ChecklistDefinitionEntity (
                checklistId TEXT NOT NULL,
                checklistVersion TEXT NOT NULL,
                packageId TEXT NOT NULL,
                packageVersion TEXT NOT NULL,
                definitionJson TEXT NOT NULL,
                PRIMARY KEY(checklistId, checklistVersion, packageId, packageVersion)
            )"""
        )
        db.execSQL(
            """CREATE TABLE InspectionEntity (
                inspectionId TEXT NOT NULL PRIMARY KEY,
                packageId TEXT NOT NULL,
                packageVersion TEXT NOT NULL,
                checklistId TEXT NOT NULL,
                checklistVersion TEXT NOT NULL,
                facilityId TEXT NOT NULL,
                status TEXT NOT NULL,
                startedAt TEXT NOT NULL,
                completedAt TEXT,
                createdBy TEXT NOT NULL,
                deviceId TEXT NOT NULL,
                appVersion TEXT NOT NULL,
                syncStatus TEXT NOT NULL,
                lastModifiedAt TEXT NOT NULL,
                fileNumber TEXT NOT NULL,
                reason TEXT NOT NULL,
                organisation TEXT NOT NULL,
                operatingState TEXT NOT NULL,
                operatorRepresentative TEXT NOT NULL,
                responsiblePerson TEXT NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE InspectionResponseEntity (
                responseId TEXT NOT NULL PRIMARY KEY,
                inspectionId TEXT NOT NULL,
                sectionId TEXT NOT NULL,
                groupId TEXT NOT NULL,
                questionId TEXT NOT NULL,
                fieldId TEXT NOT NULL,
                valueJson TEXT NOT NULL,
                createdAt TEXT NOT NULL,
                updatedAt TEXT NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE UNIQUE INDEX index_InspectionResponseEntity_inspectionId_questionId_fieldId
                ON InspectionResponseEntity(inspectionId, questionId, fieldId)"""
        )
        db.execSQL(
            """CREATE TABLE DynamicFindingEntity (
                findingId TEXT NOT NULL PRIMARY KEY,
                inspectionId TEXT NOT NULL,
                sectionId TEXT,
                category TEXT NOT NULL,
                locationJson TEXT NOT NULL,
                findingText TEXT NOT NULL,
                operatorStatement TEXT NOT NULL,
                evidence TEXT NOT NULL,
                assessment TEXT NOT NULL,
                actionRequiredJson TEXT NOT NULL,
                responsiblePerson TEXT NOT NULL,
                dueDate TEXT NOT NULL,
                createdAt TEXT NOT NULL,
                createdBy TEXT NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE MediaAttachmentEntity (
                mediaId TEXT NOT NULL PRIMARY KEY,
                inspectionId TEXT NOT NULL,
                questionId TEXT,
                findingId TEXT,
                mediaType TEXT NOT NULL,
                fileName TEXT NOT NULL,
                localPath TEXT NOT NULL,
                storageReference TEXT,
                capturedAt TEXT NOT NULL,
                capturedBy TEXT NOT NULL,
                deviceId TEXT NOT NULL,
                checksum TEXT,
                syncStatus TEXT NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE SectionProgressEntity (
                inspectionId TEXT NOT NULL,
                sectionId TEXT NOT NULL,
                status TEXT NOT NULL,
                PRIMARY KEY(inspectionId, sectionId)
            )"""
        )
        db.version = 1
    }

    private fun insertVersionOneRows(db: SupportSQLiteDatabase, startVersion: Int) {
        val suffix = startVersion.toString()
        db.execSQL(
            "INSERT INTO ChecklistPackageEntity VALUES (?, ?, ?, ?, ?)",
            arrayOf<Any?>("package-$suffix", "1.0", "Package", "2025-01-01T00:00:00Z", "{}")
        )
        db.execSQL(
            "INSERT INTO ChecklistDefinitionEntity VALUES (?, ?, ?, ?, ?)",
            arrayOf<Any?>("checklist-$suffix", "1.0", "package-$suffix", "1.0", "{}")
        )
        db.execSQL(
            """INSERT INTO InspectionEntity VALUES
                (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            arrayOf<Any?>(
                "inspection-$suffix", "package-$suffix", "1.0", "checklist-$suffix", "1.0",
                "facility", "in_progress", "2025-01-01T00:00:00Z", null, "inspector",
                "device", "1.0", "local", "2025-01-01T00:00:00Z", "file", "reason",
                "organisation", "operating", "operator", "responsible"
            )
        )
        db.execSQL(
            "INSERT INTO InspectionResponseEntity VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf<Any?>(
                "response-$suffix", "inspection-$suffix", "section", "group", "question",
                "field", "\"answer\"", "2025-01-01T00:00:00Z", "2025-01-01T00:00:00Z"
            )
        )
        db.execSQL(
            "INSERT INTO DynamicFindingEntity VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf<Any?>(
                "finding-$suffix", "inspection-$suffix", "section", "category", "{}",
                "finding", "statement", "evidence", "assessment", "[]", "responsible",
                "2025-02-01", "2025-01-01T00:00:00Z", "inspector"
            )
        )
        db.execSQL(
            "INSERT INTO MediaAttachmentEntity VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf<Any?>(
                "media-$suffix", "inspection-$suffix", "question", null, "image", "image.jpg",
                "files/image-$suffix.jpg", null, "2025-01-01T00:00:00Z", "inspector",
                "device", "checksum", "local"
            )
        )
        db.execSQL(
            "INSERT INTO SectionProgressEntity VALUES (?, ?, ?)",
            arrayOf<Any?>("inspection-$suffix", "section", "visited")
        )
    }

    private fun insertRowsForVersion(db: SupportSQLiteDatabase, version: Int) {
        if (version >= 2) {
            db.execSQL(
                "INSERT INTO PackageMetadataEntity VALUES (?, ?, ?, ?)",
                arrayOf<Any?>("package-$version", "1.0", "key", "value")
            )
            db.execSQL(
                "INSERT INTO ChecklistPackageAnswerEntity VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any?>("package-$version", "1.0", "question", "field", "\"initial\"")
            )
        }
        if (version >= 3) {
            db.execSQL(
                "UPDATE ChecklistPackageEntity SET archivePath = ?, archiveSha256 = ? " +
                    "WHERE packageId = ?",
                arrayOf<Any?>("archive.zip", "sha256", "package-$version")
            )
        }
        if (version >= 4) {
            db.execSQL(
                "INSERT INTO PendingMediaEntity VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(
                    "pending-$version", "inspection-$version", "pending-$version.jpg",
                    "pending.jpg", "image", "jpg", "question", null,
                    "2025-01-01T00:00:00Z", "inspector", "device", null, "pending"
                )
            )
        }
        if (version >= 5) {
            db.execSQL(
                """INSERT INTO FollowUpItemEntity VALUES
                    (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                arrayOf<Any?>(
                    "followup-$version", "inspection-$version", "corrective", "Follow up",
                    "Description", "question", "finding-$version", "open", "responsible",
                    "2025-02-01", "evidence", "2025-01-01T00:00:00Z",
                    "2025-01-01T00:00:00Z", "inspector"
                )
            )
        }
        if (version >= 6) {
            db.execSQL(
                "INSERT INTO AnswerDraftEntity VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(
                    "inspection-$version", "question", "field", "section", "\"draft\"", 1L,
                    "2025-01-01T00:00:00Z"
                )
            )
        }
    }

    private fun assertMigratedValues(db: SupportSQLiteDatabase, startVersion: Int) {
        assertEquals("", scalarText(db, "SELECT overallAssessment FROM InspectionEntity"))
        assertEquals("", scalarText(db, "SELECT requiredFollowUp FROM InspectionEntity"))
        assertEquals(
            "2025-01-01T00:00:00Z",
            scalarText(db, "SELECT updatedAt FROM DynamicFindingEntity")
        )
        assertEquals(
            1,
            scalarCount(db, "SELECT COUNT(*) FROM InspectionResponseEntity")
        )
        assertEquals(1, scalarCount(db, "SELECT COUNT(*) FROM MediaAttachmentEntity"))
        assertEquals(1, scalarCount(db, "SELECT COUNT(*) FROM SectionProgressEntity"))
        if (startVersion >= 2) {
            assertEquals(1, scalarCount(db, "SELECT COUNT(*) FROM PackageMetadataEntity"))
            assertEquals(
                1,
                scalarCount(db, "SELECT COUNT(*) FROM ChecklistPackageAnswerEntity")
            )
        }
        if (startVersion >= 4) {
            assertEquals(1, scalarCount(db, "SELECT COUNT(*) FROM PendingMediaEntity"))
        }
        if (startVersion >= 5) {
            assertEquals(1, scalarCount(db, "SELECT COUNT(*) FROM FollowUpItemEntity"))
        }
        if (startVersion >= 6) {
            assertEquals(1, scalarCount(db, "SELECT COUNT(*) FROM AnswerDraftEntity"))
        }
    }

    private fun scalarText(db: SupportSQLiteDatabase, sql: String): String =
        db.query(sql).use { cursor ->
            assertEquals(true, cursor.moveToFirst())
            cursor.getString(0)
        }

    private fun scalarCount(db: SupportSQLiteDatabase, sql: String): Int =
        db.query(sql).use { cursor ->
            assertEquals(true, cursor.moveToFirst())
            cursor.getInt(0)
        }
}
