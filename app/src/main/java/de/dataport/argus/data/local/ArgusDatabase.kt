package de.dataport.argus.data.local

import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChecklistPackageEntity::class, ChecklistDefinitionEntity::class, InspectionEntity::class,
        PackageMetadataEntity::class, ChecklistPackageAnswerEntity::class,
        InspectionResponseEntity::class, AnswerDraftEntity::class,
        DynamicFindingEntity::class, MediaAttachmentEntity::class,
        PendingMediaEntity::class, FollowUpItemEntity::class, SectionProgressEntity::class,
        SyncOutboxEntity::class
    ],
    version = 8,
    exportSchema = true
)
abstract class ArgusDatabase : RoomDatabase() {
    abstract fun dao(): ArgusDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS PackageMetadataEntity (packageId TEXT NOT NULL, packageVersion TEXT NOT NULL, metadataKey TEXT NOT NULL, metadataValue TEXT NOT NULL, PRIMARY KEY(packageId, packageVersion, metadataKey))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS ChecklistPackageAnswerEntity (packageId TEXT NOT NULL, packageVersion TEXT NOT NULL, questionId TEXT NOT NULL, fieldId TEXT NOT NULL, valueJson TEXT NOT NULL, PRIMARY KEY(packageId, packageVersion, questionId, fieldId))"
                )
                db.execSQL("ALTER TABLE InspectionEntity ADD COLUMN overallAssessment TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE InspectionEntity ADD COLUMN requiredFollowUp TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ChecklistPackageEntity ADD COLUMN archivePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE ChecklistPackageEntity ADD COLUMN archiveSha256 TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS PendingMediaEntity (
                        pendingId TEXT NOT NULL PRIMARY KEY,
                        inspectionId TEXT NOT NULL,
                        localPath TEXT NOT NULL,
                        fileName TEXT NOT NULL,
                        mediaType TEXT NOT NULL,
                        extension TEXT NOT NULL,
                        questionId TEXT,
                        findingId TEXT,
                        capturedAt TEXT NOT NULL,
                        capturedBy TEXT NOT NULL,
                        deviceId TEXT NOT NULL,
                        failureReason TEXT,
                        status TEXT NOT NULL
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_PendingMediaEntity_localPath ON PendingMediaEntity(localPath)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_PendingMediaEntity_inspectionId ON PendingMediaEntity(inspectionId)"
                )
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS FollowUpItemEntity (
                        followUpId TEXT NOT NULL PRIMARY KEY,
                        inspectionId TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        questionId TEXT,
                        findingId TEXT,
                        status TEXT NOT NULL,
                        responsiblePerson TEXT NOT NULL,
                        dueDate TEXT NOT NULL,
                        evidence TEXT NOT NULL,
                        createdAt TEXT NOT NULL,
                        updatedAt TEXT NOT NULL,
                        createdBy TEXT NOT NULL
                    )"""
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_FollowUpItemEntity_inspectionId ON FollowUpItemEntity(inspectionId)"
                )
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS AnswerDraftEntity (
                        inspectionId TEXT NOT NULL,
                        questionId TEXT NOT NULL,
                        fieldId TEXT NOT NULL,
                        sectionId TEXT NOT NULL,
                        valueJson TEXT NOT NULL,
                        revision INTEGER NOT NULL,
                        updatedAt TEXT NOT NULL,
                        PRIMARY KEY(inspectionId, questionId, fieldId)
                    )"""
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_AnswerDraftEntity_inspectionId ON AnswerDraftEntity(inspectionId)"
                )
            }
        }
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE DynamicFindingEntity ADD COLUMN updatedAt TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "UPDATE DynamicFindingEntity SET updatedAt = createdAt WHERE updatedAt = ''"
                )
            }
        }
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS SyncOutboxEntity (
                        operationId TEXT NOT NULL PRIMARY KEY,
                        inspectionId TEXT NOT NULL,
                        status TEXT NOT NULL,
                        attemptCount INTEGER NOT NULL,
                        nextAttemptAt TEXT,
                        createdAt TEXT NOT NULL,
                        updatedAt TEXT NOT NULL,
                        lastResultCode TEXT
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_SyncOutboxEntity_inspectionId " +
                        "ON SyncOutboxEntity(inspectionId)"
                )
            }
        }
    }
}
