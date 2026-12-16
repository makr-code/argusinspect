package de.dataport.argus.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
