package de.dataport.argus.data.repository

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
    }
}
