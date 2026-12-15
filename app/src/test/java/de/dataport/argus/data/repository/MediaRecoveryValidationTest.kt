package de.dataport.argus.data.repository

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRecoveryValidationTest {
    @Test
    fun validatesRecoveredFileSignatureAndChecksum() {
        val file = File.createTempFile("argus-recovery", ".png")
        try {
            val bytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x01, 0x02
            )
            file.writeBytes(bytes)

            val verified = verifyMediaFile(file, "png")

            assertTrue(verified.checksum.matches(Regex("[0-9a-f]{64}")))
            assertArrayEquals(bytes, file.readBytes())
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsEmptyAndMismatchedRecoveredFiles() {
        val empty = File.createTempFile("argus-empty", ".jpg")
        val mismatched = File.createTempFile("argus-mismatch", ".jpg")
        try {
            assertThrows(IllegalStateException::class.java) {
                verifyMediaFile(empty, "jpg")
            }
            mismatched.writeBytes("not an image".toByteArray())
            assertThrows(IllegalStateException::class.java) {
                verifyMediaFile(mismatched, "jpg")
            }
        } finally {
            empty.delete()
            mismatched.delete()
        }
    }
}
