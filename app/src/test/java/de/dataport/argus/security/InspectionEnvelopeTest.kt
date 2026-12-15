package de.dataport.argus.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class InspectionEnvelopeTest {
    private val password = "correct horse battery staple".toCharArray()

    @Test
    fun roundTripsCanonicalZipWithoutChangingIt() {
        val zip = byteArrayOf(0x50, 0x4b, 0x03, 0x04) +
            "manifest.yaml plaintext contract".toByteArray() + ByteArray(128) { it.toByte() }
        val envelope = encrypt(zip)
        val output = ByteArrayOutputStream()

        InspectionEnvelope.decode(ByteArrayInputStream(envelope), output, password.copyOf())

        assertTrue(InspectionEnvelope.isEnvelope(ByteArrayInputStream(envelope)))
        assertArrayEquals(zip, output.toByteArray())
        val ciphertextText = String(envelope.copyOfRange(54, envelope.size), Charsets.ISO_8859_1)
        assertFalse(ciphertextText.contains("PK\u0003\u0004"))
        assertFalse(ciphertextText.contains("manifest.yaml"))
    }

    @Test
    fun wrongPasswordFailsGenerically() {
        val envelope = encrypt("sensitive zip bytes".toByteArray())
        val failure = assertThrows(InspectionEnvelopeException::class.java) {
            InspectionEnvelope.decode(
                ByteArrayInputStream(envelope),
                ByteArrayOutputStream(),
                "a different password".toCharArray()
            )
        }
        assertTrue(failure.message.orEmpty().contains("Passwort oder Datei"))
        assertFalse(failure.message.orEmpty().contains("wrong"))
    }

    @Test
    fun tamperingFailsAuthentication() {
        val envelope = encrypt("canonical zip".toByteArray())
        envelope[55] = (envelope[55].toInt() xor 1).toByte()

        assertThrows(InspectionEnvelopeException::class.java) {
            InspectionEnvelope.decode(
                ByteArrayInputStream(envelope), ByteArrayOutputStream(), password.copyOf()
            )
        }
    }

    @Test
    fun invalidVersionIsRejected() {
        val envelope = encrypt(byteArrayOf(1, 2, 3))
        envelope[8] = 2
        assertThrows(InspectionEnvelopeException::class.java) {
            InspectionEnvelope.decode(
                ByteArrayInputStream(envelope), ByteArrayOutputStream(), password.copyOf()
            )
        }
    }

    @Test
    fun oversizedAndTruncatedEnvelopesAreRejected() {
        val oversized = encrypt(byteArrayOf(1))
        writeLong(oversized, 18, InspectionEnvelope.MAX_CONTENT_BYTES + 17)
        assertThrows(InspectionEnvelopeException::class.java) {
            InspectionEnvelope.decode(
                ByteArrayInputStream(oversized), ByteArrayOutputStream(), password.copyOf()
            )
        }

        val valid = encrypt(byteArrayOf(1, 2, 3, 4))
        assertThrows(InspectionEnvelopeException::class.java) {
            InspectionEnvelope.decode(
                ByteArrayInputStream(valid.copyOf(valid.size - 1)),
                ByteArrayOutputStream(),
                password.copyOf()
            )
        }
    }

    @Test
    fun detectsOnlyEnvelopeMagicAndEnforcesPasswordLength() {
        assertFalse(InspectionEnvelope.isEnvelope(ByteArrayInputStream("PK\u0003\u0004".toByteArray())))
        assertThrows(IllegalArgumentException::class.java) {
            InspectionEnvelope.encode(
                ByteArrayInputStream(byteArrayOf()),
                ByteArrayOutputStream(),
                0,
                "short".toCharArray()
            )
        }
    }

    private fun encrypt(plaintext: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        InspectionEnvelope.encode(
            ByteArrayInputStream(plaintext), output, plaintext.size.toLong(), password.copyOf()
        )
        return output.toByteArray()
    }

    private fun writeLong(target: ByteArray, offset: Int, value: Long) {
        for (index in 0 until 8) {
            target[offset + index] = (value ushr (56 - index * 8)).toByte()
        }
    }
}
