package de.dataport.argus.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelImportRepositoryTest {
    @Test
    fun `sha256 accepts trimmed uppercase hexadecimal`() {
        val checksum = "A".repeat(64)

        assertTrue(ModelImportRepository.isValidSha256(checksum))
        assertEquals("a".repeat(64), ModelImportRepository.normalizeSha256(checksum))
    }

    @Test
    fun `sha256 rejects missing and non hexadecimal values`() {
        assertFalse(ModelImportRepository.isValidSha256(""))
        assertFalse(ModelImportRepository.isValidSha256("0".repeat(63)))
        assertFalse(ModelImportRepository.isValidSha256("g".repeat(64)))
    }

    @Test
    fun `deleting model also deletes trusted sidecar`() {
        val root = File("build/model-sidecar-delete-tests").apply {
            deleteRecursively()
            mkdirs()
        }
        val model = File(root, "model.litertlm").apply { writeText("model") }
        val sidecar = AiModelCatalog.sidecarFile(model).apply { writeText("a".repeat(64)) }

        ModelImportRepository.deleteModelFiles(model)

        assertFalse(model.exists())
        assertFalse(sidecar.exists())
        root.deleteRecursively()
    }

    @Test
    fun `trusted sidecar is written in normalized form`() {
        val root = File("build/model-sidecar-write-tests").apply {
            deleteRecursively()
            mkdirs()
        }
        val sidecar = File(root, "model.litertlm.sha256")

        ModelImportRepository.writeTrustedSidecar(sidecar, "A".repeat(64))

        assertEquals("${"a".repeat(64)}\n", sidecar.readText())
        root.deleteRecursively()
    }
}
