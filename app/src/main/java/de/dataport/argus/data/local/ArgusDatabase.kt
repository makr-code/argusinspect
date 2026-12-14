package de.dataport.argus.data.local

import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChecklistPackageEntity::class, ChecklistDefinitionEntity::class, InspectionEntity::class,
        PackageMetadataEntity::class, ChecklistPackageAnswerEntity::class,
        InspectionResponseEntity::class, DynamicFindingEntity::class, MediaAttachmentEntity::class,
        SectionProgressEntity::class
    ],
    version = 3,
    exportSchema = false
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
    }
}
