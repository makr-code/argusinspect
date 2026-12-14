package de.dataport.argus.data.repository

import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException

internal object TextMediaValidator {
    fun isValid(input: InputStream, checkActive: () -> Unit = {}): Boolean = try {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        InputStreamReader(input, decoder).use { reader ->
            val buffer = CharArray(4096)
            var prefixLength = 0
            var firstCharacterIsM = false
            while (true) {
                checkActive()
                val count = reader.read(buffer)
                if (count < 0) break
                for (index in 0 until count) {
                    val character = buffer[index]
                    if (prefixLength < 2) {
                        if (prefixLength == 0) firstCharacterIsM = character == 'M'
                        else if (firstCharacterIsM && character == 'Z') return false
                        prefixLength++
                    }
                    if ((character < ' ' && character != '\t' && character != '\n' && character != '\r') ||
                        character in '\u007f'..'\u009f') {
                        return false
                    }
                }
            }
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}
