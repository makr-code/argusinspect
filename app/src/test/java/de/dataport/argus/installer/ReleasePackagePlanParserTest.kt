package de.dataport.argus.installer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasePackagePlanParserTest {
    @Test
    fun `empty release list reports no release`() {
        val result = ReleasePackagePlanParser.parse("[]")

        assertTrue(result is ReleasePackageResult.Unavailable)
        assertEquals("no_release", (result as ReleasePackageResult.Unavailable).reason)
    }

    @Test
    fun `latest stable package requires matching sha companion`() {
        val result = ReleasePackagePlanParser.parse(
            """
            [
              {"tag_name":"v2-draft","draft":true,"prerelease":false,"assets":[]},
              {"tag_name":"v1","draft":false,"prerelease":false,"assets":[
                {"name":"checks.arguspkg.zip","size":1234,"browser_download_url":"https://github.com/makr-code/argusinspect/releases/download/v1/checks.arguspkg.zip"},
                {"name":"checks.arguspkg.zip.sha256","size":80,"browser_download_url":"https://github.com/makr-code/argusinspect/releases/download/v1/checks.arguspkg.zip.sha256"},
                {"name":"source.zip","size":1,"browser_download_url":"https://github.com/source.zip"}
              ]}
            ]
            """.trimIndent()
        )

        assertTrue(result is ReleasePackageResult.Available)
        val asset = (result as ReleasePackageResult.Available).assets.single()
        assertEquals("v1", asset.releaseTag)
        assertEquals("checks.arguspkg.zip", asset.name)
    }

    @Test
    fun `all paired package assets are returned`() {
        val result = ReleasePackagePlanParser.parse(
            """
            [{"tag_name":"v1","draft":false,"prerelease":false,"assets":[
              {"name":"skills.arguspkg.zip","size":1234,"browser_download_url":"https://github.com/skills.arguspkg.zip"},
              {"name":"skills.arguspkg.zip.sha256","size":80,"browser_download_url":"https://github.com/skills.arguspkg.zip.sha256"},
              {"name":"law.arguspkg.zip","size":4321,"browser_download_url":"https://github.com/law.arguspkg.zip"},
              {"name":"law.arguspkg.zip.sha256","size":80,"browser_download_url":"https://github.com/law.arguspkg.zip.sha256"}
            ]}]
            """.trimIndent()
        ) as ReleasePackageResult.Available

        assertEquals(listOf("law.arguspkg.zip", "skills.arguspkg.zip"), result.assets.map { it.name })
    }

    @Test
    fun `unpaired or source zip is unavailable`() {
        val result = ReleasePackagePlanParser.parse(
            """
            [{"tag_name":"v1","draft":false,"prerelease":false,"assets":[
              {"name":"source.zip","size":123,"browser_download_url":"https://github.com/source.zip"},
              {"name":"checks.arguspkg.zip","size":123,"browser_download_url":"https://github.com/checks.arguspkg.zip"}
            ]}]
            """.trimIndent()
        )

        assertEquals("no_package_asset", (result as ReleasePackageResult.Unavailable).reason)
    }
}
