package de.dataport.argus.data.repository

import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

internal object TextMediaValidator {
    fun isValid(input: InputStream): Boolean = try {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        InputStreamReader(input, decoder).use { reader ->
            val buffer = CharArray(4096)
            var first = true
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                if (first && count >= 2 && buffer[0] == 'M' && buffer[1] == 'Z') return false
                first = false
                if ((0 until count).any { buffer[it] < ' ' && buffer[it] !in charArrayOf('\t', '\n', '\r') }) {
                    return false
                }
            }
        }
        true
    } catch (_: Exception) {
        false
    }
}
