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

        assertEquals(2481831936L, manifest.model.size)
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
        private const val REVISION = "ee5aff3ceb300961612fa38b314dd4ff8dfabea0"
        private fun validManifest() = """
            schema: 1
            model:
              source: huggingface
              repository: litert-community/gemma-4-E2B-it-litert-lm
              file: gemma-4-E2B-it.litertlm
              revision: $REVISION
              url: https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/$REVISION/gemma-4-E2B-it.litertlm
              size: 2481831936
              sha256: 3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415
              license: Apache-2.0
              card_url: https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm
            packages:
              source: github-releases
              endpoint: https://api.github.com/repos/makr-code/argusinspect/releases
              asset_filter: "*.arguspkg.zip"
              require_companion_sha256: true
              validate_package: true
        """.trimIndent()
    }
}
