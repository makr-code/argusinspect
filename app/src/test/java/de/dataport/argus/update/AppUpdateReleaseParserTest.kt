package de.dataport.argus.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateReleaseParserTest {
    @Test
    fun `stable matching signed apk is newer`() {
        val result = AppUpdateReleaseParser.parse(
            release(
                tag = "v1.2.0",
                name = "argus-1.2.0-10042.apk",
                size = 10_000
            ),
            currentVersionCode = 10041
        )

        val available = result as AppUpdatePlan.Available
        assertEquals("1.2.0", available.asset.versionName)
        assertEquals(10042, available.asset.versionCode)
    }

    @Test
    fun `nightly and same version are ignored`() {
        val nightly = release(
            tag = "nightly-20261216-abcd",
            name = "app-debug.apk",
            size = 10_000,
            prerelease = true
        )
        assertTrue(AppUpdateReleaseParser.parse(nightly, 1) is AppUpdatePlan.Unavailable)

        val same = release("v1.2.0", "argus-1.2.0-10042.apk", 10_000)
        assertTrue(AppUpdateReleaseParser.parse(same, 10042) is AppUpdatePlan.Current)
    }

    @Test
    fun `apk without sha sidecar is unavailable as update`() {
        val result = AppUpdateReleaseParser.parse(
            """
            [{"tag_name":"v1.2.0","draft":false,"prerelease":false,"assets":[
              {"name":"argus-1.2.0-10042.apk","size":10000,
               "browser_download_url":"https://github.com/makr-code/argusinspect/releases/download/v1.2.0/a.apk"}
            ]}]
            """.trimIndent(),
            1
        )

        assertTrue(result is AppUpdatePlan.Unavailable)
    }

    @Test
    fun `latest release object is accepted`() {
        val array = release("v1.2.0", "argus-1.2.0-10042.apk", 10_000)
        val objectJson = array.removePrefix("[").removeSuffix("]")

        assertTrue(
            AppUpdateReleaseParser.parse(objectJson, 1) is AppUpdatePlan.Available
        )
    }

    @Test
    fun `invalid newer stable release is skipped`() {
        val response = """
            [
              {"tag_name":"v9.0.0","html_url":"https://github.com/new",
               "draft":false,"prerelease":false,"assets":[]},
              {"tag_name":"v1.2.0","html_url":"https://github.com/old",
               "draft":false,"prerelease":false,"assets":[
                 {"name":"argus-1.2.0-10042.apk","size":10000,
                  "browser_download_url":"https://github.com/a.apk"},
                 {"name":"argus-1.2.0-10042.apk.sha256","size":80,
                  "browser_download_url":"https://github.com/a.apk.sha256"}
               ]}
            ]
        """.trimIndent()

        assertTrue(AppUpdateReleaseParser.parse(response, 1) is AppUpdatePlan.Available)
    }

    private fun release(
        tag: String,
        name: String,
        size: Long,
        prerelease: Boolean = false
    ) = """
        [{"tag_name":"$tag","html_url":"https://github.com/makr-code/argusinspect/releases/tag/$tag",
          "draft":false,"prerelease":$prerelease,"assets":[
          {"name":"$name","size":$size,
           "browser_download_url":"https://github.com/makr-code/argusinspect/releases/download/$tag/$name"},
          {"name":"$name.sha256","size":80,
           "browser_download_url":"https://github.com/makr-code/argusinspect/releases/download/$tag/$name.sha256"}
        ]}]
    """.trimIndent()
}
