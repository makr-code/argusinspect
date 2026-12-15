package de.dataport.argus.backup

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupPathMapperTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun rewritesNestedPackageMediaPathsWithoutDroppingJson() {
        val destination = temporary.newFolder("new-files")
        val staged = temporary.newFolder("staged-files")
        File(staged, "package_media/id").apply { mkdirs() }.resolve("image.png").writeText("image")
        val mapper = BackupPathMapper(destination, staged)
        val old = File(temporary.root, "old/package_media/id/image.png").absolutePath
        val input = JsonObject(
            mapOf(
                "unrelated" to JsonPrimitive(true),
                "packagedMedia" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "localPath" to JsonPrimitive(old),
                                "archivePath" to JsonPrimitive("media/image.png")
                            )
                        )
                    )
                )
            )
        ).toString()
        val rewritten = mapper.rewriteJson(input)

        val expected = File(destination, "package_media/id/image.png").canonicalPath
        assertEquals(expected, ((Json.parseToJsonElement(rewritten) as JsonObject)["packagedMedia"]
            as JsonArray)[0].let { ((it as JsonObject)["localPath"] as JsonPrimitive).content })
        assertEquals(true, rewritten.contains("\"unrelated\":true"))
        assertEquals(true, rewritten.contains("\"archivePath\":\"media/image.png\""))
    }
}
