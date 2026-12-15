package de.dataport.argus.security

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object InspectionEnvelope {
    const val MAX_CONTENT_BYTES = 250L * 1024L * 1024L
    const val PASSWORD_MIN_LENGTH = 12

    private val magic = "ARGUSENC".toByteArray(Charsets.US_ASCII)
    private const val VERSION: Int = 1
    private const val AES_256_GCM: Int = 1
    private const val PBKDF2_SHA256: Int = 1
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val TAG_BYTES = TAG_BITS / 8
    private const val ITERATIONS = 310_000
    private const val BUFFER_SIZE = 64 * 1024

    fun encode(
        input: InputStream,
        output: OutputStream,
        plaintextLength: Long,
        password: CharArray
    ) {
        require(password.size >= PASSWORD_MIN_LENGTH) { "Das Passwort muss mindestens 12 Zeichen lang sein." }
        require(plaintextLength in 0..MAX_CONTENT_BYTES) { "Der zu schützende Inhalt ist zu groß." }
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val iv = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
        val ciphertextLength = plaintextLength + TAG_BYTES
        val header = header(salt, iv, ciphertextLength)
        val cipher = newCipher(Cipher.ENCRYPT_MODE, password, salt, iv, header)
        output.write(header)

        val buffer = ByteArray(BUFFER_SIZE)
        var remaining = plaintextLength
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) throw InspectionEnvelopeException("Der zu schützende Inhalt ist unvollständig.")
            if (read == 0) continue
            remaining -= read
            val encrypted = cipher.update(buffer, 0, read)
            if (encrypted != null) output.write(encrypted)
        }
        if (input.read() >= 0) throw InspectionEnvelopeException("Der zu schützende Inhalt ist länger als angegeben.")
        output.write(cipher.doFinal())
    }

    fun decode(input: InputStream, output: OutputStream, password: CharArray) {
        val buffered = input as? java.io.BufferedInputStream ?: java.io.BufferedInputStream(input)
        val first = ByteArray(magic.size)
        buffered.mark(magic.size)
        val count = readFully(buffered, first)
        buffered.reset()
        require(count == magic.size && first.contentEquals(magic)) {
            "Die Datei ist kein geschütztes ARGUS-Paket."
        }
        decodeEnvelope(buffered, output, password)
    }

    fun isEnvelope(input: InputStream): Boolean {
        val bytes = ByteArray(magic.size)
        var offset = 0
        while (offset < bytes.size) {
            val read = input.read(bytes, offset, bytes.size - offset)
            if (read < 0) return false
            if (read == 0) continue
            offset += read
        }
        return bytes.contentEquals(magic)
    }

    private fun decodeEnvelope(input: InputStream, output: OutputStream, password: CharArray) {
        val data = DataInputStream(input)
        try {
            val headerMagic = ByteArray(magic.size)
            if (readFully(data, headerMagic) != headerMagic.size || !headerMagic.contentEquals(magic) ||
                data.readUnsignedByte() != VERSION ||
                data.readUnsignedByte() != AES_256_GCM ||
                data.readUnsignedByte() != PBKDF2_SHA256 ||
                data.readUnsignedByte() != SALT_BYTES ||
                data.readUnsignedByte() != IV_BYTES ||
                data.readUnsignedByte() != TAG_BYTES
            ) {
                throw InspectionEnvelopeException("Das geschützte Paketformat wird nicht unterstützt.")
            }
            val iterations = data.readInt()
            val ciphertextLength = data.readLong()
            if (iterations != ITERATIONS ||
                ciphertextLength < TAG_BYTES ||
                ciphertextLength - TAG_BYTES > MAX_CONTENT_BYTES
            ) {
                throw InspectionEnvelopeException("Das geschützte Paket ist ungültig oder zu groß.")
            }
            val salt = ByteArray(SALT_BYTES)
            val iv = ByteArray(IV_BYTES)
            if (readFully(data, salt) != salt.size || readFully(data, iv) != iv.size) throw EOFException()
            val header = header(salt, iv, ciphertextLength)
            val cipher = try {
                newCipher(Cipher.DECRYPT_MODE, password, salt, iv, header)
            } catch (_: Exception) {
                throw InspectionEnvelopeException.generic()
            }

            val buffer = ByteArray(BUFFER_SIZE)
            var remaining = ciphertextLength
            while (remaining > 0) {
                val read = data.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) throw InspectionEnvelopeException.generic()
                if (read == 0) continue
                remaining -= read
                val decrypted = cipher.update(buffer, 0, read)
                if (decrypted != null) output.write(decrypted)
            }
            if (data.read() >= 0) throw InspectionEnvelopeException("Das geschützte Paket enthält weitere Daten.")
            output.write(cipher.doFinal())
        } catch (exception: InspectionEnvelopeException) {
            throw exception
        } catch (_: EOFException) {
            throw InspectionEnvelopeException("Das geschützte Paket ist unvollständig.")
        } catch (_: GeneralSecurityException) {
            throw InspectionEnvelopeException.generic()
        }
    }

    private fun newCipher(
        mode: Int,
        password: CharArray,
        salt: ByteArray,
        iv: ByteArray,
        aad: ByteArray
    ): Cipher {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        val keyBytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
                updateAAD(aad)
            }
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun header(salt: ByteArray, iv: ByteArray, ciphertextLength: Long): ByteArray =
        ByteArrayOutputStream().use { bytes ->
            bytes.write(magic)
            bytes.write(VERSION)
            bytes.write(AES_256_GCM)
            bytes.write(PBKDF2_SHA256)
            bytes.write(SALT_BYTES)
            bytes.write(IV_BYTES)
            bytes.write(TAG_BYTES)
            writeInt(bytes, ITERATIONS)
            writeLong(bytes, ciphertextLength)
            bytes.write(salt)
            bytes.write(iv)
            bytes.toByteArray()
        }

    private fun writeInt(output: OutputStream, value: Int) {
        output.write(value ushr 24)
        output.write(value ushr 16)
        output.write(value ushr 8)
        output.write(value)
    }

    private fun writeLong(output: OutputStream, value: Long) {
        for (shift in 56 downTo 0 step 8) output.write((value ushr shift).toInt())
    }

    private fun readFully(input: InputStream, target: ByteArray): Int {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read < 0) return offset
            if (read == 0) continue
            offset += read
        }
        return offset
    }
}

class InspectionEnvelopeException internal constructor(message: String) : Exception(message) {
    internal companion object {
        fun generic() = InspectionEnvelopeException(
            "Das geschützte Paket kann nicht entschlüsselt werden. Passwort oder Datei ist ungültig."
        )
    }
}
