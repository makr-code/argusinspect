package de.dataport.argus.backup

import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupRestoreBootstrapTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun replacesCurrentStateAndRemovesMarker() {
        val fixture = fixture(originals = setOf("database", "files-media"))
        fixture.currentDatabase.writeText("old")
        File(fixture.files, "media").apply { mkdirs() }.resolve("old.txt").writeText("old")
        fixture.stagedDatabase.writeText("new")
        fixture.stagedRoot("media").resolve("new.txt").writeText("new")

        BackupRestoreBootstrap.applyPending(fixture.files, fixture.currentDatabase, fixture.markerDir)

        assertEquals("new", fixture.currentDatabase.readText())
        assertFalse(File(fixture.files, "media/old.txt").exists())
        assertEquals("new", File(fixture.files, "media/new.txt").readText())
        assertFalse(fixture.marker.exists())
        assertFalse(fixture.rollback("database").exists())
    }

    @Test
    fun resumesAfterOriginalWasAlreadyMovedToRollback() {
        val fixture = fixture(originals = setOf("database"))
        fixture.stagedDatabase.writeText("new")
        fixture.rollback("database").apply { parentFile!!.mkdirs() }.writeText("old")

        BackupRestoreBootstrap.applyPending(fixture.files, fixture.currentDatabase, fixture.markerDir)

        assertEquals("new", fixture.currentDatabase.readText())
        assertFalse(fixture.rollback("database").exists())
        assertFalse(fixture.marker.exists())
    }

    @Test
    fun rollsBackButPreservesMarkerWhenPreparedStateIsIncomplete() {
        val fixture = fixture(originals = setOf("database", "files-packages"))
        fixture.currentDatabase.writeText("old")
        File(fixture.files, "packages").apply { mkdirs() }.resolve("old.zip").writeText("old")
        fixture.stagedDatabase.writeText("new")
        fixture.stagedRoot("package_media").deleteRecursively()

        assertThrows(IllegalStateException::class.java) {
            BackupRestoreBootstrap.applyPending(
                fixture.files,
                fixture.currentDatabase,
                fixture.markerDir
            )
        }

        assertEquals("old", fixture.currentDatabase.readText())
        assertEquals("old", File(fixture.files, "packages/old.zip").readText())
        assertTrue(fixture.marker.exists())
        assertFalse(fixture.rollback("database").exists())
    }

    @Test
    fun invalidMarkerIsNotDeleted() {
        val fixture = fixture()
        fixture.marker.writeText("""{"schema":999,"operationId":"bad"}""")

        assertThrows(IllegalStateException::class.java) {
            BackupRestoreBootstrap.applyPending(
                fixture.files,
                fixture.currentDatabase,
                fixture.markerDir
            )
        }

        assertTrue(fixture.marker.exists())
    }

    @Test
    fun missingStageWithoutInstallingMarkerCannotBeTreatedAsCompleted() {
        val fixture = fixture(originals = setOf("database"), installing = false)
        fixture.currentDatabase.writeText("old")

        assertThrows(IllegalStateException::class.java) {
            BackupRestoreBootstrap.applyPending(
                fixture.files,
                fixture.currentDatabase,
                fixture.markerDir
            )
        }

        assertEquals("old", fixture.currentDatabase.readText())
        assertTrue(fixture.marker.exists())
    }

    @Test
    fun installingMarkerCanResumeAfterStageWasPublished() {
        val fixture = fixture(originals = setOf("database"), installing = true)
        fixture.currentDatabase.writeText("new")
        fixture.rollback("database").apply { parentFile!!.mkdirs() }.writeText("old")

        BackupRestoreBootstrap.applyPending(
            fixture.files,
            fixture.currentDatabase,
            fixture.markerDir
        )

        assertEquals("new", fixture.currentDatabase.readText())
        assertFalse(fixture.marker.exists())
    }

    @Test
    fun nextLaunchAfterRollbackCleansAbortedRestoreWithoutPublishingOriginals() {
        val fixture = fixture(originals = setOf("database"), installing = true)
        fixture.currentDatabase.writeText("old")
        fixture.marker.writeText(
            markerJson(
                fixture.operationId,
                setOf("database"),
                installing = true
            ).replace(
                "\"phase\":\"INSTALLING\"",
                "\"phase\":\"ROLLED_BACK\""
            )
        )

        BackupRestoreBootstrap.applyPending(
            fixture.files,
            fixture.currentDatabase,
            fixture.markerDir
        )

        assertEquals("old", fixture.currentDatabase.readText())
        assertFalse(fixture.marker.exists())
    }

    @Test
    fun prepareCopiesAndFlushesOnlyBesideManagedDestinations() {
        val fixture = fixture(createMarker = false)
        val extractedRoot = temporary.newFolder("extracted-${UUID.randomUUID()}")
        val extractedDatabase = File(extractedRoot, "backup/argus.db").apply {
            parentFile!!.mkdirs()
            writeText("new")
        }
        val extractedFiles = File(extractedRoot, "files").apply { mkdirs() }
        ROOTS.forEach { root ->
            File(extractedFiles, root).apply { mkdirs() }.resolve("$root.txt").writeText(root)
        }

        BackupRestoreBootstrap.prepare(
            fixture.operationId,
            ExtractedBackup(extractedDatabase, extractedFiles),
            fixture.currentDatabase,
            fixture.files,
            fixture.markerDir
        )

        assertTrue(fixture.marker.isFile)
        assertEquals("new", fixture.stagedDatabase.readText())
        ROOTS.forEach {
            assertEquals(it, fixture.stagedRoot(it).resolve("$it.txt").readText())
        }
        assertTrue(extractedDatabase.exists())
        assertFalse(File(fixture.operationRoot, "new").exists())
    }

    private fun fixture(
        originals: Set<String> = emptySet(),
        createMarker: Boolean = true,
        installing: Boolean = false
    ): Fixture {
        val files = temporary.newFolder("files-${UUID.randomUUID()}")
        val databaseDir = temporary.newFolder("database-${UUID.randomUUID()}")
        val database = File(databaseDir, "argus.db")
        val markerDir = temporary.newFolder("markers-${UUID.randomUUID()}")
        val operationId = "restore-${UUID.randomUUID()}"
        val operationRoot = temporary.newFolder("cache-$operationId")
        val stagedDatabase = File(databaseDir, ".$operationId-database-staged")
        val marker = File(markerDir, BackupRestoreBootstrap.PENDING_FILE)
        ROOTS.forEach { File(files, ".$operationId-files-$it-staged").mkdirs() }
        if (createMarker) marker.writeText(markerJson(operationId, originals, installing))
        return Fixture(
            files,
            database,
            markerDir,
            operationId,
            operationRoot,
            stagedDatabase,
            marker
        )
    }

    private fun markerJson(
        operationId: String,
        originals: Set<String>,
        installing: Boolean = false
    ): String {
        val states = TARGETS.joinToString(",") {
            """{"name":"$it","hadOriginal":${it in originals}}"""
        }
        val phase = if (installing) "INSTALLING" else "PREPARED"
        return """{"schema":1,"operationId":"$operationId","targets":[$states],"phase":"$phase"}"""
    }

    private data class Fixture(
        val files: File,
        val currentDatabase: File,
        val markerDir: File,
        val operationId: String,
        val operationRoot: File,
        val stagedDatabase: File,
        val marker: File
    ) {
        fun stagedRoot(root: String) = File(files, ".$operationId-files-$root-staged")
        fun rollback(target: String) =
            if (target == "database") {
                File(currentDatabase.parentFile, ".$operationId-database-rollback")
            } else {
                File(files, ".$operationId-$target-rollback")
            }
    }

    private companion object {
        val ROOTS = listOf("packages", "package_media", "media")
        val TARGETS = listOf("database") +
            ROOTS.map { "files-$it" } +
            listOf("database-wal", "database-shm", "database-journal")
    }
}
