package de.dataport.argus.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChecklistPackageEntity::class, ChecklistDefinitionEntity::class, InspectionEntity::class,
        InspectionResponseEntity::class, DynamicFindingEntity::class, MediaAttachmentEntity::class,
        SectionProgressEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ArgusDatabase : RoomDatabase() {
    abstract fun dao(): ArgusDao
}
