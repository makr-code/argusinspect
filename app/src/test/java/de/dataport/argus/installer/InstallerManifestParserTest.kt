package de.dataport.argus.installer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallerManifestParserTest {
    @Test
    fun `manifest is parsed strictly`() {
        val manifest = InstallerManifestParser.parse(validManifest())

        assertEquals(613722264L, manifest.model.size)
        assertEquals("Apache-2.0", manifest.model.license)
        assertEquals("*.arguspkg.zip", manifest.packages.assetFilter)
    }

    @Test
    fun `manifest rejects unknown fields and unpinned model urls`() {
        assertThrows(IllegalArgumentException::class.java) {
            InstallerManifestParser.parse(validManifest().replace("  size: ", "  unexpected: true\n  size: "))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InstallerManifestParser.parse(validManifest().replace("/resolve/${REVISION}/", "/resolve/main/"))
        }
    }

    @Test
    fun `URL allowlist rejects untrusted redirects`() {
        assertTrue(InstallerManifestParser.isAllowedHttpsUrl("https://huggingface.co/model"))
        assertTrue(InstallerManifestParser.isAllowedHttpsUrl("https://objects.githubusercontent.com/release.zip"))
        assertTrue(InstallerManifestParser.isAllowedHttpsUrl("https://us.aws.cdn.hf.co/file"))
        assertFalse(InstallerManifestParser.isAllowedHttpsUrl("http://huggingface.co/model"))
        assertFalse(InstallerManifestParser.isAllowedHttpsUrl("https://huggingface.co.example/model"))
        assertFalse(InstallerManifestParser.isAllowedHttpsUrl("https://example.com/file"))
    }

    @Test
    fun `checksum accepts standard and filename forms`() {
        val hash = "a".repeat(64)
        assertEquals(hash, InstallerManifestParser.parseChecksum("$hash *package.arguspkg.zip\n", "package.arguspkg.zip"))
        assertEquals(hash, InstallerManifestParser.parseChecksum(hash.uppercase(), "package.arguspkg.zip"))
        assertThrows(IllegalArgumentException::class.java) {
            InstallerManifestParser.parseChecksum("$hash other.zip", "package.arguspkg.zip")
        }
    }

    companion object {
        private const val REVISION = "8d42ab5f1db14cad987fac57aeb17d070f9e180d"
        private fun validManifest() = """
            schema: 1
            model:
              source: huggingface
              repository: litert-community/Qwen3-0.6B
              file: Qwen3-0.6B.litertlm
              revision: $REVISION
              url: https://huggingface.co/litert-community/Qwen3-0.6B/resolve/$REVISION/Qwen3-0.6B.litertlm
              size: 613722264
              sha256: c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108
              license: Apache-2.0
              card_url: https://huggingface.co/litert-community/Qwen3-0.6B
            packages:
              source: github-releases
              endpoint: https://api.github.com/repos/makr-code/argusinspect/releases
              asset_filter: "*.arguspkg.zip"
              require_companion_sha256: true
              validate_package: true
        """.trimIndent()
    }
}
