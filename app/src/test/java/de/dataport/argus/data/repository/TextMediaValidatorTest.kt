package de.dataport.argus.data.repository

import java.io.InputStream
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMediaValidatorTest {
    @Test
    fun acceptsValidUtf8AndRejectsLateBinaryContent() {
        assertTrue(TextMediaValidator.isValid("Prüfung\nZeile\t2".byteInputStream()))
        assertFalse(TextMediaValidator.isValid(("a".repeat(8192) + '\u0000').byteInputStream()))
        assertFalse(TextMediaValidator.isValid(byteArrayOf(0xc3.toByte(), 0x28).inputStream()))
        assertFalse(TextMediaValidator.isValid("MZ executable".byteInputStream()))
        assertFalse(TextMediaValidator.isValid("MZ executable".oneByteAtATime()))
        assertFalse(TextMediaValidator.isValid("text\u0085control".byteInputStream()))
    }

    @Test
    fun propagatesCancellationFromStreamingValidation() {
        val result = runCatching {
            TextMediaValidator.isValid("large text".byteInputStream()) {
                throw CancellationException("cancelled")
            }
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    private fun String.oneByteAtATime(): InputStream {
        val source = toByteArray()
        return object : InputStream() {
            private var position = 0

            override fun read(): Int =
                if (position == source.size) -1 else source[position++].toInt() and 0xff

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (position == source.size) return -1
                if (length == 0) return 0
                buffer[offset] = source[position++]
                return 1
            }
        }
    }
}
