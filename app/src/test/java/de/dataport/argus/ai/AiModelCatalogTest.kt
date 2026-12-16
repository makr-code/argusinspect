package de.dataport.argus.ai

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiModelCatalogTest {
    private val root = File("build/ai-model-catalog-tests").apply {
        deleteRecursively()
        mkdirs()
    }

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun `catalog accepts regular litertlm files and rejects other entries`() {
        File(root, "model.LITERTLM").writeBytes(byteArrayOf(1, 2, 3))
        File(root, "notes.txt").writeText("not a model")
        File(root, "nested").mkdir()

        val models = AiModelCatalog.scanModels(root)

        assertEquals(listOf("model.LITERTLM"), models.map { it.fileName })
        assertEquals(3, models.single().byteSize)
        assertEquals("litertlm", models.single().runtime)
    }

    @Test
    fun `catalog rejects symbolic links`() {
        val target = File(root, "target.litertlm").apply { writeText("model") }
        val link = File(root, "linked.litertlm")
        try {
            Files.createSymbolicLink(link.toPath(), target.toPath().fileName)
        } catch (_: Exception) {
            return
        }

        assertEquals(emptyList<String>(), AiModelCatalog.scanModels(root).map { it.fileName }
            .filter { it == "linked.litertlm" })
    }

    @Test
    fun `catalog reports file sizes for capability validation`() {
        File(root, "empty.litertlm").createNewFile()
        File(root, "valid.litertlm").writeText("x")

        val models = AiModelCatalog.scanModels(root).associateBy { it.fileName }

        assertEquals(0L, models["empty.litertlm"]?.byteSize)
        assertEquals(1L, models["valid.litertlm"]?.byteSize)
        assertTrue(models.keys.all { it.endsWith(".litertlm") })
    }

    @Test
    fun `catalog reads trusted sha from sidecar only`() {
        val checksum = "a".repeat(64)
        val model = File(root, "trusted.litertlm").apply { writeText("x") }
        AiModelCatalog.sidecarFile(model).writeText("$checksum\n")
        File(root, "untrusted.litertlm").writeText("x")

        val models = AiModelCatalog.scanModels(root).associateBy { it.fileName }

        assertEquals(checksum, models["trusted.litertlm"]?.trustedSha256)
        assertEquals(null, models["untrusted.litertlm"]?.trustedSha256)
    }

    @Test
    fun `prepared models directory is a regular direct child`() {
        val filesDirectory = File(root, "files").apply { mkdirs() }

        val models = AiModelCatalog.prepareDirectory(filesDirectory)

        assertEquals(filesDirectory.canonicalFile, models.parentFile)
        assertTrue(models.isDirectory)
        assertEquals(models, AiModelCatalog.prepareDirectory(filesDirectory))
    }

    @Test
    fun `prepared models directory rejects symbolic link`() {
        val filesDirectory = File(root, "files").apply { mkdirs() }
        val external = File(root, "external-models").apply { mkdirs() }
        try {
            Files.createSymbolicLink(File(filesDirectory, "models").toPath(), external.toPath())
        } catch (_: Exception) {
            return
        }

        try {
            AiModelCatalog.prepareDirectory(filesDirectory)
            fail("A symlinked models directory must be rejected")
        } catch (_: IllegalStateException) {
            // expected
        }
    }
}
